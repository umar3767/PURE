package app.pure.cleaner.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import app.pure.cleaner.R
import kotlin.math.*

/** Precomputed Fibonacci sphere / deterministic decorative binary columns. No network data. */
class PrecisionView(context:Context, private val matrix:Boolean=false):View(context) {
    private val paint=Paint()
    private val points=FloatArray(900*3)
    private val zero=charArrayOf('0'); private val one=charArrayOf('1')
    private val born=SystemClock.uptimeMillis()
    private val frame=Runnable { invalidate() }
    private var visible=false
    init {
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        paint.typeface=resources.getFont(R.font.terminus)
        for(i in 0 until 900) {
            val y=1.0-2.0*(i+0.5)/900; val radius=sqrt(1-y*y); val angle=i*PI*(3-sqrt(5.0))
            points[i*3]=(cos(angle)*radius).toFloat(); points[i*3+1]=y.toFloat();points[i*3+2]=(sin(angle)*radius).toFloat()
        }
    }
    override fun onDraw(c:Canvas) {
        val motion=ValueAnimator.areAnimatorsEnabled()
        val t=if(motion) (SystemClock.uptimeMillis()-born)/1000.0 else 0.0
        paint.style=Paint.Style.FILL
        if(matrix) {
            val cell=16*resources.displayMetrics.scaledDensity
            paint.textSize=cell
            val cols=(width/(cell*0.6f)).toInt(); val rows=(height/cell).toInt()+2
            for(col in 0 until cols) {
                val travel=(t*(10+col%7)*resources.displayMetrics.density).toFloat()
                for(row in 0 until rows) {
                    val shade=if((row+col*3)%13==0) 210 else 30+(row*17+col*23)%85
                    paint.color=Color.rgb(shade,shade,shade)
                    val y=(row*cell+travel)%(height+cell)
                    c.drawText(if((row*7+col*11)%3==0) one else zero,0,1,col*cell*0.6f,y,paint)
                }
            }
        } else {
            val a=t*0.18;val b=t*0.11+0.4; val ca=cos(a);val sa=sin(a);val cb=cos(b);val sb=sin(b)
            val scale=min(width,height)*0.36*(1+0.025*sin(t*0.7))
            for(i in 0 until 900) {
                val x=points[i*3]*ca+points[i*3+2]*sa;val z=-points[i*3]*sa+points[i*3+2]*ca
                val y=points[i*3+1]*cb-z*sb;val depth=points[i*3+1]*sb+z*cb
                val perspective=3.8/(4.2-depth);val shade=(80+175*(depth+1)/2).toInt().coerceIn(0,255)
                paint.color=Color.rgb(shade,shade,shade)
                c.drawCircle((width/2+x*scale*perspective).toFloat(),(height/2+y*scale*perspective).toFloat(),((0.6+(depth+1)*0.4)*resources.displayMetrics.density).toFloat(),paint)
            }
        }
        paint.color=0xff666666.toInt();paint.strokeWidth=resources.displayMetrics.density
        val edge=12*resources.displayMetrics.density
        for(x in floatArrayOf(1f,width-1f)) for(y in floatArrayOf(1f,height-1f)) {
            c.drawLine(x,y,x+if(x<2) edge else -edge,y,paint)
            c.drawLine(x,y,x,y+if(y<2) edge else -edge,paint)
        }
        removeCallbacks(frame)
        if(motion && visible && isAttachedToWindow && windowVisibility==VISIBLE) postDelayed(frame,33)
    }
    override fun onVisibilityAggregated(isVisible:Boolean) { super.onVisibilityAggregated(isVisible);visible=isVisible;removeCallbacks(frame);if(isVisible) invalidate() }
    override fun onDetachedFromWindow() { removeCallbacks(frame);super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility:Int) { super.onWindowVisibilityChanged(visibility);removeCallbacks(frame);if(visibility==VISIBLE) invalidate() }
}
