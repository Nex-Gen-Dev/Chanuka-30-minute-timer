package com.chanukah.light30

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Application class: installs the crash recorder as early as possible (covers receivers/services too). */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.install(this)
    }
}

/**
 * Small on-device diary: what happened, what was pressed, and the full stack trace of any crash.
 * Stays on the phone until the person chooses to share it. Contains no personal data.
 */
object Diag {
    private const val FILE = "diag.txt"
    private const val MAX = 150_000
    private var app: Context? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun install(c: Application) {
        app = c.applicationContext
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                append("CRASH in thread '${t.name}':\n$sw")
                c.getSharedPreferences("chanukah", Context.MODE_PRIVATE).edit().putBoolean("crashed", true).commit()
            } catch (_: Throwable) { }
            old?.uncaughtException(t, e)
        }
        log("App", "process start v${BuildConfig.VERSION_NAME}")
    }

    @Synchronized
    private fun append(line: String) {
        val c = app ?: return
        try {
            val f = File(c.filesDir, FILE)
            if (f.length() > MAX) {
                val keep = f.readText().takeLast(MAX / 2)
                f.writeText(keep)
            }
            f.appendText("${fmt.format(Date())}  $line\n")
        } catch (_: Throwable) { }
    }

    fun log(tag: String, msg: String) {
        android.util.Log.i("Chanukah30", "$tag: $msg")
        append("$tag: $msg")
    }

    fun error(tag: String, msg: String, e: Throwable) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        android.util.Log.e("Chanukah30", "$tag: $msg", e)
        append("ERROR $tag: $msg\n$sw")
    }

    /** Runs [block]; a failure is recorded and swallowed so one failing feature can't take the app down. */
    inline fun safe(tag: String, block: () -> Unit) {
        try { block() } catch (e: Throwable) { error(tag, "step failed", e) }
    }

    fun crashedLastTime(c: Context): Boolean =
        c.getSharedPreferences("chanukah", Context.MODE_PRIVATE).getBoolean("crashed", false)

    fun clearCrashFlag(c: Context) =
        c.getSharedPreferences("chanukah", Context.MODE_PRIVATE).edit().putBoolean("crashed", false).apply()

    private fun deviceInfo(c: Context): String {
        val s = Session
        return buildString {
            appendLine("Chanukah30 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.BRAND} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}, ${Build.DISPLAY}")
            appendLine("Locale ${Locale.getDefault()}  uptime ${SystemClock.elapsedRealtime() / 1000}s")
            val m = c.resources.displayMetrics
            appendLine("Screen ${m.widthPixels}x${m.heightPixels} @${m.densityDpi}dpi")
            appendLine("Helper on: ${PhoneFreeService.isEnabled(c)}, DND access: ${Dnd.hasAccess(c)}")
            appendLine("Session active: ${s.active(c)}")
        }
    }

    private fun report(c: Context, name: String): String {
        val body = StringBuilder("Name: $name\n").append(deviceInfo(c)).appendLine().appendLine("---- app diary ----")
        try { body.append(File(c.filesDir, FILE).readText().takeLast(70_000)) } catch (_: Throwable) { body.appendLine("(empty)") }
        body.appendLine().appendLine("---- system log (this app) ----")
        try {
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "600"))
            body.append(p.inputStream.bufferedReader().readText().takeLast(60_000))
        } catch (e: Throwable) { body.appendLine("(unavailable: ${e.message})") }
        return body.toString()
    }

    private const val PENDING = "pending_report.txt"

    /** Returns null on success, otherwise a short reason. */
    private fun upload(text: String): String? = try {
        val conn = java.net.URL(BuildConfig.LOG_URL.trimEnd('/') + "/api/log").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = 15000; conn.readTimeout = 25000
        conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        conn.outputStream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        conn.disconnect()
        if (code in 200..299) null else "HTTP $code"
    } catch (e: Throwable) { e.javaClass.simpleName + ": " + (e.message ?: "") }

    /** A report that couldn't be sent is tried again each time the app opens. */
    fun retryPending(c: Context) {
        val f = File(c.filesDir, PENDING)
        if (!f.exists() || BuildConfig.LOG_URL.isEmpty()) return
        Thread {
            try { if (upload(f.readText()) == null) f.delete() } catch (_: Throwable) { }
        }.start()
    }

    /** Asks for a name, then uploads the full report to the developer's server. Falls back to the share sheet. */
    fun sendReport(a: android.app.Activity) {
        if (BuildConfig.LOG_URL.isEmpty()) { share(a); return }
        val input = android.widget.EditText(a).apply {
            hint = a.getString(R.string.log_name_hint)
            setSingleLine()
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0x99FFFFFF.toInt())
        }
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(a).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        android.app.AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.log_dialog_title)
            .setView(box)
            .setPositiveButton(R.string.crash_send) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "-" }
                Thread {
                    val text = report(a, name)
                    try { File(a.filesDir, PENDING).writeText(text) } catch (_: Throwable) { }
                    val err = upload(text)
                    if (err == null) try { File(a.filesDir, PENDING).delete() } catch (_: Throwable) { }
                    else error("Diag", "upload failed: $err", RuntimeException(err))
                    a.runOnUiThread {
                        if (err == null) android.widget.Toast.makeText(a, R.string.log_sent, android.widget.Toast.LENGTH_LONG).show()
                        else android.widget.Toast.makeText(a, a.getString(R.string.log_failed) + " ($err)", android.widget.Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
            .setNeutralButton(R.string.log_share) { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "-" }
                Thread {
                    val text = report(a, name)
                    a.runOnUiThread {
                        try {
                            val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Chanukah30 log", text))
                            android.widget.Toast.makeText(a, R.string.log_copied, android.widget.Toast.LENGTH_LONG).show()
                        } catch (_: Throwable) { }
                        shareText(a, text)
                    }
                }.start()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** For phones in a group with the "autoLog" flag: sends a report without asking. */
    fun autoUpload(c: Context, label: String) {
        if (!Remote.flag(c, "autoLog") || BuildConfig.LOG_URL.isEmpty()) return
        Thread {
            val text = report(c, "auto/$label")
            val err = upload(text)
            if (err != null) error("Diag", "auto upload failed: $err", RuntimeException(err))
        }.start()
    }

    private fun shareText(c: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "30 Minutes of Chanukah log")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try { c.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Throwable) { error("Diag", "share failed", e) }
    }

    /** Shares the diary plus this app's own system log through Android's share sheet. */
    fun share(c: Context) {
        val body = StringBuilder(deviceInfo(c)).appendLine().appendLine("---- app diary ----")
        try { body.append(File(c.filesDir, FILE).readText().takeLast(70_000)) } catch (_: Throwable) { body.appendLine("(empty)") }
        body.appendLine().appendLine("---- system log (this app) ----")
        try {
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "600"))
            body.append(p.inputStream.bufferedReader().readText().takeLast(60_000))
        } catch (e: Throwable) { body.appendLine("(unavailable: ${e.message})") }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "30 Minutes of Chanukah log")
            putExtra(Intent.EXTRA_TEXT, body.toString())
        }
        try {
            c.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Throwable) { error("Diag", "share failed", e) }
    }
}
