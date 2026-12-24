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
import com.example.service.ClipboardReaderActivity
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
 * Central process-wide automation engine shared by UI ViewModel and FloatingBubbleService.
 * - Uses TDLib (official Telegram user client) talking strictly to boss's bot chat.
 * - Persists active row across service kills/restarts.
 * - Debounces SharedPreferences log writes (1.5s, background IO, max 200 entries) so UI never lags.
 * - Retries failed Sheet writes 3x with short backoff and never drops clipboard text.
 */
class AutomationEngine(
    private val appContext: Context,
    val prefs: PreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writeQueue = Channel<SheetWriteTask>(capacity = Channel.UNLIMITED)

    val tdClient = TdLibClient(appContext) { type, msg -> appendLog(type, msg) }
    val tdAuthState: StateFlow<TdAuthUiState> = tdClient.authState

    private val _tdCredentials = MutableStateFlow(TelegramCredentials())
    val tdCredentials: StateFlow<TelegramCredentials> = _tdCredentials.asStateFlow()

    private val _authFeedback = MutableStateFlow<ConnectionStatus>(ConnectionStatus.Idle)
    val authFeedback: StateFlow<ConnectionStatus> = _authFeedback.asStateFlow()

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

    private var commandChainJob: Job? = null
    private var autoActionJob: Job? = null
    private var totpTickerJob: Job? = null
    private var logSaveJob: Job? = null

    @Volatile
    private var pendingReplyDeferred: CompletableDeferred<TdLibClient.IncomingTdMessage>? = null

    init {
        val loadedBots = prefs.loadBots()
        _bots.value = loadedBots
        val activeId = prefs.loadActiveBotId(loadedBots.first().id)
            .takeIf { id -> loadedBots.any { it.id == id } } ?: loadedBots.first().id
        _activeBotId.value = activeId
        _sheetConfig.value = prefs.loadSheetConfig()
        _settings.value = prefs.loadSettings()
        _logs.value = prefs.loadLogs()

        // Restore persisted active row so bubbles can resume after service restart
        val restoredRow = prefs.loadActiveRow()
        if (restoredRow != null) {
            _activeRow.value = restoredRow
            _isActionBubbleVisible.value = true
            _actionBubbleMode.value = if (restoredRow.payloadSent) {
                ActionBubbleMode.COMPLETE
            } else {
                ActionBubbleMode.CANCEL
            }
        }

        val activeBot = getActiveBot()
        tdClient.setAllowedBotChatId(activeBot.resolvedChatId)

        scope.launch {
            tdClient.incomingMessages.collect { msg ->
                handleIncomingBotMessage(msg)
            }
        }

        val creds = prefs.loadTelegramCredentials()
        _tdCredentials.value = creds
        if (creds.apiId.isNotBlank() && creds.apiHash.isNotBlank()) {
            tdClient.initialize(creds.apiId, creds.apiHash)
        }

        // Sequential async Sheet writer with 3 retries + short backoff
        scope.launch {
            for (task in writeQueue) {
                val cfg = _sheetConfig.value
                val timeout = _settings.value.sheetTimeoutSec
                val backoffs = longArrayOf(0L, 1000L, 2000L, 4000L)
                var succeeded = false
                var lastErr = ""

                for (attempt in 0 until backoffs.size) {
                    if (backoffs[attempt] > 0L) delay(backoffs[attempt])
                    val res = GoogleSheetClient.writeCell(
                        config = cfg,
                        sheetRow1Based = task.sheetRow,
                        colIndex0Based = task.colIndex,
                        value = task.value,
                        timeoutSec = timeout
                    )
                    if (res.ok) {
                        succeeded = true
                        break
                    }
                    lastErr = res.error
                }

                _pendingWritesCount.update { (it - 1).coerceAtLeast(0) }
                val colLetter = GoogleSheetClient.columnIndexToLetter(task.colIndex)
                if (succeeded) {
                    appendLog(LogType.SHEET_WRITE, "Sheet ${colLetter}${task.sheetRow} OK ← ${task.label}")
                } else {
                    appendLog(
                        LogType.ERROR,
                        "Sheet write FAILED (${colLetter}${task.sheetRow}, ${task.label}) after 3 retries: $lastErr"
                    )
                }
            }
        }

        val cfg = _sheetConfig.value
        if (cfg.sheetUrl.isNotBlank() || cfg.scriptUrl.isNotBlank()) {
            scope.launch { refreshSheet(silent = true) }
        }
    }

    fun getActiveBot(): BotProfile {
        val list = _bots.value
        return list.firstOrNull { it.id == _activeBotId.value } ?: list.first()
    }

    fun hasSheetWriteScript(): Boolean {
        val cfg = _sheetConfig.value
        return GoogleSheetClient.isAppsScriptUrl(cfg.scriptUrl) ||
            GoogleSheetClient.isAppsScriptUrl(cfg.sheetUrl)
    }

    private fun setActiveRowPersisted(row: ActiveRowState?) {
        _activeRow.value = row
        prefs.saveActiveRow(row)
    }

    // -------------------------------------------------------------------------
    // TDLib Login & Bot Resolution
    // -------------------------------------------------------------------------

    fun saveAndStartTdLib(apiId: String, apiHash: String) {
        val creds = TelegramCredentials(apiId.trim(), apiHash.trim())
        if (creds.apiId.toIntOrNull() == null || creds.apiHash.isEmpty()) {
            _authFeedback.value = ConnectionStatus.Failure("Enter valid numeric api_id and api_hash from my.telegram.org")
            return
        }
        _authFeedback.value = ConnectionStatus.Idle
        _tdCredentials.value = creds
        prefs.saveTelegramCredentials(creds)
        tdClient.initialize(creds.apiId, creds.apiHash)
    }

    fun submitPhone(phone: String) {
        scope.launch {
            _authFeedback.value = ConnectionStatus.Testing
            val res = tdClient.submitPhoneNumber(phone)
            _authFeedback.value = if (res.ok) {
                ConnectionStatus.Success("Login code requested")
            } else {
                ConnectionStatus.Failure(res.error)
            }
        }
    }

    fun submitCode(code: String) {
        scope.launch {
            _authFeedback.value = ConnectionStatus.Testing
            val res = tdClient.submitAuthCode(code)
            _authFeedback.value = if (res.ok) ConnectionStatus.Idle else ConnectionStatus.Failure(res.error)
        }
    }

    fun submitPassword(password: String) {
        scope.launch {
            _authFeedback.value = ConnectionStatus.Testing
            val res = tdClient.submitPassword(password)
            _authFeedback.value = if (res.ok) ConnectionStatus.Idle else ConnectionStatus.Failure(res.error)
        }
    }

    fun logoutTelegram() {
        scope.launch {
            _authFeedback.value = ConnectionStatus.Idle
            tdClient.logout()
            _bots.update { list ->
                list.map { it.copy(resolvedChatId = 0L, resolvedTitle = "", resolvedUsername = "") }
            }
            prefs.saveBots(_bots.value)
            _botStatus.value = ConnectionStatus.Idle
            showToast("Logged out from Telegram")
        }
    }

    fun resolveActiveBotLink() {
        val bot = getActiveBot()
        if (tdAuthState.value !is TdAuthUiState.Ready) {
            _botStatus.value = ConnectionStatus.Failure("Log in to your Telegram account first")
            return
        }
        scope.launch {
            _botStatus.value = ConnectionStatus.Testing
            val res = tdClient.resolveAndOpenBot(bot.botLink)
            if (res.ok && res.data != null) {
                val resolved = res.data
                updateActiveBot {
                    it.copy(
                        resolvedChatId = resolved.chatId,
                        resolvedTitle = resolved.title,
                        resolvedUsername = resolved.username
                    )
                }
                tdClient.setAllowedBotChatId(resolved.chatId)
                _botStatus.value = ConnectionStatus.Success(
                    "Locked to ${resolved.title} (@${resolved.username} · ID ${resolved.chatId})"
                )
                appendLog(LogType.INFO, "Bot chat locked: ${resolved.title} (@${resolved.username})")
            } else {
                _botStatus.value = ConnectionStatus.Failure(res.error)
                appendLog(LogType.ERROR, "Bot resolve failed: ${res.error}")
            }
        }
    }

    // -------------------------------------------------------------------------
    // Configuration mutators
    // -------------------------------------------------------------------------

    fun selectBot(botId: String) {
        if (_bots.value.any { it.id == botId }) {
            _activeBotId.value = botId
            prefs.saveActiveBotId(botId)
            val bot = getActiveBot()
            tdClient.setAllowedBotChatId(bot.resolvedChatId)
            appendLog(LogType.INFO, "Active bot profile: ${bot.name}")
        }
    }

    fun upsertBot(bot: BotProfile, selectImmediately: Boolean = true) {
        _bots.update { current ->
            val idx = current.indexOfFirst { it.id == bot.id }
            if (idx >= 0) current.toMutableList().apply { set(idx, bot) } else current + bot
        }
        prefs.saveBots(_bots.value)
        if (selectImmediately) {
            _activeBotId.value = bot.id
            prefs.saveActiveBotId(bot.id)
            tdClient.setAllowedBotChatId(bot.resolvedChatId)
        }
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
            tdClient.setAllowedBotChatId(next.resolvedChatId)
        }
    }

    fun updateActiveBot(transform: (BotProfile) -> BotProfile) {
        val updated = transform(getActiveBot())
        upsertBot(updated, selectImmediately = false)
        if (updated.id == _activeBotId.value) {
            tdClient.setAllowedBotChatId(updated.resolvedChatId)
        }
    }

    fun updateSheetConfig(newConfig: SheetConfig) {
        _sheetConfig.value = newConfig
        prefs.saveSheetConfig(newConfig)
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
            if (_sheetSnapshot.value.rows.isEmpty() &&
                (_sheetConfig.value.sheetUrl.isNotBlank() || _sheetConfig.value.scriptUrl.isNotBlank())
            ) {
                scope.launch { refreshSheet(silent = true) }
            }
        } else {
            appendLog(LogType.INFO, "Floating controls stopped")
            commandChainJob?.cancel()
            autoActionJob?.cancel()
            pendingReplyDeferred?.cancel()
            totpTickerJob?.cancel()
            _totpCountdownSec.value = null
            _pendingConfirm2faSecret.value = null
        }
    }

    // -------------------------------------------------------------------------
    // Real-time bot reply handler (Login → chips + Sheet Result + Auto Full name/Next)
    // -------------------------------------------------------------------------

    private fun handleIncomingBotMessage(msg: TdLibClient.IncomingTdMessage) {
        appendLog(LogType.BOT_REPLY, msg.text)

        val loginValue = TelegramBotClient.extractSecondNameValue(msg.text, msg.entities)
        val newChips = TelegramBotClient.parseMonospaceChips(
            text = msg.text,
            entities = msg.entities,
            showKeys = _settings.value.showKeys
        )

        // Chips appear ONLY when the bot sends a new reply containing Login
        if (!loginValue.isNullOrBlank() && newChips.isNotEmpty()) {
            _chips.value = newChips
        }

        val row = _activeRow.value
        if (!loginValue.isNullOrBlank()) {
            if (row != null) {
                val updated = row.copy(secondName = loginValue)
                setActiveRowPersisted(updated)
                val resultCol = _sheetSnapshot.value.resolvedColumns.resultIndex
                enqueueSheetWrite(
                    sheetRow = row.sheetRow,
                    colIndex = resultCol,
                    value = loginValue,
                    label = "${BotConfig.SECOND_NAME_LABEL}: $loginValue"
                )
            }

            // Auto Full name + Next when bot sends Login
            val cfg = _settings.value
            if (cfg.autoFillFullNameEnabled) {
                autoActionJob?.cancel()
                autoActionJob = scope.launch {
                    val service = AutoPasteAccessibilityService.instance
                    if (service == null) {
                        appendLog(LogType.WARNING, "Auto Full name skipped: Accessibility service OFF")
                        return@launch
                    }
                    val res = service.fillLabeledFieldAndTapNext(
                        value = loginValue,
                        fieldLabels = BotConfig.parseNameList(cfg.fullNameFieldLabels),
                        nextButtonNames = BotConfig.parseNameList(cfg.nextButtonNames),
                        fallbackToFirstEmpty = cfg.fallbackToFirstEmptyField,
                        timeoutSec = cfg.fullNameTimeoutSec
                    )
                    if (res.success) {
                        appendLog(LogType.INFO, "Auto: ${res.message}")
                    } else {
                        appendLog(LogType.WARNING, "Auto Full name: ${res.message}")
                    }
                }
            }
        }

        // Signal event-driven command waiter immediately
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
                val writeFlag = if (snap.canWrite) "R/W ready" else "Read-only (add Script URL)"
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

    private fun enqueueSheetWrite(sheetRow: Int, colIndex: Int, value: String, label: String) {
        if (sheetRow < 1 || colIndex < 0) return

        // Optimistic update in memory
        _sheetSnapshot.update { snap ->
            val mutableRows = snap.rows.map { it.toMutableList() }.toMutableList()
            val rIdx = sheetRow - 1
            while (mutableRows.size <= rIdx) mutableRows.add(mutableListOf())
            val rowList = mutableRows[rIdx]
            while (rowList.size <= colIndex) rowList.add("")
            rowList[colIndex] = value
            snap.copy(rows = mutableRows)
        }

        if (!hasSheetWriteScript()) {
            showToast("Sheet writing is OFF: add Script URL")
            appendLog(LogType.ERROR, "Sheet writing is OFF (missing Script URL): R$sheetRow ← $label")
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
    // Floating Bubble Actions
    // -------------------------------------------------------------------------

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

    fun onBubbleNextRowTap() {
        val snap = _sheetSnapshot.value
        val cfg = _sheetConfig.value
        if (snap.rows.size < 2) {
            showToast("Sheet empty — syncing…")
            appendLog(LogType.ERROR, "Cannot pick row: Sheet is not loaded yet")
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

        val newRow = ActiveRowState(
            sheetRow = nextRowNum,
            colA = colA,
            colB = colB,
            twoFaSecret = secret
        )
        setActiveRowPersisted(newRow)
        _actionBubbleMode.value = ActionBubbleMode.CANCEL
        _isActionBubbleVisible.value = true
        _chips.value = emptyList()
        hapticTick()

        appendLog(LogType.INFO, "Active Row #$nextRowNum selected (A: ${colA.take(30)}, B: ${colB.take(30)})")

        // 1. Auto-paste Col A & B, then Auto tap Log in, then Auto tap Col A text
        val settingsSnap = _settings.value
        autoActionJob?.cancel()
        autoActionJob = scope.launch {
            val service = AutoPasteAccessibilityService.instance
            if (service == null) {
                showToast("Enable Accessibility for auto-paste")
                appendLog(LogType.ERROR, "AccessibilityService OFF — auto-paste & auto-login skipped")
                return@launch
            }
            val pasteRes = withContext(Dispatchers.Main) {
                service.pasteTwoFields(colA, colB)
            }
            if (pasteRes.success) {
                showToast("Row #$nextRowNum pasted (${pasteRes.filledCount}/2)")
                appendLog(LogType.INFO, "Auto-pasted ${pasteRes.filledCount}/2 fields (${pasteRes.method})")
            } else {
                showToast(pasteRes.message)
                appendLog(LogType.WARNING, "Auto-paste: ${pasteRes.message}")
                return@launch
            }

            if (settingsSnap.autoTapLoginEnabled) {
                val loginRes = service.tapButtonByNames(
                    buttonNames = BotConfig.parseNameList(settingsSnap.loginButtonNames),
                    timeoutSec = settingsSnap.autoLoginTimeoutSec
                )
                appendLog(
                    if (loginRes.success) LogType.INFO else LogType.WARNING,
                    "Auto Login: ${loginRes.message}"
                )
                if (loginRes.success && settingsSnap.autoTapColAEnabled && colA.isNotBlank()) {
                    val colARes = service.tapTextMatchingValue(
                        targetValue = colA,
                        timeoutSec = settingsSnap.autoLoginTimeoutSec
                    )
                    appendLog(
                        if (colARes.success) LogType.INFO else LogType.WARNING,
                        "Auto Tap A: ${colARes.message}"
                    )
                }
            }
        }

        // 2. Simultaneously start event-driven TDLib bot command chain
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
        if (tdAuthState.value !is TdAuthUiState.Ready) {
            showToast("Log in to Telegram in Bot tab first")
            appendLog(LogType.ERROR, "Cannot send commands: Telegram not logged in")
            return
        }
        if (bot.resolvedChatId == 0L) {
            showToast("Resolve boss's bot link in Bot tab first")
            appendLog(LogType.ERROR, "Cannot send commands: bot chat not resolved")
            return
        }

        tdClient.setAllowedBotChatId(bot.resolvedChatId)

        commandChainJob = scope.launch {
            val timeoutMs = _settings.value.botReplyTimeoutSec * 1000L
            for ((idx, cmd) in cmds.withIndex()) {
                val waiter = if (idx < cmds.lastIndex) CompletableDeferred<TdLibClient.IncomingTdMessage>() else null
                pendingReplyDeferred = waiter

                appendLog(LogType.COMMAND, cmd)
                val sendRes = tdClient.sendTextToBot(bot.resolvedChatId, cmd)
                if (!sendRes.ok) {
                    pendingReplyDeferred = null
                    appendLog(LogType.ERROR, "Command #${idx + 1} failed: ${sendRes.error}")
                    showToast("Send failed: ${sendRes.error}")
                    break
                }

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
     * 🔒:
     * - Send 2FA OFF -> copy only.
     * - Send 2FA ON & Ask OFF -> copy AND send immediately.
     * - Send 2FA ON & Ask ON -> copy AND show confirmation dialog before sending.
     */
    fun onBubbleLockTap() {
        val row = _activeRow.value
        if (row == null) {
            showToast("No active row — tap 👥 first")
            appendLog(LogType.ERROR, "🔒 failed: no active row")
            return
        }
        val secret = row.twoFaSecret
        if (secret.isBlank()) {
            showToast("No 2FA secret in row #${row.sheetRow}")
            appendLog(LogType.ERROR, "🔒 failed: row #${row.sheetRow} has empty 2FA secret")
            return
        }

        hapticTick()
        copyToClipboard("2FA Secret", secret)
        val cfg = _settings.value
        if (!cfg.send2faToBot) {
            showToast("Copied 2FA secret")
            appendLog(LogType.INFO, "Copied 2FA secret from row #${row.sheetRow}")
            return
        }

        if (cfg.askBeforeSending2fa) {
            showToast("Copied — confirm send to bot")
            _pendingConfirm2faSecret.value = secret
        } else {
            send2faSecretNow(secret, copiedToo = true)
        }
    }

    fun confirmSend2faToBot() {
        val secret = _pendingConfirm2faSecret.value ?: return
        _pendingConfirm2faSecret.value = null
        send2faSecretNow(secret, copiedToo = false)
    }

    private fun send2faSecretNow(secret: String, copiedToo: Boolean) {
        val bot = getActiveBot()
        if (tdAuthState.value !is TdAuthUiState.Ready) {
            showToast("Copied (log in to Telegram to send)")
            appendLog(LogType.ERROR, "🔒 send failed: Telegram not logged in")
            return
        }
        if (bot.resolvedChatId == 0L) {
            showToast("Copied (resolve bot link to send)")
            appendLog(LogType.ERROR, "🔒 send failed: bot chat not resolved")
            return
        }
        scope.launch {
            appendLog(LogType.COMMAND, secret)
            val res = tdClient.sendTextToBot(bot.resolvedChatId, secret)
            if (res.ok) {
                showToast(if (copiedToo) "Copied & sent 2FA secret" else "2FA secret sent")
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
     * 📨: Reads exact clipboard via AccessibilityService first, falling back to
     * transparent focusable ClipboardReaderActivity on Android 10+.
     * Sends & writes EXACT clipboard text (zero trimming/prefix/suffix).
     * Never silently returns. Switches ❎ -> ✅ immediately once non-empty clipboard is read.
     */
    fun onBubbleSendPayloadTap() {
        val row = _activeRow.value
        if (row == null) {
            showToast("No active row — tap 👥 first")
            appendLog(LogType.ERROR, "📨 failed: no active row")
            return
        }

        hapticTick()
        scope.launch {
            // 1. Read exact raw clipboard via AccessibilityService (permitted on Android 10+)
            var exactText = AutoPasteAccessibilityService.instance?.readClipboardText().orEmpty()

            // 2. Fallback: transparent focusable activity (reads clipboard in onWindowFocusChanged)
            if (exactText.isEmpty()) {
                val deferred = ClipboardReaderActivity.launchForClipboard(appContext)
                exactText = withTimeoutOrNull(2500L) { deferred.await() }.orEmpty()
            }

            if (exactText.isEmpty()) {
                showToast("Clipboard is empty")
                appendLog(LogType.ERROR, "📨 failed: clipboard is empty (Accessibility + Activity fallback both returned empty)")
                return@launch
            }

            // Switch ❎ -> ✅ INSTANTLY
            _actionBubbleMode.value = ActionBubbleMode.COMPLETE
            setActiveRowPersisted(row.copy(payloadSent = true))

            val payloadCol = _sheetSnapshot.value.resolvedColumns.payloadIndex
            val wordCount = exactText.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

            // Write EXACT raw text to Sheet payload column (no trim, no loss)
            if (!hasSheetWriteScript()) {
                showToast("Sheet writing is OFF: add Script URL")
                appendLog(LogType.ERROR, "Sheet writing is OFF (missing Script URL): payload ($wordCount words) NOT written to row #${row.sheetRow}")
            } else {
                enqueueSheetWrite(
                    sheetRow = row.sheetRow,
                    colIndex = payloadCol,
                    value = exactText,
                    label = "Payload ($wordCount words, ${exactText.length} chars)"
                )
            }

            // Check Telegram state explicitly (never fail silently!)
            val bot = getActiveBot()
            if (tdAuthState.value !is TdAuthUiState.Ready) {
                showToast("Telegram not logged in — cannot send")
                appendLog(LogType.ERROR, "📨 send failed: Telegram account not logged in")
                return@launch
            }
            if (bot.resolvedChatId == 0L) {
                showToast("Bot link not resolved — open Bot tab")
                appendLog(LogType.ERROR, "📨 send failed: boss's bot chat not resolved")
                return@launch
            }

            val chunks = TelegramBotClient.splitMessageSafely(exactText)
            showToast("Sending $wordCount words…")
            appendLog(LogType.COMMAND, exactText)

            val res = tdClient.sendTextToBot(bot.resolvedChatId, exactText)
            if (res.ok) {
                showToast(if (chunks.size > 1) "Sent ${chunks.size} parts ($wordCount words)" else "Sent $wordCount words")
            } else {
                appendLog(LogType.ERROR, "📨 send failed: ${res.error}")
                showToast("Send error: ${res.error}")
            }
        }
    }

    /**
     * ✅ / ❎ — Clears chips immediately, closes active row, sends status command, queues sheet writes.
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

        commandChainJob?.cancel()
        autoActionJob?.cancel()
        pendingReplyDeferred?.cancel()
        _isActionBubbleVisible.value = false
        _chips.value = emptyList() // Clear chips immediately on ✅ / ❎
        setActiveRowPersisted(null)
        _actionBubbleMode.value = ActionBubbleMode.CANCEL
        hapticTick()

        enqueueSheetWrite(row.sheetRow, cols.statusIndex, statusText, statusText)
        enqueueSheetWrite(row.sheetRow, cols.timeIndex, timeText, timeText)

        showToast(if (isComplete) "Row #${row.sheetRow} completed" else "Row #${row.sheetRow} cancelled")

        if (commandToSend.isNotEmpty()) {
            if (tdAuthState.value !is TdAuthUiState.Ready) {
                appendLog(LogType.ERROR, "Status command not sent: Telegram not logged in")
            } else if (bot.resolvedChatId == 0L) {
                appendLog(LogType.ERROR, "Status command not sent: bot chat not resolved")
            } else {
                scope.launch {
                    appendLog(LogType.COMMAND, commandToSend)
                    val res = tdClient.sendTextToBot(bot.resolvedChatId, commandToSend)
                    if (!res.ok) {
                        appendLog(LogType.ERROR, "Status command failed: ${res.error}")
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Chip copy, debounced logs (max 200 entries), clipboard, haptics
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
            if (updated.size > PreferencesRepository.MAX_STORED_LOGS) {
                updated.takeLast(PreferencesRepository.MAX_STORED_LOGS)
            } else {
                updated
            }
        }
        scheduleDebouncedLogSave()
    }

    private fun scheduleDebouncedLogSave() {
        logSaveJob?.cancel()
        logSaveJob = scope.launch(Dispatchers.IO) {
            delay(1500L)
            prefs.saveLogs(_logs.value)
        }
    }

    fun clearLogs() {
        logSaveJob?.cancel()
        _logs.value = emptyList()
        scope.launch(Dispatchers.IO) { prefs.saveLogs(emptyList()) }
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
                v.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE))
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
