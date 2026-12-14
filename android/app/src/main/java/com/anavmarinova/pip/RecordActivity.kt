package com.anavmarinova.pip

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Invisible screen that asks Android "Start recording?" and hands the answer to Pip. */
class RecordActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(mpm.createScreenCaptureIntent(), 7)
    }
    @Deprecated("") override fun onActivityResult(req: Int, code: Int, data: Intent?) {
        if (req == 7 && code == RESULT_OK && data != null) {
            startService(Intent(this, PipService::class.java).setAction(PipService.ACTION_RECORD_GO)
                .putExtra("code", code).putExtra("data", data))
        } else startService(Intent(this, PipService::class.java).setAction(PipService.ACTION_SHOW))
        finish()
    }
}
