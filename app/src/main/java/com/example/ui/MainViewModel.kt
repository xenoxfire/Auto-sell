package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import com.example.SheetPilotApp
import com.example.core.ActionBubbleMode
import com.example.core.ActiveRowState
import com.example.core.AppSettings
import com.example.core.BotProfile
import com.example.core.ConnectionStatus
import com.example.core.GoogleSheetClient
import com.example.core.LogEntry
import com.example.core.ReplyChip
import com.example.core.SheetConfig
import com.example.core.SheetSnapshot
import com.example.core.TdAuthUiState
import com.example.core.TelegramCredentials
import com.example.service.FloatingBubbleService
import com.example.util.PermissionHelper
import com.example.util.PermissionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppTab(val label: String) {
    HOME("Home"),
    BOT("Bot"),
    SHEET("Sheet"),
    LOG("Log"),
    SETTINGS("Settings")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = SheetPilotApp.getEngine(application)

    private val _permissions = MutableStateFlow(PermissionHelper.checkAll(application))
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    val tdAuthState: StateFlow<TdAuthUiState> = engine.tdAuthState
    val tdCredentials: StateFlow<TelegramCredentials> = engine.tdCredentials
    val authFeedback: StateFlow<ConnectionStatus> = engine.authFeedback

    val bots: StateFlow<List<BotProfile>> = engine.bots
    val activeBotId: StateFlow<String> = engine.activeBotId
    val botStatus: StateFlow<ConnectionStatus> = engine.botStatus
    val sheetConfig: StateFlow<SheetConfig> = engine.sheetConfig
    val sheetSnapshot: StateFlow<SheetSnapshot> = engine.sheetSnapshot
    val sheetStatus: StateFlow<ConnectionStatus> = engine.sheetStatus
    val settings: StateFlow<AppSettings> = engine.settings
    val logs: StateFlow<List<LogEntry>> = engine.logs
    val isServiceRunning: StateFlow<Boolean> = engine.isServiceRunning
    val activeRow: StateFlow<ActiveRowState?> = engine.activeRow
    val actionBubbleMode: StateFlow<ActionBubbleMode> = engine.actionBubbleMode
    val chips: StateFlow<List<ReplyChip>> = engine.chips
    val pendingWritesCount: StateFlow<Int> = engine.pendingWritesCount
    val pendingConfirm2faSecret: StateFlow<String?> = engine.pendingConfirm2faSecret

    fun refreshPermissions() {
        _permissions.value = PermissionHelper.checkAll(getApplication())
    }

    fun toggleFloatingService(context: Context) {
        if (isServiceRunning.value) {
            FloatingBubbleService.stop(context)
        } else {
            refreshPermissions()
            if (!_permissions.value.overlayGranted) {
                engine.showToast("Grant 'Display over other apps' first")
                PermissionHelper.openOverlaySettings(context)
                return
            }
            FloatingBubbleService.start(context)
        }
    }

    // TDLib user auth & bot link resolution
    fun saveAndStartTdLib(apiId: String, apiHash: String) = engine.saveAndStartTdLib(apiId, apiHash)
    fun submitPhone(phone: String) = engine.submitPhone(phone)
    fun submitCode(code: String) = engine.submitCode(code)
    fun submitPassword(password: String) = engine.submitPassword(password)
    fun logoutTelegram() = engine.logoutTelegram()
    fun resolveActiveBotLink() = engine.resolveActiveBotLink()

    fun selectBot(id: String) = engine.selectBot(id)
    fun upsertBot(bot: BotProfile, selectImmediately: Boolean = true) = engine.upsertBot(bot, selectImmediately)
    fun deleteBot(id: String) = engine.deleteBot(id)
    fun updateActiveBot(transform: (BotProfile) -> BotProfile) = engine.updateActiveBot(transform)

    fun updateSheetConfig(config: SheetConfig) = engine.updateSheetConfig(config)
    fun testAndRefreshSheet() = engine.refreshSheet(silent = false)

    fun updateSettings(newSettings: AppSettings) = engine.updateSettings(newSettings)

    fun copyText(label: String, text: String) {
        engine.copyToClipboard(label, text)
        engine.hapticTick()
        engine.showToast("Copied")
    }

    fun clearLogs() = engine.clearLogs()

    fun exportLogs(context: Context) {
        val text = engine.exportLogsText()
        if (text.isBlank()) {
            engine.showToast("Log is empty")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Sheet Pilot Log Export")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, "Export Log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    fun confirmSend2fa() = engine.confirmSend2faToBot()
    fun dismissSend2fa() = engine.dismissSend2faDialog()

    fun computeNextFreeRow(): Int? {
        val snap = sheetSnapshot.value
        val cfg = sheetConfig.value
        return GoogleSheetClient.findNextFreeRow(
            rows = snap.rows,
            statusColIndex = snap.resolvedColumns.statusIndex,
            completeText = cfg.statusCompleteText,
            cancelText = cfg.statusCancelText
        )
    }
}
