package com.anavmarinova.pip

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.*

enum class Mood { IDLE, WALK, SLEEP, HAPPY, DRAG, FALL, LAND }

/**
 * Draws the plush Pip with a live face: bead eyes that blink and look around,
 * a mouth for each mood, waddle / breathe / hop / dangle body motion, zzz and whimsy sparkles.
 * The picture is 414x520 "base units"; all face positions are in that space.
 */
class PipView(context: Context) : View(context) {
    private val bmp: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.pip)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(42, 28, 24) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(42, 28, 24); style = Paint.Style.STROKE; strokeWidth = 3.4f; strokeCap = Paint.Cap.ROUND
    }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val aura = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val zPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(124, 92, 255); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val bead = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    // ---- state the service (or the preview) sets ----
    var mood = Mood.IDLE
        set(v) { if (field != v) { field = v; moodStart = now() } }
    var facing = 1f            // 1 = right, -1 = left
    var walkPhase = 0f
    var gazeX = 0f; var gazeY = 0f   // -1..1, in Pip's own left/right
    var tilt = 0f              // extra lean in degrees (drag swing)
    var whimsy = false

    private var gx = 0f; private var gy = 0f
    private var moodStart = now()
    private var nextBlink = now() + 2000
    private var blinkUntil = 0L
    private val born = now()

    private fun now() = SystemClock.uptimeMillis()

    /** Pip's picture size inside the view: leaves room above for hops, zzz and sparkles. */
    private val picW get() = width / 1.35f
    private val picH get() = picW * 520f / 414f
    val feetY get() = height - height * 0.035f

    override fun onDraw(c: Canvas) {
        val t = (now() - born) / 1000f
        val k = picW / 414f
        val cx = width / 2f

        // smooth gaze
        gx += (gazeX - gx) * 0.15f; gy += (gazeY - gy) * 0.15f
        if (now() > nextBlink) { blinkUntil = now() + 130; nextBlink = now() + 2200 + (Math.random() * 3500).toLong() }
        val blinking = now() < blinkUntil

        // body motion per mood
        val mt = (now() - moodStart) / 1000f
        var rot = 0f; var lift = 0f; var sx = 1f; var sy = 1f
        val breathe = sin(t * 2f * PI.toFloat() / 3.6f)
        when (mood) {
            Mood.IDLE -> { sx = 1f + 0.006f * breathe; sy = 1f + 0.014f * breathe }
            Mood.WALK -> {
                rot = sin(walkPhase) * 7f
                lift = abs(sin(walkPhase)) * picH * 0.035f
                sy = 1f + 0.02f * abs(cos(walkPhase)); sx = 1f - 0.01f * abs(cos(walkPhase))
            }
            Mood.SLEEP -> { rot = 4f; sx = 1f + 0.012f * breathe; sy = 1f + 0.025f * breathe }
            Mood.HAPPY -> {
                val p = (mt % 0.6f) / 0.6f
                lift = sin(p * PI.toFloat()).coerceAtLeast(0f) * picH * 0.12f
                if (p < 0.15f || p > 0.85f) { sx = 1.07f; sy = 0.93f } else { sx = 0.96f; sy = 1.05f }
            }
            Mood.DRAG -> { rot = sin(t * 14f) * 5f + tilt; sx = 0.97f; sy = 1.06f }
            Mood.FALL -> { rot = tilt * 0.5f; sx = 0.96f; sy = 1.06f }
            Mood.LAND -> {
                val p = (mt / 0.35f).coerceIn(0f, 1f)
                val s = sin(p * PI.toFloat()) * (1f - p)
                sx = 1f + 0.12f * s; sy = 1f - 0.12f * s
            }
        }

        // whimsy aura behind
        if (whimsy) {
            val hue = (t * 40f) % 360f
            val col = Color.HSVToColor(110, floatArrayOf(hue, 0.35f, 1f))
            aura.shader = RadialGradient(cx, feetY - picH * 0.5f - lift, picW * 0.75f,
                intArrayOf(col, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, feetY - picH * 0.5f - lift, picW * 0.75f, aura)
        }

        // ground shadow
        val sh = (1f - lift / (picH * 0.2f)).coerceIn(0.3f, 1f)
        if (mood != Mood.DRAG && mood != Mood.FALL) {
            shadow.shader = RadialGradient(cx, feetY, picW * 0.32f * sh,
                intArrayOf(Color.argb((70 * sh).toInt(), 30, 20, 50), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.save(); c.scale(1f, 0.18f, cx, feetY); c.drawCircle(cx, feetY, picW * 0.32f * sh, shadow); c.restore()
        }

        // body
        c.save()
        c.translate(cx, feetY - lift)
        c.rotate(rot)
        c.scale(sx * facing, sy)
        c.translate(-picW / 2f, -picH)
        c.drawBitmap(bmp, null, RectF(0f, 0f, picW, picH), bmpPaint)

        // face, in base units
        c.scale(k, k)
        val fx = gx * 6f; val fy = gy * 4f
        c.translate(fx, fy)
        val sleeping = mood == Mood.SLEEP
        val happy = mood == Mood.HAPPY
        line.strokeWidth = 3.4f
        if (sleeping) {
            arc(c, 150f, 154f, 172f, 162f, down = true); arc(c, 242f, 154f, 264f, 162f, down = true)
        } else if (happy) {
            arc(c, 150f, 157f, 172f, 145f, down = false); arc(c, 242f, 157f, 264f, 145f, down = false)
        } else {
            for (ex in floatArrayOf(161f, 253f)) eye(c, ex + gx * 7f, 152f + gy * 6f, if (blinking) 0.1f else 1f)
        }
        when {
            sleeping -> { path.reset(); path.moveTo(202f, 178f); path.quadTo(207f, 181f, 212f, 178f); c.drawPath(path, line) }
            happy -> { path.reset(); path.moveTo(196f, 173f); path.quadTo(207f, 188f, 218f, 173f); path.close(); c.drawPath(path, ink) }
            mood == Mood.DRAG || mood == Mood.FALL -> c.drawOval(202.5f, 173.5f, 211.5f, 184.5f, ink)
            else -> { path.reset(); path.moveTo(199f, 175f); path.quadTo(207f, 182f, 215f, 175f); c.drawPath(path, line) }
        }
        c.restore()

        // zzz
        if (sleeping) {
            zPaint.textSize = picW * 0.13f
            for (i in 0..2) {
                val p = ((t / 2.4f) + i / 3f) % 1f
                zPaint.alpha = (255 * sin(p * PI.toFloat())).toInt().coerceIn(0, 255)
                c.drawText(if (i == 2) "Z" else "z", cx + picW * 0.3f + p * picW * 0.12f, feetY - picH * 0.85f - p * picH * 0.25f, zPaint)
            }
        }
        // sparkles
        if (whimsy) {
            val pts = arrayOf(floatArrayOf(-0.55f, 0.75f), floatArrayOf(0.55f, 0.9f), floatArrayOf(0.5f, 0.3f), floatArrayOf(-0.5f, 0.25f))
            for ((i, p) in pts.withIndex()) {
                val a = (sin(t * 3f + i * 1.7f) * 0.5f + 0.5f)
                spark.alpha = (255 * a).toInt()
                star(c, cx + p[0] * picW, feetY - p[1] * picH - lift, picW * 0.05f * (0.6f + a * 0.4f))
            }
        }
        postInvalidateOnAnimation()
    }

    private fun eye(c: Canvas, x: Float, y: Float, open: Float) {
        c.save(); c.scale(1f, open, x, y)
        bead.shader = RadialGradient(x - 3.5f, y - 4f, 14f,
            intArrayOf(Color.rgb(74, 58, 52), Color.rgb(20, 13, 11), Color.rgb(5, 3, 2)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawOval(x - 10.5f, y - 12.5f, x + 10.5f, y + 12.5f, bead)
        white.alpha = 240; c.drawOval(x - 7.8f, y - 9.2f, x + 0f, y - 2.8f, white)
        white.alpha = 128; c.drawCircle(x + 4.5f, y + 6f, 1.6f, white)
        c.restore()
    }

    private fun arc(c: Canvas, x1: Float, y1: Float, x2: Float, yc: Float, down: Boolean) {
        path.reset(); path.moveTo(x1, y1); path.quadTo((x1 + x2) / 2f, yc + if (down) 0f else 0f, x2, y1); c.drawPath(path, line)
    }

    private fun star(c: Canvas, x: Float, y: Float, r: Float) {
        path.reset()
        for (i in 0 until 8) {
            val a = i * PI / 4 - PI / 2
            val rr = if (i % 2 == 0) r else r * 0.3f
            val px = x + (cos(a) * rr).toFloat(); val py = y + (sin(a) * rr).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close(); c.drawPath(path, spark)
    }

    /** True when the touch is on Pip himself, not the empty space around him. */
    fun hits(x: Float, y: Float): Boolean {
        val l = width / 2f - picW * 0.45f; val r = width / 2f + picW * 0.45f
        return x in l..r && y in (feetY - picH)..feetY
    }
}
