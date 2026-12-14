package com.anavmarinova.pip

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/** Ana's app shelf: artifacts and tools, opened from Pip's menu. */
data class AppLink(val name: String, val url: String, val color: Int, val pkg: String = "")

object AppLinks {
    private val DEFAULT = listOf(
        AppLink("Kasetka", "https://anavmarinova-art.github.io/kasetka/", 0xffe8624a.toInt(), "com.anavmarinova.kasetka"),
        AppLink("Exacto print studio", "https://claude.ai/artifact/Xa5a5zjGRkdcJSyAYs92GS", 0xff3d7be0.toInt()),
        AppLink("Cutline projector", "https://claude.ai/artifact/Btt6jTx1RMHCSY6NZ8S7Xk", 0xff9b59d0.toInt()),
        AppLink("Cookie Cutter & Stencil", "https://claude.ai/artifact/5Sds6X9gNCe8CRBXzEbbin", 0xffd89a3a.toInt()),
        AppLink("Ember Stitch", "https://claude.ai/artifact/2WfyWtuuXbV5giqxN7nmag", 0xffe0533d.toInt()),
        AppLink("Silk Keychain Studio", "https://claude.ai/artifact/G5CsedBH7S6E1D67nAaxBP", 0xffcf6fa8.toInt()),
        AppLink("Fortress Food", "https://claude.ai/artifact/Q2t1M37GGaycedq8U6czXk", 0xff5a9e4b.toInt()),
        AppLink("Glow Journey", "https://claude.ai/artifact/GxLfb2234hwPpgZE4HAhgy", 0xfff0a63a.toInt()),
        AppLink("Домашно Helper", "https://claude.ai/artifact/Nhz5xK2X6uZYz8pYXamxuW", 0xff4aa3b8.toInt()),
        AppLink("Светещи думи", "https://claude.ai/artifact/UqfSwYacVUbekRAsJ9RY76", 0xffe7b33a.toInt()),
        AppLink("Блокови стълби", "https://claude.ai/artifact/PcDiXNzD6Aq6FfwKkwkNe2", 0xff6c8fd6.toInt()),
        AppLink("Spin & Do", "https://claude.ai/artifact/5siuZ84aicD5Bpcki5eeMT", 0xffec6f8f.toInt()),
        AppLink("Now Next Later", "https://claude.ai/artifact/Jaw1cVqLpKvWpvH8D6JL7v", 0xff7c5cff.toInt()),
        AppLink("Ana's Document Wallet", "https://claude.ai/artifact/6NXPNETFxsPfR8CanoysED", 0xff8a6d4b.toInt()),
        AppLink("Bruno M 1 build", "https://claude.ai/artifact/KT5zGsakdk4qRc7LUJHjuL", 0xff5f6b7a.toInt()),
        AppLink("Coo-Dex", "https://claude.ai/artifact/2f7L3Pk3Ro6Pd14iu2jNSx", 0xff3fa58a.toInt()),
        AppLink("Agent Shift Tracker", "https://claude.ai/artifact/B4VYDqc3tw9ryotKGMi6kL", 0xff2f8f6f.toInt()),
        AppLink("Occupancy status guide", "https://claude.ai/artifact/6yu3nJhEELsELp4QfjchF2", 0xff4a78c2.toInt()),
        AppLink("CSAT Root Cause", "https://claude.ai/artifact/B2XRqz3xvnW3D6vG3RVx5s", 0xffc25a5a.toInt()),
        AppLink("Discbound planner", "https://claude.ai/artifact/KX97KWEF7HQFA7MMN5Psgs", 0xffb07ad0.toInt()),
        AppLink("All my artifacts", "https://claude.ai/artifacts", 0xff888888.toInt())
    )
    private val COLORS = intArrayOf(0xffe8624a.toInt(), 0xff3d7be0.toInt(), 0xff9b59d0.toInt(), 0xff5a9e4b.toInt(), 0xffcf6fa8.toInt(), 0xffd89a3a.toInt())

