package app.pure.cleaner

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File

class TelegramGateway(
    context: Context, private val apiId: Int, private val apiHash: String,
    private val onState: (TdApi.AuthorizationState) -> Unit,
    private val onError: (String) -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private lateinit var client: Client
    private var closed = false
    var ready = false
        private set
    fun start() {
        System.loadLibrary("tdjni")
        Client.execute(TdApi.SetLogVerbosityLevel(0))
        client = Client.create({ update ->
            if (update is TdApi.UpdateAuthorizationState) main.post { handle(update.authorizationState) }
        }, { main.post { onError("Ошибка TDLib") } }, { main.post { onError("Ошибка TDLib") } })
    }
    private fun handle(state: TdApi.AuthorizationState) {
        if (closed) return
        ready = state is TdApi.AuthorizationStateReady
        if (state is TdApi.AuthorizationStateWaitTdlibParameters) {
            try {
                val dir = File(app.noBackupFilesDir, "tdlib").apply { mkdirs() }
                val p = TdApi.SetTdlibParameters().apply {
                    useTestDc = false
                    databaseDirectory = File(dir, "db").absolutePath
                    filesDirectory = File(dir, "files").absolutePath
                    databaseEncryptionKey = SecureStore(app).databaseKey()
                    useFileDatabase = false
                    useChatInfoDatabase = true
                    useMessageDatabase = false
                    useSecretChats = false
                    apiId = this@TelegramGateway.apiId
                    apiHash = this@TelegramGateway.apiHash
                    systemLanguageCode = "ru"
                    deviceModel = Build.MODEL
                    systemVersion = Build.VERSION.RELEASE
                    applicationVersion = "0.1"
                }
                send(p) { if (it is TdApi.Error) onError("Параметры TDLib: код ${it.code}") }
            } catch (_: Exception) { onError("Ошибка локального хранилища") }
        }
        onState(state)
    }
    private fun send(query: TdApi.Function<*>, result: (TdApi.Object) -> Unit) {
        if (closed) return
        client.send(query) { obj -> main.post { if (!closed) result(obj) } }
    }
    fun auth(query: TdApi.Function<*>, done: (Boolean) -> Unit) {
        // Only auth calls permitted through this entry point.
        require(query is TdApi.SetAuthenticationPhoneNumber || query is TdApi.CheckAuthenticationCode ||
            query is TdApi.CheckAuthenticationPassword || query is TdApi.SetAuthenticationEmailAddress ||
            query is TdApi.CheckAuthenticationEmailCode)
        send(query) { obj ->
            if (obj is TdApi.Error) onError("Авторизация: код ${obj.code}")
            done(obj !is TdApi.Error)
        }
    }
    fun recentChats(result: (List<TdApi.Chat>) -> Unit) {
        if (!ready) return
        val list = TdApi.ChatListMain()
        send(TdApi.LoadChats(list, 30)) {
            send(TdApi.GetChats(list, 30)) { obj ->
                if (obj !is TdApi.Chats) { onError("Не удалось получить чаты"); return@send }
                val ids = obj.chatIds
                val chats = mutableListOf<TdApi.Chat>()
                if (ids.isEmpty()) { result(chats); return@send }
                var remaining = ids.size
                ids.forEach { id -> send(TdApi.GetChat(id)) { chat ->
                    if (chat is TdApi.Chat) chats.add(chat)
                    remaining--
                    if (remaining == 0) result(chats.sortedBy { ids.indexOf(it.id) })
                } }
            }
        }
    }
    private fun kind(chat: TdApi.Chat): ChatKind = when(val t = chat.type) {
        is TdApi.ChatTypePrivate -> ChatKind.PRIVATE
        is TdApi.ChatTypeBasicGroup -> ChatKind.BASIC_GROUP
        is TdApi.ChatTypeSupergroup -> if (t.isChannel) ChatKind.CHANNEL else ChatKind.SUPERGROUP
        is TdApi.ChatTypeSecret -> ChatKind.SECRET
        else -> ChatKind.UNKNOWN
    }
    fun audit(chatId: Long, messageId: Long, result: (String, Boolean) -> Unit) {
        if (!ready) { result("Нет авторизации", false); return }
        send(TdApi.GetChat(chatId)) { chat ->
            if (chat !is TdApi.Chat) { result("Чат недоступен", false); return@send }
            send(TdApi.GetMessageProperties(chatId, messageId)) { properties ->
                val allowed = properties is TdApi.MessageProperties &&
                    DeletePolicy.permits(kind(chat), properties.canBeDeletedOnlyForSelf, chat.canBeDeletedOnlyForSelf)
                result("Тип: ${kind(chat)}\nЛокальное удаление: ${if (allowed) "разрешено API" else "запрещено или неизвестно"}", allowed)
            }
        }
    }
    // Single-message integration test only; never deletes ordinary messages.
    fun deleteTestMarker(chatId: Long, messageId: Long, result: (String) -> Unit) {
        if (!ready) { result("Нет авторизации"); return }
        send(TdApi.GetChat(chatId)) { chat ->
            if (chat !is TdApi.Chat || kind(chat) != ChatKind.PRIVATE) { result("Только личный тестовый чат"); return@send }
            send(TdApi.GetMessage(chatId, messageId)) { msg ->
                val content = (msg as? TdApi.Message)?.content as? TdApi.MessageText
                if (content?.text?.text != "PURE_PHASE01_TEST") { result("Нет точного тестового маркера"); return@send }
                audit(chatId, messageId) { _, allowed ->
                    if (!allowed || !ready) { result("Удаление запрещено"); return@audit }
                    send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), false)) { response ->
                        result(if (response is TdApi.Ok) "TDLib подтвердил локальное удаление. Проверь второй аккаунт." else "Удаление не подтверждено")
                    }
                }
            }
        }
    }
    fun close() {
        if (!closed && ::client.isInitialized) { closed = true; ready = false; client.send(TdApi.Close(), null) }
    }
}
