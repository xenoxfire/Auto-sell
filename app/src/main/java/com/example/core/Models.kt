package com.example.core

import java.util.UUID

sealed interface TdAuthUiState {
    data object NeedsCredentials : TdAuthUiState
    data object Connecting : TdAuthUiState
    data object WaitPhone : TdAuthUiState
    data class WaitCode(val hint: String = "") : TdAuthUiState
    data class WaitPassword(val hint: String = "") : TdAuthUiState
    data class Ready(val displayName: String, val phoneNumber: String) : TdAuthUiState
    data object LoggingOut : TdAuthUiState
    data class Error(val message: String) : TdAuthUiState
}

data class TelegramCredentials(
    val apiId: String = "",
    val apiHash: String = ""
)

data class BotProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Work Bot",
    val botLink: String = "",
    val resolvedChatId: Long = 0L,
    val resolvedTitle: String = "",
    val resolvedUsername: String = "",
    val commands: List<String> = listOf(""),
    val breakCommand: String = "/cancel",
    val lastCommand: String = "/done"
)

data class ColumnOverrides(
    val colAIndex: Int? = null,
    val colBIndex: Int? = null,
    val twoFaIndex: Int? = null,
    val resultIndex: Int? = null,
    val payloadIndex: Int? = null,
    val statusIndex: Int? = null,
    val timeIndex: Int? = null
)

data class ResolvedColumns(
    val colAIndex: Int = 0,
    val colBIndex: Int = 1,
    val twoFaIndex: Int = -1,
    val resultIndex: Int = 2,
    val payloadIndex: Int = 3,
    val statusIndex: Int = 4,
    val timeIndex: Int = 5,
    val headers: List<String> = emptyList()
)

data class SheetConfig(
    val sheetUrl: String = "",
    val scriptUrl: String = "",
    val twoFaHeader: String = BotConfig.DEFAULT_TFA_HEADER,
    val statusCompleteText: String = BotConfig.STATUS_COMPLETE,
    val statusCancelText: String = BotConfig.STATUS_CANCEL,
    val overrides: ColumnOverrides = ColumnOverrides()
)

data class SheetSnapshot(
    val headers: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val resolvedColumns: ResolvedColumns = ResolvedColumns(),
    val lastSyncTimeMs: Long = 0L,
    val sourceLabel: String = "Not connected",
    val canWrite: Boolean = false
) {
    /** Total data rows (excluding Row 1 header). */
    val dataRowCount: Int get() = (rows.size - 1).coerceAtLeast(0)

    fun cellAt(sheetRow1Based: Int, colIndex0Based: Int): String {
        val rIdx = sheetRow1Based - 1
        if (rIdx !in rows.indices || colIndex0Based < 0) return ""
        return rows[rIdx].getOrNull(colIndex0Based)?.trim().orEmpty()
    }
}

data class ActiveRowState(
    val sheetRow: Int,
    val colA: String,
    val colB: String,
    val twoFaSecret: String,
    val secondName: String = "",
    val payloadSent: Boolean = false,
    val isClosing: Boolean = false
)

enum class ActionBubbleMode {
    CANCEL,
    COMPLETE
}

data class ReplyChip(
    val botKey: String,
    val displayLabel: String,
    val value: String
)

enum class LogType {
    COMMAND,
    BOT_REPLY,
    SHEET_WRITE,
    INFO,
    WARNING,
    ERROR
}

data class LogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val type: LogType,
    val text: String
)

data class AppSettings(
    val showKeys: List<String> = BotConfig.DEFAULT_SHOW_KEYS,
    val bubbleSizeDp: Int = BotConfig.DEFAULT_BUBBLE_SIZE_DP,
    val bubbleOpacity: Float = BotConfig.DEFAULT_BUBBLE_OPACITY,
    val showLockBubble: Boolean = true,
    val send2faToBot: Boolean = false,
    val askBeforeSending2fa: Boolean = false,
    val botReplyTimeoutSec: Int = BotConfig.DEFAULT_BOT_REPLY_TIMEOUT_SEC,
    val sheetTimeoutSec: Int = BotConfig.DEFAULT_SHEET_TIMEOUT_SEC,
    // Auto actions
    val autoTapLoginEnabled: Boolean = true,
    val autoTapColAEnabled: Boolean = true,
    val autoFillFullNameEnabled: Boolean = true,
    val fallbackToFirstEmptyField: Boolean = false,
    val loginButtonNames: String = BotConfig.DEFAULT_LOGIN_BUTTON_NAMES,
    val fullNameFieldLabels: String = BotConfig.DEFAULT_FULL_NAME_LABELS,
    val nextButtonNames: String = BotConfig.DEFAULT_NEXT_BUTTON_NAMES,
    val autoLoginTimeoutSec: Int = BotConfig.DEFAULT_AUTO_LOGIN_TIMEOUT_SEC,
    val fullNameTimeoutSec: Int = BotConfig.DEFAULT_FULL_NAME_TIMEOUT_SEC
)

data class SheetWriteTask(
    val id: String = UUID.randomUUID().toString(),
    val sheetRow: Int,
    val colIndex: Int,
    val value: String,
    val label: String
)

sealed interface ConnectionStatus {
    data object Idle : ConnectionStatus
    data object Testing : ConnectionStatus
    data class Success(val message: String) : ConnectionStatus
    data class Failure(val message: String) : ConnectionStatus
}
