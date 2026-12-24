package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.core.ActiveRowState
import com.example.core.AppSettings
import com.example.core.BotConfig
import com.example.core.BotProfile
import com.example.core.ColumnOverrides
import com.example.core.LogEntry
import com.example.core.LogType
import com.example.core.SheetConfig
import com.example.core.TelegramCredentials
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight local persistence using SharedPreferences + org.json.
 * Persists TDLib credentials, bot presets, sheet config, settings, active row,
 * debounced logs (max 200 entries), and bubble position.
 */
class PreferencesRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadTelegramCredentials(): TelegramCredentials {
        return TelegramCredentials(
            apiId = prefs.getString(KEY_TD_API_ID, "").orEmpty(),
            apiHash = prefs.getString(KEY_TD_API_HASH, "").orEmpty()
        )
    }

    fun saveTelegramCredentials(creds: TelegramCredentials) {
        prefs.edit()
            .putString(KEY_TD_API_ID, creds.apiId.trim())
            .putString(KEY_TD_API_HASH, creds.apiHash.trim())
            .apply()
    }

    fun loadActiveRow(): ActiveRowState? {
        val raw = prefs.getString(KEY_ACTIVE_ROW, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val row = obj.optInt("sheetRow", 0)
            if (row < 1) return@runCatching null
            ActiveRowState(
                sheetRow = row,
                colA = obj.optString("colA", ""),
                colB = obj.optString("colB", ""),
                twoFaSecret = obj.optString("twoFaSecret", ""),
                secondName = obj.optString("secondName", ""),
                payloadSent = obj.optBoolean("payloadSent", false),
                isClosing = obj.optBoolean("isClosing", false)
            )
        }.getOrNull()
    }

    fun saveActiveRow(row: ActiveRowState?) {
        if (row == null) {
            prefs.edit().remove(KEY_ACTIVE_ROW).apply()
            return
        }
        val obj = JSONObject().apply {
            put("sheetRow", row.sheetRow)
            put("colA", row.colA)
            put("colB", row.colB)
            put("twoFaSecret", row.twoFaSecret)
            put("secondName", row.secondName)
            put("payloadSent", row.payloadSent)
            put("isClosing", row.isClosing)
        }
        prefs.edit().putString(KEY_ACTIVE_ROW, obj.toString()).apply()
    }

    fun loadBots(): List<BotProfile> {
        val raw = prefs.getString(KEY_BOTS, null) ?: return listOf(BotProfile())
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<BotProfile>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val cmdArr = obj.optJSONArray("commands") ?: JSONArray()
                val cmds = ArrayList<String>(cmdArr.length())
                for (c in 0 until cmdArr.length()) {
                    cmds.add(cmdArr.optString(c, ""))
                }
                list.add(
                    BotProfile(
                        id = obj.optString("id"),
                        name = obj.optString("name", "Work Bot ${i + 1}"),
                        botLink = obj.optString("botLink", ""),
                        resolvedChatId = obj.optLong("resolvedChatId", 0L),
                        resolvedTitle = obj.optString("resolvedTitle", ""),
                        resolvedUsername = obj.optString("resolvedUsername", ""),
                        commands = if (cmds.isEmpty()) listOf("") else cmds,
                        breakCommand = obj.optString("breakCommand", "/cancel"),
                        lastCommand = obj.optString("lastCommand", "/done")
                    )
                )
            }
            if (list.isEmpty()) listOf(BotProfile()) else list
        }.getOrElse { listOf(BotProfile()) }
    }

    fun saveBots(bots: List<BotProfile>) {
        val arr = JSONArray()
        for (bot in bots) {
            val cmdArr = JSONArray()
            bot.commands.forEach { cmdArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", bot.id)
                    put("name", bot.name)
                    put("botLink", bot.botLink)
                    put("resolvedChatId", bot.resolvedChatId)
                    put("resolvedTitle", bot.resolvedTitle)
                    put("resolvedUsername", bot.resolvedUsername)
                    put("commands", cmdArr)
                    put("breakCommand", bot.breakCommand)
                    put("lastCommand", bot.lastCommand)
                }
            )
        }
        prefs.edit().putString(KEY_BOTS, arr.toString()).apply()
    }

    fun loadActiveBotId(fallbackId: String): String {
        return prefs.getString(KEY_ACTIVE_BOT_ID, null)?.takeIf { it.isNotBlank() } ?: fallbackId
    }

    fun saveActiveBotId(id: String) {
        prefs.edit().putString(KEY_ACTIVE_BOT_ID, id).apply()
    }

    fun loadSheetConfig(): SheetConfig {
        val raw = prefs.getString(KEY_SHEET_CONFIG, null) ?: return SheetConfig()
        return runCatching {
            val obj = JSONObject(raw)
            val ovObj = obj.optJSONObject("overrides")
            val overrides = if (ovObj != null) {
                ColumnOverrides(
                    colAIndex = ovObj.optNullableInt("colAIndex"),
                    colBIndex = ovObj.optNullableInt("colBIndex"),
                    twoFaIndex = ovObj.optNullableInt("twoFaIndex"),
                    resultIndex = ovObj.optNullableInt("resultIndex"),
                    payloadIndex = ovObj.optNullableInt("payloadIndex"),
                    statusIndex = ovObj.optNullableInt("statusIndex"),
                    timeIndex = ovObj.optNullableInt("timeIndex")
                )
            } else ColumnOverrides()
            SheetConfig(
                sheetUrl = obj.optString("sheetUrl", ""),
                scriptUrl = obj.optString("scriptUrl", ""),
                twoFaHeader = obj.optString("twoFaHeader", BotConfig.DEFAULT_TFA_HEADER),
                statusCompleteText = obj.optString("statusCompleteText", BotConfig.STATUS_COMPLETE),
                statusCancelText = obj.optString("statusCancelText", BotConfig.STATUS_CANCEL),
                overrides = overrides
            )
        }.getOrElse { SheetConfig() }
    }

    fun saveSheetConfig(config: SheetConfig) {
        val ov = config.overrides
        val ovObj = JSONObject().apply {
            ov.colAIndex?.let { put("colAIndex", it) }
            ov.colBIndex?.let { put("colBIndex", it) }
            ov.twoFaIndex?.let { put("twoFaIndex", it) }
            ov.resultIndex?.let { put("resultIndex", it) }
            ov.payloadIndex?.let { put("payloadIndex", it) }
            ov.statusIndex?.let { put("statusIndex", it) }
            ov.timeIndex?.let { put("timeIndex", it) }
        }
        val obj = JSONObject().apply {
            put("sheetUrl", config.sheetUrl)
            put("scriptUrl", config.scriptUrl)
            put("twoFaHeader", config.twoFaHeader)
            put("statusCompleteText", config.statusCompleteText)
            put("statusCancelText", config.statusCancelText)
            put("overrides", ovObj)
        }
        prefs.edit().putString(KEY_SHEET_CONFIG, obj.toString()).apply()
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching {
            val obj = JSONObject(raw)
            val keysArr = obj.optJSONArray("showKeys")
            val keys = if (keysArr != null) {
                val list = ArrayList<String>(keysArr.length())
                for (i in 0 until keysArr.length()) {
                    val v = keysArr.optString(i).trim()
                    if (v.isNotEmpty()) list.add(v)
                }
                list
            } else {
                BotConfig.DEFAULT_SHOW_KEYS
            }
            AppSettings(
                showKeys = keys,
                bubbleSizeDp = obj.optInt("bubbleSizeDp", BotConfig.DEFAULT_BUBBLE_SIZE_DP)
                    .coerceIn(BotConfig.MIN_BUBBLE_SIZE_DP, BotConfig.MAX_BUBBLE_SIZE_DP),
                bubbleOpacity = obj.optDouble("bubbleOpacity", BotConfig.DEFAULT_BUBBLE_OPACITY.toDouble())
                    .toFloat().coerceIn(BotConfig.MIN_BUBBLE_OPACITY, BotConfig.MAX_BUBBLE_OPACITY),
                showLockBubble = obj.optBoolean("showLockBubble", true),
                send2faToBot = obj.optBoolean("send2faToBot", false),
                askBeforeSending2fa = obj.optBoolean("askBeforeSending2fa", false),
                botReplyTimeoutSec = obj.optInt("botReplyTimeoutSec", BotConfig.DEFAULT_BOT_REPLY_TIMEOUT_SEC)
                    .coerceIn(15, 180),
                sheetTimeoutSec = obj.optInt("sheetTimeoutSec", BotConfig.DEFAULT_SHEET_TIMEOUT_SEC)
                    .coerceIn(8, 60),
                autoTapLoginEnabled = obj.optBoolean("autoTapLoginEnabled", true),
                autoTapColAEnabled = obj.optBoolean("autoTapColAEnabled", true),
                autoFillFullNameEnabled = obj.optBoolean("autoFillFullNameEnabled", true),
                fallbackToFirstEmptyField = obj.optBoolean("fallbackToFirstEmptyField", false),
                loginButtonNames = obj.optString("loginButtonNames", BotConfig.DEFAULT_LOGIN_BUTTON_NAMES),
                fullNameFieldLabels = obj.optString("fullNameFieldLabels", BotConfig.DEFAULT_FULL_NAME_LABELS),
                nextButtonNames = obj.optString("nextButtonNames", BotConfig.DEFAULT_NEXT_BUTTON_NAMES),
                autoLoginTimeoutSec = obj.optInt("autoLoginTimeoutSec", BotConfig.DEFAULT_AUTO_LOGIN_TIMEOUT_SEC)
                    .coerceIn(3, 30),
                fullNameTimeoutSec = obj.optInt("fullNameTimeoutSec", BotConfig.DEFAULT_FULL_NAME_TIMEOUT_SEC)
                    .coerceIn(3, 30)
            )
        }.getOrElse { AppSettings() }
    }

    fun saveSettings(settings: AppSettings) {
        val keysArr = JSONArray()
        settings.showKeys.forEach { keysArr.put(it) }
        val obj = JSONObject().apply {
            put("showKeys", keysArr)
            put("bubbleSizeDp", settings.bubbleSizeDp)
            put("bubbleOpacity", settings.bubbleOpacity.toDouble())
            put("showLockBubble", settings.showLockBubble)
            put("send2faToBot", settings.send2faToBot)
            put("askBeforeSending2fa", settings.askBeforeSending2fa)
            put("botReplyTimeoutSec", settings.botReplyTimeoutSec)
            put("sheetTimeoutSec", settings.sheetTimeoutSec)
            put("autoTapLoginEnabled", settings.autoTapLoginEnabled)
            put("autoTapColAEnabled", settings.autoTapColAEnabled)
            put("autoFillFullNameEnabled", settings.autoFillFullNameEnabled)
            put("fallbackToFirstEmptyField", settings.fallbackToFirstEmptyField)
            put("loginButtonNames", settings.loginButtonNames)
            put("fullNameFieldLabels", settings.fullNameFieldLabels)
            put("nextButtonNames", settings.nextButtonNames)
            put("autoLoginTimeoutSec", settings.autoLoginTimeoutSec)
            put("fullNameTimeoutSec", settings.fullNameTimeoutSec)
        }
        prefs.edit().putString(KEY_SETTINGS, obj.toString()).apply()
    }

    fun loadLogs(): List<LogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<LogEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val type = runCatching { LogType.valueOf(obj.optString("type")) }
                    .getOrDefault(LogType.INFO)
                list.add(
                    LogEntry(
                        id = obj.optString("id"),
                        timestampMs = obj.optLong("timestampMs"),
                        type = type,
                        text = obj.optString("text")
                    )
                )
            }
            list.sortedBy { it.timestampMs }.takeLast(MAX_STORED_LOGS)
        }.getOrElse { emptyList() }
    }

    fun saveLogs(logs: List<LogEntry>) {
        val trimmed = if (logs.size > MAX_STORED_LOGS) logs.takeLast(MAX_STORED_LOGS) else logs
        val arr = JSONArray()
        for (entry in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("timestampMs", entry.timestampMs)
                    put("type", entry.type.name)
                    put("text", entry.text)
                }
            )
        }
        prefs.edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    fun saveBubblePosition(x: Int, y: Int, snappedRight: Boolean) {
        prefs.edit()
            .putInt(KEY_BUBBLE_X, x)
            .putInt(KEY_BUBBLE_Y, y)
            .putBoolean(KEY_BUBBLE_RIGHT, snappedRight)
            .apply()
    }

    fun loadBubblePosition(): Triple<Int, Int, Boolean> {
        return Triple(
            prefs.getInt(KEY_BUBBLE_X, -1),
            prefs.getInt(KEY_BUBBLE_Y, 260),
            prefs.getBoolean(KEY_BUBBLE_RIGHT, true)
        )
    }

    private fun JSONObject.optNullableInt(key: String): Int? {
        return if (has(key) && !isNull(key)) optInt(key) else null
    }

    companion object {
        private const val PREFS_NAME = "xeno_auto_prefs"
        private const val KEY_TD_API_ID = "td_api_id"
        private const val KEY_TD_API_HASH = "td_api_hash"
        private const val KEY_ACTIVE_ROW = "active_row_json"
        private const val KEY_BOTS = "bots_json"
        private const val KEY_ACTIVE_BOT_ID = "active_bot_id"
        private const val KEY_SHEET_CONFIG = "sheet_config_json"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_LOGS = "logs_json"
        private const val KEY_BUBBLE_X = "bubble_x"
        private const val KEY_BUBBLE_Y = "bubble_y"
        private const val KEY_BUBBLE_RIGHT = "bubble_right"
        const val MAX_STORED_LOGS = 200
    }
}
