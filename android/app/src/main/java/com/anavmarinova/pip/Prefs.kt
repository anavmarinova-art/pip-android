package com.anavmarinova.pip

import android.content.Context

/** Small settings store shared by the screen and the walking service. */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("pip", Context.MODE_PRIVATE)

    fun size(c: Context) = sp(c).getInt("size", 1)              // 0 small, 1 medium, 2 large
    fun setSize(c: Context, v: Int) = sp(c).edit().putInt("size", v).apply()

    fun whimsy(c: Context) = sp(c).getBoolean("whimsy", false)
    fun setWhimsy(c: Context, v: Boolean) = sp(c).edit().putBoolean("whimsy", v).apply()

    fun onBoot(c: Context) = sp(c).getBoolean("boot", true)
    fun setOnBoot(c: Context, v: Boolean) = sp(c).edit().putBoolean("boot", v).apply()

    /** Whether Ana wants Pip out on the screen (survives restarts). */
    fun wanted(c: Context) = sp(c).getBoolean("wanted", false)
    fun setWanted(c: Context, v: Boolean) = sp(c).edit().putBoolean("wanted", v).apply()

    fun widthDp(c: Context) = when (size(c)) { 0 -> 64f; 2 -> 112f; else -> 86f }
}
