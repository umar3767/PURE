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
import app.pure.cleaner.ui.TerminalPresentation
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
    private val border = 0xff333333.toInt()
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
        val logo = textView(if(section=="HOME" || section=="AUTH") "PURE_" else message,if(section=="HOME") 32 else 16,Color.WHITE)
        header.addView(logo, LinearLayout.LayoutParams(0,-2,1f))

        shell.addView(header,params(bottom=4))
        shell.addView(View(this).apply { setBackgroundColor(Color.WHITE) },LinearLayout.LayoutParams(-1,dp(1)))
        root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(8),0,dp(8)) }
        shell.addView(root,LinearLayout.LayoutParams(-1,0,1f))
        footer=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        shell.addView(footer,params())
        setContentView(shell)
        shell.requestApplyInsets()
        status=if(section=="HOME" || section=="AUTH") label(message,16) else logo
    }
    private fun textView(value:String,size:Int,color:Int=Color.WHITE,bold:Boolean=false)=TextView(this).apply {
        text=value; textSize=size.toFloat(); setTextColor(color)
        typeface=if(bold) Typeface.create(mono(),Typeface.BOLD) else mono()
        includeFontPadding=false; setLineSpacing(0f,1f)
        setTextIsSelectable(false)
    }
    private fun label(text:String,size:Int=16,color:Int=Color.WHITE):TextView =
        textView(text,size,color).also { root.addView(it,params(bottom=4)) }
    private fun caption(text:String)=label(text,12,muted)
    private fun input(hint:String,type:Int,secret:Boolean=false):EditText=EditText(this).apply {
        this.hint=hint; inputType=type; setTextColor(Color.WHITE); setHintTextColor(muted)
        typeface=mono(); isSingleLine=true; textSize=16f
        background=outline(); setPadding(dp(12),dp(14),dp(12),dp(14)); minHeight=dp(52)
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        setSaveEnabled(false)
        root.addView(this,params(bottom=10))
    }
    private fun button(text:String,primary:Boolean=false,fixed:Boolean=false,action:(Button)->Unit):Button=Button(this).apply {
        this.text=text; isAllCaps=false; typeface=mono(); textSize=16f
        minHeight=dp(48); minimumHeight=dp(48); minWidth=0; minimumWidth=0
        setPadding(dp(8),dp(8),dp(8),dp(8)); gravity=Gravity.CENTER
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
    private fun setup() {
        page("[ AUTH ] Подключение", "AUTH")

        val id = input("API ID", InputType.TYPE_CLASS_NUMBER)
        val hash = input("API hash", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, true)
        button("Подключить",primary=true,fixed=true) {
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
        button("Продолжить",primary=true,fixed=true) { b ->
            val value = field.text.toString()
            if (value.isBlank()) return@button
            b.isEnabled = false
            field.text.clear()
            hideKeyboard()
            gateway?.auth(query(value)) { if (g == generation) b.isEnabled = true }
        }
    }
    private var consent: DeleteConsent? = null
    private var confirmation: AlertDialog? = null
    private fun home(restore:Boolean=true) {
        consent=null
        page("", "HOME")
        status.visibility=View.GONE
        root.addView(app.pure.cleaner.ui.PrecisionView(this),LinearLayout.LayoutParams(-1,0,1f))
        val full=button("Полная проверка",fixed=true) {}
        val quick=button("Быстрая проверка",fixed=true) {}
        full.isEnabled=false;quick.isEnabled=false
        val token=generation
        gateway?.homeState { info ->
            if(token!=generation) return@homeState
            if(info==null) {
                status.visibility=View.VISIBLE; status.text="[ ERROR ] STORE_OR_SESSION"
                full.isEnabled=true;full.setOnClickListener {home()};return@homeState
            }
            if(restore && (info.consent.candidates.isNotEmpty() || info.preview.pending!=null || info.uncertain>0)) {
                scanResult(if(info.preview.pending!=null) ScanResult(Outcome.STOPPED,info.preview.pending.counts) else info.result ?: ScanResult(Outcome.STOPPED,Counts()),info)
                return@homeState
            }
            full.isEnabled=true;quick.isEnabled=info.preview.success!=null
            fun launch(mode:ScanMode) {
                if(info.preview.pending?.mode==mode) {
                    showDialog("Продолжить проверку?","Есть незавершённая проверка.","Продолжить",{preview(mode,true)},"Начать заново",{preview(mode,false)})
                } else preview(mode,false)
            }
            full.setOnClickListener {launch(ScanMode.FULL)}
            quick.setOnClickListener {launch(ScanMode.QUICK)}
        }
    }
    private fun showDialog(title:String,message:String,positive:String,yes:()->Unit,negative:String="Отмена",no:()->Unit={}) {
        confirmation?.dismiss()
        val token=generation
        confirmation=AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton(negative){_,_->if(token==generation) no()}
            .setPositiveButton(positive){_,_->if(token==generation) yes()}.create()
        confirmation!!.setOnShowListener {
            val dialog=confirmation ?: return@setOnShowListener
            fun font(v:View) { if(v is TextView) v.typeface=mono();if(v is android.view.ViewGroup) for(i in 0 until v.childCount) font(v.getChildAt(i)) }
            dialog.window?.decorView?.let(::font)
        }
        confirmation!!.show()
    }
    private fun progress(title:String):Pair<TextView,TextView> {
        page(title,"SCAN")
        val frame=FrameLayout(this)
        frame.addView(app.pure.cleaner.ui.PrecisionView(this,true),FrameLayout.LayoutParams(-1,-1))
        val number=textView("Проверено\n0",32).apply {
            gravity=Gravity.CENTER;setBackgroundColor(0xf5000000.toInt());setPadding(dp(8),dp(8),dp(8),dp(8))
        }
        frame.addView(number,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER))
        root.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
        val details=label("",16)
        val began=SystemClock.elapsedRealtime()
        val token=generation
        val task=object:Runnable {
            override fun run() {
                if(token!=generation) return
                status.text=title+"  "+TerminalPresentation.elapsed(SystemClock.elapsedRealtime()-began)
                status.postDelayed(this,1000)
            }
        }
        tickerTask=task;tickerView=status;status.post(task)
        return number to details
    }
    private fun preview(mode:ScanMode,resume:Boolean) {
        hideKeyboard();consent=null
        val (number,details)=progress(if(mode==ScanMode.FULL) "FULL_SCAN" else "QUICK_SCAN")
        val token=generation
        val log=label("",16)
        val lines=ArrayDeque<String>()
        var previousMatches:Long?=null
        log.maxLines=5
        log.ellipsize=android.text.TextUtils.TruncateAt.END
        log.visibility=if(resources.configuration.screenHeightDp<600 || resources.configuration.fontScale>1.3f) View.GONE else View.VISIBLE
        button("Остановить",fixed=true) { it.isEnabled=false;stopTicker();scanStop?.cancel();status.text="STOPPING" }
        scanStop=gateway?.startScan(mode,resume,{ e ->
            if(token!=generation) return@startScan
            number.text="Проверено\n"+e.counts.checked
            details.text="Найдено "+e.counts.matched
            val line=when(e.operation) {
                "LIST" -> "0x01 SESSION_OK"
                "CHAT" -> "0x02 CHAT_OPEN"
                "PAGE" -> "0x03 READ "+e.counts.checked
                "CHAT_DONE" -> "0x04 CHAT_DONE"
                "CHAT_ERROR","HISTORY_RETRY" -> "WARN "+(e.code ?: "READ_ERROR")
                else -> null
            }
            if(line!=null) lines.addLast(line)
            previousMatches?.let { if(e.counts.matched>it) lines.addLast("0x05 MATCH +"+(e.counts.matched-it)) }
            previousMatches=e.counts.matched
            while(lines.size>4) lines.removeFirst()
            log.text=lines.joinToString("\n")+"\n> _"
            log.visibility=if(resources.configuration.screenHeightDp<600 || resources.configuration.fontScale>1.3f) View.GONE else View.VISIBLE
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
        label("Найдено "+(info?.consent?.candidates?.size ?: 0),32)
        label("Проверено "+result.counts.checked+"   Чатов "+result.counts.chats+"\nОшибки "+result.counts.errors,16)
        if(info==null) label("STORE_ERROR",16)
        else if(info.uncertain>0) label("Не подтверждено "+info.uncertain,16)
        result.code?.let { label(it,16) }
        button("Удалить найденное",primary=true,fixed=true){confirmDelete()}.isEnabled=info!=null && info.consent.candidates.isNotEmpty() && result.code !in setOf("STORE_ERROR","INTERNAL","QUEUE_LIMIT")
        button("Назад",fixed=true){home(false)}
    }
    private fun confirmDelete() {
        val snapshot=consent ?: return
        if(snapshot.candidates.isEmpty()) return
        showDialog("Удалить найденное?","Удалить "+snapshot.candidates.size+" найденных сообщений для всех? Это необратимо, фильтр может ошибаться.","Удалить",{delete(snapshot)})
    }
    private fun delete(snapshot:DeleteConsent) {
        consent=null
        val (number,details)=progress("DELETE")
        activePage="DELETE_PROGRESS"
        number.text="Удалено\n0"
        val token=generation
        val log=label("",16)
        log.maxLines=5;log.ellipsize=android.text.TextUtils.TruncateAt.END
        log.visibility=if(resources.configuration.screenHeightDp<600 || resources.configuration.fontScale>1.3f) View.GONE else View.VISIBLE
        val lines=ArrayDeque<String>()
        var previous=DeleteResult(Outcome.DONE)
        button("Остановить",fixed=true) {it.isEnabled=false;stopTicker();scanStop?.cancel();status.text="STOPPING"}
        scanStop=gateway?.startDelete(snapshot,{r ->
            if(token==generation) {
                number.text="Удалено\n"+r.deleted
                details.text="Пропущено "+r.skipped+"   Ошибки "+r.errors+"\nНе подтверждено "+r.unconfirmed
                if(r.deleted>previous.deleted) lines.addLast("DELETE +"+(r.deleted-previous.deleted))
                if(r.skipped>previous.skipped) lines.addLast("SKIP +"+(r.skipped-previous.skipped))
                if(r.errors>previous.errors) lines.addLast("ERROR "+(r.code ?: "DELETE"))
                if(r.unconfirmed>previous.unconfirmed) lines.addLast("UNCONFIRMED +"+(r.unconfirmed-previous.unconfirmed))
                previous=r
                while(lines.size>4) lines.removeFirst()
                log.text=lines.joinToString("\n")+"\n> _"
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
        label("Удалено "+r.deleted,32)
        label("Пропущено "+r.skipped+"   Ошибки "+r.errors+"\nНе подтверждено "+r.unconfirmed,16)
        r.code?.let {label(it,16)}
        button("На главный экран",primary=true,fixed=true){home(false)}
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(scanStop!=null) {
            scanStop?.cancel()
            return
        }
        if(activePage=="RESULT" || activePage=="DELETE_RESULT") {home(false);return}
        super.onBackPressed()
    }
    override fun onStop(){confirmation?.dismiss();confirmation=null;consent=null;stopTicker();scanStop?.cancel();gateway?.stopForegroundWork();super.onStop()}
    override fun onRestart() { super.onRestart(); if(scanStop==null && state is TdApi.AuthorizationStateReady) home() }
    override fun onDestroy() { stopTicker();generation++;scanStop?.cancel(); gateway?.close(); super.onDestroy() }
}
