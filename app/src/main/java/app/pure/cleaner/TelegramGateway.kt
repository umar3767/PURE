package app.pure.cleaner

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import app.pure.cleaner.scan.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean

class TelegramGateway(
    context: Context, private val apiId: Int, private val apiHash: String,
    private val onState: (TdApi.AuthorizationState) -> Unit,
    private val onError: (String) -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private lateinit var client: Client
    @Volatile private var closed = false
    private val scanBusy = AtomicBoolean(false)
    @Volatile private var activeStop: StopToken? = null
    @Volatile var ready = false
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
    /** Worker-only requests. Never retries an uncertain deletion. */
    private fun scanRequest(query: TdApi.Function<*>, mutation: Boolean, stop: StopToken): TdApi.Object {
        var attempt = 0
        while (true) {
            stop.check()
            if (!ready || closed) throw ScanFailure("SESSION")
            val response = AtomicReference<TdApi.Object>()
            val latch = CountDownLatch(1)
            client.send(query) { obj -> response.set(obj); latch.countDown() }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (!latch.await(200, TimeUnit.MILLISECONDS)) {
                // Wait for a mutation's acknowledgement even when Stop was pressed.
                if (!mutation) stop.check()
                if (System.nanoTime() >= deadline) {
                    if (mutation) throw ScanFailure("DELETE_UNCONFIRMED")
                    throw ScanFailure("TIMEOUT")
                }
            }
            val result = response.get() ?: throw ScanFailure("TD_RESPONSE")
            if (mutation || result !is TdApi.Error) return result
            if (++attempt >= 3) return result
            val wait = when {
                result.code == 429 -> Regex("[0-9]+").find(result.message)?.value?.toLongOrNull()
                    ?.takeIf { it in 1..60 } ?: return result
                result.code >= 500 -> attempt.toLong()
                else -> return result
            }
            repeat((wait*5).toInt()) { stop.check(); Thread.sleep(200) }
        }
    }
    fun previewState(done: (Saved?) -> Unit) {
        if (!ready || closed || !scanBusy.compareAndSet(false,true)) { done(null); return }
        val stop = StopToken()
        activeStop = stop
        Thread {
            val saved = try {
                val port = TdScanPort({ q,m -> scanRequest(q,m,stop) },stop)
                EncryptedScanStore(SecureStore(app)).load(port.accountId(),Action.PREVIEW)
            } catch (_: Exception) { null }
            activeStop = null
            scanBusy.set(false)
            main.post { if (!closed) done(saved) }
        }.start()
    }
    fun startPreview(mode: ScanMode, resume: Boolean, event: (ScanEvent)->Unit, done: (ScanResult)->Unit): StopToken? {
        if (!ready || closed || !scanBusy.compareAndSet(false,true)) return null
        val stop = StopToken()
        activeStop = stop
        Thread {
            val result = try {
                val port = TdScanPort({ q,m ->
                    // Phase 03 public entry point is intentionally read-only.
                    if (m) throw ScanFailure("PREVIEW_MUTATION")
                    scanRequest(q,false,stop)
                },stop)
                ScanEngine(port,EncryptedScanStore(SecureStore(app))).run(mode,Action.PREVIEW,resume,stop) { e ->
                    main.post { if (!closed) event(e) }
                }
            } catch (_: Exception) { ScanResult(Outcome.FAILED,Counts(),"INTERNAL") }
            activeStop = null
            scanBusy.set(false)
            main.post { if (!closed) done(result) }
        }.start()
        return stop
    }
    fun close() {
        activeStop?.cancel()

        if (!closed && ::client.isInitialized) { closed = true; ready = false; client.send(TdApi.Close(), null) }
    }
}
