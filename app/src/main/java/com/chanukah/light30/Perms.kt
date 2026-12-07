package com.chanukah.light30

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/**
 * The two permissions a session can't start without, and the shortcuts to the exact Android setting.
 * (Screen pinning needs no permission: Android shows its own pin popup when the app asks.)
 */
object Perms {
    enum class P { HELPER, DND }

    // Android's Settings app understands these extras and flashes the matching row.
    private const val ARG_KEY = ":settings:fragment_args_key"
    private const val ARG_BUNDLE = ":settings:show_fragment_args"

    fun missing(c: Context): List<P> = buildList {
        if (!PhoneFreeService.isEnabled(c)) add(P.HELPER)
        if (!Dnd.hasAccess(c)) add(P.DND)
    }

    fun label(c: Context, p: P): String =
        c.getString(if (p == P.HELPER) R.string.perm_helper else R.string.perm_dnd)

    private fun withHighlight(i: Intent, key: String): Intent = i.apply {
        putExtra(ARG_KEY, key)
        putExtra(ARG_BUNDLE, Bundle().apply { putString(ARG_KEY, key) })
    }

    private fun startFirst(a: Activity, vararg intents: Intent): Boolean {
        for (i in intents) {
            try { a.startActivity(i); return true } catch (e: Exception) { /* try the next one */ }
        }
        return false
    }

    /** Opens the right screen. The Phone-free helper first shows a short how-to on Android 13+. */
    fun request(a: Activity, p: P) {
        if (p == P.HELPER && Build.VERSION.SDK_INT >= 33) {
            AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.a11y_guide_title)
                .setMessage(R.string.a11y_guide_msg)
                .setPositiveButton(R.string.a11y_open) { _, _ -> open(a, p) }
                .setNeutralButton(R.string.a11y_restricted) { _, _ ->
                    startFirst(
                        a,
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}"))
                    )
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        } else {
            open(a, p)
        }
    }

    private fun open(a: Activity, p: P) {
        when (p) {
            P.HELPER -> {
                val cn = ComponentName(a, PhoneFreeService::class.java).flattenToString()
                startFirst(
                    a,
                    // Android 14+: straight to this service's own page
                    Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, cn),
                    // Older: the accessibility list with our row highlighted
                    withHighlight(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), cn)
                )
            }
            P.DND -> startFirst(
                a,
                Intent("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", Uri.parse("package:${a.packageName}")),
                withHighlight(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), a.packageName)
            )
        }
        Toast.makeText(a, a.getString(R.string.gate_toast), Toast.LENGTH_LONG).show()
    }
}
