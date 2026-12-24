package com.example.core

/**
 * Single place to change app display branding and Telegram bot label constants.
 *
 * Note: The Android home-screen launcher label ("Sheet Pilot") is controlled by
 * `app_name` in `res/values/strings.xml` and mirrored in `metadata.json`.
 */
object BotConfig {
    const val APP_NAME: String = "xeno auto"
    const val APP_VERSION: String = "1.1.0"

    // Exact labels sent by the Telegram bot
    const val FIRST_NAME_LABEL: String = "First name"
    const val SECOND_NAME_LABEL: String = "Login"

    // UI display name matches the bot's own label unchanged
    const val SECOND_NAME_UI_LABEL: String = "Login"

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
    const val DEFAULT_AUTO_LOGIN_TIMEOUT_SEC: Int = 10
    const val DEFAULT_FULL_NAME_TIMEOUT_SEC: Int = 15

    // Default auto-action button/field names (comma-separated)
    const val DEFAULT_LOGIN_BUTTON_NAMES: String = "Log in, Login, Log In"
    const val DEFAULT_FULL_NAME_LABELS: String = "Full name"
    const val DEFAULT_NEXT_BUTTON_NAMES: String = "Next"

    /**
     * Returns the bot's own label unchanged for UI display (chips and logs).
     */
    fun displayLabelFor(botKey: String): String = botKey.trim()

    /**
     * Checks whether a parsed bot key matches the "Login" result field
     * written into the Sheet's Result column.
     */
    fun isSecondNameKey(botKey: String): Boolean {
        return botKey.trim().equals(SECOND_NAME_LABEL, ignoreCase = true)
    }

    /**
     * Splits a comma- or newline-separated list of configured names/labels into clean non-empty items.
     */
    fun parseNameList(raw: String): List<String> {
        return raw.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    }
}
