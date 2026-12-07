package com.chanukah.light30

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.sin
import java.util.Random

/** Night-sky background: deep blue gradient with softly twinkling stars. */
class SkyView(context: Context) : View(context) {

    private val bg = Paint()
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Remote.color(context, "star", "#FFFFFF") }

    private var sx = FloatArray(0)
    private var sy = FloatArray(0)
    private var sr = FloatArray(0)
    private var sp = FloatArray(0)
    private var ss = FloatArray(0)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bg.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(Remote.color(context, "skyTop", "#050818"), Remote.color(context, "skyMid", "#101A40"), Remote.color(context, "skyBottom", "#2B1B33")),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        val n = 70
        val rnd = Random(7)
        sx = FloatArray(n) { rnd.nextFloat() * w }
        sy = FloatArray(n) { rnd.nextFloat() * h * 0.72f }
        sr = FloatArray(n) { (0.6f + rnd.nextFloat() * 1.4f) * resources.displayMetrics.density }
        sp = FloatArray(n) { rnd.nextFloat() * 6.28f }
        ss = FloatArray(n) { 0.0005f + rnd.nextFloat() * 0.0015f }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val t = SystemClock.uptimeMillis().toFloat()
        for (i in sx.indices) {
            val a = 50 + (150 * (0.5f + 0.5f * sin(t * ss[i] + sp[i]))).toInt()
            starPaint.alpha = a.coerceIn(0, 255)
            canvas.drawCircle(sx[i], sy[i], sr[i], starPaint)
        }
        postInvalidateDelayed(90)
    }
}
