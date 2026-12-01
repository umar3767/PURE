package app.pure.cleaner

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.os.Build
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import app.pure.cleaner.ui.TerminalPresentation
import app.pure.cleaner.ui.TerminalCoreView
import app.pure.cleaner.ui.TerminalActivityView
import android.os.SystemClock
import android.animation.ValueAnimator
import android.graphics.drawable.StateListDrawable
import java.text.DateFormat
import java.util.Date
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
    private var activePage = ""
    private var tickerView:View?=null
    private var tickerTask:Runnable?=null
    private fun stopTicker() {
        tickerTask?.let { tickerView?.removeCallbacks(it) }
        tickerView=null; tickerTask=null
    }
    private lateinit var footer: LinearLayout
    private val muted = 0xffaaaaaa.toInt()
    private val border = 0xff333333.toInt()
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun mono() = Typeface.MONOSPACE
    private fun outline(fill: Int = Color.BLACK, stroke: Int = border) = GradientDrawable().apply {
        setColor(fill); setStroke(dp(1), stroke); cornerRadius = 0f
    }
    private fun params(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(top); bottomMargin=dp(bottom) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.systemUiVisibility = 0
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        store = SecureStore(this)
        try {
            val saved = store.get("credentials")?.toString(Charsets.UTF_8)?.split(":", limit = 2)
            if (saved != null && saved.size == 2) connect(saved[0].toInt(), saved[1]) else setup()
        } catch (_: Exception) { page("Локальное хранилище недоступно. Не сбрасывайте данные без необходимости.") }
    }
    private fun page(message: String, section: String = "SESSION") {
        stopTicker()
        generation++
        activePage = section
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(20),dp(12),dp(20),dp(12))
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val sys = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val ime = insets.getInsets(WindowInsets.Type.ime())
                    view.setPadding(dp(20)+sys.left,dp(12)+sys.top,dp(20)+sys.right,dp(12)+maxOf(sys.bottom,ime.bottom))
                } else {
                    view.setPadding(dp(20),dp(12),dp(20),dp(12))
                }
                insets
            }
        }
        val header = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val logo = textView("PURE_",32,Color.WHITE,true)
        header.addView(logo, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(textView("v1.2.1 / "+section,11,muted))
        shell.addView(header,params(bottom=12))
        shell.addView(View(this).apply { setBackgroundColor(Color.WHITE) },LinearLayout.LayoutParams(-1,dp(1)))
        root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(18),0,dp(18)) }
        shell.addView(ScrollView(this).apply { isFillViewport=false; addView(root) },LinearLayout.LayoutParams(-1,0,1f))
        footer=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        shell.addView(footer,params())
        val foot=textView("LOCAL / TDLib  •  REVOKE ALL",10,muted)
        foot.gravity=Gravity.CENTER_HORIZONTAL
        shell.addView(foot,params(top=10))
        setContentView(shell)
        shell.requestApplyInsets()
        status=label(message,17)
    }
    private fun textView(value:String,size:Int,color:Int=Color.WHITE,bold:Boolean=false)=TextView(this).apply {
        text=value; textSize=size.toFloat(); setTextColor(color)
        typeface=if(bold) Typeface.create(mono(),Typeface.BOLD) else mono()
        includeFontPadding=false; setLineSpacing(dp(3).toFloat(),1f)
        setTextIsSelectable(false)
    }
    private fun label(text:String,size:Int=16,color:Int=Color.WHITE):TextView =
        textView(text,size,color).also { root.addView(it,params(bottom=12)) }
    private fun caption(text:String)=label(text,12,muted)
    private fun section(text:String) {
        root.addView(textView("── "+text,12,muted,true),params(top=20,bottom=10))
    }
    private fun input(hint:String,type:Int,secret:Boolean=false):EditText=EditText(this).apply {
        this.hint=hint; inputType=type; setTextColor(Color.WHITE); setHintTextColor(muted)
        typeface=mono(); isSingleLine=true; textSize=16f
        background=outline(); setPadding(dp(12),dp(14),dp(12),dp(14)); minHeight=dp(52)
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        if(secret) setSaveEnabled(false)
        root.addView(this,params(bottom=10))
    }
    private fun button(text:String,primary:Boolean=false,fixed:Boolean=false,action:(Button)->Unit):Button=Button(this).apply {
        this.text=text; isAllCaps=false; typeface=mono(); textSize=14f
        minHeight=dp(54); minimumHeight=dp(54); minWidth=0; minimumWidth=0
        setPadding(dp(14),dp(12),dp(14),dp(12)); gravity=Gravity.CENTER
        stateListAnimator=null; backgroundTintList=null
        val enabledColor=if(primary) Color.BLACK else Color.WHITE
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(muted,enabledColor)))
        background=RippleDrawable(ColorStateList.valueOf(if(primary) 0x22000000 else 0x33ffffff),StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),outline(if(primary) Color.WHITE else 0xff252525.toInt(),Color.WHITE))
            addState(intArrayOf(),outline(if(primary) Color.WHITE else Color.BLACK,if(primary) Color.WHITE else 0xff777777.toInt()))
        },null)
        setOnClickListener { action(this) }
        (if(fixed) footer else root).addView(this,params(bottom=8))
    }
    private fun hideKeyboard() {
        val view=currentFocus ?: return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken,0)
        view.clearFocus()
    }
    private fun metricRows(counts:Counts,failed:Boolean=false):List<Pair<String,String>> =
        TerminalPresentation.metrics(counts,failed).map { it.first to it.second.toString() }
    private fun counters(counts:Counts,failed:Boolean=false):LinearLayout = LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL; background=outline()
        setPadding(dp(12),dp(8),dp(12),dp(8))
        updateCounters(this,counts,failed)
        root.addView(this,params(bottom=16))
    }
    private fun updateCounters(panel:LinearLayout,counts:Counts,failed:Boolean=false) {
        val values=metricRows(counts,failed)
        if(panel.childCount!=values.size) {
            panel.removeAllViews()
            values.forEach { (name,value) ->
                val row=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(7),0,dp(7)) }
                row.addView(textView(name,12,muted),LinearLayout.LayoutParams(0,-2,1f))
                row.addView(textView(value,19,Color.WHITE,true))
                panel.addView(row,params())
            }
        } else values.forEachIndexed { i, pair ->
            val row=panel.getChildAt(i) as LinearLayout
            (row.getChildAt(1) as TextView).text=pair.second
        }
    }
    private fun setup() {
        page("[ AUTH ] Подключение", "AUTH")
        caption("API ID и API Hash доступны на my.telegram.org/apps. Данные хранятся только на устройстве.")
        val id = input("API ID", InputType.TYPE_CLASS_NUMBER)
        val hash = input("API hash", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, true)
        button("Подключить",primary=true) {
            val n = id.text.toString().toIntOrNull()
            val h = hash.text.toString().trim()
            if (n == null || n <= 0 || !h.matches(Regex("[0-9a-fA-F]{32}"))) { status.text = "Неверный формат"; return@button }
            try { store.put("credentials", "$n:$h".toByteArray()); hash.text.clear(); hideKeyboard(); connect(n, h) }
            catch (_: Exception) { status.text = "Не удалось сохранить данные" }
        }
    }
    private fun connect(id: Int, hash: String) {
        page("[ INIT ] Подключение к Telegram","AUTH")
        try {
            gateway = TelegramGateway(this, id, hash, { state = it; renderAuth(it) }, { status.text = it })
            gateway!!.start()
        } catch (_: Exception) { status.text = "Не удалось запустить TDLib" }
        catch (_: LinkageError) { status.text = "Нативная библиотека несовместима с устройством" }
    }
    private fun renderAuth(s: TdApi.AuthorizationState) {
        when(s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> page("[ INIT ] Настройка TDLib","AUTH")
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
        page("[ AUTH ] $hint","AUTH")
        val field = input(hint, type, true)
        val g = generation
        button("Продолжить",primary=true) { b ->
            val value = field.text.toString()
            if (value.isBlank()) return@button
            b.isEnabled = false
            field.text.clear()
            hideKeyboard()
            gateway?.auth(query(value)) { if (g == generation) b.isEnabled = true }
        }
    }
    private fun home() {
        page("[ ONLINE ] Аккаунт подключён","HOME")
        status.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        val core=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL;background=outline()
            setPadding(dp(12),dp(12),dp(12),dp(14))
            addView(textView("CORE / 01",11,muted),LinearLayout.LayoutParams(-1,-2))
            addView(TerminalCoreView(this@MainActivity),LinearLayout.LayoutParams(-1,dp(if(resources.configuration.screenHeightDp<480) 116 else 176)))
            addView(textView("S Y S T E M   R E A D Y",12,Color.WHITE,true))
            addView(textView("LOCAL SESSION  /  ACTIVE",10,muted),params(top=6))
        }
        root.addView(core,params(bottom=18))
        caption("Локальная проверка Telegram. Каналы исключены. Очистка удаляет сообщения ДЛЯ ВСЕХ в личных чатах и группах при наличии прав.")
        section("01 / ПОСЛЕДНЯЯ ПРОВЕРКА")
        val last=label("Загрузка контрольной точки…",14)
        section("02 / ДЕЙСТВИЯ")
        val currentPage=generation
        gateway?.homeState { info ->
            if(currentPage!=generation) return@homeState
            if(info==null) {
                last.text="Контрольная точка недоступна"
                button("Повторить загрузку",primary=true){home()}
                return@homeState
            }
            val saved=info.preview
            val checkpoint=saved.success
            last.text=if(checkpoint==null) "Успешных проверок ещё нет" else
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(checkpoint.time*1000))+
                    "\n"+checkpoint.chats.size+" чатов · начало успешного прохода"
            if(saved.pending!=null) {
                caption("Есть прерванная проверка")
                button("Продолжить проверку",primary=true){preview(saved.pending.mode,true)}
            }
            button("01  Полная проверка",primary=saved.pending==null && checkpoint==null){preview(ScanMode.FULL,false)}
            if(checkpoint!=null) button("02  Быстрая проверка",primary=saved.pending==null){preview(ScanMode.QUICK,false)}
            if(checkpoint==null) caption("Быстрая проверка станет доступна после успешной полной.")
            else caption("Быстрый режим ищет новые и изменённые сообщения; история может загружаться повторно.")
            section("03 / ТОЛЬКО ЛИЧНЫЕ ЧАТЫ")
            caption("Без групп и каналов. Отдельная контрольная точка; обычная полная проверка не заменяется.")
            val privateState=info.privatePreview
            if(privateState.pending!=null) button("Продолжить личную проверку"){preview(privateState.pending.mode,true,Action.PREVIEW_PRIVATE)}
            button("Проверить личные чаты"){preview(ScanMode.FULL,false,Action.PREVIEW_PRIVATE)}
            if(privateState.success!=null) button("Быстрая проверка личных"){preview(ScanMode.QUICK,false,Action.PREVIEW_PRIVATE)}
            section("04 / УДАЛЕНИЕ ДЛЯ ВСЕХ")
            caption("Личные чаты, обычные группы и супергруппы. Только сообщения, найденные фильтром, и только при разрешении Telegram.")
            val clean=info.clean
            caption(if(clean.success==null) "Первая очистка ещё не завершена" else
                "Последняя очистка: "+DateFormat.getDateTimeInstance().format(Date(clean.success.time*1000)))
            if(clean.pending!=null) button("Продолжить очистку"){confirmClean(clean.pending.mode,true)}
            button("Полная очистка",primary=true){confirmClean(ScanMode.FULL,false)}
            if(clean.success!=null) button("Быстрая очистка"){confirmClean(ScanMode.QUICK,false)}
        }
    }
    private fun confirmClean(mode:ScanMode,resume:Boolean) {
        AlertDialog.Builder(this).setTitle("Необратимое удаление ДЛЯ ВСЕХ")
            .setMessage("Область: личные чаты, обычные группы и супергруппы. Сообщения исчезнут также у других участников, включая входящие сообщения при наличии прав. Строгий фильтр может ошибаться. Каналы исключены. Сначала рекомендуется проверка без удаления. Продолжить?")
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить для всех"){_,_->preview(mode,resume,Action.CLEAN_ALL,confirmed=true)}.show()
    }
    private fun preview(mode:ScanMode,resume:Boolean,action:Action=Action.PREVIEW,confirmed:Boolean=false) {
        hideKeyboard()
        page("[ RUN ] "+TerminalPresentation.mode(mode),"SCAN")
        val currentPage=generation
        caption((if(resume) "Возобновление" else "Новый проход")+" • "+when(action) {
            Action.CLEAN_ALL -> "Личные чаты и группы / удаление ДЛЯ ВСЕХ"
            Action.PREVIEW_PRIVATE -> "Только личные чаты / без удаления"
            Action.PREVIEW -> "Все доступные чаты кроме каналов / без удаления"
        })
        val began=SystemClock.elapsedRealtime()
        val activity=textView("ACTIVE  /  00:00",12,Color.WHITE,true)
        root.addView(activity,params(bottom=8))
        root.addView(TerminalActivityView(this),LinearLayout.LayoutParams(-1,dp(8)))
        caption("Индикатор активности • не процент выполнения")
        section("01 / ТЕКУЩИЙ ЧАТ")
        val chat=textView("Получение списка…",16,Color.WHITE,true).apply {
            background=outline();setPadding(dp(14),dp(16),dp(14),dp(16))
        }
        root.addView(chat,params(bottom=10))
        section("02 / СЧЁТЧИКИ")
        val panel=counters(Counts())
        section("03 / LIVE OUTPUT")
        val log=textView("",12,0xffcccccc.toInt()).apply {
            background=outline();setPadding(dp(12),dp(14),dp(12),dp(14));minHeight=dp(136)
        }
        root.addView(log,params(bottom=8))
        val lines=ArrayDeque<String>()
        var previous=Counts()
        var stopping=false
        fun elapsed()=TerminalPresentation.elapsed(SystemClock.elapsedRealtime()-began)
        fun renderLog(caret:Boolean) { log.text=lines.joinToString("\n")+(if(caret) "\n> ▋" else "\n> ") }
        fun append(value:String) {
            lines.addLast(elapsed()+" "+value)
            if(lines.size>10) lines.removeFirst()
            renderLog(true)
        }
        append("[ INIT ] Открытие сессии")
        val ticker=object:Runnable {
            override fun run() {
                if(generation!=currentPage || !activity.isAttachedToWindow || activity.windowVisibility!=View.VISIBLE) return
                val motion=ValueAnimator.areAnimatorsEnabled()
                val tick=(SystemClock.elapsedRealtime()-began)/500
                activity.text=(if(stopping) "STOPPING" else "ACTIVE")+(if(motion) ".".repeat((tick%3+1).toInt()) else "")+"  /  "+elapsed()
                renderLog(!motion || tick%2==0L)
                activity.postDelayed(this,500)
            }
        }
        tickerView=activity; tickerTask=ticker
        activity.post(ticker)
        button("Остановить",fixed=true){b->
            stopping=true;scanStop?.cancel();b.isEnabled=false;status.text="[ STOP ] Остановка"
            append("[ STOP ] Запрошена остановка")
        }
        scanStop=gateway?.startScan(mode,action,resume,confirmed,{event->
            if(generation==currentPage) {
                updateCounters(panel,event.counts)
                TerminalPresentation.deltas(previous,event.counts).forEach { append(it) }
                previous=event.counts
                if(event.operation=="DISCOVERY") chat.text="Загрузка списка • пакет "+event.code
                if(event.operation=="CHAT_ERROR") append("[ WARN ] "+(event.code ?: "CHAT"))
                if(event.operation=="HISTORY_RETRY") append("[ RETRY ] Медленный ответ Telegram; меньшая страница")
                if(event.title!=null) chat.text=event.title.replace(Regex("[\\p{Cc}\\p{Cf}]")," ").take(160)
                TerminalPresentation.event(event.operation)?.let { append(it) }
            }
        },{result->
            scanStop=null
            if(generation==currentPage && !isFinishing && !isDestroyed) resultScreen(mode,result,action)
        })
        if(scanStop==null) resultScreen(mode,ScanResult(Outcome.FAILED,Counts(),"SESSION"),action)
    }
    private fun resultScreen(mode:ScanMode,result:ScanResult,action:Action) {
        val partial=result.code?.startsWith("PARTIAL_")==true
        page(if(partial) "[ WARN ] Частично завершено" else TerminalPresentation.outcome(result.outcome),"RESULT")
        caption(TerminalPresentation.mode(mode)+" • "+if(action==Action.CLEAN_ALL) "Очистка" else "Без удаления")
        if(action!=Action.CLEAN_ALL) caption("Кандидаты — предварительная оценка. Права проверяются перед каждым реальным удалением.")
        val summary=textView(if(partial) "PARTIAL" else result.outcome.name,30,Color.WHITE,true).apply {
            background=outline();setPadding(dp(16),dp(22),dp(16),dp(22));gravity=Gravity.CENTER
        }
        root.addView(summary,params(bottom=12))
        section("01 / ИТОГ")
        counters(result.counts,result.outcome==Outcome.FAILED)
        if(result.outcome==Outcome.FAILED) {
            val code=result.code ?: "UNKNOWN"
            caption("Код ошибки: "+code)
            if(code.contains("TIMEOUT") || code=="HISTORY_NETWORK_STALLED") caption("Telegram не ответил вовремя. Проверьте сеть и продолжите проверку; недоступная история не считается проверенной.")
            button("Скопировать код ошибки") {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("PURE diagnostic","PURE 1.2.1 / "+mode.name+" / "+action.name+" / "+code))
            }
        }
        caption(when(result.outcome) {
            Outcome.DONE -> if(action==Action.CLEAN_ALL) "Очистка завершена. Telegram подтвердил удаления для всех; пропущенные сообщения сохранены." else "Проверка завершена. Сообщения не удалялись."
            Outcome.STOPPED -> "Проверка остановлена. Можно продолжить с сохранённой контрольной точки."
            Outcome.FAILED -> if(partial) "Не все чаты доступны. Остальные обработаны, контрольная точка не продвинута. Можно продолжить после устранения ошибки." else "Проверка не завершена. Последняя успешная контрольная точка не изменена."
        })
        if(result.outcome!=Outcome.DONE) caption(if(action==Action.CLEAN_ALL) "Счётчики текущей попытки. Уже выполненные удаления необратимы; неподтверждённое удаление могло произойти." else "Счётчики текущей попытки. Сообщения не удалялись.")
        button("На главный экран",primary=true,fixed=true){home()}
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(scanStop!=null) {
            scanStop?.cancel()
            return
        }
        if(activePage=="RESULT") {home();return}
        super.onBackPressed()
    }
    override fun onStop(){stopTicker();scanStop?.cancel();gateway?.stopForegroundWork();super.onStop()}
    override fun onDestroy() { stopTicker();generation++;scanStop?.cancel(); gateway?.close(); super.onDestroy() }
}
