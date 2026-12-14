package com.anavmarinova.pip

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.graphics.PixelFormat
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Keeps Pip on top of every app: a small overlay window that walks along the bottom of the screen,
 * sits, naps, can be dragged and dropped, and opens Claude when tapped.
 */
class PipService : Service(), Choreographer.FrameCallback {

    companion object {
        const val ACTION_STOP = "com.anavmarinova.pip.STOP"
        const val ACTION_NAP = "com.anavmarinova.pip.NAP"
        const val ACTION_REFRESH = "com.anavmarinova.pip.REFRESH"
        const val ACTION_RECORD_GO = "com.anavmarinova.pip.RECORD_GO"
        const val ACTION_STOP_REC = "com.anavmarinova.pip.STOP_REC"
        const val ACTION_SHOW = "com.anavmarinova.pip.SHOW"
        const val ACTION_SHOT = "com.anavmarinova.pip.SHOT"
        var running = false; private set

        fun start(c: Context) {
            if (!Settings.canDrawOverlays(c)) return
            c.startForegroundService(Intent(c, PipService::class.java))
        }
        fun stop(c: Context) = c.startService(Intent(c, PipService::class.java).setAction(ACTION_STOP))
        fun refresh(c: Context) { if (running) c.startService(Intent(c, PipService::class.java).setAction(ACTION_REFRESH)) }
    }

