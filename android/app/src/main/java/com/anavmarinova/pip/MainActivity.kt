package com.anavmarinova.pip

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import kotlin.math.*
import kotlin.random.Random

/** The setup screen: preview, permission, on/off, size, whimsy. */
class MainActivity : Activity() {

    private lateinit var main: Button
    private lateinit var status: TextView
    private lateinit var preview: PipView
    private val sizeBtns = mutableListOf<TextView>()
    private lateinit var root: StarLayer
    private lateinit var shotRow: LinearLayout
    private lateinit var appsBox: LinearLayout

    private val dark get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val ink get() = if (dark) Color.rgb(243, 238, 255) else Color.rgb(42, 33, 64)
    private val soft get() = if (dark) Color.rgb(179, 168, 207) else Color.rgb(109, 100, 136)
    private val card get() = if (dark) Color.rgb(34, 26, 51) else Color.WHITE
    private val acc get() = if (Prefs.whimsy(this)) (if (dark) Color.rgb(255, 143, 208) else Color.rgb(255, 111, 181)) else (if (dark) Color.rgb(185, 166, 255) else Color.rgb(124, 92, 255))

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        build()
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); build() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); build() }

    override fun onResume() {
        super.onResume()
        if (Prefs.wanted(this) && Settings.canDrawOverlays(this) && !PipService.running) PipService.start(this)
        root.postDelayed({ refresh() }, 300)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun dpi(v: Float) = dp(v).toInt()

    private fun rounded(color: Int, r: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r); if (stroke != 0) setStroke(dpi(2f), stroke)
    }

    @SuppressLint("SetTextI18n")
    private fun build() {
        root = StarLayer(this) { if (Prefs.whimsy(this)) intArrayOf(0xffff8fd0.toInt(), 0xffffd36e.toInt(), 0xff7fe0c4.toInt(), 0xff8fb4ff.toInt(), 0xffc59bff.toInt()) else intArrayOf(acc, 0xffffd36e.toInt()) }
        val bg = if (Prefs.whimsy(this))
            (if (dark) intArrayOf(0xff2a1235.toInt(), 0xff121a3a.toInt(), 0xff0e2b26.toInt()) else intArrayOf(0xffffe3f3.toInt(), 0xffe3ecff.toInt(), 0xffe4fff3.toInt()))
        else (if (dark) intArrayOf(0xff1b1428.toInt(), 0xff10221f.toInt()) else intArrayOf(0xffefe9ff.toInt(), 0xffdff6f0.toInt()))
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, bg)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dpi(22f), dpi(48f), dpi(22f), dpi(32f))
        }
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        col.addView(text("Pip", 40f, ink, bold = true))
        col.addView(text("Your plush dragon, walking on top of your screen", 16f, soft).apply { gravity = Gravity.CENTER })

        // live preview: Pip waddles in place, tap him for a happy hop
        preview = PipView(this).apply { whimsy = Prefs.whimsy(this@MainActivity) }
        val stage = FrameLayout(this).apply { background = rounded(card, 26f); setPadding(0, dpi(8f), 0, 0) }
        stage.addView(preview, FrameLayout.LayoutParams(dpi(190f), dpi(220f), Gravity.CENTER))
        col.addView(stage, LinearLayout.LayoutParams(-1, dpi(240f)).apply { topMargin = dpi(18f) })
        animatePreview()

        status = text("", 15f, soft).apply { gravity = Gravity.CENTER }
        col.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(16f) })

        main = Button(this).apply {
            isAllCaps = false; textSize = 18f; setTextColor(Color.WHITE)
            background = rounded(acc, 30f); stateListAnimator = null
            setPadding(dpi(20f), dpi(14f), dpi(20f), dpi(14f))
            setOnClickListener { onMain() }
        }
        col.addView(main, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(10f) })

        // size
        col.addView(label("Size"))
        val seg = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sizeBtns.clear()
        listOf("Small", "Medium", "Large").forEachIndexed { i, n ->
            val b = text(n, 15f, ink).apply {
                gravity = Gravity.CENTER; setPadding(0, dpi(12f), 0, dpi(12f))
                setOnClickListener { Prefs.setSize(this@MainActivity, i); PipService.refresh(this@MainActivity); paintSizes() }
            }
            sizeBtns += b
            seg.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dpi(8f) })
        }
        col.addView(seg, LinearLayout.LayoutParams(-1, -2))
        paintSizes()

        col.addView(label("Options"))
        col.addView(toggle("Whimsy", "Rainbow glow and sparkles around Pip", Prefs.whimsy(this)) {
            Prefs.setWhimsy(this, it); PipService.refresh(this); build()
        })
        col.addView(toggle("Come back after restart", "Pip returns when the phone turns on", Prefs.onBoot(this)) { Prefs.setOnBoot(this, it) })

        // screenshots need Android's accessibility switch once
        col.addView(label("Screenshots"))
        shotRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(card, 18f); setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(14f)) }
        col.addView(shotRow, LinearLayout.LayoutParams(-1, -2))
        paintShotRow()

        // my apps shelf editor
        col.addView(label("My apps (hold Pip → My apps)"))
        appsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(card, 18f); setPadding(dpi(12f), dpi(8f), dpi(12f), dpi(12f)) }
        col.addView(appsBox, LinearLayout.LayoutParams(-1, -2))
        paintApps()

        col.addView(text(
            "• Tap Pip to open Claude and chat.\n" +
            "• Hold Pip for Claude, My apps, Screenshot and Record.\n" +
            "• Recordings go to Movies › Pip Recordings (picture only, no sound).\n" +
            "• Drag him anywhere and let go — he drops back down.\n" +
            "• He walks, sits, looks around and sometimes naps.\n" +
            "• He follows you onto the cover screen when you fold the phone.\n" +
            "• Nap or Hide him from his notification.", 14.5f, soft
        ).apply { setLineSpacing(0f, 1.25f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(20f) })

        setContentView(root)
        refresh()
        if (intent?.getStringExtra("setup") == "shot") scroll.post { scroll.smoothScrollTo(0, shotRow.top - dpi(60f)) }
    }

    private fun animatePreview() {
        val start = SystemClock.uptimeMillis()
        var moodUntil = 0L
        preview.setOnClickListener { preview.mood = Mood.HAPPY; moodUntil = SystemClock.uptimeMillis() + 1300 }
        preview.post(object : Runnable {
            override fun run() {
                val t = SystemClock.uptimeMillis()
                if (t > moodUntil) {
                    val cyc = ((t - start) / 1000) % 14
                    preview.mood = when { cyc < 6 -> Mood.WALK; cyc < 10 -> Mood.IDLE; else -> Mood.SLEEP }
                    if (cyc == 0L || cyc == 3L) preview.facing = if (cyc == 0L) 1f else -1f
                }
                if (preview.mood == Mood.WALK) { preview.walkPhase += 0.15f; preview.gazeX = 0.55f }
                else if (preview.mood == Mood.IDLE && Random.nextInt(60) == 0) { preview.gazeX = Random.nextFloat() * 2 - 1; preview.gazeY = Random.nextFloat() - 0.4f }
                preview.postDelayed(this, 16)
            }
        })
    }

    private fun paintShotRow() {
        shotRow.removeAllViews()
        if (PipAccessibility.enabled(this)) {
            shotRow.addView(text("Screenshots are on ✓", 16f, ink))
            shotRow.addView(text("Hold Pip → Screenshot. Pip hides, Android takes the shot and saves it to your Screenshots.", 13.5f, soft))
            return
        }
        shotRow.addView(text("Turn on screenshots (once)", 16f, ink, bold = true))
        shotRow.addView(text(
            "1. Tap Open settings, then Installed apps → Pip screenshots → turn it On.\n" +
            "2. If the switch is greyed out (\"Restricted setting\"): tap App info below, then ⋮ (top right) → Allow restricted settings, and try step 1 again.",
            13.5f, soft).apply { setLineSpacing(0f, 1.2f); setPadding(0, dpi(6f), 0, dpi(10f)) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(pill("Open settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("App info", ghost = true) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dpi(8f) })
        shotRow.addView(row)
    }

    private fun pill(label: String, ghost: Boolean = false, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        setTextColor(if (ghost) ink else Color.WHITE)
        background = rounded(if (ghost) card else acc, 22f, if (ghost) (if (dark) Color.rgb(61, 49, 87) else Color.rgb(228, 220, 250)) else 0)
        setPadding(dpi(12f), dpi(11f), dpi(12f), dpi(11f))
        setOnClickListener { click() }
    }

    private fun paintApps() {
        appsBox.removeAllViews()
        val inst = AppLinks.installedMap(this)
        AppLinks.all(this).forEachIndexed { i, a ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(5f), 0, dpi(5f)) }
            row.addView(TextView(this).apply {
                text = a.name.trim().take(1).uppercase(); setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
                background = rounded(a.color, 9f)
            }, LinearLayout.LayoutParams(dpi(30f), dpi(30f)))
            row.addView(text(a.name + (if (inst.containsKey(a)) "  · installed app" else ""), 15f, ink).apply { setPadding(dpi(10f), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = "Remove"; textSize = 13f; setTextColor(soft); setPadding(dpi(10f), dpi(8f), dpi(4f), dpi(8f))
                setOnClickListener { AppLinks.remove(this@MainActivity, i); paintApps() }
            })
            row.setOnClickListener { AppLinks.open(this, a) }
            appsBox.addView(row)
        }
        val name = EditText(this).apply { hint = "Name"; textSize = 15f; setTextColor(ink); setHintTextColor(soft); isSingleLine = true }
        val url = EditText(this).apply { hint = "https:// link"; textSize = 15f; setTextColor(ink); setHintTextColor(soft); isSingleLine = true
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_CLASS_TEXT }
        appsBox.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8f) })
        appsBox.addView(url, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(pill("Add app") {
            val n = name.text.toString().trim(); val u = url.text.toString().trim()
            if (n.isEmpty() || !u.startsWith("https://")) Toast.makeText(this, "Add a name and a link starting with https://", Toast.LENGTH_SHORT).show()
            else { AppLinks.add(this, n, u); paintApps() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(pill("Reset list", ghost = true) { AppLinks.reset(this); paintApps() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dpi(8f) })
        appsBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(6f) })
        appsBox.addView(pill("Add an installed app", ghost = true) { pickApp() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8f) })
        appsBox.addView(text("Apps marked \"installed app\" open as the app (e.g. Kasetka, or a site installed with Chrome → ⋮ → Install app). The rest open in your browser.", 12.5f, soft).apply { setPadding(0, dpi(8f), 0, 0) })
    }

    private fun pickApp() {
        val apps = AppLinks.launchable(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(8f), dpi(16f), 0) }
        val search = EditText(this).apply { hint = "Search apps"; isSingleLine = true }
        val lv = ListView(this)
        var shown = apps
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, cv: View?, parent: ViewGroup?): View {
                val row = (cv as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(8f), 0, dpi(8f))
                    addView(ImageView(this@MainActivity), LinearLayout.LayoutParams(dpi(36f), dpi(36f)))
                    addView(TextView(this@MainActivity).apply { textSize = 16f; setPadding(dpi(12f), 0, 0, 0) })
                }
                val (label, pkg) = shown[i]
                (row.getChildAt(0) as ImageView).setImageDrawable(try { packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null })
                (row.getChildAt(1) as TextView).text = label
                return row
            }
        }
        lv.adapter = adapter
        box.addView(search); box.addView(lv, LinearLayout.LayoutParams(-1, dpi(420f)))
        val dlg = android.app.AlertDialog.Builder(this).setTitle("Put an app on Pip's shelf").setView(box).setNegativeButton("Cancel", null).create()
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) { val q = e.toString().lowercase(); shown = apps.filter { it.first.lowercase().contains(q) }; adapter.notifyDataSetChanged() }
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
        })
        lv.setOnItemClickListener { _, _, i, _ -> val (label, pkg) = shown[i]; AppLinks.addApp(this, label, pkg); dlg.dismiss(); paintApps() }
        dlg.show()
    }

    private fun refresh() {
        if (::shotRow.isInitialized) paintShotRow()
        val can = Settings.canDrawOverlays(this)
        when {
            !can -> { main.text = "Allow Pip on top of other apps"; status.text = "Android needs your OK first: turn on \"Display over other apps\" (Appear on top) for Pip." }
            PipService.running -> { main.text = "Hide Pip"; status.text = "Pip is out walking. Go to your home screen to see him." }
            else -> { main.text = "Let Pip walk on my screen"; status.text = "Ready when you are." }
        }
    }

    private fun onMain() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (PipService.running) { PipService.stop(this); Prefs.setWanted(this, false) }
        else { Prefs.setWanted(this, true); PipService.start(this); moveTaskToBack(true) }
        root.postDelayed({ refresh() }, 400)
    }

    private fun paintSizes() = sizeBtns.forEachIndexed { i, b ->
        val on = Prefs.size(this) == i
        b.background = rounded(if (on) acc else card, 16f, if (on) 0 else (if (dark) Color.rgb(61, 49, 87) else Color.rgb(228, 220, 250)))
        b.setTextColor(if (on) Color.WHITE else ink)
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun label(s: String) = text(s, 14f, soft, bold = true).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(22f); bottomMargin = dpi(8f) }
    }

    private fun toggle(title: String, sub: String, on: Boolean, change: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(card, 18f); setPadding(dpi(16f), dpi(12f), dpi(12f), dpi(12f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(8f) }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, 16f, ink)); texts.addView(text(sub, 13f, soft))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this).apply { isChecked = on; setOnCheckedChangeListener { _, v -> change(v) } }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return row
    }
}

