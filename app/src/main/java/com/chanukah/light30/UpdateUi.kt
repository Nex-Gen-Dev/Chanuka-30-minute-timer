package com.chanukah.light30

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast

/** The dialogs around [Updater], shared by the main screen and the setup screen. */
object UpdateUi {

    private fun builder(a: Activity) = AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
    private fun dp(a: Activity, v: Int) = (v * a.resources.displayMetrics.density).toInt()

    /** Quietly checks at most every 6 hours; only speaks up if there is something new. */
    fun maybeAuto(a: Activity, canShow: () -> Boolean) {
        val prefs = a.getSharedPreferences("chanukah", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - prefs.getLong("lastUpdateCheck", 0L) > 6L * 3600_000L) {
            check(a, manual = false, canShow = canShow)
        }
    }

    fun check(a: Activity, manual: Boolean, canShow: () -> Boolean = { true }) {
        if (!Updater.isConfigured() && BuildConfig.LOG_URL.isEmpty()) {
            if (manual) Toast.makeText(a, R.string.update_not_configured, Toast.LENGTH_LONG).show()
            return
        }
        Thread {
            val result = runCatching { Updater.fetchLatest(a) }
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                result.onSuccess { rel ->
                    a.getSharedPreferences("chanukah", Context.MODE_PRIVATE)
                        .edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                    if (rel != null && Updater.isNewer(rel.versionName, BuildConfig.VERSION_NAME)) {
                        if (canShow()) showUpdateDialog(a, rel)
                    } else if (manual) {
                        Toast.makeText(a, a.getString(R.string.up_to_date, BuildConfig.VERSION_NAME), Toast.LENGTH_LONG).show()
                    }
                }.onFailure {
                    if (manual) Toast.makeText(a, R.string.update_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun showUpdateDialog(a: Activity, rel: Updater.Release) {
        builder(a)
            .setTitle(R.string.update_available)
            .setMessage(a.getString(R.string.update_msg, rel.versionName, rel.notes.take(600)))
            .setPositiveButton(R.string.update_now) { _, _ -> startDownload(a, rel) }
            .setNegativeButton(R.string.later, null)
            .show()
    }

    private fun startDownload(a: Activity, rel: Updater.Release) {
        if (!Updater.canInstall(a)) {
            builder(a)
                .setTitle(R.string.allow_install_title)
                .setMessage(R.string.allow_install_msg)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    a.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}"))
                    )
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val progress = TextView(a).apply {
            text = a.getString(R.string.downloading, 0)
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(a, 24), dp(a, 16), dp(a, 24), dp(a, 8))
        }
        val dlg = builder(a).setTitle(R.string.update_available).setView(progress).setCancelable(false).show()
        Thread {
            try {
                val apk = Updater.download(a, rel.apkUrl) { pct ->
                    a.runOnUiThread { progress.text = a.getString(R.string.downloading, pct) }
                }
                if (!Updater.looksValid(a, apk)) {
                    apk.delete()
                    a.runOnUiThread {
                        dlg.dismiss()
                        Toast.makeText(a, R.string.update_bad_file, Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                a.runOnUiThread { dlg.dismiss() }
                Updater.install(a, apk)
            } catch (e: Exception) {
                a.runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(a, R.string.update_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
