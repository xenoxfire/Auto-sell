package com.example.core

/**
 * Single place to change app display branding and Telegram bot label constants.
 *
 * Note: The Android home-screen launcher label ("Sheet Pilot") is controlled by
 * `app_name` in `res/values/strings.xml` and mirrored in `metadata.json`.
 */
object BotConfig {
    const val APP_NAME: String = "xeno auto"
    const val APP_VERSION: String = "1.0.0"

    // Exact labels sent by the Telegram bot
    const val FIRST_NAME_LABEL: String = "First name"
    const val SECOND_NAME_LABEL: String = "Login"

    // UI display name for SECOND_NAME_LABEL (the bot prints "Login", UI shows "Second name")
    const val SECOND_NAME_UI_LABEL: String = "Second name"

    // Sheet defaults
    const val DEFAULT_TFA_HEADER: String = "2FA"
    const val STATUS_COMPLETE: String = "✅ Complete"
    const val STATUS_CANCEL: String = "❎ Cancel"

    // Telegram safe chunk length (API hard limit is 4096 UTF-16 code units)
    const val TELEGRAM_MAX_MESSAGE_LENGTH: Int = 3900

    // Default chip keys shown beside the floating bubbles
    val DEFAULT_SHOW_KEYS: List<String> = listOf(
        FIRST_NAME_LABEL,
        SECOND_NAME_LABEL,
        "Roll"
    )

    // Bubble defaults
    const val DEFAULT_BUBBLE_SIZE_DP: Int = 52
    const val MIN_BUBBLE_SIZE_DP: Int = 42
    const val MAX_BUBBLE_SIZE_DP: Int = 68
    const val DEFAULT_BUBBLE_OPACITY: Float = 0.94f
    const val MIN_BUBBLE_OPACITY: Float = 0.45f
    const val MAX_BUBBLE_OPACITY: Float = 1.0f

    // Timeout defaults (seconds)
    const val DEFAULT_BOT_REPLY_TIMEOUT_SEC: Int = 60
    const val DEFAULT_SHEET_TIMEOUT_SEC: Int = 20

    /**
     * Converts a raw label sent by the bot into the label displayed in the app UI.
     */
    fun displayLabelFor(botKey: String): String {
        val trimmed = botKey.trim()
        return if (trimmed.equals(SECOND_NAME_LABEL, ignoreCase = true)) {
            SECOND_NAME_UI_LABEL
        } else {
            trimmed
        }
    }

    /**
     * Checks whether a parsed bot key matches the "Second name" / "Login" result field
     * that must be written into the Sheet's Result column.
     */
    fun isSecondNameKey(botKey: String): Boolean {
        val trimmed = botKey.trim()
        return trimmed.equals(SECOND_NAME_LABEL, ignoreCase = true) ||
            trimmed.equals(SECOND_NAME_UI_LABEL, ignoreCase = true)
    }
}
