package com.example.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale

/**
 * Real Telegram USER client powered by official TDLib (org.drinkless.tdlib).
 * - Persists MTProto session inside app filesDir so the user logs in ONCE.
 * - Resolves boss's bot link (t.me/botname or @botname) and strictly filters ALL updates
 *   to ONLY that bot chat ID.
 * - Handles word-safe message splitting & automatic FLOOD_WAIT backoff + retry.
 */
class TdLibClient(
    private val context: Context,
    private val onSystemLog: (LogType, String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var client: Client? = null

    @Volatile
    private var activeApiId: Int = 0

    @Volatile
    private var activeApiHash: String = ""

    @Volatile
    private var allowedBotChatId: Long = 0L

    @Volatile
    private var isSendingAuthParams: Boolean = false

    private val _authState = MutableStateFlow<TdAuthUiState>(TdAuthUiState.NeedsCredentials)
    val authState: StateFlow<TdAuthUiState> = _authState.asStateFlow()

    private val _incomingMessages = MutableSharedFlow<IncomingTdMessage>(extraBufferCapacity = 32)
    val incomingMessages: SharedFlow<IncomingTdMessage> = _incomingMessages.asSharedFlow()

    private val _connectedUser = MutableStateFlow<String>("")
    val connectedUser: StateFlow<String> = _connectedUser.asStateFlow()

    data class IncomingTdMessage(
        val chatId: Long,
        val messageId: Long,
        val text: String,
        val entities: List<TelegramBotClient.MessageEntity>
    )

    data class ResolvedBotChat(
        val chatId: Long,
        val title: String,
        val username: String
    )

    data class TdResult<out T>(
        val ok: Boolean,
        val data: T? = null,
        val error: String = ""
    )

    fun setAllowedBotChatId(chatId: Long) {
        allowedBotChatId = chatId
    }

    /**
     * Initializes TDLib using the user's api_id and api_hash from my.telegram.org.
     * Reuses existing session automatically if already logged in.
     */
    fun initialize(apiIdRaw: String, apiHashRaw: String) {
        val parsedId = apiIdRaw.trim().toIntOrNull()
        val hash = apiHashRaw.trim()
        if (parsedId == null || parsedId <= 0 || hash.isEmpty()) {
            _authState.value = TdAuthUiState.NeedsCredentials
            return
        }

        // Already running with same credentials
        if (client != null && activeApiId == parsedId && activeApiHash == hash) {
            return
        }

        activeApiId = parsedId
        activeApiHash = hash
        _authState.value = TdAuthUiState.Connecting

        scope.launch {
            runCatching {
                Client.setLogMessageHandler(0) { _, _ -> /* keep native logs quiet */ }
                val newClient = Client.create(
                    /* updateHandler = */ { obj -> handleUpdate(obj) },
                    /* updateExceptionHandler = */ { err ->
                        onSystemLog(LogType.WARNING, "TDLib update error: ${err.message}")
                    },
                    /* defaultExceptionHandler = */ { err ->
                        onSystemLog(LogType.WARNING, "TDLib error: ${err.message}")
                    }
                )
                client = newClient
                newClient.send(TdApi.SetLogVerbosityLevel(1)) { }
                // Kick state machine if needed
                newClient.send(TdApi.GetAuthorizationState()) { res ->
                    if (res is TdApi.AuthorizationState) {
                        handleAuthorizationState(res)
                    }
                }
            }.onFailure { err ->
                _authState.value = TdAuthUiState.Error("Failed to start TDLib: ${err.message}")
                onSystemLog(LogType.ERROR, "TDLib init failed: ${err.message}")
            }
        }
    }

    private fun handleUpdate(obj: TdApi.Object?) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthorizationState(obj.authorizationState)
            is TdApi.UpdateNewMessage -> handleIncomingMessage(obj.message)
            is TdApi.UpdateMessageContent -> {
                // Handle bots that edit a placeholder reply into monospace text
                val targetChat = allowedBotChatId
                if (targetChat != 0L && obj.chatId == targetChat) {
                    val content = obj.newContent
                    if (content is TdApi.MessageText) {
                        emitTextMessage(obj.chatId, obj.messageId, content.text)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun handleAuthorizationState(state: TdApi.AuthorizationState?) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                if (isSendingAuthParams) return
                val c = client ?: return
                if (activeApiId <= 0 || activeApiHash.isEmpty()) {
                    _authState.value = TdAuthUiState.NeedsCredentials
                    return
                }
                isSendingAuthParams = true
                val dbDir = File(context.filesDir, "tdlib_db").apply { mkdirs() }.absolutePath
                val filesDir = File(context.filesDir, "tdlib_files").apply { mkdirs() }.absolutePath
                val params = TdApi.SetTdlibParameters().apply {
                    useTestDc = false
                    databaseDirectory = dbDir
                    filesDirectory = filesDir
                    databaseEncryptionKey = ByteArray(0)
                    useFileDatabase = true
                    useChatInfoDatabase = true
                    useMessageDatabase = true
                    useSecretChats = false
                    apiId = activeApiId
                    apiHash = activeApiHash
                    systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }
                    systemVersion = "Android ${Build.VERSION.RELEASE}"
                    applicationVersion = BotConfig.APP_VERSION
                }
                c.send(params) { res ->
                    isSendingAuthParams = false
                    if (res is TdApi.Error) {
                        _authState.value = TdAuthUiState.Error("TDLib params error: ${res.message}")
                        onSystemLog(LogType.ERROR, "TDLib params failed: ${res.message}")
                    }
                }
            }

            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _connectedUser.value = ""
                _authState.value = TdAuthUiState.WaitPhone
            }

            is TdApi.AuthorizationStateWaitCode -> {
                val info = state.codeInfo?.type?.javaClass?.simpleName
                    ?.removePrefix("AuthenticationCodeType")
                    ?: "Telegram / SMS"
                _authState.value = TdAuthUiState.WaitCode(hint = "Code sent via $info")
            }

            is TdApi.AuthorizationStateWaitPassword -> {
                val hint = state.passwordHint.orEmpty()
                _authState.value = TdAuthUiState.WaitPassword(hint = hint)
            }

            is TdApi.AuthorizationStateReady -> {
                scope.launch {
                    val meRes = sendAsync<TdApi.User>(TdApi.GetMe())
                    if (meRes.ok && meRes.data != null) {
                        val user = meRes.data
                        val fullName = listOf(user.firstName, user.lastName)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                            .ifBlank { "Telegram User" }
                        val phone = user.phoneNumber.orEmpty()
                        _connectedUser.value = fullName
                        _authState.value = TdAuthUiState.Ready(
                            displayName = fullName,
                            phoneNumber = if (phone.isNotBlank()) "+$phone" else ""
                        )
                        onSystemLog(LogType.INFO, "Telegram logged in as $fullName")
                    } else {
                        _authState.value = TdAuthUiState.Ready("Telegram User", "")
                    }

                    // Re-open target bot chat if already resolved earlier
                    val existing = allowedBotChatId
                    if (existing != 0L) {
                        sendAsync<TdApi.Ok>(TdApi.OpenChat(existing))
                    }
                }
            }

            is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = TdAuthUiState.LoggingOut
            }

            is TdApi.AuthorizationStateClosed -> {
                client = null
                isSendingAuthParams = false
                _connectedUser.value = ""
                if (activeApiId > 0 && activeApiHash.isNotEmpty()) {
                    _authState.value = TdAuthUiState.WaitPhone
                } else {
                    _authState.value = TdAuthUiState.NeedsCredentials
                }
            }

            else -> Unit
        }
    }

    private fun handleIncomingMessage(message: TdApi.Message?) {
        if (message == null || message.isOutgoing) return
        val targetChat = allowedBotChatId
        if (targetChat == 0L || message.chatId != targetChat) {
            // Strictly ignore every other chat!
            return
        }
        val content = message.content
        if (content is TdApi.MessageText) {
            emitTextMessage(message.chatId, message.id, content.text)
        }
    }

    private fun emitTextMessage(chatId: Long, messageId: Long, formatted: TdApi.FormattedText?) {
        if (formatted == null) return
        val text = formatted.text.orEmpty()
        if (text.isEmpty()) return
        val mappedEntities = ArrayList<TelegramBotClient.MessageEntity>()
        formatted.entities?.forEach { e ->
            val typeStr = when (e.type) {
                is TdApi.TextEntityTypeCode -> "code"
                is TdApi.TextEntityTypePre -> "pre"
                is TdApi.TextEntityTypePreCode -> "pre"
                else -> return@forEach
            }
            if (e.length > 0) {
                mappedEntities.add(TelegramBotClient.MessageEntity(typeStr, e.offset, e.length))
            }
        }
        _incomingMessages.tryEmit(
            IncomingTdMessage(
                chatId = chatId,
                messageId = messageId,
                text = text,
                entities = mappedEntities
            )
        )
    }

    // -------------------------------------------------------------------------
    // Login & Session Actions
    // -------------------------------------------------------------------------

    suspend fun submitPhoneNumber(phone: String): TdResult<Unit> {
        val clean = phone.trim().replace(" ", "")
        if (clean.isEmpty()) return TdResult(false, error = "Enter your phone number (e.g. +8801XXXXXXXXX)")
        val req = TdApi.SetAuthenticationPhoneNumber(
            clean,
            TdApi.PhoneNumberAuthenticationSettings()
        )
        val res = sendAsync<TdApi.Ok>(req)
        return if (res.ok) TdResult(true, Unit) else TdResult(false, error = res.error)
    }

    suspend fun submitAuthCode(code: String): TdResult<Unit> {
        val clean = code.trim()
        if (clean.isEmpty()) return TdResult(false, error = "Enter the login code")
        val res = sendAsync<TdApi.Ok>(TdApi.CheckAuthenticationCode(clean))
        return if (res.ok) TdResult(true, Unit) else TdResult(false, error = res.error)
    }

    suspend fun submitPassword(password: String): TdResult<Unit> {
        if (password.isEmpty()) return TdResult(false, error = "Enter your cloud password")
        val res = sendAsync<TdApi.Ok>(TdApi.CheckAuthenticationPassword(password))
        return if (res.ok) TdResult(true, Unit) else TdResult(false, error = res.error)
    }

    suspend fun logout() {
        _authState.value = TdAuthUiState.LoggingOut
        val c = client
        if (c != null) {
            sendAsync<TdApi.Ok>(TdApi.LogOut())
            delay(500)
        }
        // Clear local TDLib session directory so next login starts clean
        runCatching { File(context.filesDir, "tdlib_db").deleteRecursively() }
        runCatching { File(context.filesDir, "tdlib_files").deleteRecursively() }
        allowedBotChatId = 0L
        client = null
        isSendingAuthParams = false
        _connectedUser.value = ""
        if (activeApiId > 0 && activeApiHash.isNotEmpty()) {
            initialize(activeApiId.toString(), activeApiHash)
        } else {
            _authState.value = TdAuthUiState.NeedsCredentials
        }
        onSystemLog(LogType.INFO, "Logged out from Telegram")
    }

    // -------------------------------------------------------------------------
    // Boss Bot Resolution & Sending (with Flood-Wait & Lossless Splitting)
    // -------------------------------------------------------------------------

    suspend fun resolveAndOpenBot(botLinkOrHandle: String): TdResult<ResolvedBotChat> {
        val username = parseBotUsername(botLinkOrHandle)
            ?: return TdResult(false, error = "Invalid bot link. Use t.me/botname or @botname.")

        val searchRes = sendAsync<TdApi.Chat>(TdApi.SearchPublicChat(username))
        if (!searchRes.ok || searchRes.data == null) {
            return TdResult(false, error = searchRes.error.ifBlank { "Bot @$username not found" })
        }
        val chat = searchRes.data
        allowedBotChatId = chat.id
        sendAsync<TdApi.Ok>(TdApi.OpenChat(chat.id))
        return TdResult(
            ok = true,
            data = ResolvedBotChat(
                chatId = chat.id,
                title = chat.title.ifBlank { "@$username" },
                username = username
            )
        )
    }

    suspend fun sendTextToBot(chatId: Long, text: String): TdResult<Int> {
        if (chatId == 0L) return TdResult(false, error = "Resolve and open a bot chat first")
        val chunks = TelegramBotClient.splitMessageSafely(text)
        for ((idx, chunk) in chunks.withIndex()) {
            val res = sendChunkWithFloodWait(chatId, chunk)
            if (!res.ok) {
                return TdResult(
                    ok = false,
                    data = idx,
                    error = "Part ${idx + 1}/${chunks.size} failed: ${res.error}"
                )
            }
        }
        return TdResult(true, chunks.size)
    }

    private suspend fun sendChunkWithFloodWait(chatId: Long, chunk: String): TdResult<Long> {
        val maxAttempts = 5
        for (attempt in 1..maxAttempts) {
            val content = TdApi.InputMessageText(
                TdApi.FormattedText(chunk, emptyArray()),
                null,
                true
            )
            val request = TdApi.SendMessage(chatId, null, null, null, null, content)
            val res = sendAsync<TdApi.Message>(request)
            if (res.ok && res.data != null) {
                return TdResult(true, res.data.id)
            }
            val floodWaitSec = extractFloodWaitSeconds(res.error)
            if (floodWaitSec != null && attempt < maxAttempts) {
                val waitMs = (floodWaitSec + 1L) * 1000L
                onSystemLog(LogType.WARNING, "Telegram Flood-Wait: pausing ${floodWaitSec + 1}s before retrying…")
                delay(waitMs)
                continue
            }
            return TdResult(false, error = res.error)
        }
        return TdResult(false, error = "Failed after flood-wait retries")
    }

    private suspend inline fun <reified T : TdApi.Object> sendAsync(
        function: TdApi.Function<out TdApi.Object>
    ): TdResult<T> {
        val c = client ?: return TdResult(false, error = "Telegram client not initialized")
        val deferred = CompletableDeferred<TdResult<T>>()
        c.send(function) { obj ->
            when {
                obj is T -> deferred.complete(TdResult(true, obj))
                obj is TdApi.Error -> deferred.complete(TdResult(false, error = "${obj.code}: ${obj.message}"))
                else -> deferred.complete(TdResult(false, error = "Unexpected TDLib response: ${obj?.javaClass?.simpleName}"))
            }
        }
        return deferred.await()
    }

    companion object {
        private val FLOOD_WAIT_REGEX = Regex("(?:FLOOD_WAIT_|retry after )(\\d+)", RegexOption.IGNORE_CASE)
        private val LINK_USERNAME_REGEX = Regex("(?:https?://)?(?:t\\.me|telegram\\.me|telegram\\.dog)/([a-zA-Z0-9_]{3,})", RegexOption.IGNORE_CASE)
        private val PLAIN_USERNAME_REGEX = Regex("^@?([a-zA-Z0-9_]{3,})$")

        fun parseBotUsername(rawInput: String): String? {
            val trimmed = rawInput.trim().substringBefore('?').trimEnd('/')
            if (trimmed.isEmpty()) return null
            LINK_USERNAME_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            return PLAIN_USERNAME_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        }

        fun extractFloodWaitSeconds(errorMessage: String): Int? {
            return FLOOD_WAIT_REGEX.find(errorMessage)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }
}
