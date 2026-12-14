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

    @SuppressLint("ClickableViewAccessibility")
    private val touch = View.OnTouchListener { v, e ->
        val pv = v as PipView
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!pv.hits(e.x, e.y)) return@OnTouchListener false
                touching = true; dragging = false
                downRawX = e.rawX; downRawY = e.rawY; grabX = e.rawX - x; grabY = e.rawY - y
                lastRawX = e.rawX; lastRawY = e.rawY; lastMoveT = SystemClock.uptimeMillis()
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touching) return@OnTouchListener false
                val slop = 10 * dens
                if (!dragging && (abs(e.rawX - downRawX) > slop || abs(e.rawY - downRawY) > slop)) { dragging = true; setState(Mood.DRAG, Long.MAX_VALUE / 4); buzz(8) }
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
                if (dragging) { vy = vy.coerceIn(-1500f * dens, 1500f * dens); vx = vx.coerceIn(-1800f * dens, 1800f * dens); setState(Mood.FALL, Long.MAX_VALUE / 4) }
                else if (e.actionMasked == MotionEvent.ACTION_UP) onTap()
                dragging = false
                true
            }
            else -> false
        }
    }

    private fun onTap() {
        buzz(15)
        setState(Mood.HAPPY, 1200)
        Handler(Looper.getMainLooper()).postDelayed({ openClaude() }, 450)
    }

    private fun openClaude() {
        val i = packageManager.getLaunchIntentForPackage("com.anthropic.claude")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new"))
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(i) } catch (_: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
    }

    private fun buzz(ms: Long) {
        try {
            val vib = (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            vib.vibrate(VibrationEffect.createOneShot(ms, 60))
        } catch (_: Exception) {}
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pip", "Pip on screen", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while Pip walks on your screen"; setShowBadge(false)
        })
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val nap = PendingIntent.getService(this, 1, Intent(this, PipService::class.java).setAction(ACTION_NAP), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, PipService::class.java).setAction(ACTION_STOP), flags)
        return Notification.Builder(this, "pip")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Pip is walking around")
            .setContentText("Tap Pip to chat with Claude")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Nap", nap).build())
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Hide Pip", stop).build())
            .build()
    }

    override fun onDestroy() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        try { unregisterReceiver(screenRx) } catch (_: Exception) {}
        try { getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener) } catch (_: Exception) {}
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
        super.onDestroy()
    }
}
