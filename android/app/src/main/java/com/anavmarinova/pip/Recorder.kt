package com.anavmarinova.pip

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Records the screen to Movies/Pip Recordings as an MP4 (picture only). */
class Recorder(private val c: Context, private val wm: WindowManager, private val onStopped: (Uri?) -> Unit) {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var rec: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    var active = false; private set
    var startedAt = 0L; private set

    fun start(code: Int, data: Intent): Boolean {
        try {
            val mpm = c.getSystemService(MediaProjectionManager::class.java)
            val p = mpm.getMediaProjection(code, data) ?: return false
            projection = p
            val b = wm.currentWindowMetrics.bounds
            val scale = minOf(1f, 1920f / max(b.width(), b.height()))
            val w = ((b.width() * scale) / 16f).roundToInt() * 16
            val h = ((b.height() * scale) / 16f).roundToInt() * 16
            val dpi = c.resources.displayMetrics.densityDpi

            val name = "Pip recording " + SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.US).format(Date()) + ".mp4"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Pip Recordings")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val u = c.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            uri = u
            val fd = c.contentResolver.openFileDescriptor(u, "w") ?: return false
            pfd = fd

            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c) else MediaRecorder()
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            r.setVideoSize(w, h)
            r.setVideoFrameRate(30)
            r.setVideoEncodingBitRate(8_000_000)
            r.setOutputFile(fd.fileDescriptor)
            r.prepare()
            rec = r

            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { if (active) stop() }
            }, Handler(Looper.getMainLooper()))
            display = p.createVirtualDisplay("pip-rec", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            r.start()
            active = true; startedAt = System.currentTimeMillis()
            return true
        } catch (_: Exception) {
            cleanup(false); return false
        }
    }

    fun stop() {
        if (!active) return
        active = false
        cleanup(true)
    }

    private fun cleanup(keep: Boolean) {
        var ok = keep
        try { rec?.stop() } catch (_: Exception) { ok = false }
        try { rec?.release() } catch (_: Exception) {}
        try { display?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        val u = uri
        if (u != null) {
            if (ok) c.contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            else try { c.contentResolver.delete(u, null, null) } catch (_: Exception) {}
        }
        rec = null; display = null; projection = null; pfd = null; uri = null
        onStopped(if (ok) u else null)
    }
}
