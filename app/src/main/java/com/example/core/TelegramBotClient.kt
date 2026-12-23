package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Minimal, zero-dependency Telegram Bot API client over HttpURLConnection + org.json.
 * Handles long polling, UTF-16 message entity parsing for monospace chips,
 * and lossless word-safe chunk splitting for 3000+ word clipboard payloads.
 */
object TelegramBotClient {
    private const val API_BASE = "https://api.telegram.org/bot"

    data class ApiResult<out T>(
        val ok: Boolean,
        val data: T? = null,
        val error: String = ""
    )

    data class BotInfo(
        val id: Long,
        val username: String,
        val firstName: String
    )

    data class DetectedChat(
        val chatId: String,
        val title: String
    )

    data class MessageEntity(
        val type: String,
        val offset: Int,
        val length: Int
    )

    data class BotMessage(
        val updateId: Long,
        val messageId: Long,
        val chatId: String,
        val text: String,
        val entities: List<MessageEntity>
    )

    suspend fun testBot(token: String): ApiResult<BotInfo> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return@withContext ApiResult(false, error = "Bot token is empty")
        val raw = httpGet("$API_BASE$cleanToken/getMe", timeoutMs = 15_000)
            ?: return@withContext ApiResult(false, error = "Network error contacting Telegram")
        runCatching {
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                ApiResult(false, error = json.optString("description", "Invalid token"))
            } else {
                val res = json.getJSONObject("result")
                ApiResult(
                    ok = true,
                    data = BotInfo(
                        id = res.optLong("id"),
                        username = res.optString("username"),
                        firstName = res.optString("first_name")
                    )
                )
            }
        }.getOrElse { ApiResult(false, error = it.message ?: "Parse error") }
    }

    suspend fun detectChatId(token: String): ApiResult<DetectedChat> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return@withContext ApiResult(false, error = "Bot token is empty")
        val raw = httpGet("$API_BASE$cleanToken/getUpdates?limit=25&timeout=0", timeoutMs = 15_000)
            ?: return@withContext ApiResult(false, error = "Network error contacting Telegram")
        runCatching {
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                return@runCatching ApiResult<DetectedChat>(
                    false,
                    error = json.optString("description", "Could not read updates")
                )
            }
            val arr = json.optJSONArray("result") ?: JSONArray()
            for (i in arr.length() - 1 downTo 0) {
                val update = arr.optJSONObject(i) ?: continue
                val msg = update.optJSONObject("message")
                    ?: update.optJSONObject("edited_message")
                    ?: update.optJSONObject("channel_post")
                    ?: continue
                val chat = msg.optJSONObject("chat") ?: continue
                val id = chat.optLong("id").toString()
                val title = chat.optString("title")
                    .ifBlank { chat.optString("username").takeIf { it.isNotBlank() }?.let { "@$it" }.orEmpty() }
                    .ifBlank { chat.optString("first_name", "Chat") }
                return@runCatching ApiResult(true, DetectedChat(id, title))
            }
            ApiResult(false, error = "No messages found. Send /start to your bot in Telegram first.")
        }.getOrElse { ApiResult(false, error = it.message ?: "Parse error") }
    }

    suspend fun sendMessage(
        token: String,
        chatId: String,
        text: String,
        timeoutMs: Int = 20_000
    ): ApiResult<Long> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val cleanChatId = chatId.trim()
        if (cleanToken.isEmpty() || cleanChatId.isEmpty()) {
            return@withContext ApiResult(false, error = "Bot token or Chat ID missing")
        }
        val payload = JSONObject().apply {
            put("chat_id", cleanChatId)
            put("text", text)
        }
        val raw = httpPostJson("$API_BASE$cleanToken/sendMessage", payload.toString(), timeoutMs)
            ?: return@withContext ApiResult(false, error = "Network error sending message")
        runCatching {
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                ApiResult(false, error = json.optString("description", "Send failed"))
            } else {
                val msgId = json.optJSONObject("result")?.optLong("message_id") ?: 0L
                ApiResult(true, msgId)
            }
        }.getOrElse { ApiResult(false, error = it.message ?: "Parse error") }
    }

    /**
     * Splits long text into ordered chunks <= maxLength without cutting words.
     * Preserves every single word and newline in exact order.
     */
    fun splitMessageSafely(
        text: String,
        maxLength: Int = BotConfig.TELEGRAM_MAX_MESSAGE_LENGTH
    ): List<String> {
        if (text.length <= maxLength) return listOf(text)
        val chunks = ArrayList<String>()
        var start = 0
        val total = text.length

        while (start < total) {
            if (start + maxLength >= total) {
                chunks.add(text.substring(start))
                break
            }
            val limit = start + maxLength
            // Prefer newline boundary first, then whitespace, otherwise hard split as last resort
            var splitAt = text.lastIndexOf('\n', limit)
            if (splitAt <= start) {
                splitAt = text.lastIndexOf(' ', limit)
            }
            if (splitAt <= start) {
                splitAt = text.lastIndexOf('\t', limit)
            }
            if (splitAt <= start) {
                // Single unbroken token exceeds maxLength; split cleanly without dropping a char
                chunks.add(text.substring(start, limit))
                start = limit
            } else {
                // Include the delimiter at the end of current chunk so zero chars are ever lost
                chunks.add(text.substring(start, splitAt + 1))
                start = splitAt + 1
            }
        }
        return chunks
    }

    suspend fun sendLongMessage(
        token: String,
        chatId: String,
        fullText: String,
        onChunkProgress: ((sent: Int, total: Int) -> Unit)? = null
    ): ApiResult<Int> {
        val chunks = splitMessageSafely(fullText)
        for ((idx, chunk) in chunks.withIndex()) {
            val res = sendMessage(token, chatId, chunk)
            if (!res.ok) {
                return ApiResult(
                    ok = false,
                    data = idx,
                    error = "Chunk ${idx + 1}/${chunks.size} failed: ${res.error}"
                )
            }
            onChunkProgress?.invoke(idx + 1, chunks.size)
        }
        return ApiResult(true, chunks.size)
    }

    suspend fun getUpdates(
        token: String,
        offset: Long,
        timeoutSeconds: Int = 20
    ): ApiResult<List<BotMessage>> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return@withContext ApiResult(false, error = "Bot token missing")
        val url = "$API_BASE$cleanToken/getUpdates?offset=$offset&timeout=$timeoutSeconds&allowed_updates=%5B%22message%22,%22edited_message%22%5D"
        val raw = httpGet(url, timeoutMs = (timeoutSeconds + 10) * 1000)
            ?: return@withContext ApiResult(false, error = "Polling timeout or network issue")
        runCatching {
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", false)) {
                return@runCatching ApiResult<List<BotMessage>>(
                    false,
                    error = json.optString("description", "getUpdates error")
                )
            }
            val arr = json.optJSONArray("result") ?: JSONArray()
            val messages = ArrayList<BotMessage>(arr.length())
            for (i in 0 until arr.length()) {
                val update = arr.optJSONObject(i) ?: continue
                val updateId = update.optLong("update_id")
                val msg = update.optJSONObject("message")
                    ?: update.optJSONObject("edited_message")
                    ?: continue
                // Skip messages from other bots/users if needed later by filtering chatId in caller
                val text = msg.optString("text")
                    .ifEmpty { msg.optString("caption") }
                if (text.isEmpty()) continue
                val chatId = msg.optJSONObject("chat")?.optLong("id")?.toString().orEmpty()
                val entitiesJson = msg.optJSONArray("entities")
                    ?: msg.optJSONArray("caption_entities")
                    ?: JSONArray()
                val entities = ArrayList<MessageEntity>(entitiesJson.length())
                for (e in 0 until entitiesJson.length()) {
                    val eo = entitiesJson.optJSONObject(e) ?: continue
                    val type = eo.optString("type")
                    val off = eo.optInt("offset", -1)
                    val len = eo.optInt("length", 0)
                    if (type.isNotEmpty() && off >= 0 && len > 0) {
                        entities.add(MessageEntity(type, off, len))
                    }
                }
                messages.add(
                    BotMessage(
                        updateId = updateId,
                        messageId = msg.optLong("message_id"),
                        chatId = chatId,
                        text = text,
                        entities = entities
                    )
                )
            }
            ApiResult(true, messages)
        }.getOrElse { ApiResult(false, error = it.message ?: "Parse error") }
    }

    /**
     * Extracts ONLY monospace (`code` or `pre`) entity values that match keys in `showKeys`.
     * Example bot reply:
     *   First name: `Rahim`
     *   Login: `rahim_01`
     *   Roll: `42`
     * Maps "Login" -> "Second name" for UI display while keeping raw botKey for Sheet writes.
     */
    fun parseMonospaceChips(
        text: String,
        entities: List<MessageEntity>,
        showKeys: List<String>
    ): List<ReplyChip> {
        if (text.isEmpty() || entities.isEmpty() || showKeys.isEmpty()) return emptyList()
        val allowed = showKeys.map { it.trim() }.filter { it.isNotEmpty() }
        val result = ArrayList<ReplyChip>()

        for (entity in entities) {
            if (entity.type != "code" && entity.type != "pre") continue
            val start = entity.offset.coerceIn(0, text.length)
            val end = (entity.offset + entity.length).coerceIn(start, text.length)
            if (end <= start) continue

            val entityValue = text.substring(start, end).trim()
            if (entityValue.isEmpty()) continue

            // Look backwards on the same line for "<Key>:"
            val lineStart = text.lastIndexOf('\n', (start - 1).coerceAtLeast(0))
                .let { if (it < 0 || start == 0) 0 else it + 1 }
            val prefix = text.substring(lineStart, start).trim()

            // Case 1: entire "Key: value" is inside a single <pre>/<code> block
            if (prefix.isEmpty() && entityValue.contains('\n')) {
                for (line in entityValue.lines()) {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val k = line.substring(0, colon).trim()
                        val v = line.substring(colon + 1).trim()
                        val matched = allowed.firstOrNull { it.equals(k, ignoreCase = true) }
                        if (matched != null && v.isNotEmpty()) {
                            result.add(ReplyChip(matched, BotConfig.displayLabelFor(matched), v))
                        }
                    }
                }
                continue
            }

            // Case 2: inline code where prefix ends with ":" or key label
            val cleanPrefix = prefix
                .trimEnd(':', '-', '–', '—', '=', ' ', '\t')
                .trim()
            val matchedKey = allowed.firstOrNull { key ->
                cleanPrefix.equals(key, ignoreCase = true) ||
                    cleanPrefix.endsWith(key, ignoreCase = true) &&
                    (cleanPrefix.length == key.length || !cleanPrefix[cleanPrefix.length - key.length - 1].isLetterOrDigit())
            }
            if (matchedKey != null) {
                result.add(
                    ReplyChip(
                        botKey = matchedKey,
                        displayLabel = BotConfig.displayLabelFor(matchedKey),
                        value = entityValue
                    )
                )
            }
        }
        return result
    }

    /**
     * Also searches ALL monospace key/value pairs in a reply (regardless of Show keys filter)
     * so the "Login" / "Second name" value can ALWAYS be captured for writing to the Sheet.
     */
    fun extractSecondNameValue(text: String, entities: List<MessageEntity>): String? {
        val candidates = listOf(BotConfig.SECOND_NAME_LABEL, BotConfig.SECOND_NAME_UI_LABEL)
        val fromEntities = parseMonospaceChips(text, entities, candidates).firstOrNull()?.value
        if (!fromEntities.isNullOrBlank()) return fromEntities

        // Fallback plain-text scan only for the sheet Result value if bot sent non-entity text
        for (line in text.lines()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim()
            if (BotConfig.isSecondNameKey(key)) {
                val value = line.substring(colon + 1).trim().trim('`')
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    private fun httpGet(urlString: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = timeoutMs
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) return@runCatching null
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
        }.getOrNull().also { conn?.disconnect() }
    }

    private fun httpPostJson(urlString: String, bodyJson: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = timeoutMs
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(bodyJson)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) return@runCatching null
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
        }.getOrNull().also { conn?.disconnect() }
    }
}
