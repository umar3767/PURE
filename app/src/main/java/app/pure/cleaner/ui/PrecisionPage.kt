package app.pure.cleaner.ui

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal fun Context.dp(n: Int): Int = (n * resources.displayMetrics.density + .5f).toInt()
internal fun Context.sp(n: Int): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, n.toFloat(), resources.displayMetrics)
internal fun Context.column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun Context.line(): View = View(this).apply { setBackgroundColor(0xff4b4b4b.toInt()) }
internal fun LinearLayout.addLine(top: Int = 0, bottom: Int = 0) {
    addView(context.line(), LinearLayout.LayoutParams(-1, context.dp(1)).apply {
        topMargin = context.dp(top); bottomMargin = context.dp(bottom)
    })
}

/** Slots never overlap: header, independent graphic/hero, data and actions.
 *  Measurements use the actual available safe area, not screen height estimates. */
internal class PrecisionPage(
    context: Context,
    private val mode: String,
    val header: LinearLayout,
    val feature: LinearLayout,
    val body: LinearLayout,
    val actions: LinearLayout
) : ViewGroup(context) {
    var logs: PrecisionLog? = null
    var onAvailableHeight: ((Int, Boolean) -> Unit)? = null
    private val slots = arrayOf(header, feature, body, actions)
    private val xs = IntArray(4); private val ys = IntArray(4)
    private val ws = IntArray(4); private val hs = IntArray(4)
    private var lastAvailable = -1
    private var lastWide = false
    init {
        defaultFocusHighlightEnabled = false
        for (slot in slots) addView(slot)
    }
    private fun d(n: Int) = context.dp(n)
    private fun measureSlot(i: Int, w: Int, exactHeight: Int? = null) {
        ws[i] = w.coerceAtLeast(0)
        slots[i].measure(MeasureSpec.makeMeasureSpec(ws[i], MeasureSpec.EXACTLY),
            if (exactHeight != null) MeasureSpec.makeMeasureSpec(exactHeight.coerceAtLeast(0), MeasureSpec.EXACTLY)
            else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        hs[i] = slots[i].measuredHeight
    }
    private fun at(i: Int, x: Int, y: Int) { xs[i] = x; ys[i] = y }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val aw = (w - paddingLeft - paddingRight).coerceAtLeast(0)
        val ah = (h - paddingTop - paddingBottom).coerceAtLeast(0)
        val fs = resources.configuration.fontScale
        val wide = aw >= d(520) && aw > ah && (mode == "HOME" || mode == "SCAN" || mode == "RESULT" || mode == "DELETE_RESULT")
        if (lastAvailable != ah || lastWide != wide) {
            lastAvailable = ah; lastWide = wide
            onAvailableHeight?.let { callback -> post { if (isAttachedToWindow) callback(ah, wide) } }
        }
        val logCount = if (wide || fs > 1.3f) 0 else if (ah >= d(676)) 3 else if (ah >= d(566) && fs <= 1f) 1 else 0
        logs?.capacity(logCount)
        val margin = d(if (aw < d(360) || wide) 24 else 32)
        val left = paddingLeft
        val top = paddingTop
        val bottom = top + ah
        val compact = ah < d(560) || fs >= 1.8f
        if (wide) {
            val gap = d(24)
            val total = min(aw - margin * 2, d(720)).coerceAtLeast(0)
            val colL = (total - gap).coerceAtLeast(0) * 48 / 100
            val colR = (total - gap - colL).coerceAtLeast(0)
            val x = left + (aw - total) / 2; val r = x + colL + gap
            measureSlot(0, colL); measureSlot(2, colR); measureSlot(3, colR)
            if (mode == "HOME") {
                val gh = minOf(d(150), (colL * .49f).toInt() + d(4), (ah - hs[0] - d(8)).coerceAtLeast(0))
                measureSlot(1, colL, gh)
                val y = top + ((ah - hs[0] - hs[1] - d(8)) / 2).coerceAtLeast(0)
                at(0, x, y); at(1, x, y + hs[0] + d(8)); at(2, r, top)
                at(3, r, top + ((ah - hs[3]) / 2).coerceAtLeast(0))
            } else if (mode == "SCAN") {
                val gy = top + hs[0] + d(8)
                measureSlot(1, colL, (bottom - gy).coerceAtLeast(0))
                at(0, x, top); at(1, x, gy)
                val fy = max(top, bottom - hs[3])
                at(2, r, top + ((fy - top - hs[2] - d(8)) / 2).coerceAtLeast(0))
                at(3, r, fy)
            } else {
                measureSlot(1, colL)
                at(0, x, top); at(1, x, top + hs[0] + ((ah - hs[0] - hs[1]) / 2).coerceAtLeast(0))
                val fy = max(top, bottom - hs[3]); at(3, r, fy)
                at(2, r, top + ((fy - top - hs[2] - d(8)) / 2).coerceAtLeast(0))
            }
            return
        }
        val cw = min(d(360), (aw - margin * 2).coerceAtLeast(0))
        val x = left + (aw - cw) / 2
        measureSlot(0, cw); measureSlot(2, cw); measureSlot(3, cw)
        when (mode) {
            "HOME" -> {
                var g1 = d(if (compact) 12 else 36); var g2 = d(if (compact) 20 else 48)
                val free = ah - hs[0] - hs[2] - hs[3]
                if (free < g1 + g2 + d(16)) { g1 = d(4); g2 = d(8) }
                val graph = minOf(d(if (compact) 144 else 184) + d(4),
                    (cw * .49f).toInt() + d(4), (free - g1 - g2).coerceAtLeast(0))
                measureSlot(1, cw, graph)
                if (graph < d(16)) { g1 = 0; g2 = d(8) }
                val total = hs.sum() + g1 + g2
                val y = top + ((ah - total) / 2 - d(6)).coerceAtLeast(0)
                at(0, x, y); at(1, x, y + hs[0] + g1); at(2, x, y + hs[0] + g1 + graph)
                at(3, x, y + hs[0] + g1 + graph + hs[2] + g2)
            }
            "SCAN" -> {
                val footerGap = d(if (compact) 8 else 24)
                val fy = max(top, bottom - hs[3])
                val bodyY = max(top + hs[0], fy - hs[2] - footerGap)
                val graphY = top + hs[0]
                measureSlot(1, cw, (bodyY - graphY).coerceAtLeast(0))
                at(0, x, top); at(1, x, graphY); at(2, x, bodyY); at(3, x, fy)
            }
            "RESULT", "DELETE_RESULT" -> {
                measureSlot(1, cw)
                val fy = max(top, bottom - hs[3])
                val gap = d(if (compact) 8 else 24)
                val block = hs[1] + gap + hs[2]
                val y = top + hs[0] + ((fy - top - hs[0] - block) / 2 - d(8)).coerceAtLeast(0)
                at(0, x, top); at(1, x, y); at(2, x, y + hs[1] + gap); at(3, x, fy)
            }
            else -> {
                measureSlot(1, cw, 0)
                val gap = d(if (compact) 8 else 12)
                val total = hs[0] + hs[2] + hs[3] + (if (hs[2] > 0) gap else 0) + (if (hs[3] > 0) gap else 0)
                val y = top + ((ah - total) / 2 - d(4)).coerceAtLeast(0)
                at(0, x, y); at(1, x, y + hs[0]); at(2, x, y + hs[0] + if (hs[2] > 0) gap else 0)
                at(3, x, ys[2] + hs[2] + if (hs[3] > 0) gap else 0)
            }
        }
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in slots.indices) slots[i].layout(xs[i], ys[i], xs[i] + ws[i], ys[i] + hs[i])
    }
}

