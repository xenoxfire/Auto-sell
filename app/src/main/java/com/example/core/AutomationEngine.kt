package com.example.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import com.example.data.PreferencesRepository
import com.example.service.AutoPasteAccessibilityService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Central process-wide automation engine shared by the UI ViewModel and FloatingBubbleService.
 * Keeps the Google Sheet in memory, writes asynchronously through a queued channel
 * (optimistic UI, never blocks a bubble tap), and runs event-driven Telegram reply chaining.
 */
class AutomationEngine(
    private val appContext: Context,
    val prefs: PreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writeQueue = Channel<SheetWriteTask>(capacity = Channel.UNLIMITED)

    private val _bots = MutableStateFlow<List<BotProfile>>(emptyList())
    val bots: StateFlow<List<BotProfile>> = _bots.asStateFlow()

    private val _activeBotId = MutableStateFlow("")
    val activeBotId: StateFlow<String> = _activeBotId.asStateFlow()

    private val _sheetConfig = MutableStateFlow(SheetConfig())
    val sheetConfig: StateFlow<SheetConfig> = _sheetConfig.asStateFlow()

    private val _sheetSnapshot = MutableStateFlow(SheetSnapshot())
    val sheetSnapshot: StateFlow<SheetSnapshot> = _sheetSnapshot.asStateFlow()

    private val _sheetStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Idle)
    val sheetStatus: StateFlow<ConnectionStatus> = _sheetStatus.asStateFlow()

    private val _botStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Idle)
    val botStatus: StateFlow<ConnectionStatus> = _botStatus.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    // Oldest at TOP (index 0), newest at BOTTOM (last index)
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    // Floating bubble live states
    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _activeRow = MutableStateFlow<ActiveRowState?>(null)
    val activeRow: StateFlow<ActiveRowState?> = _activeRow.asStateFlow()

    private val _isActionBubbleVisible = MutableStateFlow(false)
    val isActionBubbleVisible: StateFlow<Boolean> = _isActionBubbleVisible.asStateFlow()

    private val _actionBubbleMode = MutableStateFlow(ActionBubbleMode.CANCEL)
    val actionBubbleMode: StateFlow<ActionBubbleMode> = _actionBubbleMode.asStateFlow()

    private val _chips = MutableStateFlow<List<ReplyChip>>(emptyList())
    val chips: StateFlow<List<ReplyChip>> = _chips.asStateFlow()

    private val _totpCountdownSec = MutableStateFlow<Int?>(null)
    val totpCountdownSec: StateFlow<Int?> = _totpCountdownSec.asStateFlow()

    private val _pendingWritesCount = MutableStateFlow(0)
    val pendingWritesCount: StateFlow<Int> = _pendingWritesCount.asStateFlow()

    private val _pendingConfirm2faSecret = MutableStateFlow<String?>(null)
    val pendingConfirm2faSecret: StateFlow<String?> = _pendingConfirm2faSecret.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private var pollingJob: Job? = null
    private var commandChainJob: Job? = null
    private var totpTickerJob: Job? = null
    private var lastUpdateOffset: Long = 0L

    @Volatile
    private var pendingReplyDeferred: CompletableDeferred<TelegramBotClient.BotMessage>? = null

    init {
        val loadedBots = prefs.loadBots()
        _bots.value = loadedBots
        _activeBotId.value = prefs.loadActiveBotId(loadedBots.first().id)
            .takeIf { id -> loadedBots.any { it.id == id } } ?: loadedBots.first().id
        _sheetConfig.value = prefs.loadSheetConfig()
        _settings.value = prefs.loadSettings()
        _logs.value = prefs.loadLogs()

        // Start background sequential async Sheet writer
        scope.launch {
            for (task in writeQueue) {
                val cfg = _sheetConfig.value
                val timeout = _settings.value.sheetTimeoutSec
                val res = GoogleSheetClient.writeCell(
                    config = cfg,
                    sheetRow1Based = task.sheetRow,
                    colIndex0Based = task.colIndex,
                    value = task.value,
                    timeoutSec = timeout
                )
                _pendingWritesCount.update { (it - 1).coerceAtLeast(0) }
                if (res.ok) {
                    val colLetter = GoogleSheetClient.columnIndexToLetter(task.colIndex)
                    appendLog(LogType.SHEET_WRITE, "Sheet ${colLetter}${task.sheetRow} ← ${task.label}")
                } else {
                    appendLog(LogType.ERROR, "Sheet write failed (${task.label} R${task.sheetRow}): ${res.error}")
                }
            }
        }

        // Preload sheet into memory asynchronously on launch if configured
        val cfg = _sheetConfig.value
        if (cfg.sheetUrl.isNotBlank() || cfg.scriptUrl.isNotBlank()) {
            scope.launch { refreshSheet(silent = true) }
        }
    }

    fun getActiveBot(): BotProfile {
        val list = _bots.value
        return list.firstOrNull { it.id == _activeBotId.value } ?: list.first()
    }

    // -------------------------------------------------------------------------
    // Configuration mutators
    // -------------------------------------------------------------------------

    fun selectBot(botId: String) {
        if (_bots.value.any { it.id == botId }) {
            _activeBotId.value = botId
            prefs.saveActiveBotId(botId)
            val bot = getActiveBot()
            appendLog(LogType.INFO, "Active bot switched to: ${bot.name}")
            if (_isServiceRunning.value) restartPolling()
        }
    }

    fun upsertBot(bot: BotProfile, selectImmediately: Boolean = true) {
        _bots.update { current ->
            val idx = current.indexOfFirst { it.id == bot.id }
            if (idx >= 0) {
                current.toMutableList().apply { set(idx, bot) }
            } else {
                current + bot
            }
        }
        prefs.saveBots(_bots.value)
        if (selectImmediately) {
            _activeBotId.value = bot.id
            prefs.saveActiveBotId(bot.id)
        }
        if (_isServiceRunning.value) restartPolling()
    }

    fun deleteBot(botId: String) {
        if (_bots.value.size <= 1) {
            showToast("At least one bot profile is required")
            return
        }
        _bots.update { list -> list.filterNot { it.id == botId } }
        prefs.saveBots(_bots.value)
        if (_activeBotId.value == botId) {
            val next = _bots.value.first()
            _activeBotId.value = next.id
            prefs.saveActiveBotId(next.id)
        }
    }

    fun updateActiveBot(transform: (BotProfile) -> BotProfile) {
        val current = getActiveBot()
        val updated = transform(current)
        upsertBot(updated, selectImmediately = false)
    }

    fun updateSheetConfig(newConfig: SheetConfig) {
        _sheetConfig.value = newConfig
        prefs.saveSheetConfig(newConfig)
        // Re-resolve columns immediately in memory so UI updates with zero lag
        _sheetSnapshot.update { snap ->
            snap.copy(
                resolvedColumns = GoogleSheetClient.resolveColumns(
                    headers = snap.headers,
                    twoFaHeader = newConfig.twoFaHeader,
                    overrides = newConfig.overrides
                )
            )
        }
    }

    fun updateSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        prefs.saveSettings(newSettings)
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (running) {
            appendLog(LogType.INFO, "Floating controls started")
            startPolling()
            if (_sheetSnapshot.value.rows.isEmpty() &&
                (_sheetConfig.value.sheetUrl.isNotBlank() || _sheetConfig.value.scriptUrl.isNotBlank())
            ) {
                scope.launch { refreshSheet(silent = true) }
            }
        } else {
            appendLog(LogType.INFO, "Floating controls stopped")
            stopPolling()
            commandChainJob?.cancel()
            pendingReplyDeferred?.cancel()
            totpTickerJob?.cancel()
            _totpCountdownSec.value = null
            _pendingConfirm2faSecret.value = null
        }
    }

    // -------------------------------------------------------------------------
    // Telegram testing & event-driven polling
    // -------------------------------------------------------------------------

    fun testActiveBot() {
        val bot = getActiveBot()
        scope.launch {
            _botStatus.value = ConnectionStatus.Testing
            val res = TelegramBotClient.testBot(bot.token)
            if (res.ok && res.data != null) {
                val info = res.data
                _botStatus.value = ConnectionStatus.Success("Connected: @${info.username} (${info.firstName})")
                appendLog(LogType.INFO, "Bot connected: @${info.username}")
            } else {
                _botStatus.value = ConnectionStatus.Failure(res.error)
                appendLog(LogType.ERROR, "Bot test failed: ${res.error}")
            }
        }
    }

    fun detectChatIdForActiveBot() {
        val bot = getActiveBot()
        scope.launch {
            _botStatus.value = ConnectionStatus.Testing
            val res = TelegramBotClient.detectChatId(bot.token)
            if (res.ok && res.data != null) {
                updateActiveBot { it.copy(chatId = res.data.chatId) }
                _botStatus.value = ConnectionStatus.Success("Detected Chat ID: ${res.data.chatId} (${res.data.title})")
                appendLog(LogType.INFO, "Chat ID detected: ${res.data.chatId} (${res.data.title})")
            } else {
                _botStatus.value = ConnectionStatus.Failure(res.error)
                appendLog(LogType.WARNING, "Chat ID detect: ${res.error}")
            }
        }
    }

    private fun restartPolling() {
        stopPolling()
        startPolling()
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        val bot = getActiveBot()
        if (bot.token.isBlank()) return

        pollingJob = scope.launch {
            // Skip stale history updates on fresh start so old replies don't overwrite chips
            val warm = TelegramBotClient.getUpdates(bot.token, offset = -1, timeoutSeconds = 0)
            if (warm.ok && !warm.data.isNullOrEmpty()) {
                lastUpdateOffset = warm.data.maxOf { it.updateId } + 1
            }

            while (isActive) {
                val currentBot = getActiveBot()
                if (currentBot.token.isBlank()) {
                    delay(1500)
                    continue
                }
                val result = TelegramBotClient.getUpdates(
                    token = currentBot.token,
                    offset = lastUpdateOffset,
                    timeoutSeconds = 20
                )
                if (!result.ok) {
                    delay(2000)
                    continue
                }
                val msgs = result.data.orEmpty()
                for (msg in msgs) {
                    if (msg.updateId >= lastUpdateOffset) {
                        lastUpdateOffset = msg.updateId + 1
                    }
                    if (currentBot.chatId.isNotBlank() && msg.chatId != currentBot.chatId.trim()) {
                        continue
                    }
                    handleIncomingBotMessage(msg)
                }
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun handleIncomingBotMessage(msg: TelegramBotClient.BotMessage) {
        appendLog(LogType.BOT_REPLY, msg.text)

        // Update monospace side chips (replaces previous reply's chips!)
        val newChips = TelegramBotClient.parseMonospaceChips(
            text = msg.text,
            entities = msg.entities,
            showKeys = _settings.value.showKeys
        )
        if (newChips.isNotEmpty()) {
            _chips.value = newChips
        }

        // Capture "Login" / "Second name" value for the Sheet's Result column
        val secondName = TelegramBotClient.extractSecondNameValue(msg.text, msg.entities)
        val row = _activeRow.value
        if (!secondName.isNullOrBlank() && row != null) {
            _activeRow.value = row.copy(secondName = secondName)
            val resultCol = _sheetSnapshot.value.resolvedColumns.resultIndex
            enqueueSheetWrite(
                sheetRow = row.sheetRow,
                colIndex = resultCol,
                value = secondName,
                label = "${BotConfig.SECOND_NAME_UI_LABEL}: $secondName"
            )
        }

        // Signal event-driven waiter immediately (no fixed delays!)
        val waiter = pendingReplyDeferred
        if (waiter != null && !waiter.isCompleted) {
            waiter.complete(msg)
        }
    }

    // -------------------------------------------------------------------------
    // Google Sheet refresh & optimistic queued writing
    // -------------------------------------------------------------------------

    fun refreshSheet(silent: Boolean = false) {
        scope.launch {
            if (!silent) _sheetStatus.value = ConnectionStatus.Testing
            val cfg = _sheetConfig.value
            val timeout = _settings.value.sheetTimeoutSec
            val res = GoogleSheetClient.fetchSheet(cfg, timeout)
            if (res.ok && res.data != null) {
                val snap = res.data
                _sheetSnapshot.value = snap
                val nextRow = GoogleSheetClient.findNextFreeRow(
                    rows = snap.rows,
                    statusColIndex = snap.resolvedColumns.statusIndex,
                    completeText = cfg.statusCompleteText,
                    cancelText = cfg.statusCancelText
                )
                val nextLabel = nextRow?.let { "Next free row: #$it" } ?: "No free rows left"
                val writeFlag = if (snap.canWrite) "R/W ready" else "Read-only (add Script URL to write)"
                _sheetStatus.value = ConnectionStatus.Success("${snap.dataRowCount} rows · $nextLabel · $writeFlag")
                if (!silent) {
                    appendLog(LogType.INFO, "Sheet synced: ${snap.dataRowCount} data rows ($nextLabel)")
                }
            } else {
                _sheetStatus.value = ConnectionStatus.Failure(res.error)
                if (!silent) {
                    appendLog(LogType.ERROR, "Sheet test failed: ${res.error}")
                }
            }
        }
    }

    /**
     * Updates the in-memory sheet IMMEDIATELY (optimistic UI) and queues the async network write.
     */
    private fun enqueueSheetWrite(sheetRow: Int, colIndex: Int, value: String, label: String) {
        if (sheetRow < 1 || colIndex < 0) return

        // Optimistic update in memory so next 👥 immediately sees the right state
        _sheetSnapshot.update { snap ->
            val mutableRows = snap.rows.map { it.toMutableList() }.toMutableList()
            val rIdx = sheetRow - 1
            while (mutableRows.size <= rIdx) mutableRows.add(mutableListOf())
            val rowList = mutableRows[rIdx]
            while (rowList.size <= colIndex) rowList.add("")
            rowList[colIndex] = value
            snap.copy(rows = mutableRows)
        }

        val cfg = _sheetConfig.value
        val hasScript = GoogleSheetClient.isAppsScriptUrl(cfg.scriptUrl) ||
            GoogleSheetClient.isAppsScriptUrl(cfg.sheetUrl)
        if (!hasScript) {
            appendLog(LogType.WARNING, "Local only (no Script URL): R$sheetRow ← $label")
            return
        }

        _pendingWritesCount.update { it + 1 }
        writeQueue.trySend(
            SheetWriteTask(
                sheetRow = sheetRow,
                colIndex = colIndex,
                value = value,
                label = label
            )
        )
    }

    // -------------------------------------------------------------------------
    // Floating Bubble Actions (ALL instant, never block on network!)
    // -------------------------------------------------------------------------

    /**
     * ☯ — Generate 6-digit RFC 6238 TOTP from ACTIVE row's secret, copy to clipboard, show countdown.
     */
    fun onBubbleTotpTap() {
        val row = _activeRow.value
        if (row == null) {
            showToast("No active row — tap 👥 first")
            return
        }
        val secret = row.twoFaSecret
        if (secret.isBlank()) {
            showToast("No 2FA secret in row #${row.sheetRow}")
            appendLog(LogType.WARNING, "Row #${row.sheetRow} has empty 2FA cell")
            return
        }
        val totp = TotpGenerator.generate(secret)
        if (totp == null) {
            showToast("Invalid 2FA secret in row #${row.sheetRow}")
            appendLog(LogType.ERROR, "Invalid TOTP secret format in row #${row.sheetRow}")
            return
        }
        copyToClipboard("2FA Code", totp.code)
        hapticTick()
        showToast("2FA: ${totp.code} (${totp.secondsRemaining}s)")
        appendLog(LogType.INFO, "Copied 2FA code ${totp.code} (${totp.secondsRemaining}s left) · Row #${row.sheetRow}")
        startTotpCountdown(totp.periodSec)
    }

    private fun startTotpCountdown(periodSec: Int) {
        totpTickerJob?.cancel()
        totpTickerJob = scope.launch {
            while (isActive) {
                val rem = TotpGenerator.secondsRemaining(periodSec = periodSec)
                _totpCountdownSec.value = rem
                delay(1000)
                if (rem <= 1) {
                    _totpCountdownSec.value = null
                    break
                }
            }
        }
    }

    /**
     * 👥 — Take next free row, auto-paste Col A & Col B immediately, show ❎ bubble,
     * and start event-driven sequential bot command sending.
     */
    fun onBubbleNextRowTap() {
        val snap = _sheetSnapshot.value
        val cfg = _sheetConfig.value
        if (snap.rows.size < 2) {
            showToast("Sheet empty — syncing…")
            refreshSheet(silent = false)
            return
        }
        val cols = snap.resolvedColumns
        val nextRowNum = GoogleSheetClient.findNextFreeRow(
            rows = snap.rows,
            statusColIndex = cols.statusIndex,
            completeText = cfg.statusCompleteText,
            cancelText = cfg.statusCancelText
        )
        if (nextRowNum == null) {
            showToast("No free rows left in sheet!")
            appendLog(LogType.WARNING, "All rows are marked complete/cancel")
            return
        }

        val colA = snap.cellAt(nextRowNum, cols.colAIndex)
        val colB = snap.cellAt(nextRowNum, cols.colBIndex)
        val secret = if (cols.twoFaIndex >= 0) snap.cellAt(nextRowNum, cols.twoFaIndex) else ""

        _activeRow.value = ActiveRowState(
            sheetRow = nextRowNum,
            colA = colA,
            colB = colB,
            twoFaSecret = secret
        )
        _actionBubbleMode.value = ActionBubbleMode.CANCEL
        _isActionBubbleVisible.value = true
        _chips.value = emptyList()
        hapticTick()

        appendLog(LogType.INFO, "Active Row #$nextRowNum selected (A: ${colA.take(30)}, B: ${colB.take(30)})")

        // 1. Instant auto-paste via AccessibilityService
        scope.launch(Dispatchers.Main) {
            val service = AutoPasteAccessibilityService.instance
            if (service == null) {
                showToast("Enable Accessibility for auto-paste")
                appendLog(LogType.WARNING, "AccessibilityService not enabled — skipped auto-paste")
            } else {
                val result = service.pasteTwoFields(colA, colB)
                if (result.success) {
                    showToast("Row #$nextRowNum pasted (${result.filledCount}/2)")
                    appendLog(LogType.INFO, "Auto-pasted ${result.filledCount}/2 fields (${result.method})")
                } else {
                    showToast(result.message)
                    appendLog(LogType.WARNING, "Auto-paste: ${result.message}")
                }
            }
        }

        // 2. Immediately start event-driven sequential bot command chain
        startCommandChain()
    }

    private fun startCommandChain() {
        commandChainJob?.cancel()
        val bot = getActiveBot()
        val cmds = bot.commands.map { it.trim() }.filter { it.isNotEmpty() }
        if (cmds.isEmpty()) {
            appendLog(LogType.WARNING, "No commands configured for ${bot.name}")
            return
        }
        if (bot.token.isBlank() || bot.chatId.isBlank()) {
            showToast("Set Bot Token & Chat ID in Bot tab")
            appendLog(LogType.ERROR, "Cannot send commands: Bot Token or Chat ID missing")
            return
        }
        if (pollingJob?.isActive != true) {
            startPolling()
        }

        commandChainJob = scope.launch {
            val timeoutMs = _settings.value.botReplyTimeoutSec * 1000L
            for ((idx, cmd) in cmds.withIndex()) {
                val waiter = if (idx < cmds.lastIndex) CompletableDeferred<TelegramBotClient.BotMessage>() else null
                pendingReplyDeferred = waiter

                appendLog(LogType.COMMAND, cmd)
                val sendRes = TelegramBotClient.sendMessage(bot.token, bot.chatId, cmd)
                if (!sendRes.ok) {
                    pendingReplyDeferred = null
                    appendLog(LogType.ERROR, "Command #${idx + 1} failed: ${sendRes.error}")
                    showToast("Send failed: ${sendRes.error}")
                    break
                }

                // Event-driven wait for bot's reply before sending the next command
                if (waiter != null) {
                    val reply = withTimeoutOrNull(timeoutMs) { waiter.await() }
                    pendingReplyDeferred = null
                    if (reply == null) {
                        appendLog(LogType.WARNING, "Timed out after ${_settings.value.botReplyTimeoutSec}s waiting for reply to command #${idx + 1}")
                        showToast("Bot reply timeout (${_settings.value.botReplyTimeoutSec}s)")
                        break
                    }
                }
            }
        }
    }

    /**
     * 🔒 — Copy active row's 2FA secret to clipboard, OR if setting is ON ask confirmation
     * in a small dialog before sending it to the bot.
     */
    fun onBubbleLockTap() {
        val row = _activeRow.value
        if (row == null) {
            showToast("No active row — tap 👥 first")
            return
        }
        val secret = row.twoFaSecret
        if (secret.isBlank()) {
            showToast("No 2FA secret in row #${row.sheetRow}")
            return
        }
        hapticTick()
        if (_settings.value.send2faToBot) {
            _pendingConfirm2faSecret.value = secret
        } else {
            copyToClipboard("2FA Secret", secret)
            showToast("Copied 2FA secret")
            appendLog(LogType.INFO, "Copied 2FA secret from row #${row.sheetRow} to clipboard")
        }
    }

    fun confirmSend2faToBot() {
        val secret = _pendingConfirm2faSecret.value ?: return
        _pendingConfirm2faSecret.value = null
        val bot = getActiveBot()
        if (bot.token.isBlank() || bot.chatId.isBlank()) {
            showToast("Set Bot Token & Chat ID first")
            return
        }
        scope.launch {
            appendLog(LogType.COMMAND, secret)
            val res = TelegramBotClient.sendMessage(bot.token, bot.chatId, secret)
            if (res.ok) {
                showToast("2FA secret sent to bot")
            } else {
                showToast("Send failed: ${res.error}")
                appendLog(LogType.ERROR, "Failed to send 2FA secret: ${res.error}")
            }
        }
    }

    fun dismissSend2faDialog() {
        _pendingConfirm2faSecret.value = null
    }

    /**
     * 📨 — Take ALL text currently on clipboard (3000+ words supported, zero loss),
     * send ALL to bot (word-safe chunk split), write ALL to active row payload column,
     * and switch ❎ bubble -> ✅ INSTANTLY!
     */
    fun onBubbleSendPayloadTap() {
        val row = _activeRow.value
        if (row == null) {
            showToast("No active row — tap 👥 first")
            return
        }
        val text = readClipboardText()
        if (text.isBlank()) {
            showToast("Clipboard is empty")
            return
        }

        // Switch ❎ -> ✅ immediately with zero wait!
        _actionBubbleMode.value = ActionBubbleMode.COMPLETE
        _activeRow.value = row.copy(payloadSent = true)
        hapticTick()

        // Queue async write of ALL clipboard text to payload column
        val payloadCol = _sheetSnapshot.value.resolvedColumns.payloadIndex
        val wordCount = text.trim().split(Regex("\\s+")).size
        enqueueSheetWrite(
            sheetRow = row.sheetRow,
            colIndex = payloadCol,
            value = text,
            label = "Payload ($wordCount words, ${text.length} chars)"
        )

        // Send ALL clipboard text to Telegram bot in lossless ordered chunks
        val bot = getActiveBot()
        if (bot.token.isBlank() || bot.chatId.isBlank()) {
            showToast("Saved locally (set Bot Token & Chat ID to send)")
            appendLog(LogType.ERROR, "Payload not sent to bot: Token or Chat ID missing")
            return
        }

        showToast("Sending $wordCount words…")
        scope.launch {
            val chunks = TelegramBotClient.splitMessageSafely(text)
            appendLog(LogType.COMMAND, if (chunks.size > 1) "Payload ($wordCount words · ${chunks.size} parts):\n$text" else text)
            val res = TelegramBotClient.sendLongMessage(
                token = bot.token,
                chatId = bot.chatId,
                fullText = text
            )
            if (res.ok) {
                showToast(if (chunks.size > 1) "Sent all ${chunks.size} parts ($wordCount words)" else "Sent $wordCount words")
            } else {
                appendLog(LogType.ERROR, "Payload send failed: ${res.error}")
                showToast("Send error: ${res.error}")
            }
        }
    }

    /**
     * ✅ / ❎ — Dual action bubble.
     * - COMPLETE (✅): send Last command + write "✅ Complete" + timestamp -> close row.
     * - CANCEL (❎): send Break command + write "❎ Cancel" + timestamp -> close row.
     */
    fun onBubbleActionStatusTap() {
        val row = _activeRow.value ?: return
        val isComplete = _actionBubbleMode.value == ActionBubbleMode.COMPLETE
        val bot = getActiveBot()
        val cfg = _sheetConfig.value
        val cols = _sheetSnapshot.value.resolvedColumns

        val statusText = if (isComplete) cfg.statusCompleteText else cfg.statusCancelText
        val timeText = GoogleSheetClient.formatTimestamp()
        val commandToSend = (if (isComplete) bot.lastCommand else bot.breakCommand).trim()

        // Close row & hide ❎/✅ bubble immediately (optimistic, instant)
        commandChainJob?.cancel()
        pendingReplyDeferred?.cancel()
        _isActionBubbleVisible.value = false
        _activeRow.value = null
        _actionBubbleMode.value = ActionBubbleMode.CANCEL
        hapticTick()

        enqueueSheetWrite(row.sheetRow, cols.statusIndex, statusText, statusText)
        enqueueSheetWrite(row.sheetRow, cols.timeIndex, timeText, timeText)

        showToast(if (isComplete) "Row #${row.sheetRow} completed" else "Row #${row.sheetRow} cancelled")

        if (commandToSend.isNotEmpty() && bot.token.isNotBlank() && bot.chatId.isNotBlank()) {
            scope.launch {
                appendLog(LogType.COMMAND, commandToSend)
                val res = TelegramBotClient.sendMessage(bot.token, bot.chatId, commandToSend)
                if (!res.ok) {
                    appendLog(LogType.ERROR, "Status command failed: ${res.error}")
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Chip copy, logs, clipboard, haptics
    // -------------------------------------------------------------------------

    fun onChipTap(chip: ReplyChip) {
        copyToClipboard(chip.displayLabel, chip.value)
        hapticTick()
        showToast("Copied")
    }

    fun appendLog(type: LogType, text: String) {
        val entry = LogEntry(timestampMs = System.currentTimeMillis(), type = type, text = text)
        _logs.update { current ->
            val updated = current + entry
            val capped = if (updated.size > 400) updated.takeLast(400) else updated
            prefs.saveLogs(capped)
            capped
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
        prefs.saveLogs(emptyList())
        showToast("Log cleared")
    }

    fun exportLogsText(): String {
        val fmt = SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.US)
        return _logs.value.joinToString("\n\n") { entry ->
            "[${fmt.format(Date(entry.timestampMs))}] [${entry.type.name}] ${entry.text}"
        }
    }

    fun copyToClipboard(label: String, text: String) {
        runCatching {
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        }
    }

    fun readClipboardText(): String {
        return runCatching {
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return@runCatching ""
            if (clip.itemCount == 0) return@runCatching ""
            val item = clip.getItemAt(0)
            item.text?.toString()
                ?: item.coerceToText(appContext)?.toString()
                ?: ""
        }.getOrDefault("")
    }

    fun hapticTick() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(20)
                }
            }
        }
    }

    fun showToast(message: String) {
        _toastEvents.tryEmit(message)
        scope.launch {
            withContext(Dispatchers.Main) {
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