    private lateinit var wm: WindowManager
    private lateinit var wctx: Context
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { if (id == Display.DEFAULT_DISPLAY) onScreenChanged() }
    }
    private var view: PipView? = null
    private lateinit var lp: WindowManager.LayoutParams
    private var dens = 1f

    // world (pixels, window top-left)
    private var x = 0f; private var y = 0f
    private var vx = 0f; private var vy = 0f
    private var screenW = 0; private var floorY = 0f
    private var vw = 0; private var vh = 0

    private var state = Mood.IDLE
    private var stateUntil = 0L
    private var lastFrame = 0L
    private var gazeT = 0L
    private var paused = false
    private var menu: MenuOverlay? = null
    private var recorder: Recorder? = null
    private var pill: TextView? = null
    private var hidden = false

    private val screenRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            paused = i.action == Intent.ACTION_SCREEN_OFF
            if (!paused) { lastFrame = 0; Choreographer.getInstance().postFrameCallback(this@PipService) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { Prefs.setWanted(this, false); stopSelf(); return START_NOT_STICKY }
            ACTION_NAP -> { setState(Mood.SLEEP, 40_000); return START_STICKY }
            ACTION_REFRESH -> { rebuild(); return START_STICKY }
            ACTION_SHOW -> { setHidden(false); return START_STICKY }
            ACTION_SHOT -> { screenshot(); return START_STICKY }
            ACTION_STOP_REC -> { recorder?.stop(); return START_STICKY }
            ACTION_RECORD_GO -> {
                val code = intent.getIntExtra("code", 0)
                @Suppress("DEPRECATION") val data: Intent? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("data", Intent::class.java) else intent.getParcelableExtra("data")
                if (data != null) beginRecording(code, data) else setHidden(false)
                return START_STICKY
            }
        }
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, notification())
        if (view == null) {
            if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
            Prefs.setWanted(this, true)
            val dm = getSystemService(DisplayManager::class.java)
            wctx = createDisplayContext(dm.getDisplay(Display.DEFAULT_DISPLAY)).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            wm = wctx.getSystemService(WindowManager::class.java)
            wctx.registerComponentCallbacks(object : ComponentCallbacks {
                override fun onConfigurationChanged(c: Configuration) { onScreenChanged() }
                @Deprecated("") override fun onLowMemory() {}
            })
            dm.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
            val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenRx, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(screenRx, f)
            rebuild()
            running = true
            Choreographer.getInstance().postFrameCallback(this)
        }
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun rebuild() {
        dens = wctx.resources.displayMetrics.density
        val w = (Prefs.widthDp(this) * dens).toInt()
        vw = (w * 1.35f).toInt(); vh = (w * 520f / 414f * 1.32f).toInt()
        val old = view
        val v = PipView(wctx).also { it.whimsy = Prefs.whimsy(this) }
        lp = WindowManager.LayoutParams(
            vw, vh,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        measureScreen()
        if (old == null) { x = Random.nextFloat() * max(1, screenW - vw); y = floorY; setState(Mood.IDLE, 1500) }
        else try { wm.removeView(old) } catch (_: Exception) {}
        v.setOnTouchListener(touch)
        view = v
        menu?.closeAll(notify = false)
        menu = MenuOverlay(wctx, wm, object : MenuOverlay.Actions {
            override fun claude() { setState(Mood.HAPPY, 900); AppLinks.openClaude(this@PipService) }
            override fun screenshot() { this@PipService.screenshot() }
            override fun record() { askToRecord() }
            override fun closed() { if (state == Mood.HAPPY && stateUntil - SystemClock.uptimeMillis() > 5000) setState(Mood.IDLE, 2000) }
        })
        place()
        wm.addView(v, lp)
    }

    private fun measureScreen() {
        val m = wm.currentWindowMetrics
        val ins = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
        screenW = m.bounds.width()
        floorY = (m.bounds.height() - ins.bottom - vh + vh * 0.01f)
        x = x.coerceIn(0f, max(0f, (screenW - vw).toFloat()))
        if (state != Mood.DRAG && state != Mood.FALL) y = floorY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        onScreenChanged()
    }

    /** Folding / unfolding or rotating: find the new floor and keep Pip on screen. */
    private fun onScreenChanged() {
        if (view == null) return
        val oldW = screenW
        measureScreen()
        if (oldW != screenW) { setState(Mood.IDLE, 1200); lastX = -1 }
        place()
    }

    private fun setState(s: Mood, ms: Long) {
        state = s; stateUntil = SystemClock.uptimeMillis() + ms
        view?.mood = s
    }

    override fun doFrame(frameTimeNanos: Long) {
        val v = view ?: return
        if (paused) return
        val nowMs = frameTimeNanos / 1_000_000
        val dt = if (lastFrame == 0L) 0.016f else min(0.05f, (nowMs - lastFrame) / 1000f)
        lastFrame = nowMs
        val t = SystemClock.uptimeMillis()
        val speed = 34f * dens * (Prefs.widthDp(this) / 86f)
        recorder?.let { r -> if (r.active) pill?.text = "  \u25CF  " + fmt((System.currentTimeMillis() - r.startedAt) / 1000) + "   Stop  " }

        when (state) {
            Mood.WALK -> {
                x += v.facing * speed * dt
                v.walkPhase += dt * 9f
                v.gazeX = 0.55f; v.gazeY = 0.1f
                if (x <= 0f) { x = 0f; v.facing = 1f }
                if (x >= screenW - vw) { x = (screenW - vw).toFloat(); v.facing = -1f }
                if (t > stateUntil) pickNext()
            }
            Mood.IDLE -> {
                if (t > gazeT) { v.gazeX = Random.nextFloat() * 2 - 1; v.gazeY = Random.nextFloat() * 1.2f - 0.4f; gazeT = t + 900 + Random.nextLong(2200) }
                if (t > stateUntil) pickNext()
            }
            Mood.SLEEP -> { v.gazeX = 0f; v.gazeY = 0f; if (t > stateUntil) setState(Mood.IDLE, 2500) }
            Mood.HAPPY -> if (t > stateUntil) setState(Mood.IDLE, 2500)
            Mood.LAND -> if (t > stateUntil) setState(Mood.IDLE, 2000)
            Mood.DRAG -> { v.tilt = (-vx / (dens * 30f)).coerceIn(-20f, 20f); vx *= 0.85f }
            Mood.FALL -> {
                vy += 2600f * dens * dt
                x += vx * dt; y += vy * dt; vx *= 0.985f
                if (x < 0f) { x = 0f; vx = abs(vx) * 0.4f }
                if (x > screenW - vw) { x = (screenW - vw).toFloat(); vx = -abs(vx) * 0.4f }
                if (y >= floorY) {
                    y = floorY
                    if (vy > 900f * dens) { vy = -vy * 0.3f } else { vy = 0f; vx = 0f; setState(Mood.LAND, 350); buzz(12) }
                }
            }
        }
        place()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun pickNext() {
        val v = view ?: return
        val r = Random.nextFloat()
        when {
            r < 0.55f -> { if (Random.nextFloat() < 0.4f) v.facing = -v.facing; setState(Mood.WALK, 2500 + Random.nextLong(6000)) }
            r < 0.92f -> setState(Mood.IDLE, 2000 + Random.nextLong(5000))
            else -> setState(Mood.SLEEP, 15_000 + Random.nextLong(25_000))
        }
    }

    private var lastX = -1; private var lastY = -1
    private fun place() {
        val v = view ?: return
        val nx = x.toInt(); val ny = y.toInt()
        if (nx == lastX && ny == lastY && v.isAttachedToWindow) return
        lastX = nx; lastY = ny
        lp.x = nx; lp.y = ny
        if (v.isAttachedToWindow) try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
    }

    // ---- touch: tap opens Claude, drag carries Pip, release drops him ----
    private var downRawX = 0f; private var downRawY = 0f; private var grabX = 0f; private var grabY = 0f
    private var dragging = false; private var lastMoveT = 0L; private var lastRawX = 0f; private var lastRawY = 0f
    private var touching = false
    private var longFired = false
    private val handler = Handler(Looper.getMainLooper())
    private val longPress = Runnable {
        if (touching && !dragging) {
            longFired = true; buzz(20); setState(Mood.HAPPY, 60_000)
            menu?.showMenu(x.toInt(), y.toInt(), vw, screenW)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private val touch = View.OnTouchListener { v, e ->
        val pv = v as PipView
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!pv.hits(e.x, e.y)) return@OnTouchListener false
                touching = true; dragging = false
                downRawX = e.rawX; downRawY = e.rawY; grabX = e.rawX - x; grabY = e.rawY - y
                lastRawX = e.rawX; lastRawY = e.rawY; lastMoveT = SystemClock.uptimeMillis()
                longFired = false
                handler.postDelayed(longPress, 420)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touching) return@OnTouchListener false
                val slop = 10 * dens
                if (longFired) return@OnTouchListener true
                if (!dragging && (abs(e.rawX - downRawX) > slop || abs(e.rawY - downRawY) > slop)) { handler.removeCallbacks(longPress); menu?.closeAll(notify = false); dragging = true; setState(Mood.DRAG, Long.MAX_VALUE / 4); buzz(8) }
                if (dragging) {
                    val now = SystemClock.uptimeMillis(); val dt = max(1L, now - lastMoveT) / 1000f
                    vx = vx * 0.5f + ((e.rawX - lastRawX) / dt) * 0.5f; vy = (e.rawY - lastRawY) / dt
                    lastRawX = e.rawX; lastRawY = e.rawY; lastMoveT = now
                    x = (e.rawX - grabX).coerceIn(0f, (screenW - vw).toFloat()); y = min(e.rawY - grabY, floorY)
                    place()
                }
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!touching) return@OnTouchListener false
                touching = false
                handler.removeCallbacks(longPress)
                if (longFired) { longFired = false; return@OnTouchListener true }
                if (dragging) { vy = vy.coerceIn(-1500f * dens, 1500f * dens); vx = vx.coerceIn(-1800f * dens, 1800f * dens); setState(Mood.FALL, Long.MAX_VALUE / 4) }
                else if (e.actionMasked == MotionEvent.ACTION_UP) onTap()
                dragging = false
                true
            }
            else -> false
        }
    }

    private fun onTap() {
        if (menu?.open == true) { menu?.closeAll(); return }
        buzz(15)
        setState(Mood.HAPPY, 1200)
        handler.postDelayed({ AppLinks.openClaude(this) }, 450)
    }

    // ---------- screenshot & recording ----------
    private fun setHidden(h: Boolean) {
        hidden = h
        view?.visibility = if (h) View.INVISIBLE else View.VISIBLE
    }

    private fun screenshot() {
        val acc = PipAccessibility.instance
        if (acc == null) { openSetup("shot"); return }
        setHidden(true)
        handler.postDelayed({ acc.screenshot() }, 280)
        handler.postDelayed({ setHidden(false); setState(Mood.HAPPY, 1000) }, 1600)
    }

    private fun openSetup(why: String) {
        try { startActivity(Intent(this, MainActivity::class.java).putExtra("setup", why).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    private fun askToRecord() {
        if (recorder?.active == true) { recorder?.stop(); return }
        setHidden(true)
        try { startActivity(Intent(this, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
        catch (_: Exception) { setHidden(false) }
    }

    private fun beginRecording(code: Int, data: Intent) {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification(true), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(1, notification(true), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } catch (_: Exception) { setHidden(false); return }
        val r = Recorder(wctx, wm) { uri -> recordingDone(uri) }
        recorder = r
        if (!r.start(code, data)) { recorder = null; setHidden(false); backToNormal(); toastNote("Recording could not start"); return }
        showPill()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showPill() {
        val tv = TextView(wctx).apply {
            textSize = 13f; setTextColor(android.graphics.Color.WHITE); typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = android.graphics.drawable.GradientDrawable().apply { setColor(android.graphics.Color.argb(220, 224, 50, 40)); cornerRadius = 40f * dens }
            setPadding((6 * dens).toInt(), (6 * dens).toInt(), (6 * dens).toInt(), (6 * dens).toInt())
            text = "  \u25CF  0:00   Stop  "
            setOnClickListener { recorder?.stop() }
        }
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = (10 * dens).toInt(); y = (60 * dens).toInt() }
        try { wm.addView(tv, p); pill = tv } catch (_: Exception) {}
    }

    private fun recordingDone(uri: Uri?) {
        pill?.let { try { wm.removeView(it) } catch (_: Exception) {} }; pill = null
        recorder = null
        setHidden(false); setState(Mood.HAPPY, 1200)
        backToNormal()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pipdone", "Pip recordings", NotificationManager.IMPORTANCE_DEFAULT))
        val b = Notification.Builder(this, "pipdone").setSmallIcon(android.R.drawable.ic_media_play).setAutoCancel(true)
        if (uri != null) {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            b.setContentTitle("Recording saved").setContentText("Movies › Pip Recordings · tap to watch")
                .setContentIntent(PendingIntent.getActivity(this, 5, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else b.setContentTitle("Recording didn't save").setContentText("Try again from Pip's menu")
        try { nm.notify(2, b.build()) } catch (_: Exception) {}
    }

    private fun backToNormal() {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(1, notification())
        } catch (_: Exception) {}
    }

    private fun toastNote(s: String) { try { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show() } catch (_: Exception) {} }
    private fun fmt(sec: Long) = "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"

    private fun buzz(ms: Long) {
        try {
            val vib = (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            vib.vibrate(VibrationEffect.createOneShot(ms, 60))
        } catch (_: Exception) {}
    }

    private fun notification(rec: Boolean = false): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pip", "Pip on screen", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while Pip walks on your screen"; setShowBadge(false)
        })
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val nap = PendingIntent.getService(this, 1, Intent(this, PipService::class.java).setAction(ACTION_NAP), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, PipService::class.java).setAction(ACTION_STOP), flags)
        if (rec) {
            val stopRec = PendingIntent.getService(this, 3, Intent(this, PipService::class.java).setAction(ACTION_STOP_REC), flags)
            return Notification.Builder(this, "pip")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("Pip is recording your screen")
                .setContentText("Tap Stop when you're done")
                .setContentIntent(stopRec).setOngoing(true)
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Stop recording", stopRec).build())
                .build()
        }
        return Notification.Builder(this, "pip")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Pip is walking around")
            .setContentText("Tap Pip for Claude · hold him for apps, screenshot and recording")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Nap", nap).build())
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Hide Pip", stop).build())
            .build()
    }

    override fun onDestroy() {
        running = false
        recorder?.stop()
        menu?.closeAll(notify = false)
        pill?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        Choreographer.getInstance().removeFrameCallback(this)
        try { unregisterReceiver(screenRx) } catch (_: Exception) {}
        try { getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener) } catch (_: Exception) {}
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
        super.onDestroy()
    }
}
