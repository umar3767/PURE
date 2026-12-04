package app.pure.cleaner

import android.app.Activity
import android.app.Dialog
import android.view.Window
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.os.Build
import android.view.inputmethod.InputMethodManager
import android.content.Context
import app.pure.cleaner.ui.*
import android.view.ViewGroup
import kotlin.math.min
import android.os.SystemClock
import android.graphics.drawable.StateListDrawable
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
    private val border = 0xff6e6e6e.toInt()
    private lateinit var screen: PrecisionPage
    private lateinit var header: LinearLayout
    private lateinit var feature: LinearLayout
    private var animation: PrecisionView? = null
    private var timer: TextView? = null
    private var authTitle: TextView? = null
    private var authIntro: TextView? = null
    private var authStepBack: (() -> Boolean)? = null
    private var deleteValues: List<TextView> = emptyList()
    private lateinit var scanLog: PrecisionLog
    private fun boldMono() = resources.getFont(R.font.terminus_bold)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun mono() = resources.getFont(R.font.terminus)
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
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        window.decorView.defaultFocusHighlightEnabled = false
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
            window.decorView.isForceDarkAllowed = false
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        store = SecureStore(this)
        try {
            val saved = store.get("credentials")?.toString(Charsets.UTF_8)?.split(":", limit = 2)
            if (saved != null && saved.size == 2) connect(saved[0].toInt(), saved[1]) else setup()
        } catch (_: Exception) { page("Локальное хранилище недоступно. Не сбрасывайте данные без необходимости.") }
    }
    private fun page(message: String, section: String = "SESSION") {
        stopTicker()
        animation?.setRunning(false)
        animation = null; timer = null; authTitle = null; authIntro = null; authStepBack = null
        generation++
        activePage = section
        header = column(); feature = column(); root = column()
        footer = PrecisionActions(this, section == "HOME")
        screen = PrecisionPage(this, section, header, feature, root, footer).apply {
            setBackgroundColor(Color.BLACK)
            setPadding(0, dp(12), 0, dp(8))
            isFocusableInTouchMode = true
            // The root is a neutral initial focus target, not an interactive control.
            // Android's default whole-view focus overlay tints black to #1F1F1F.
            defaultFocusHighlightEnabled = false
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val sys = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    val ime = insets.getInsets(WindowInsets.Type.ime())
                    view.setPadding(sys.left, dp(12) + sys.top, sys.right, dp(8) + maxOf(sys.bottom, ime.bottom))
                }
                insets
            }
        }
        when (section) {
            "HOME" -> {
                header.addView(textView("PURE_", if (resources.configuration.screenWidthDp > resources.configuration.screenHeightDp) 48 else 64, bold = true).apply {
                    gravity = Gravity.CENTER
                }, params())
                status = textView("",20).apply { gravity = Gravity.CENTER; visibility = View.GONE }
                header.addView(status, params(top = 8))
            }
            "AUTH" -> {
                val title = message.removePrefix("[ AUTH ] ").removePrefix("[ INIT ] ")
                authTitle = textView(title,32,bold = true).apply { gravity = Gravity.CENTER }
                header.addView(authTitle!!, params())
                authIntro = textView("",20,muted).apply { gravity = Gravity.CENTER; visibility = View.GONE }
                header.addView(authIntro!!,params(top = 8))
                status = textView("",20).apply { gravity = Gravity.CENTER; visibility = View.GONE }
            }
            "SCAN" -> {
                status = textView(message, if (resources.configuration.fontScale >= 1.8f) 20 else 24)
                timer = textView("00:00", if (resources.configuration.fontScale >= 1.8f) 20 else 24,muted)
                header.addView(PrecisionHeader(this,status,timer!!),params())
                header.addLine(8,0)
            }
            "RESULT", "DELETE_RESULT" -> {
                status = textView(message.removePrefix("[ ").removeSuffix(" ]"),if (resources.configuration.fontScale >= 1.8f) 20 else 24)
                header.addView(status,params())
                header.addLine(8,0)
            }
            else -> {
                status = textView(message,24).apply { gravity = Gravity.CENTER }
                header.addView(status,params())
            }
        }
        setContentView(screen)
        screen.requestFocus()
        screen.requestApplyInsets()
    }
    private fun textView(value:String,size:Int,color:Int=Color.WHITE,bold:Boolean=false)=TextView(this).apply {
        text=value; textSize=size.toFloat(); setTextColor(color)
        typeface=if(bold) boldMono() else mono()
        includeFontPadding=false; setLineSpacing(0f,1f)
        breakStrategy = android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE; hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        setTextIsSelectable(false)
    }
    private fun setStatus(value: String) {
        status.text = value
        if (activePage == "AUTH" || activePage == "HOME") status.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
        if (activePage == "AUTH") {
            if(status.parent == null) root.addView(status,params(top=4))
            for(i in 0 until root.childCount) {
                (root.getChildAt(i) as? EditText)?.isActivated = value.isNotEmpty()
            }
        }
    }
    private fun intro(title: String, description: String) {
        authTitle?.text = title
        authIntro?.apply { text = description; visibility = if (description.isEmpty()) View.GONE else View.VISIBLE }
    }
    private fun label(text:String,size:Int=20,color:Int=Color.WHITE):TextView =
        textView(text,size,color).also { root.addView(it,params(bottom=4)) }
    private fun input(hint:String,type:Int,secret:Boolean=false):EditText=EditText(this).apply {
        this.hint=hint; inputType=type; setTextColor(Color.WHITE); setHintTextColor(muted)
        typeface=mono(); isSingleLine=true; textSize=24f
        // Native input stays editable and focused; the custom outline indicates focus.
        defaultFocusHighlightEnabled=false
        includeFontPadding=false
        background=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_activated),outline(Color.BLACK,Color.WHITE))
            addState(intArrayOf(android.R.attr.state_focused),outline(Color.BLACK,Color.WHITE))
            addState(intArrayOf(),outline())
        }
        setPadding(dp(16),dp(8),dp(16),dp(8)); minHeight=dp(56)
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        setSaveEnabled(false)
        root.addView(this,params(bottom=8))
    }
    private fun actionButton(text:String,primary:Boolean=false,action:(Button)->Unit):Button=Button(this).apply {
        this.text=text; isAllCaps=false; typeface=mono(); textSize=24f
        minHeight=dp(56); minimumHeight=dp(56); minWidth=0; minimumWidth=0
        includeFontPadding=false; breakStrategy = android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE; hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        setPadding(dp(8),dp(8),dp(8),dp(8)); gravity=Gravity.CENTER
        stateListAnimator=null; backgroundTintList=null; elevation=0f
        defaultFocusHighlightEnabled=false
        val enabledColor=if(primary) Color.BLACK else Color.WHITE
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(0xff878787.toInt(),enabledColor)))
        val fill = if(primary) Color.WHITE else Color.BLACK
        val stroke = if(primary) Color.WHITE else 0xff9b9b9b.toInt()
        background=RippleDrawable(ColorStateList.valueOf(if(primary) 0x22000000 else 0x33ffffff),StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled),outline(0xff141414.toInt(),0xff3e3e3e.toInt()))
            addState(intArrayOf(android.R.attr.state_pressed),outline(if(primary) 0xffdddddd.toInt() else 0xff252525.toInt(),stroke))
            addState(intArrayOf(android.R.attr.state_focused),outline(if(primary) Color.WHITE else 0xff252525.toInt(),Color.WHITE))
            addState(intArrayOf(),outline(fill,stroke))
        },null)
        setOnClickListener { action(this) }
    }
    private fun button(text:String,primary:Boolean=false,fixed:Boolean=false,action:(Button)->Unit):Button {
        val target = if(fixed) footer else root
        return actionButton(text,primary,action).also { target.addView(it,params(top=if(target.childCount==0) 0 else 8)) }
    }
    private fun number(value: String, hero: Boolean = false): PrecisionNumber {
        val sizes = if(hero && resources.configuration.fontScale < 1.8f) intArrayOf(80,64,48,40,32,24) else intArrayOf(48,40,32,24)
        return PrecisionNumber(this,sizes).apply {
            text=value; typeface=boldMono(); setTextColor(Color.WHITE); textSize=sizes.first().toFloat()
        }
    }
    private fun metric(name: String, value: TextView): LinearLayout = column().apply {
        addView(value,params())
        addView(textView(name,24,muted).apply { gravity=Gravity.CENTER },params(top=3))
    }
    private fun statLine(name:String, initial:String="0", size:Int=20):TextView {
        val key=textView(name,size,muted)
        val value=textView(initial,size).apply { gravity=Gravity.END }
        root.addView(PrecisionHeader(this,key,value),params(bottom=if(activePage=="SCAN" || activePage=="DELETE_PROGRESS") 4 else 12))
        return value
    }
    private fun resultHero(name: String, count: String) {
        feature.addView(metric(name,number(count,true)),params())
        root.addLine(0,8)
    }
    private fun hideKeyboard() {
        val view=currentFocus ?: return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken,0)
        view.clearFocus()
    }
    private fun setup() {
        page("[ AUTH ] Подключение", "AUTH")
        intro("Подключение","Введите данные Telegram API.")
        // Existing two values only; narrow IME view can show one at a time.
        val id = input("API ID", InputType.TYPE_CLASS_NUMBER)
        val hash = input("API hash", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, true)
        root.addView(status,params(top=4))
        var compact = false
        var second = false
        fun failFormat() {
            setStatus("Неверный формат.")
        }
        fun focus(v: EditText) {
            v.requestFocus()
        }
        fun validId():Int? = id.text.toString().toIntOrNull()?.takeIf { it > 0 }
        lateinit var submit: Button
        fun stage(useCompact:Boolean, showHash:Boolean) {
            compact=useCompact; second=showHash
            id.visibility=if(!compact || !second) View.VISIBLE else View.GONE
            hash.visibility=if(!compact || second) View.VISIBLE else View.GONE
            intro(if(compact) (if(second) "API hash" else "API ID") else "Подключение",
                if(compact) "" else "Введите данные Telegram API.")
            submit.text=if(compact && !second) "Далее" else "Подключить"
        }
        submit=button("Подключить",primary=true,fixed=true) {
            val n=validId()
            if(compact && !second) {
                if(n==null) { failFormat();return@button }
                setStatus("");stage(true,true);focus(hash);return@button
            }
            val h=hash.text.toString().trim()
            if(n==null || !h.matches(Regex("[0-9a-fA-F]{32}"))) {
                failFormat()
                if(n==null && compact) { stage(true,false);focus(id) }
                return@button
            }
            try { store.put("credentials", "$n:$h".toByteArray()); hash.text.clear(); hideKeyboard(); connect(n,h) }
            catch (_: Exception) { setStatus("Не удалось сохранить данные") }
        }
        screen.onAvailableHeight={ available,_ ->
            val mustStep=available<dp(if(resources.configuration.fontScale>=1.8f) 430 else 330)
            if(mustStep!=compact) stage(mustStep,if(mustStep) hash.hasFocus() || second else false)
        }
        authStepBack={
            if(compact && second) { setStatus("");stage(true,false);focus(id);true } else false
        }
    }
    private fun connect(id: Int, hash: String) {
        page("[ INIT ] Подключение к Telegram","AUTH")
        try {
            gateway = TelegramGateway(this, id, hash, { state = it; renderAuth(it) }, { setStatus(it) })
            gateway!!.start()
        } catch (_: Exception) { setStatus("Не удалось запустить TDLib") }
        catch (_: LinkageError) { setStatus("Нативная библиотека несовместима с устройством") }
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
        val (title, description, fieldHint) = when(hint) {
            "Номер телефона с кодом страны" -> Triple("Номер телефона","Укажите номер с кодом страны.","+998")
            "Код Telegram" -> Triple("Код Telegram","Введите полученный код.","Код")
            "Пароль двухэтапной защиты" -> Triple("Двухэтапная защита","Введите пароль аккаунта.","Пароль")
            "Email для авторизации" -> Triple("Email","Введите адрес для авторизации.","Email")
            "Код из email" -> Triple("Код из email","Введите код из письма.","Код")
            else -> Triple(hint,"",hint)
        }
        intro(title,description)
        val field = input(fieldHint,type,true)
        root.addView(status,params(top=4))
        screen.onAvailableHeight={ available,_ ->
            authIntro?.visibility=if(available<dp(250)) View.GONE else View.VISIBLE
        }
        val g = generation
        button("Продолжить",primary=true,fixed=true) { b ->
            val value = field.text.toString()
            if (value.isBlank()) { setStatus("Заполните поле.");return@button }
            setStatus("")
            b.isEnabled = false
            field.text.clear()
            hideKeyboard()
            gateway?.auth(query(value)) { if (g == generation) b.isEnabled = true }
        }
    }
    private var consent: DeleteConsent? = null
    private var confirmation: Dialog? = null
    private fun home(restore:Boolean=true) {
        consent=null
        page("", "HOME")
        status.visibility=View.GONE
        animation=PrecisionView(this)
        feature.addView(animation!!,LinearLayout.LayoutParams(-1,-1))
        val full=button("Полная проверка",fixed=true) {}
        val quick=button("Быстрая проверка",fixed=true) {}
        full.isEnabled=false;quick.isEnabled=false
        val token=generation
        gateway?.homeState { info ->
            if(token!=generation) return@homeState
            if(info==null) {
                status.visibility=View.VISIBLE; status.text="[ ERROR ] STORE_OR_SESSION"
                // Neither control can start a scan without a verified account/store.
                // Both can request a fresh state load instead of becoming dead ends.
                for(control in listOf(full,quick)) {
                    control.isEnabled=true
                    control.contentDescription="Повторить загрузку состояния"
                    control.setOnClickListener {home(false)}
                }
                return@homeState
            }
            if(restore && (info.consent.candidates.isNotEmpty() || info.preview.pending!=null || info.uncertain>0)) {
                scanResult(if(info.preview.pending!=null) ScanResult(Outcome.STOPPED,info.preview.pending.counts) else info.result ?: ScanResult(Outcome.STOPPED,Counts()),info)
                return@homeState
            }
            bindHomeActions(info.preview,full,quick)
        }
    }
    // The button is an entry point; the actual QUICK engine still requires a
    // completed FULL for the current account. Recovery never forges a checkpoint.
    private fun bindHomeActions(saved:Saved,full:Button,quick:Button) {
        full.isEnabled=true;quick.isEnabled=true
        fun launch(mode:ScanMode) {
            if(saved.pending?.mode==mode) {
                showDialog("Продолжить проверку?","Есть незавершённая проверка.","Продолжить",{preview(mode,true)},"Начать заново",{preview(mode,false)})
            } else preview(mode,false)
        }
        full.setOnClickListener {launch(ScanMode.FULL)}
        quick.contentDescription=when(saved.quickEntry()) {
            QuickEntry.RECOVER_FULL -> "Быстрая проверка. Продолжить незавершённую полную."
            QuickEntry.FIRST_FULL -> "Быстрая проверка. Требуется первая полная."
            else -> "Быстрая проверка"
        }
        quick.setOnClickListener {
            when(saved.quickEntry()) {
                QuickEntry.RECOVER_FULL -> showDialog("Завершить полную?",
                    "Часть чатов ещё не проверена. Продолжим без сброса.",
                    "Продолжить",{preview(ScanMode.FULL,true)})
                QuickEntry.FIRST_FULL -> showDialog("Нужна полная проверка",
                    "Первый полный проход нужен для быстрого режима.",
                    "Начать",{preview(ScanMode.FULL,false)})
                QuickEntry.QUICK -> launch(ScanMode.QUICK)
            }
        }
    }
    private fun showDialog(title:String,message:String,positive:String,yes:()->Unit,negative:String="Отмена",no:()->Unit={}) {
        confirmation?.dismiss()
        val token=generation
        val wide=resources.configuration.screenWidthDp>resources.configuration.screenHeightDp
        val compact=resources.configuration.fontScale>=1.8f || resources.configuration.screenHeightDp<400
        val padding=if(compact) 12 else 20
        val panel=column().apply { setPadding(dp(padding),dp(padding),dp(padding),dp(padding)); setBackgroundColor(0xff0c0c0c.toInt()) }
        panel.addView(textView(title,if(compact) 24 else 32,bold=true),params())
        panel.addView(textView(message,20),params(top=12,bottom=16))
        val dialog=Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setContentView(panel)
        }
        confirmation=dialog
        val actions=LinearLayout(this).apply {
            orientation=if(resources.configuration.screenWidthDp>resources.configuration.screenHeightDp && resources.configuration.fontScale<=1.3f) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        fun addAction(label:String,primary:Boolean,call:()->Unit) {
            val control=actionButton(label,primary) {
                if(token==generation && confirmation===dialog) { dialog.dismiss();confirmation=null;call() }
                else dialog.dismiss()
            }
            if(actions.orientation==LinearLayout.HORIZONTAL)
                actions.addView(control,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin=if(actions.childCount==0) 0 else dp(8) })
            else actions.addView(control,params(top=if(actions.childCount==0) 0 else 8))
        }
        // Safety action is the prominent first choice. No action on dismiss/back.
        addAction(negative,true,no)
        addAction(positive,false,yes)
        panel.addView(actions,params())
        dialog.setOnDismissListener { if(confirmation===dialog) confirmation=null }
        dialog.show()
        dialog.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setBackgroundDrawable(outline(0xff0c0c0c.toInt(),0xff9b9b9b.toInt()))
            setLayout(min(resources.displayMetrics.widthPixels-dp(if(wide) 48 else 32),dp(if(wide) 560 else 352)),ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(.85f)
            decorView.elevation=0f
        }
    }
    private fun progress(title:String):Pair<TextView,TextView> {
        page(title,"SCAN")
        animation=PrecisionView(this,true)
        feature.addView(animation!!,LinearLayout.LayoutParams(-1,-1))
        root.addLine(0,10)
        val first=number("0")
        val second:TextView
        if(title=="DELETE") {
            root.addView(metric("Удалено",first),params(bottom=8))
            deleteValues=listOf(statLine("Пропущено"),statLine("Ошибки"),statLine("Не подтверждено"))
            second=deleteValues.first()
        } else {
            val found=number("0")
            val left=metric(if(title=="QUICK_SCAN") "Просмотрено" else "Проверено",first); val right=metric("Кандидаты",found)
            root.addView(PrecisionMetrics(this,left,right,first,found),params(bottom=8))
            second=found
        }
        val began=SystemClock.elapsedRealtime()
        val token=generation
        val clock=timer!!
        val task=object:Runnable {
            override fun run() {
                if(token!=generation) return
                clock.text=TerminalPresentation.elapsed(SystemClock.elapsedRealtime()-began)
                clock.postDelayed(this,1000)
            }
        }
        tickerTask=task;tickerView=clock;clock.post(task)
        scanLog=eventLog()
        button("Остановить",fixed=true) { stopping(it) }
        return first to second
    }
    private fun eventLog():PrecisionLog = PrecisionLog(this).also {
        screen.logs=it
        root.addView(it,params())
    }
    private fun stopping(control:Button) {
        control.isEnabled=false
        stopTicker()
        animation?.setRunning(false)
        scanStop?.cancel()
        status.text="STOPPING"
    }
    private fun preview(mode:ScanMode,resume:Boolean) {
        hideKeyboard();consent=null
        val (number,details)=progress(if(mode==ScanMode.FULL) "FULL_SCAN" else "QUICK_SCAN")
        val token=generation
        val log=scanLog
        val lines=ArrayDeque<String>()
        var previousMatches:Long?=null
        scanStop=gateway?.startScan(mode,resume,{ e ->
            if(token!=generation) return@startScan
            number.text=(if(mode==ScanMode.QUICK) e.counts.visited else e.counts.checked).toString()
            details.text=e.counts.matched.toString()
            val line=when(e.operation) {
                "LIST" -> "0x01 SESSION_OK"
                "CHAT" -> "0x02 CHAT_OPEN"
                "DISCOVERY" -> "LIST "+(e.code ?: "")
                "PAGE" -> if(mode==ScanMode.QUICK) "NEW/EDIT "+e.counts.checked else "0x03 READ "+e.counts.checked
                "CHAT_DONE" -> "0x04 CHAT_DONE"
                "CHAT_ERROR","HISTORY_RETRY" -> "WARN "+(e.code ?: "READ_ERROR")
                else -> null
            }
            if(line!=null) lines.addLast(line)
            previousMatches?.let { if(e.counts.matched>it) lines.addLast("0x05 MATCH +"+(e.counts.matched-it)) }
            previousMatches=e.counts.matched
            while(lines.size>4) lines.removeFirst()
            log.events(lines)
        },{ result ->
            if(token!=generation) return@startScan
            scanStop=null
            loadResult(result)
        })
        if(scanStop==null) { page("[ ERROR ] BUSY","RESULT");button("Назад",fixed=true){home()} }
    }
    private fun loadResult(result:ScanResult) {
        page("[ RESULT ]","RESULT")
        val token=generation
        gateway?.homeState { info -> if(token==generation) scanResult(result,info) }
    }
    private fun scanResult(result:ScanResult,info:TelegramGateway.HomeState?) {
        val partial=result.outcome!=Outcome.DONE
        val code=when {info==null -> "ERROR";result.outcome==Outcome.STOPPED -> "STOP";partial && info?.consent?.candidates?.isNotEmpty()==true -> "PARTIAL";partial -> "ERROR";else -> "DONE"}
        page("[ $code ]","RESULT")
        consent=info?.consent
        resultHero("Кандидаты",(info?.consent?.candidates?.size ?: 0).toString())
        val rowSize=if(resources.configuration.fontScale>=1.8f || resources.configuration.screenHeightDp<600) 20 else 24
        statLine("Проверено",result.counts.checked.toString(),rowSize)
        statLine("Чатов",result.counts.chats.toString(),rowSize)
        statLine("Ошибки",result.counts.errors.toString(),rowSize)
        if(info==null) label("STORE_ERROR",20)
        else if(info.uncertain>0) statLine("Не подтверждено",info.uncertain.toString(),20)
        when(code) {
            "PARTIAL" -> label("Проверка завершена частично.",20)
            "STOP" -> label("Операция остановлена.",20)
            "ERROR" -> label("Не удалось завершить операцию.",20)
        }
        result.code?.let { if(it!="STORE_ERROR" || info!=null) label(it,20) }
        button("Удалить найденное",primary=true,fixed=true){confirmDelete()}.isEnabled=info!=null && info.consent.candidates.isNotEmpty() && result.code !in setOf("STORE_ERROR","INTERNAL","QUEUE_LIMIT")
        button("Назад",fixed=true){home(false)}
    }
    private fun confirmDelete() {
        val snapshot=consent ?: return
        if(snapshot.candidates.isEmpty()) return
        showDialog("Удалить найденное?","Удалить "+snapshot.candidates.size+" найденных сообщений для всех? Это необратимо. Фильтр может ошибаться.","Удалить",{delete(snapshot)})
    }
    private fun delete(snapshot:DeleteConsent) {
        consent=null
        val (number,_)=progress("DELETE")
        activePage="DELETE_PROGRESS"
        val token=generation
        val log=scanLog
        val lines=ArrayDeque<String>()
        var previous=DeleteResult(Outcome.DONE)
        scanStop=gateway?.startDelete(snapshot,{r ->
            if(token==generation) {
                number.text=r.deleted.toString()
                deleteValues[0].text=r.skipped.toString()
                deleteValues[1].text=r.errors.toString()
                deleteValues[2].text=r.unconfirmed.toString()
                if(r.deleted>previous.deleted) lines.addLast("DELETE +"+(r.deleted-previous.deleted))
                if(r.forbidden>previous.forbidden) lines.addLast("DENIED +"+(r.forbidden-previous.forbidden))
                if(r.changed>previous.changed) lines.addLast("CHANGED/MISSING +"+(r.changed-previous.changed))
                if(r.errors>previous.errors) lines.addLast("ERROR "+(r.code ?: "DELETE"))
                if(r.unconfirmed>previous.unconfirmed) lines.addLast("UNCONFIRMED +"+(r.unconfirmed-previous.unconfirmed))
                previous=r
                while(lines.size>4) lines.removeFirst()
                log.events(lines)
            }
        },{r ->
            if(token==generation) {
                scanStop=null
                showDeleteResult(r)
            }
        })
        if(scanStop==null) {page("[ ERROR ] BUSY","DELETE_RESULT");button("Назад",fixed=true){home()}}
    }
    private fun showDeleteResult(r:DeleteResult) {
        page("[ "+when(r.outcome){Outcome.DONE->"DONE";Outcome.STOPPED->"STOP";Outcome.FAILED->"ERROR"}+" ]","DELETE_RESULT")
        resultHero("Удалено",r.deleted.toString())
        val rowSize=if(resources.configuration.fontScale>=1.8f || resources.configuration.screenHeightDp<600) 20 else 24
        val skipped=statLine("Пропущено",r.skipped.toString(),rowSize)
        if(r.skipped>0 && r.forbidden+r.changed==r.skipped) {
            // Keep the existing row geometry; tap it for the exact breakdown.
            val row=skipped.parent as View
            row.isClickable=true;row.isFocusable=true
            row.contentDescription="Пропущено ${r.skipped}. Показать причины."
            skipped.text=r.skipped.toString()+"  >"
            row.setOnClickListener {
                showDialog("Причины пропусков",
                    "Отказ Telegram: ${r.forbidden}\nИзменены или отсутствуют: ${r.changed}\nУдаление для всех разрешает Telegram.",
                    "Закрыть",{},"Назад",{})
            }
        }
        statLine("Ошибки",r.errors.toString(),rowSize)
        statLine("Не подтверждено",r.unconfirmed.toString(),20)
        when(r.outcome) {
            Outcome.STOPPED -> label("Операция остановлена.",20)
            Outcome.FAILED -> label("Не удалось завершить операцию.",20)
            else -> Unit
        }
        r.code?.let {label(if(it=="DELETE_RATE_LIMIT") "Лимит Telegram. Повтори позже." else it,20)}
        button("На главный экран",primary=true,fixed=true){home(false)}
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(authStepBack?.invoke()==true) return
        if(scanStop!=null) {
            val stop=(0 until footer.childCount).map { footer.getChildAt(it) }.filterIsInstance<Button>().firstOrNull()
            if(stop!=null) stopping(stop) else scanStop?.cancel()
            return
        }
        if(activePage=="RESULT" || activePage=="DELETE_RESULT") {home(false);return}
        super.onBackPressed()
    }
    override fun onStop(){confirmation?.dismiss();confirmation=null;consent=null;stopTicker();animation?.setRunning(false);scanStop?.cancel();gateway?.stopForegroundWork();super.onStop()}
    override fun onRestart() { super.onRestart(); if(scanStop==null && state is TdApi.AuthorizationStateReady) home() }
    override fun onDestroy() { stopTicker();generation++;scanStop?.cancel(); gateway?.close(); super.onDestroy() }
}
