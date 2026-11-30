package app.pure.cleaner

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.WindowManager
import android.widget.*
import org.drinkless.tdlib.TdApi
import app.pure.cleaner.scan.*

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var store: SecureStore
    private var gateway: TelegramGateway? = null
    private var state: TdApi.AuthorizationState? = null
    private var generation = 0
    private var scanStop: StopToken? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        store = SecureStore(this)
        try {
            val saved = store.get("credentials")?.toString(Charsets.UTF_8)?.split(":", limit = 2)
            if (saved != null && saved.size == 2) connect(saved[0].toInt(), saved[1]) else setup()
        } catch (_: Exception) { page("Локальное хранилище недоступно. Не сбрасывайте данные без необходимости.") }
    }
    private fun page(message: String) {
        generation++
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            setBackgroundColor(Color.BLACK)
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); addView(root) })
        label("PURE_ / PHASE 03", 24)
        label("Диагностика сканирования · без массового удаления", 13)
        status = label(message)
    }
    private fun label(text: String, size: Int = 16): TextView = TextView(this).apply {
        this.text = text; textSize = size.toFloat(); setTextColor(Color.WHITE); typeface = Typeface.MONOSPACE
        setPadding(0, 12, 0, 12); root.addView(this)
    }
    private fun input(hint: String, type: Int, secret: Boolean = false): EditText = EditText(this).apply {
        this.hint = hint; inputType = type; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        typeface = Typeface.MONOSPACE; isSingleLine = true
        importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        if (secret) setSaveEnabled(false)
        root.addView(this)
    }
    private fun button(text: String, action: (Button) -> Unit): Button = Button(this).apply {
        this.text = text; isAllCaps = false; typeface = Typeface.MONOSPACE; setOnClickListener { action(this) }; root.addView(this)
    }
    private fun setup() {
        page("Введите api_id и api_hash с my.telegram.org/apps. Хранятся локально.")
        val id = input("API ID", InputType.TYPE_CLASS_NUMBER)
        val hash = input("API hash", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, true)
        button("Подключить") {
            val n = id.text.toString().toIntOrNull()
            val h = hash.text.toString().trim()
            if (n == null || n <= 0 || !h.matches(Regex("[0-9a-fA-F]{32}"))) { status.text = "Неверный формат"; return@button }
            try { store.put("credentials", "$n:$h".toByteArray()); hash.text.clear(); connect(n, h) }
            catch (_: Exception) { status.text = "Не удалось сохранить данные" }
        }
    }
    private fun connect(id: Int, hash: String) {
        page("[INIT] Подключение к Telegram")
        try {
            gateway = TelegramGateway(this, id, hash, { state = it; renderAuth(it) }, { status.text = it })
            gateway!!.start()
        } catch (_: Exception) { status.text = "Не удалось запустить TDLib" }
        catch (_: LinkageError) { status.text = "Нативная библиотека несовместима с устройством" }
    }
    private fun renderAuth(s: TdApi.AuthorizationState) {
        when(s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> page("[INIT] Настройка TDLib")
            is TdApi.AuthorizationStateWaitPhoneNumber -> authForm("Номер телефона с кодом страны", InputType.TYPE_CLASS_PHONE) { TdApi.SetAuthenticationPhoneNumber(it, null) }
            is TdApi.AuthorizationStateWaitCode -> authForm("Код Telegram", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { TdApi.CheckAuthenticationCode(it) }
            is TdApi.AuthorizationStateWaitPassword -> authForm("Пароль двухэтапной защиты", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { TdApi.CheckAuthenticationPassword(it) }
            is TdApi.AuthorizationStateWaitEmailAddress -> authForm("Email для авторизации", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS) { TdApi.SetAuthenticationEmailAddress(it) }
            is TdApi.AuthorizationStateWaitEmailCode -> authForm("Код из email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(it)) }
            is TdApi.AuthorizationStateReady -> home()
            else -> page("[INFO] Состояние ${s.javaClass.simpleName}. Этот сценарий входа пока не поддержан.")
        }
    }
    private fun authForm(hint: String, type: Int, query: (String) -> TdApi.Function<*>) {
        page("[AUTH] $hint")
        val field = input(hint, type, true)
        val g = generation
        button("Продолжить") { b ->
            val value = field.text.toString()
            if (value.isBlank()) return@button
            b.isEnabled = false
            field.text.clear()
            gateway?.auth(query(value)) { if (g == generation) b.isEnabled = true }
        }
    }
    private fun home() {
        page("[ OK ] Аккаунт подключён")
        val currentPage = generation
        gateway?.previewState { saved ->
            if (currentPage != generation) return@previewState
            if (saved == null) { label("Контрольная точка недоступна. Попробуйте открыть приложение заново."); return@previewState }
            if (saved.pending != null) {
                label("Есть прерванная проверка")
                button("Продолжить проверку") { preview(saved.pending.mode,true) }
            }
            button("Полная проверка (без удаления)") { preview(ScanMode.FULL,false) }
            if (saved.success != null) button("Быстрая проверка (без удаления)") { preview(ScanMode.QUICK,false) }
        }

        button("Проверить права на последнем сообщении") { b ->
            b.isEnabled = false
            val g = generation
            gateway?.recentChats { chats ->
                if (g != generation) return@recentChats
                b.isEnabled = true
                val eligible = chats.filter { it.lastMessage != null }
                if (eligible.isEmpty()) { status.text = "Нет доступных сообщений"; return@recentChats }
                AlertDialog.Builder(this).setTitle("Выберите тестовый чат")
                    .setItems(eligible.map { it.title }.toTypedArray()) { _, i -> inspect(eligible[i]) }.show()
            }
        }
    }
    private fun preview(mode: ScanMode, resume: Boolean) {
        page("[INIT] "+if(mode == ScanMode.FULL) "Полная проверка" else "Быстрая проверка")
        val currentPage = generation
        val log = label("", 12)
        val lines = ArrayDeque<String>()
        fun append(value: String) {
            lines.addLast(value)
            if (lines.size > 15) lines.removeFirst()
            log.text = lines.joinToString("\n")
        }
        fun stats(c: Counts) = "Чатов: "+c.chats+"\nПросмотрено: "+c.visited+"\nПроверено фильтром: "+c.checked+
            "\nНайдено: "+c.matched+"\nМожно удалить: "+c.wouldDelete+"\nПропущено: "+c.skipped+
            "\nУдалено: "+c.deleted
        val stopButton = button("Остановить") { b -> scanStop?.cancel(); b.isEnabled = false; append("[STOP] Остановка") }
        scanStop = gateway?.startPreview(mode,resume,{ event ->
            if (generation == currentPage) {
                status.text = stats(event.counts)
                if (event.operation != "PAGE") append("["+event.operation+"] "+(event.title ?: ""))
            }
        },{ result ->
            scanStop = null
            if (generation == currentPage) {
                status.text = stats(result.counts)
                append("["+result.outcome+"] "+(result.code ?: ""))
                stopButton.isEnabled = false
                button("На главный экран") { home() }
            }
        })
        if (scanStop == null) { append("[ERROR] Сессия занята или недоступна"); stopButton.isEnabled=false; button("Назад"){home()} }
    }
    override fun onStop() { scanStop?.cancel(); super.onStop() }
    private fun inspect(chat: TdApi.Chat) {
        val msg = chat.lastMessage ?: return
        page("[CHECK] Проверка прав на последнее сообщение")
        val g = generation
        gateway?.audit(chat.id, msg.id) { description, allowed ->
            if (g != generation) return@audit
            status.text = description
            if (allowed && chat.type is TdApi.ChatTypePrivate &&
                (msg.content as? TdApi.MessageText)?.text?.text == "PURE_PHASE01_TEST") {
                button("Удалить только тестовый маркер") { b ->
                    AlertDialog.Builder(this).setTitle("Только тестовый аккаунт")
                        .setMessage("Убедитесь, что второй аккаунт видит PURE_PHASE01_TEST. Удаление необратимо. Продолжить?")
                        .setNegativeButton("Отмена", null).setPositiveButton("Удалить у себя") { _, _ ->
                            b.isEnabled = false
                            gateway?.deleteTestMarker(chat.id, msg.id) { if (g == generation) status.text = it }
                        }.show()
                }
            }
        }
        button("Назад") { home() }
    }
    override fun onDestroy() { scanStop?.cancel(); gateway?.close(); super.onDestroy() }
}
