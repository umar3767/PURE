package app.pure.cleaner.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import kotlin.math.*

/** Decorative only: no operation data, text, progress percentage or input. */
class PrecisionView(context: Context, private val paths: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curve = Path()
    private val density = resources.displayMetrics.density
    private val sphere = FloatArray(720 * 3)
    private val projected = FloatArray(720 * 3)
    private val bucketHead = IntArray(16)
    private val bucketNext = IntArray(720)
    private val xPath = Array(4) { DoubleArray(241) }
    private val sinY = DoubleArray(241)
    private val cosY = DoubleArray(241)
    private val born = SystemClock.uptimeMillis()
    private var running = true
    private var lastPhase = 0.0
    private var shown = false
    private val frame = Runnable { if (running && shown && isAttachedToWindow) invalidate() }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        for (i in 0 until 720) {
            val y = 1.0 - 2.0 * (i + .5) / 720
            val radius = sqrt(1 - y * y)
            val a = i * PI * (3 - sqrt(5.0))
            sphere[i * 3] = (radius * cos(a)).toFloat()
            sphere[i * 3 + 1] = y.toFloat()
            sphere[i * 3 + 2] = (radius * sin(a)).toFloat()
        }
        for (j in 0..240) {
            val a = j * 2 * PI / 240
            sinY[j] = sin(2 * a); cosY[j] = cos(2 * a)
            for (i in 0..3) xPath[i][j] = sin((if (i % 2 == 0) 3 else 2) * a + i * .52)
        }
    }

    fun setRunning(value: Boolean) {
        running = value
        removeCallbacks(frame)
        invalidate()
    }

    private fun gray(value: Int) = 0xff000000.toInt() or (value shl 16) or (value shl 8) or value

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        removeCallbacks(frame)
        if (width <= 0 || height <= 0) return
        val animate = running && ValueAnimator.areAnimatorsEnabled()
        val period = if (paths) 7200.0 else 9000.0
        val phase = when {
            !ValueAnimator.areAnimatorsEnabled() -> 0.0
            animate -> ((SystemClock.uptimeMillis() - born) % period.toLong()) / period
            else -> lastPhase
        }
        lastPhase = phase
        val t = phase * 2 * PI
        val diameter = if (paths) min(184 * density, min(width * .56f, (height - 8 * density).coerceAtLeast(0f)))
            else min(184 * density, min(width * .49f, (height - 4 * density).coerceAtLeast(0f)))
        if (diameter < 12 * density) return
        val cx = width / 2f
        val cy = if (paths && height > diameter * 1.5f) (height * .6f).coerceAtMost(height - diameter / 2)
            else height / 2f
        val r = diameter / 2
        if (paths) {
            // Four intersecting Lissajous trajectories, exactly the approved PATHS concept.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = .65f * density
            for (i in 0..3) {
                val angle = t + i * .36
                val ca = cos(angle); val sa = sin(angle)
                curve.rewind()
                for (j in 0..240) {
                    val x = cx + (r * .84 * xPath[i][j]).toFloat()
                    val y = cy + (r * .84 * (sinY[j] * ca + cosY[j] * sa)).toFloat()
                    if (j == 0) curve.moveTo(x, y) else curve.lineTo(x, y)
                }
                paint.color = gray(75 + i * 34)
                canvas.drawPath(curve, paint)
                val j = ((phase * 240 + i * 43).toInt()) % 240
                paint.style = Paint.Style.FILL
                paint.color = android.graphics.Color.WHITE
                canvas.drawCircle(cx + (r * .84 * xPath[i][j]).toFloat(),
                    cy + (r * .84 * (sinY[j] * ca + cosY[j] * sa)).toFloat(), 1.4f * density, paint)
                paint.style = Paint.Style.STROKE
            }
        } else {
            val a = t + .45; val b = .38 + .09 * sin(t)
            val ca = cos(a); val sa = sin(a); val cb = cos(b); val sb = sin(b)
            val breathing = 1 + .012 * sin(t)
            // Small screens use half the samples; preserve the distribution and no per-frame allocations.
            val stride = if (diameter / density < 100) 2 else 1
            bucketHead.fill(-1)
            for (i in 0 until 720 step stride) {
                val k = i * 3
                val x = sphere[k] * ca + sphere[k + 2] * sa
                val z = -sphere[k] * sa + sphere[k + 2] * ca
                val y = sphere[k + 1] * cb - z * sb
                val depth = sphere[k + 1] * sb + z * cb
                val p = 3.7 / (4 - depth)
                projected[k] = (cx + x * r * p * breathing).toFloat()
                projected[k + 1] = (cy + y * r * p * breathing).toFloat()
                projected[k + 2] = depth.toFloat()
                val bucket = ((depth + 1) * 8).toInt().coerceIn(0, 15)
                bucketNext[i] = bucketHead[bucket]
                bucketHead[bucket] = i
            }
            paint.style = Paint.Style.FILL
            // O(points + buckets) instead of scanning 720 points sixteen times.
            for (bucket in 0..15) {
                var i = bucketHead[bucket]
                while (i >= 0) {
                    val k = i * 3; val z = projected[k + 2]
                    paint.color = gray((55 + (z + 1) * 99).toInt().coerceIn(0, 255))
                    val radius = max(.35f * density, (.43f + (z + 1) * .37f) * diameter / 160)
                    canvas.drawCircle(projected[k], projected[k + 1], radius, paint)
                    i = bucketNext[i]
                }
            }
        }
        if (animate && shown && isAttachedToWindow && windowVisibility == VISIBLE) postDelayed(frame, 33)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        removeCallbacks(frame)
        if (isVisible) invalidate()
    }

    override fun onDetachedFromWindow() { removeCallbacks(frame); shown = false; super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        removeCallbacks(frame)
        if (visibility == VISIBLE) invalidate()
    }
}
