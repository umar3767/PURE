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
    data class HomeState(val preview: Saved, val clean: Saved, val privatePreview: Saved)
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
        if (!ready) activeStop?.cancel()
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
                    applicationVersion = "1.1.1"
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
                HomeState(store.load(account,Action.PREVIEW),store.load(account,Action.CLEAN_ALL),store.load(account,Action.PREVIEW_PRIVATE))
            } catch (_: Exception) { null }
            activeStop = null
            scanBusy.set(false)
            main.post { if (!closed) done(saved) }
        }.start()
    }
    fun startScan(mode: ScanMode, action:Action, resume: Boolean, confirmed:Boolean, event: (ScanEvent)->Unit, done: (ScanResult)->Unit): StopToken? {
        if(action==Action.CLEAN_ALL && !confirmed) return null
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
                val scope=if(action==Action.CLEAN_ALL && confirmed) DeletePolicy.supportedKinds else emptySet()
                port.authorizeCleanup(scope)
                val guarded=object:ScanPort by port {
                    override fun accountId():Long {
                        if(port.accountId()!=account) throw ScanFailure("ACCOUNT_CHANGED")
                        return account
                    }
                }
                ScanEngine(guarded,EncryptedScanStore(secure),scope).run(mode,action,resume,stop) { e ->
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
