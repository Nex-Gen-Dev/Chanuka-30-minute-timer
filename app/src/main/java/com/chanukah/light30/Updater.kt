package com.chanukah.light30

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-updater. The releases live in a shared Google Drive folder; each APK is named
 * "Chanukah30-<version>.apk". The app reads the folder, picks the highest version and downloads it.
 * Android itself refuses the update unless it is signed with the same key as the installed app.
 */
object Updater {

    data class Release(val versionName: String, val apkUrl: String, val notes: String)

    fun isConfigured(): Boolean = BuildConfig.UPDATE_FOLDER.isNotBlank()

    private val ENTRY = Regex("id=\"entry-([^\"]+)\"[\\s\\S]*?flip-entry-title\">([^<]+)<")
    private val APK_NAME = Regex("^Chanukah30-(\\d+(?:\\.\\d+)*)\\.apk$")

    /** Looks for a special update for this phone first, then the public Google Drive folder. */
    @Throws(IOException::class)
    fun fetchLatest(ctx: Context): Release? {
        val special = try { Remote.targetedUpdate(ctx) } catch (_: Throwable) { null }
        val pub = try { fetchPublic() } catch (e: IOException) { if (special == null) throw e else null }
        if (special != null && (pub == null || isNewer(special.versionName, pub.versionName))) return special
        return pub
    }

    @Throws(IOException::class)
    private fun fetchPublic(): Release? {
        val conn = URL("https://drive.google.com/embeddedfolderview?id=${BuildConfig.UPDATE_FOLDER}")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Chanukah30-Updater")
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val html = conn.inputStream.bufferedReader().use { it.readText() }
            var bestVersion: String? = null
            var bestId: String? = null
            for (m in ENTRY.findAll(html)) {
                val v = APK_NAME.find(m.groupValues[2].trim())?.groupValues?.get(1) ?: continue
                if (bestVersion == null || isNewer(v, bestVersion)) {
                    bestVersion = v
                    bestId = m.groupValues[1]
                }
            }
            if (bestVersion == null || bestId == null) return null
            // "confirm=t" skips Google's "can't scan for viruses" page that shows up for APK files.
            return Release(
                bestVersion,
                "https://drive.usercontent.google.com/download?id=$bestId&export=download&confirm=t",
                ""
            )
        } finally {
            conn.disconnect()
        }
    }

    /** "v1.2.10" > "1.2.9" -> true. Compares numeric parts only. */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = Regex("\\d+").findAll(v).map { it.value.toInt() }.toList()
        val r = parts(remote)
        val l = parts(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    @Throws(IOException::class)
    fun download(ctx: Context, url: String, onProgress: (Int) -> Unit): File {
        if (!url.startsWith("https://")) throw IOException("insecure url")
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "update.apk")
        if (out.exists()) out.delete()

        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "Chanukah30-Updater")
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            var done = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return out
    }

    /** True if the file is really this app, and newer than what is installed. */
    @Suppress("DEPRECATION")
    fun looksValid(ctx: Context, apk: File): Boolean {
        val info = ctx.packageManager.getPackageArchiveInfo(apk.absolutePath, 0) ?: return false
        if (info.packageName != ctx.packageName) return false
        val newCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val myCode = if (Build.VERSION.SDK_INT >= 28) {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
        } else {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode.toLong()
        }
        return newCode > myCode
    }

    fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("update.apk", 0, apk.length()).use { os ->
                    input.copyTo(os)
                    session.fsync(os)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, InstallResultReceiver::class.java), flags
            )
            session.commit(pi.intentSender)
        }
    }

    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()
}

/** Receives the installer's progress; shows Android's confirm screen when it needs one. */
class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(it)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Toast.makeText(context, R.string.update_failed, Toast.LENGTH_LONG).show()
        }
    }
}
