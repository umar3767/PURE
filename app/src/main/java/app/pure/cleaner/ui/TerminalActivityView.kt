package app.pure.cleaner.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.*

/** Activity indicator only, deliberately not a percentage. */
class TerminalActivityView(context:Context):View(context) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    init { contentDescription="Индикатор активности, не процент выполнения" }
    override fun onDraw(c:Canvas) {
        super.onDraw(c)
        val motion=ValueAnimator.areAnimatorsEnabled()
        val t=if(motion) SystemClock.uptimeMillis()/100L else 0L
        val n=32
        if(width<=0 || height<=0) return
        val step=width.toFloat()/n
        val gap=min(2f,step*0.25f)
        for(i in 0 until n) {
            val d=abs(i-(t%n).toInt())
            p.color=when { d==0 -> 0xffeeeeee.toInt();d<4 -> 0xff777777.toInt();else -> 0xff262626.toInt() }
            c.drawRect(i*step,0f,(i+1)*step-gap,height.toFloat(),p)
        }
        if(motion && isShown && windowVisibility==VISIBLE && isAttachedToWindow) postInvalidateDelayed(100)
    }
    override fun onWindowVisibilityChanged(visibility:Int) { super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE) invalidate() }
}
