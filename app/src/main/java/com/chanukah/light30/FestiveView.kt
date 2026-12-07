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
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Background fun while the music plays: a spinning dreidel and falling chocolate gelt (Chanukah coins). */
class FestiveView(context: Context) : View(context) {

    /** Turn on while music is playing; it fades in and out. */
    var active = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private var fade = 0f
    private var last = SystemClock.uptimeMillis()
    private val d = resources.displayMetrics.density

    private class Coin(val x: Float, val speed: Float, val size: Float, val phase: Float, val spin: Float, val sway: Float)
    private val coins = Random(11).let { r ->
        List(14) { Coin(r.nextFloat(), 0.045f + r.nextFloat() * 0.05f, 9f + r.nextFloat() * 9f, r.nextFloat(), 1.5f + r.nextFloat() * 3f, 8f + r.nextFloat() * 18f) }
    }

    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val side = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B3A8C") }
    private val wood = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C9A25A") }
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFE9A8"); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val coinFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coinRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#8A5A12") }
    private val coinStar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B8801F") }
    private val path = Path()
    private val rect = RectF()
    private val letters = arrayOf("נ", "ג", "ה", "פ")

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - last).coerceAtMost(100) / 1000f
        last = now
        fade = if (active) (fade + dt * 1.2f).coerceAtMost(1f) else (fade - dt * 1.2f).coerceAtLeast(0f)
        if (fade <= 0f) return
        val w = width.toFloat(); val h = height.toFloat()
        val t = now / 1000f

        // Coins fall behind everything.
        for (c in coins) {
            val prog = (t * c.speed + c.phase) % 1f
            val cx = c.x * w + sin(t * 0.9f + c.phase * 6.28f) * c.sway * d
            val cy = -c.size * d + prog * (h + 2 * c.size * d)
            val r = c.size * d
            val flip = abs(cos(t * c.spin + c.phase * 6.28f))
            val rx = (r * (0.18f + 0.82f * flip))
            rect.set(cx - rx, cy - r, cx + rx, cy + r)
            coinFill.shader = LinearGradient(cx - rx, cy - r, cx + rx, cy + r,
                intArrayOf(Color.parseColor("#FFE27A"), Color.parseColor("#D9A21B"), Color.parseColor("#F6D45C")),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            coinFill.alpha = (200 * fade).toInt()
            coinRim.alpha = (220 * fade).toInt(); coinRim.strokeWidth = 1.5f * d
            canvas.drawOval(rect, coinFill)
            canvas.drawOval(rect, coinRim)
            if (flip > 0.45f) { // embossed star when the coin faces us
                coinStar.alpha = (160 * fade).toInt()
                val sr = r * 0.42f
                path.reset()
                for (i in 0 until 10) {
                    val ang = (-90 + i * 36) * Math.PI / 180
                    val rr = if (i % 2 == 0) sr else sr * 0.45f
                    val px = cx + (cos(ang) * rr * flip).toFloat(); val py = cy + (sin(ang) * rr).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, coinStar)
            }
        }

        // Dreidel: spins in the middle, swaying a little, behind the menorah.
        val size = minOf(w, h) * 0.30f
        val cx = w / 2f + sin(t * 0.5f) * w * 0.06f
        val cy = h * 0.40f + sin(t * 0.8f) * size * 0.05f
        canvas.save()
        canvas.rotate(sin(t * 1.3f) * 7f, cx, cy + size * 0.8f)
        val theta = t * 3.2f
        val quarter = (Math.PI / 2).toFloat()
        val face = ((theta / quarter).toInt() % 4 + 4) % 4
        val phi = (theta % quarter) - quarter / 2f
        val fw = size * 0.62f * cos(phi)               // visible front face width
        val sw = size * 0.62f * sin(abs(phi)) * 0.9f     // sliver of the neighbouring face
        val top = cy - size * 0.25f; val bottom = cy + size * 0.35f
        val dir = if (phi < 0) -1f else 1f
        body.alpha = (235 * fade).toInt(); side.alpha = (235 * fade).toInt(); wood.alpha = (235 * fade).toInt()

        // handle
        rect.set(cx - size * 0.035f, top - size * 0.34f, cx + size * 0.035f, top + 4f)
        canvas.drawRoundRect(rect, 6f, 6f, wood)
        canvas.drawCircle(cx, top - size * 0.34f, size * 0.06f, wood)

        // bottom point
        path.reset()
        path.moveTo(cx - fw / 2 - (if (dir < 0) sw else 0f), bottom)
        path.lineTo(cx + fw / 2 + (if (dir > 0) sw else 0f), bottom)
        path.lineTo(cx, bottom + size * 0.45f); path.close()
        side.alpha = (235 * fade).toInt()
        canvas.drawPath(path, side)
        // side sliver then front face
        val sideL = if (dir > 0) cx + fw / 2 else cx - fw / 2 - sw
        rect.set(sideL, top, sideL + sw, bottom)
        canvas.drawRect(rect, side)
        rect.set(cx - fw / 2, top, cx + fw / 2, bottom)
        body.shader = LinearGradient(rect.left, 0f, rect.right, 0f,
            intArrayOf(Color.parseColor("#5B8CFF"), Color.parseColor("#2F5BD0"), Color.parseColor("#264AAE")),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        body.alpha = (235 * fade).toInt()
        canvas.drawRect(rect, body)
        // letter squeezed with the face
        letter.alpha = (255 * fade).toInt()
        letter.textSize = size * 0.34f
        canvas.save()
        canvas.scale(maxOf(0.12f, cos(phi)), 1f, cx, (top + bottom) / 2)
        canvas.drawText(letters[face], cx, (top + bottom) / 2 + size * 0.12f, letter)
        canvas.restore()
        canvas.restore()

        postInvalidateOnAnimation()
    }
}