/** Ana's touch stars: a burst on tap, a trail while sliding a finger. */
class StarLayer(context: Context, private val colors: () -> IntArray) : FrameLayout(context) {
    private class Star(var x: Float, var y: Float, val vx: Float, val vy: Float, val color: Int, val born: Long, val size: Float, var rot: Float)
    private val stars = mutableListOf<Star>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var lastTrail = 0L
    init { setWillNotDraw(false) }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> burst(e.x, e.y, 7)
            MotionEvent.ACTION_MOVE -> if (now - lastTrail > 35) { lastTrail = now; burst(e.x, e.y, 2) }
        }
        return super.dispatchTouchEvent(e)
    }

    private fun burst(x: Float, y: Float, n: Int) {
        val d = resources.displayMetrics.density; val cs = colors(); val now = SystemClock.uptimeMillis()
        repeat(n) { i ->
            val a = Random.nextFloat() * 6.28f; val sp = (40 + Random.nextFloat() * 70) * d
            stars += Star(x, y, cos(a) * sp, sin(a) * sp, cs[i % cs.size], now, (6 + Random.nextFloat() * 5) * d, Random.nextFloat() * 90)
        }
        invalidate()
    }

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        val now = SystemClock.uptimeMillis()
        stars.removeAll { now - it.born > 900 }
        for (s in stars) {
            val p = (now - s.born) / 900f
            paint.color = s.color; paint.alpha = (255 * (1 - p)).toInt()
            val x = s.x + s.vx * p; val y = s.y + s.vy * p; val r = s.size * (1 - p * 0.7f)
            path.reset()
            for (i in 0 until 10) {
                val a = Math.toRadians((i * 36 + s.rot + p * 160).toDouble()) - PI / 2
                val rr = if (i % 2 == 0) r else r * 0.45f
                val px = x + (cos(a) * rr).toFloat(); val py = y + (sin(a) * rr).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close(); c.drawPath(path, paint)
        }
        if (stars.isNotEmpty()) postInvalidateOnAnimation()
    }
}
