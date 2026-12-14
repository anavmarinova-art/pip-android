package com.anavmarinova.pip

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Brings Pip back after a restart or an app update, if he was out before. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val update = i.action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (Prefs.wanted(c) && (update || Prefs.onBoot(c))) {
            try { PipService.start(c) } catch (_: Exception) {}
        }
    }
}
