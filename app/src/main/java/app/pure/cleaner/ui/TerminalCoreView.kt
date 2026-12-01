package app.pure.cleaner.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.*

/** Perspective wireframe, no textures, timers or GPU dependencies. */
object CoreGeometry {
    private val vertices = Array(8) { i -> doubleArrayOf(if((i and 1)==0) -1.0 else 1.0,if((i and 2)==0) -1.0 else 1.0,if((i and 4)==0) -1.0 else 1.0) }
    val edges = (0..7).flatMap { a -> listOf(1,2,4).map { a xor it }.filter { it>a }.map { a to it } }
    fun project(t:Double):Array<DoubleArray> {
        val a=t*0.48; val b=t*0.31+0.42
        return vertices.map { v ->
            val x=v[0]*cos(a)+v[2]*sin(a)
            val z=-v[0]*sin(a)+v[2]*cos(a)
            val y=v[1]*cos(b)-z*sin(b)
            val depth=v[1]*sin(b)+z*cos(b)
            val scale=3.8/(4.5-depth)
            doubleArrayOf(x*scale,y*scale,depth)
        }.toTypedArray()
    }
}
class TerminalCoreView(context:Context):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val born=SystemClock.uptimeMillis()
    private val visibleRect=android.graphics.Rect()
    init { importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        val motion=ValueAnimator.areAnimatorsEnabled()
        val t=if(motion) (SystemClock.uptimeMillis()-born)/1000.0 else 0.0
        val cx=width/2f;val cy=height/2f
        val unit=min(width,height)*0.235f
        paint.style=Paint.Style.STROKE
        paint.strokeWidth=1f
        paint.color=0xff202020.toInt()
        canvas.drawCircle(cx,cy,unit*1.7f,paint)
        canvas.drawCircle(cx,cy,unit*2.02f,paint)
        for(i in 0 until 48) {
            val a=i*PI/24;val r=unit*2.02f;val d=if(i%4==0) 7f else 3f
            canvas.drawLine(cx+(cos(a)*(r-d)).toFloat(),cy+(sin(a)*(r-d)).toFloat(),cx+(cos(a)*r).toFloat(),cy+(sin(a)*r).toFloat(),paint)
        }
        val p=CoreGeometry.project(t)
        for((a,b) in CoreGeometry.edges.sortedBy { p[it.first][2]+p[it.second][2] }) {
            val v=p[a]; val w=p[b]
            val shade=((v[2]+w[2]+3.5)*29+65).toInt().coerceIn(65,245)
            paint.color=Color.rgb(shade,shade,shade)
            paint.strokeWidth=1.5f
            canvas.drawLine(cx+v[0].toFloat()*unit,cy+v[1].toFloat()*unit,cx+w[0].toFloat()*unit,cy+w[1].toFloat()*unit,paint)
        }
        paint.style=Paint.Style.FILL
        paint.color=Color.WHITE
        for(v in p) canvas.drawCircle(cx+v[0].toFloat()*unit,cy+v[1].toFloat()*unit,2.2f,paint)
        if(motion && isShown && windowVisibility==VISIBLE && isAttachedToWindow && getLocalVisibleRect(visibleRect)) postInvalidateDelayed(33)
    }
    override fun onVisibilityAggregated(isVisible:Boolean) { super.onVisibilityAggregated(isVisible); if(isVisible) invalidate() }
    override fun onWindowVisibilityChanged(visibility:Int) { super.onWindowVisibilityChanged(visibility); if(visibility==VISIBLE) invalidate() }
}
