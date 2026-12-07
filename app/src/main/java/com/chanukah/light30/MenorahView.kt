package com.chanukah.light30

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/**
 * A chanukiah drawn with Canvas. [candles] is tonight's number of candles (1..8) plus the shamash.
 * [progress] (0..1) makes every candle burn down over the 30 minutes.
 */
class MenorahView(context: Context) : View(context) {

    var candles: Int = 8
        set(value) { field = value.coerceIn(1, 8); invalidate() }

    var progress: Float = 0f

    /** uptime when lighting began, or -1 when nothing is lit. */
    private var igniteAt = -1L

    fun ignite() { igniteAt = SystemClock.uptimeMillis() }
    fun igniteInstantly() { igniteAt = SystemClock.uptimeMillis() - 20_000L }
    fun extinguish() { igniteAt = -1L }

    private val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val candlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6EBD3") }
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 255, 255) }
    private val wickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3A2A1A")
        strokeCap = Paint.Cap.ROUND
    }
    private val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Remote.color(context, "flameOuter", "#FF8A1C") }
    private val mid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Remote.color(context, "flameMid", "#FFD25A") }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFFBE8") }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(Color.argb(120, 255, 183, 77), Color.argb(45, 255, 140, 26), Color.argb(0, 255, 140, 26)),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    private val path = Path()
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(Remote.color(context, "metalDark", "#B8862B"), Remote.color(context, "metalLight", "#F7D77B"), Remote.color(context, "metalDark", "#B8862B")),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        metalPaint.shader = shader
        armPaint.shader = shader
    }

    private fun intensity(order: Int, now: Long): Float {
        if (igniteAt < 0) return 0f
        return ((now - igniteAt - order * 320L) / 450f).coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w / 8.8f, h / 6.9f) // headroom so the tallest flame never touches the top edge
        val cx = w / 2f
        val baseY = h - s * 0.12f
        val barY = baseY - s * 1.9f
        val shamashY = barY - s * 1.15f
        val now = SystemClock.uptimeMillis()

        armPaint.strokeWidth = s * 0.15f
        val xs = FloatArray(9) { cx + (it - 4) * s }

        // ---- metal body -------------------------------------------------
        rect.set(cx - 1.5f * s, baseY - 0.4f * s, cx + 1.5f * s, baseY)
        canvas.drawRoundRect(rect, 0.2f * s, 0.2f * s, metalPaint)
        canvas.drawCircle(cx, baseY - 0.72f * s, 0.32f * s, metalPaint)
        rect.set(cx - 0.12f * s, shamashY, cx + 0.12f * s, baseY - 0.4f * s)
        canvas.drawRect(rect, metalPaint)

        path.reset()
        path.moveTo(xs[0], barY + 0.1f * s)
        path.quadTo(xs[0], barY + 1.3f * s, cx, barY + 1.3f * s)
        path.quadTo(xs[8], barY + 1.3f * s, xs[8], barY + 0.1f * s)
        canvas.drawPath(path, armPaint)

        rect.set(xs[0] - 0.35f * s, barY, xs[8] + 0.35f * s, barY + 0.2f * s)
        canvas.drawRoundRect(rect, 0.1f * s, 0.1f * s, metalPaint)

        // cups for all nine positions
        for (i in 0..8) {
            val cupY = if (i == 4) shamashY else barY
            rect.set(xs[i] - 0.24f * s, cupY - 0.24f * s, xs[i] + 0.24f * s, cupY + 0.02f * s)
            canvas.drawRoundRect(rect, 0.06f * s, 0.06f * s, metalPaint)
        }

        // ---- candles ----------------------------------------------------
        val burn = 1f - 0.45f * progress.coerceIn(0f, 1f)
        val candleH = s * 2.0f * burn
        // new candles go in from the right; slot k -> position index
        val slotToIndex = intArrayOf(8, 7, 6, 5, 3, 2, 1, 0)

        // order 0 = shamash (lit first), then slots 0..candles-1
        val total = candles + 1
        val tops = FloatArray(total)
        val xsLit = FloatArray(total)
        for (order in 0 until total) {
            val idx = if (order == 0) 4 else slotToIndex[order - 1]
            val x = xs[idx]
            val cupTop = (if (idx == 4) shamashY else barY) - 0.24f * s
            val top = cupTop - candleH
            tops[order] = top
            xsLit[order] = x

            rect.set(x - 0.14f * s, top, x + 0.14f * s, cupTop + 0.03f * s)
            canvas.drawRoundRect(rect, 0.05f * s, 0.05f * s, candlePaint)
            rect.set(x - 0.09f * s, top + 0.05f * s, x - 0.05f * s, cupTop - 0.05f * s)
            canvas.drawRect(rect, shinePaint)
            wickPaint.strokeWidth = 0.035f * s
            canvas.drawLine(x, top, x, top - 0.09f * s, wickPaint)
        }

        // ---- flames and glow -------------------------------------------
        for (order in 0 until total) {
            val inten = intensity(order, now)
            if (inten <= 0.01f) continue
            val ph = order * 1.7f
            val t = now.toFloat()
            val flick = 1f + 0.07f * sin(t * 0.017f + ph) + 0.04f * sin(t * 0.041f + ph * 2f)
            val lean = s * (0.05f * sin(t * 0.0071f + ph) + 0.03f * sin(t * 0.019f + ph))
            val fh = s * 0.95f * inten * flick
            val fw = s * 0.19f * (0.6f + 0.4f * inten)
            val x = xsLit[order]
            val by = tops[order] - s * 0.06f

            canvas.save()
            canvas.translate(x, by - fh * 0.45f)
            val gr = s * (1.15f + 0.1f * flick) * inten
            canvas.scale(gr, gr)
            glow.alpha = (255 * inten).toInt()
            canvas.drawCircle(0f, 0f, 1f, glow)
            canvas.restore()

            flame(canvas, x, by, fw, fh, lean, outer)
            flame(canvas, x, by - 0.02f * s, fw * 0.58f, fh * 0.64f, lean * 0.6f, mid)
            flame(canvas, x, by - 0.03f * s, fw * 0.3f, fh * 0.36f, lean * 0.3f, core)
        }

        postInvalidateDelayed(33)
    }

    private fun flame(c: Canvas, x: Float, by: Float, fw: Float, fh: Float, lean: Float, p: Paint) {
        path.reset()
        path.moveTo(x, by)
        path.cubicTo(x - fw * 1.1f, by, x - fw, by - fh * 0.45f, x + lean, by - fh)
        path.cubicTo(x + fw, by - fh * 0.45f, x + fw * 1.1f, by, x, by)
        path.close()
        c.drawPath(path, p)
    }
}