/** Keep whole numeric values and use approved size steps, retaining system font scaling. */
internal class PrecisionNumber(context: Context, private val sizes: IntArray) : TextView(context) {
    private val probe = android.text.TextPaint()
    var maxSp: Int = sizes.first()
    init { gravity = Gravity.CENTER; includeFontPadding = false; breakStrategy = android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE; hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
        probe.set(paint)
        val chosen = sizes.firstOrNull { s -> probe.textSize = context.sp(s); s <= maxSp && probe.measureText(text.toString()) <= available } ?: sizes.last()
        val px = context.sp(chosen)
        if (abs(textSize - px) > .1f) setTextSize(TypedValue.COMPLEX_UNIT_SP, chosen.toFloat())
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

internal class PrecisionLog(context: Context) : LinearLayout(context) {
    private val text = TextView(context).apply {
        typeface = resources.getFont(app.pure.cleaner.R.font.terminus)
        textSize = 20f; setTextColor(0xffaaaaaa.toInt()); includeFontPadding = false
        ellipsize = android.text.TextUtils.TruncateAt.END
        setLineSpacing(context.dp(4).toFloat(), 1f)
    }
    private var lines: List<String> = emptyList()
    private var count = -1
    init { orientation = VERTICAL; addLine(12, 8); addView(text, LayoutParams(-1, -2)); capacity(0) }
    fun events(value: Collection<String>) { lines = value.toList().takeLast(4); render() }
    fun capacity(value: Int) {
        if (value == count) return
        count = value
        visibility = if (value == 0) GONE else VISIBLE
        if (value > 0) { text.setLines(value); render() }
    }
    private fun render() { text.text = lines.takeLast(count.coerceAtLeast(0)).joinToString("\n") }
}

/** Stack header/metrics when their actual Terminus widths require it. */
internal class PrecisionHeader(context: Context, private val first: TextView, private val second: TextView) : LinearLayout(context) {
    private var previousStack: Boolean? = null
    init { gravity = Gravity.CENTER_VERTICAL; addView(first); addView(second); second.gravity = Gravity.END }
    override fun onMeasure(w: Int, h: Int) {
        val available = MeasureSpec.getSize(w)
        val stack = first.paint.measureText(first.text.toString()) + second.paint.measureText(second.text.toString()) + context.dp(8) > available
        if (previousStack != stack) {
            previousStack = stack
            orientation = if (stack) VERTICAL else HORIZONTAL
            if (stack) {
                first.layoutParams = LayoutParams(-1, -2)
                second.layoutParams = LayoutParams(-1, -2)
            } else {
                first.layoutParams = LayoutParams(0, -2, 1f)
                second.layoutParams = LayoutParams(-2, -2)
            }
        }
        super.onMeasure(w, h)
    }
}

internal class PrecisionMetrics(context: Context,
    private val a: LinearLayout, private val b: LinearLayout,
    private val an: PrecisionNumber, private val bn: PrecisionNumber
) : LinearLayout(context) {
    private val divider = context.line()
    private val probe = android.text.TextPaint()
    private val sizeSteps = intArrayOf(48,40,32,24)
    private var previousStack: Boolean? = null
    init { addView(a); addView(divider); addView(b); gravity = Gravity.CENTER }
    override fun onMeasure(w: Int, h: Int) {
        val available = MeasureSpec.getSize(w)
        probe.set(an.paint)
        probe.textSize = context.sp(24)
        val need = max(probe.measureText(an.text.toString()), probe.measureText(bn.text.toString()))
        val stack = resources.configuration.fontScale >= 1.8f || need > available / 2 - context.dp(16)
        val limit = if (stack) available else (available - context.dp(17)) / 2
        val wide = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val ceiling = if (stack || wide) 32 else 48
        val shared = sizeSteps.firstOrNull {
            probe.textSize = context.sp(it)
            it <= ceiling && max(probe.measureText(an.text.toString()), probe.measureText(bn.text.toString())) <= limit
        } ?: 24
        an.maxSp = shared; bn.maxSp = shared
        if (previousStack != stack) {
            previousStack = stack
            orientation = if (stack) VERTICAL else HORIZONTAL
            if (stack) {
                a.layoutParams = LayoutParams(-1, -2); divider.layoutParams = LayoutParams(-1, context.dp(1)).apply { topMargin = context.dp(4); bottomMargin = context.dp(4) }
                b.layoutParams = LayoutParams(-1, -2)
            } else {
                a.layoutParams = LayoutParams(0, -2, 1f).apply { rightMargin = context.dp(8) }
                divider.layoutParams = LayoutParams(context.dp(1), -1)
                b.layoutParams = LayoutParams(0, -2, 1f).apply { leftMargin = context.dp(8) }
            }
        }
        super.onMeasure(w, h)
    }
}

internal class PrecisionActions(context: Context, private val equal: Boolean) : LinearLayout(context) {
    init { orientation = VERTICAL }
    override fun onMeasure(w: Int, h: Int) {
        if (equal && childCount == 2) {
            for (i in 0..1) getChildAt(i).layoutParams.height = -2
            super.onMeasure(w, h)
            val tall = max(getChildAt(0).measuredHeight, getChildAt(1).measuredHeight)
            for (i in 0..1) getChildAt(i).layoutParams.height = tall
        }
        super.onMeasure(w, h)
    }
}