    fun all(c: Context): List<AppLink> {
        val s = c.getSharedPreferences("pip", Context.MODE_PRIVATE).getString("apps", null) ?: return DEFAULT
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> AppLink(o.getString("n"), o.getString("u"), o.getInt("c"), o.optString("p")) } }
        } catch (_: Exception) { DEFAULT }
    }

    private fun save(c: Context, list: List<AppLink>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("n", it.name).put("u", it.url).put("c", it.color).put("p", it.pkg)) }
        c.getSharedPreferences("pip", Context.MODE_PRIVATE).edit().putString("apps", a.toString()).apply()
    }

    fun add(c: Context, name: String, url: String) { val l = all(c); save(c, listOf(AppLink(name, url, COLORS[l.size % COLORS.size])) + l) }
    fun remove(c: Context, index: Int) { val l = all(c).toMutableList(); if (index in l.indices) { l.removeAt(index); save(c, l) } }
    fun reset(c: Context) = c.getSharedPreferences("pip", Context.MODE_PRIVATE).edit().remove("apps").apply()

    fun addApp(c: Context, name: String, pkg: String) { val l = all(c); save(c, listOf(AppLink(name, "", COLORS[l.size % COLORS.size], pkg)) + l) }

    @Suppress("DEPRECATION")
    private fun installedInfos(c: Context): List<ApplicationInfo> = try {
        if (Build.VERSION.SDK_INT >= 33) c.packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        else c.packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
    } catch (_: Exception) { emptyList() }

    /** Web apps installed with Chrome's "Install app" (WebAPKs): their web address -> package. */
    private fun webApks(c: Context): List<Pair<String, String>> = installedInfos(c).mapNotNull { ai ->
        val md = ai.metaData ?: return@mapNotNull null
        val start = md.getString("org.chromium.webapk.shell_apk.scope") ?: md.getString("org.chromium.webapk.shell_apk.startUrl") ?: return@mapNotNull null
        start to ai.packageName
    }

    private fun norm(u: String) = u.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    /** The installed app for this shelf entry, if any: its own package, or a matching installed web app. */
    fun installedPkg(c: Context, a: AppLink, cache: List<Pair<String, String>>? = null): String? {
        if (a.pkg.isNotEmpty() && c.packageManager.getLaunchIntentForPackage(a.pkg) != null) return a.pkg
        if (a.url.isEmpty()) return null
        val u = norm(a.url)
        return (cache ?: webApks(c)).firstOrNull { (scope, _) -> val s = norm(scope); s.isNotEmpty() && (u.startsWith(s) || s.startsWith(u)) }?.second
    }

    /** Marks every shelf entry that is installed on this phone. */
    fun installedMap(c: Context): Map<AppLink, String> { val w = webApks(c); return all(c).mapNotNull { a -> installedPkg(c, a, w)?.let { a to it } }.toMap() }

    /** Phone apps that can be put on the shelf. */
    fun launchable(c: Context): List<Pair<String, String>> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val list = c.packageManager.queryIntentActivities(i, 0)
        return list.map { it.loadLabel(c.packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != c.packageName }.distinctBy { it.second }.sortedBy { it.first.lowercase() }
    }

    /** Installed app first (Kasetka phone app, an installed web app), otherwise the link in the browser. */
    fun open(c: Context, a: AppLink) {
        val pkg = installedPkg(c, a)
        val i = (if (pkg != null) c.packageManager.getLaunchIntentForPackage(pkg) else null)
            ?: (if (a.url.isNotEmpty()) Intent(Intent.ACTION_VIEW, Uri.parse(a.url)) else return)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (_: Exception) {}
    }

    fun openClaude(c: Context) {
        val i = c.packageManager.getLaunchIntentForPackage("com.anthropic.claude")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new"))
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (_: Exception) {
            try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://claude.ai/new")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
    }
}
