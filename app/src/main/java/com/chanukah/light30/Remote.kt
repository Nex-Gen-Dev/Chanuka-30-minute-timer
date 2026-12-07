package com.chanukah.light30

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

/**
 * Talks to the developer's server: anonymous usage counts (can be switched off in Settings) and the
 * remote settings (playlist for the last 5 minutes, colour theme). Every call is best-effort; if the
 * phone is offline the app simply uses what it already has.
 */
object Remote {
    private fun p(c: Context) = c.getSharedPreferences("chanukah", Context.MODE_PRIVATE)
    private fun base() = BuildConfig.LOG_URL.trimEnd('/')

    fun statsEnabled(c: Context) = p(c).getBoolean("stats", true)
    fun setStatsEnabled(c: Context, on: Boolean) = p(c).edit().putBoolean("stats", on).apply()

    fun installId(c: Context): String {
        var id = p(c).getString("install_id", null)
        if (id == null) { id = UUID.randomUUID().toString(); p(c).edit().putString("install_id", id).apply() }
        return id
    }

    private fun deviceName(c: Context): String = try {
        android.provider.Settings.Global.getString(c.contentResolver, "device_name") ?: ""
    } catch (_: Throwable) { "" }

    private var lastLockout = 0L

    /** type: open | start | complete | lockout | emergency | play */
    fun event(c: Context, type: String, title: String = "") {
        if (base().isEmpty() || !statsEnabled(c)) return
        if (type == "lockout") { // can happen often; send at most one every 10 s
            val now = SystemClock.elapsedRealtime()
            if (now - lastLockout < 10_000) return
            lastLockout = now
        }
        val app = c.applicationContext
        val json = JSONObject()
            .put("id", installId(app)).put("event", type).put("title", title)
            .put("model", Build.MODEL).put("manufacturer", Build.MANUFACTURER)
            .put("deviceName", deviceName(app))
            .put("os", "Android ${Build.VERSION.RELEASE}").put("api", Build.VERSION.SDK_INT)
            .put("version", BuildConfig.VERSION_NAME).put("locale", Locale.getDefault().toString())
            .toString()
        Thread {
            try {
                val conn = URL(base() + "/api/event").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(json.toByteArray()) }
                conn.responseCode; conn.disconnect()
            } catch (_: Throwable) { }
        }.start()
    }

    /** Downloads the remote settings and keeps a copy for next time. */
    fun fetchConfig(c: Context) {
        if (base().isEmpty()) return
        val app = c.applicationContext
        Thread {
            try {
                val conn = URL(base() + "/api/config?id=" + installId(app)).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                if (conn.responseCode in 200..299) {
                    val text = conn.inputStream.bufferedReader().readText()
                    JSONObject(text) // must be valid
                    p(app).edit().putString("remote_cfg", text).apply()
                }
                conn.disconnect()
            } catch (_: Throwable) { }
        }.start()
    }

    private fun cfg(c: Context): JSONObject? = try {
        p(c).getString("remote_cfg", null)?.let { JSONObject(it) }
    } catch (_: Throwable) { null }

    /** Feature switch set for this phone's group on the dashboard. */
    fun flag(c: Context, key: String): Boolean = try {
        cfg(c)?.optJSONObject("flags")?.optBoolean(key, false) ?: false
    } catch (_: Throwable) { false }

    /** Asks the server whether a special update is meant for this phone. */
    fun targetedUpdate(c: Context): Updater.Release? {
        if (base().isEmpty()) return null
        val conn = URL(base() + "/api/update?id=" + installId(c) + "&c=" + BuildConfig.VERSION_CODE).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000; conn.readTimeout = 8000
            if (conn.responseCode !in 200..299) return null
            val o = JSONObject(conn.inputStream.bufferedReader().readText())
            val url = o.optString("url"); val name = o.optString("versionName")
            if (url.isEmpty() || name.isEmpty()) return null
            return Updater.Release(name, url, o.optString("notes"))
        } finally { conn.disconnect() }
    }

    class Track(val title: String, val url: String)

    /** The playlist chosen on the dashboard; empty means "use the built-in radio streams". */
    fun playlist(c: Context): List<Track> = try {
        val a: JSONArray = cfg(c)?.optJSONArray("playlist") ?: JSONArray()
        (0 until a.length()).mapNotNull {
            val o = a.getJSONObject(it)
            val u = o.optString("url")
            if (u.startsWith("https://")) Track(o.optString("title", u), u) else null
        }
    } catch (_: Throwable) { emptyList() }

    /** A colour from the active theme (dashboard), or [def]. */
    fun color(c: Context, key: String, def: String): Int {
        val s = try { cfg(c)?.optJSONObject("theme")?.optString(key, "") ?: "" } catch (_: Throwable) { "" }
        return try { Color.parseColor(if (s.isEmpty()) def else s) } catch (_: Throwable) { Color.parseColor(def) }
    }
}
