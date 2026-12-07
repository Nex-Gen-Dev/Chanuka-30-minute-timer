package com.chanukah.light30

import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * Do Not Disturb for the session. Saves the user's own DND settings first and puts them back afterwards.
 * Calls from starred contacts and repeat callers still ring; everything else is silenced and hidden.
 */
object Dnd {
    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)
    private fun p(c: Context) = c.getSharedPreferences("chanukah", Context.MODE_PRIVATE)

    fun hasAccess(c: Context) = nm(c).isNotificationPolicyAccessGranted

    fun enable(c: Context) {
        try { enableUnsafe(c) } catch (e: Throwable) { Diag.error("Dnd", "enable failed", e) }
    }

    private fun enableUnsafe(c: Context) {
        if (!hasAccess(c)) return
        val n = nm(c)
        val prefs = p(c)
        if (!prefs.getBoolean("dnd_on", false)) {
            val pol = n.notificationPolicy
            prefs.edit()
                .putBoolean("dnd_on", true)
                .putInt("dnd_filter", n.currentInterruptionFilter)
                .putInt("dnd_cat", pol.priorityCategories)
                .putInt("dnd_call", pol.priorityCallSenders)
                .putInt("dnd_msg", pol.priorityMessageSenders)
                .putInt("dnd_eff", pol.suppressedVisualEffects)
                .apply()
        }
        var cats = NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
            NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS
        if (Build.VERSION.SDK_INT >= 28) {
            cats = cats or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or
                NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA
        }
        val hide = NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON or
            NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_OFF or
            NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or
            NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS or
            NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT or
            NotificationManager.Policy.SUPPRESSED_EFFECT_STATUS_BAR or
            NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE or
            NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST
        try {
            n.notificationPolicy = NotificationManager.Policy(
                cats,
                NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                hide
            )
            n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } catch (e: Exception) { /* access was revoked mid-way; nothing to undo beyond restore() */ }
    }

    /** No-op unless we changed something. */
    fun restore(c: Context) {
        val prefs = p(c)
        if (!prefs.getBoolean("dnd_on", false)) return
        val n = nm(c)
        try {
            if (hasAccess(c)) {
                n.notificationPolicy = NotificationManager.Policy(
                    prefs.getInt("dnd_cat", 0),
                    prefs.getInt("dnd_call", NotificationManager.Policy.PRIORITY_SENDERS_ANY),
                    prefs.getInt("dnd_msg", NotificationManager.Policy.PRIORITY_SENDERS_ANY),
                    prefs.getInt("dnd_eff", 0)
                )
                n.setInterruptionFilter(prefs.getInt("dnd_filter", NotificationManager.INTERRUPTION_FILTER_ALL))
            }
        } catch (e: Exception) { /* ignore */ }
        prefs.edit().putBoolean("dnd_on", false).apply()
    }
}
