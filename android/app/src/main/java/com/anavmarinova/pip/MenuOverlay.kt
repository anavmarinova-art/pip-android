package com.anavmarinova.pip

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.*
import kotlin.math.*

/**
 * Pip's hold-menu (Claude, My apps, Screenshot, Record) and the My apps shelf.
 * Both are small overlay windows that close when you tap anywhere else.
 */
class MenuOverlay(private val ctx: Context, private val wm: WindowManager, private val acts: Actions) {
    interface Actions { fun claude(); fun screenshot(); fun record(); fun closed() }

    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()
    private val dark get() = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val card get() = if (dark) Color.rgb(34, 26, 51) else Color.WHITE
    private val ink get() = if (dark) Color.rgb(243, 238, 255) else Color.rgb(42, 33, 64)
    private val line get() = if (dark) Color.rgb(61, 49, 87) else Color.rgb(228, 220, 250)
    private val acc get() = if (Prefs.whimsy(ctx)) Color.rgb(255, 111, 181) else Color.rgb(124, 92, 255)

    private var menu: View? = null
    private var shelf: View? = null
    val open get() = menu != null || shelf != null

    private fun params(w: Int, h: Int, x: Int, y: Int, focus: Boolean = false) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        (if (focus) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

    // ---------- the fan menu ----------
    @SuppressLint("ClickableViewAccessibility")
    fun showMenu(pipX: Int, pipY: Int, pipW: Int, screenW: Int) {
        closeAll(notify = false)
        val w = dp(290f); val h = dp(124f)
        val x = (pipX + pipW / 2 - w / 2).coerceIn(0, max(0, screenW - w))
        val y = max(0, pipY - h + dp(18f))
        val v = FanView(ctx).apply {
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { closeAll(); return@setOnTouchListener true }
                if (e.actionMasked == MotionEvent.ACTION_UP) {
                    when (hit(e.x, e.y)) {
                        0 -> { closeAll(notify = false); acts.claude(); acts.closed() }
                        1 -> { closeAll(notify = false); showShelf(screenW) }
                        2 -> { closeAll(notify = false); acts.screenshot(); acts.closed() }
                        3 -> { closeAll(notify = false); acts.record(); acts.closed() }
                        else -> closeAll()
                    }
                }
                true
            }
        }
        wm.addView(v, params(w, h, x, y)); menu = v
    }

    private inner class FanView(c: Context) : View(c) {
        private val labels = arrayOf("Claude", "My apps", "Screenshot", "Record")
        private val colors = intArrayOf(Color.rgb(217, 119, 87), Color.rgb(61, 123, 224), Color.rgb(155, 89, 208), Color.rgb(224, 83, 61))
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; textSize = 11.5f * d }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.2f * d; color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val born = SystemClock.uptimeMillis()
        private val r = 24f * d
        private fun center(i: Int): PointF {
            val a = Math.toRadians((200 + i * 46.6).toDouble())
            return PointF(width / 2f + (cos(a) * width * 0.36).toFloat(), height * 0.98f + (sin(a) * height * 0.8).toFloat())
        }
        fun hit(x: Float, y: Float): Int { for (i in 0..3) { val c = center(i); if (hypot(x - c.x, y - c.y) < r * 1.25f) return i }; return -1 }

