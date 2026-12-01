package app.pure.cleaner

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import app.pure.cleaner.scan.*
import java.util.concurrent.ConcurrentHashMap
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
    // Immutable type is used for enumeration only; real deletion still fetches fresh rights.
    private val discoveredChats = ConcurrentHashMap<Long,TdApi.Chat>()
    @Volatile private var closed = false
    private val scanBusy = AtomicBoolean(false)
    @Volatile private var activeStop: StopToken? = null
    private var markerProof: MarkerProof? = null
    private data class MarkerProof(val account: Long, val kind: ChatKind, val outgoing: Boolean)
    data class HomeState(val preview: Saved, val clean: Saved, val proof: SafetyProof, val privatePreview: Saved)
    @Volatile var ready = false
        private set
    fun start() {
        System.loadLibrary("tdjni")
        Client.execute(TdApi.SetLogVerbosityLevel(0))
        client = Client.create({ update ->
            if (update is TdApi.UpdateNewChat) discoveredChats[update.chat.id]=update.chat
            if (update is TdApi.UpdateAuthorizationState) main.post { handle(update.authorizationState) }
        }, { main.post { onError("Ошибка TDLib") } }, { main.post { onError("Ошибка TDLib") } })
    }
    private fun handle(state: TdApi.AuthorizationState) {
        if (closed) return
        ready = state is TdApi.AuthorizationStateReady
        if (!ready) { markerProof=null; activeStop?.cancel() }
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
                    applicationVersion = "1.1.0"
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
        if (!ready) { result(emptyList()); return }
        val list = TdApi.ChatListMain()
        send(TdApi.LoadChats(list, 30)) {
            send(TdApi.GetChats(list, 30)) { obj ->
                if (obj !is TdApi.Chats) { onError("Не удалось получить чаты"); result(emptyList()); return@send }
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
                    DeletePolicy.permits(kind(chat), properties.canBeDeletedForAllUsers)
                result("Тип: ${kind(chat)}\nУдаление для всех: ${if (allowed) "разрешено API" else "запрещено или неизвестно"}", allowed)
            }
        }
    }
    // Exact marker, verified chat type and fresh per-message revoke-for-all rights.
    fun deleteTestMarker(chatId: Long, messageId: Long, result: (String, Boolean) -> Unit) {
        markerProof=null
        if (!ready || !scanBusy.compareAndSet(false,true)) { result("Сессия недоступна",false); return }
        val stop=StopToken()
        activeStop=stop
        Thread {
            val proof=try {
                val me=scanRequest(TdApi.GetMe(),false,stop) as? TdApi.User ?: throw ScanFailure("ACCOUNT")
                val chat=scanRequest(TdApi.GetChat(chatId),false,stop) as? TdApi.Chat ?: throw ScanFailure("CHAT")
                val chatKind=kind(chat)
                if(chat.id!=chatId || chatKind !in DeletePolicy.supportedKinds) throw ScanFailure("TEST_CHAT")
                if((chat.type as? TdApi.ChatTypePrivate)?.userId==me.id) throw ScanFailure("TEST_PEER")
                val msg=scanRequest(TdApi.GetMessage(chatId,messageId),false,stop) as? TdApi.Message ?: throw ScanFailure("MESSAGE")
                if(msg.chatId!=chatId || msg.id!=messageId ||
                    (msg.content as? TdApi.MessageText)?.text?.text!="PURE_REVOKE_TEST") throw ScanFailure("MARKER")
                val props=scanRequest(TdApi.GetMessageProperties(chatId,messageId),false,stop) as? TdApi.MessageProperties ?: throw ScanFailure("RIGHTS")
                if(!DeletePolicy.permits(chatKind,props.canBeDeletedForAllUsers)) throw ScanFailure("RIGHTS")
                stop.check()
                if(scanRequest(TdApi.DeleteMessages(chatId,longArrayOf(messageId),true),true,stop) !is TdApi.Ok) throw ScanFailure("DELETE_UNCONFIRMED")
                MarkerProof(me.id,chatKind,msg.isOutgoing)
            } catch (_: Exception) { null }
            activeStop=null
            scanBusy.set(false)
            main.post { if(!closed && ready) {
                markerProof=proof
                result(if(proof==null) "Удаление не подтверждено" else "Telegram подтвердил удаление для всех. Проверьте, что маркер исчез у второго участника.",proof!=null)
            } }
        }.start()
    }
    fun confirmMarker(done:(Boolean)->Unit) {
        val proof=markerProof
        markerProof=null
        if(proof==null || !ready || !scanBusy.compareAndSet(false,true)) { done(false);return }
        val stop=StopToken()
        activeStop=stop
        Thread {
            val ok=try {
                val me=scanRequest(TdApi.GetMe(),false,stop) as? TdApi.User
                if(me?.id!=proof.account) false else {
                    val secure=SecureStore(app)
                    val prior=loadProof(secure,proof.account)
                    val next=prior.confirm(proof.kind,proof.outgoing)
                    if(next.kinds!=prior.kinds) EncryptedScanStore(secure).save(proof.account,Action.CLEAN_ALL,Saved())
                    secure.put("safety_revoke_v2_"+proof.account,byteArrayOf(next.mask.toByte()))
                    true
                }
            } catch (_: Exception) { false }
            activeStop=null
            scanBusy.set(false)
            main.post { if(!closed) done(ok) }
        }.start()
    }
    private fun loadProof(secure:SecureStore,account:Long):SafetyProof =
        SafetyProof.fromMask(secure.get("safety_revoke_v2_"+account)?.singleOrNull()?.toInt() ?: 0)
    /** Worker-only requests. Never retries an uncertain deletion. */
    private fun scanRequest(query: TdApi.Function<*>, mutation: Boolean, stop: StopToken): TdApi.Object {
        var attempt = 0
        while (true) {
            stop.check()
            if (!ready || closed) throw ScanFailure("SESSION")
            val response = AtomicReference<TdApi.Object>()
            val latch = CountDownLatch(1)
            client.send(query) { obj -> response.set(obj); latch.countDown() }
            val timeoutSeconds = when {
                mutation -> 60L
                query is TdApi.GetChatHistory && query.limit <= 32 -> 40L
                else -> 25L
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
            while (!latch.await(200, TimeUnit.MILLISECONDS)) {
                // Wait for a mutation's acknowledgement even when Stop was pressed.
                if (!mutation) stop.check()
                if (System.nanoTime() >= deadline) {
                    if (mutation) throw ScanFailure("DELETE_UNCONFIRMED")
                    throw ScanFailure(query.javaClass.simpleName+"_TIMEOUT")
                }
            }
            val result = response.get() ?: throw ScanFailure("TD_RESPONSE")
            if (mutation || result !is TdApi.Error) return result
            if (++attempt >= 2) return result
            val wait = when {
                result.code == 429 -> Regex("[0-9]+").find(result.message)?.value?.toLongOrNull()
                    ?.takeIf { it in 1..10 } ?: return result
                result.code >= 500 -> attempt.toLong()
                else -> return result
            }
            repeat((wait*5).toInt()) { stop.check(); Thread.sleep(200) }
        }
    }
    fun homeState(done: (HomeState?) -> Unit) {
        if (!ready || closed || !scanBusy.compareAndSet(false,true)) { done(null); return }
        val stop = StopToken()
        activeStop = stop
        Thread {
            val saved = try {
                val port = TdScanPort({ q,m -> scanRequest(q,m,stop) },stop) { discoveredChats[it] }
                val account=port.accountId()
                val secure=SecureStore(app)
                val store=EncryptedScanStore(secure)
                HomeState(store.load(account,Action.PREVIEW),store.load(account,Action.CLEAN_ALL),loadProof(secure,account),store.load(account,Action.PREVIEW_PRIVATE))
            } catch (_: Exception) { null }
            activeStop = null
            scanBusy.set(false)
            main.post { if (!closed) done(saved) }
        }.start()
    }
    fun startScan(mode: ScanMode, action:Action, resume: Boolean, event: (ScanEvent)->Unit, done: (ScanResult)->Unit): StopToken? {
        if (!ready || closed || !scanBusy.compareAndSet(false,true)) return null
        val stop = StopToken()
        activeStop = stop
        Thread {
            val result = try {
                val secure=SecureStore(app)
                val port = TdScanPort({ q,m ->
                    if(m && action!=Action.CLEAN_ALL) throw ScanFailure("PREVIEW_MUTATION")
                    // Defense in depth: all scan mutations must be single revoke-for-all deletions.
                    if(m && (q !is TdApi.DeleteMessages || !q.revoke || q.messageIds.size!=1))
                        throw ScanFailure("UNSAFE_MUTATION")
                    scanRequest(q,m,stop)
                },stop) { discoveredChats[it] }
                val account=port.accountId()
                val proof=if(action==Action.CLEAN_ALL) loadProof(secure,account) else SafetyProof.fromMask(0)
                if(action==Action.CLEAN_ALL && !proof.unlocked) throw ScanFailure("SAFETY_TEST_REQUIRED")
                port.authorizeCleanup(proof.kinds)
                val guarded=object:ScanPort by port {
                    override fun accountId():Long {
                        if(port.accountId()!=account) throw ScanFailure("ACCOUNT_CHANGED")
                        return account
                    }
                }
                ScanEngine(guarded,EncryptedScanStore(secure),proof.kinds).run(mode,action,resume,stop) { e ->
                    main.post { if (!closed) event(e) }
                }
            } catch (e:ScanFailure) { ScanResult(Outcome.FAILED,Counts(),e.code) }
            catch (_: Exception) { ScanResult(Outcome.FAILED,Counts(),"INTERNAL") }
            activeStop = null
            scanBusy.set(false)
            main.post { if (!closed) done(result) }
        }.start()
        return stop
    }
    fun stopForegroundWork() { activeStop?.cancel() }
    fun close() {
        activeStop?.cancel()

        if (!closed && ::client.isInitialized) { closed = true; ready = false; client.send(TdApi.Close(), null) }
    }
}