        override fun onDraw(c: Canvas) {
            val k = OvershootInterpolator(2f).getInterpolation(((SystemClock.uptimeMillis() - born) / 260f).coerceIn(0f, 1f))
            for (i in 0..3) {
                val pt = center(i)
                val cx = width / 2f + (pt.x - width / 2f) * k; val cy = height + (pt.y - height) * k
                p.color = Color.argb(60, 0, 0, 0); c.drawCircle(cx, cy + 2 * d, r, p)
                p.color = colors[i]; c.drawCircle(cx, cy, r, p)
                icon(c, i, cx, cy)
                t.color = Color.WHITE; t.setShadowLayer(4 * d, 0f, 1 * d, Color.argb(160, 0, 0, 0))
                c.drawText(labels[i], cx, cy + r + 12 * d, t)
            }
            if (k < 1f || true) postInvalidateOnAnimation()
        }
        private fun icon(c: Canvas, i: Int, x: Float, y: Float) {
            val s = 9 * d
            when (i) {
                0 -> { // chat bubble
                    c.drawRoundRect(x - s, y - s * 0.8f, x + s, y + s * 0.5f, s * 0.5f, s * 0.5f, stroke)
                    val pth = Path().apply { moveTo(x - s * 0.3f, y + s * 0.5f); lineTo(x - s * 0.6f, y + s); lineTo(x + s * 0.1f, y + s * 0.5f) }
                    c.drawPath(pth, stroke)
                }
                1 -> { // grid
                    val g = s * 0.42f
                    for (dx in intArrayOf(-1, 1)) for (dy in intArrayOf(-1, 1)) c.drawRoundRect(x + dx * g * 1.15f - g * 0.8f, y + dy * g * 1.15f - g * 0.8f, x + dx * g * 1.15f + g * 0.8f, y + dy * g * 1.15f + g * 0.8f, 3 * d, 3 * d, stroke)
                }
                2 -> { // camera
                    c.drawRoundRect(x - s, y - s * 0.55f, x + s, y + s * 0.75f, 3 * d, 3 * d, stroke)
                    c.drawCircle(x, y + s * 0.1f, s * 0.38f, stroke)
                    c.drawLine(x - s * 0.35f, y - s * 0.55f, x - s * 0.15f, y - s * 0.85f, stroke); c.drawLine(x - s * 0.15f, y - s * 0.85f, x + s * 0.35f, y - s * 0.85f, stroke); c.drawLine(x + s * 0.35f, y - s * 0.85f, x + s * 0.5f, y - s * 0.55f, stroke)
                }
                3 -> { c.drawCircle(x, y, s * 0.9f, stroke); p.color = Color.WHITE; c.drawCircle(x, y, s * 0.45f, p) }
            }
        }
    }

    // ---------- My apps shelf ----------
    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    fun showShelf(screenW: Int) {
        closeAll(notify = false)
        val w = min(screenW - dp(24f), dp(380f))
        val h = min(ctx.resources.displayMetrics.heightPixels - dp(120f), dp(460f))
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(card); cornerRadius = 26f * d; setStroke(dp(2f), line) }
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f)); elevation = 12f * d
        }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply { text = "My apps"; textSize = 18f; setTextColor(ink); typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(TextView(ctx).apply {
            text = "Close"; textSize = 15f; setTextColor(acc); setPadding(dp(12f), dp(8f), dp(4f), dp(8f))
            setOnClickListener { closeAll() }
        })
        root.addView(head)
        val grid = GridLayout(ctx).apply { columnCount = 3 }
        val list = AppLinks.all(ctx)
        val inst = AppLinks.installedMap(ctx)
        val tileW = (w - dp(28f)) / 3
        list.forEach { a ->
            val tile = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4f), dp(10f), dp(4f), dp(10f))
                background = GradientDrawable().apply { cornerRadius = 16f * d; setStroke(dp(2f), line) }
                setOnClickListener { closeAll(); AppLinks.open(ctx, a) }
            }
            tile.addView(TextView(ctx).apply {
                text = a.name.trim().take(1).uppercase(); textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(a.color); cornerRadius = 12f * d }
                if (a.url.isEmpty() && a.pkg.isNotEmpty()) try { background = ctx.packageManager.getApplicationIcon(a.pkg); text = "" } catch (_: Exception) {}
            }, LinearLayout.LayoutParams(dp(40f), dp(40f)))
            tile.addView(TextView(ctx).apply {
                text = a.name; textSize = 12f; setTextColor(ink); gravity = Gravity.CENTER; maxLines = 2
                setPadding(0, dp(5f), 0, 0)
            })
            if (inst.containsKey(a)) tile.addView(TextView(ctx).apply {
                text = "APP"; textSize = 9.5f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply { setColor(acc); cornerRadius = 20f * d }
                setPadding(dp(7f), dp(1f), dp(7f), dp(1f))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4f) })
            grid.addView(tile, GridLayout.LayoutParams().apply { width = tileW - dp(6f); setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) })
        }
        val scroll = ScrollView(ctx).apply { addView(grid) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8f) })
        root.addView(TextView(ctx).apply {
            text = "Add or remove apps in the Pip app"; textSize = 12.5f; setTextColor(if (dark) Color.rgb(179, 168, 207) else Color.rgb(109, 100, 136)); gravity = Gravity.CENTER
            setPadding(0, dp(8f), 0, 0)
        })
        root.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { closeAll(); true } else false }
        val lp = params(w, h, (screenW - w) / 2, max(dp(40f), (ctx.resources.displayMetrics.heightPixels - h) / 2))
        root.alpha = 0f; root.scaleX = 0.9f; root.scaleY = 0.9f
        wm.addView(root, lp); shelf = root
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
    }

    fun closeAll(notify: Boolean = true) {
        val had = open
        menu?.let { try { wm.removeView(it) } catch (_: Exception) {} }; menu = null
        shelf?.let { try { wm.removeView(it) } catch (_: Exception) {} }; shelf = null
        if (had && notify) acts.closed()
    }
}
