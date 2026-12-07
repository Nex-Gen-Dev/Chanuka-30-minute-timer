package com.chanukah.light30

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.ZonedDateTime

/** Device-owner hook for the optional strict mode. Does nothing by itself. */
class AdminReceiver : DeviceAdminReceiver()

/** Daily "time to light the candles" reminder, only on the 8 nights of Chanukah. */
object Reminder {
    private const val CHANNEL = "candles"
    private const val NOTIF_ID = 30

    private fun prefs(c: Context) = c.getSharedPreferences("chanukah", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("rem_enabled", true)
    fun hour(c: Context) = prefs(c).getInt("rem_hour", 16)
    fun minute(c: Context) = prefs(c).getInt("rem_min", 30)

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("rem_enabled", on).apply()
        schedule(c)
    }

    fun setTime(c: Context, h: Int, m: Int) {
        prefs(c).edit().putInt("rem_hour", h).putInt("rem_min", m).apply()
        schedule(c)
    }

    private fun pending(c: Context): PendingIntent =
        PendingIntent.getBroadcast(
            c, 1, Intent(c, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** (Re)schedules the next reminder. Safe to call any time. */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = pending(c)
        am.cancel(pi)
        if (!enabled(c)) return
        val at = nextTrigger(c) ?: return
        // Inexact (no special permission needed); may arrive a few minutes late in Doze.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun nextTrigger(c: Context): Long? {
        val now = ZonedDateTime.now()
        for (i in 0..10) {
            val day = now.toLocalDate().plusDays(i.toLong())
            val t = day.atTime(hour(c), minute(c)).atZone(now.zone)
            if (t.isAfter(now) && Chanukah.nightForEvening(day) in 1..8) {
                return t.toInstant().toEpochMilli()
            }
        }
        return null
    }

    fun notifyNow(c: Context, night: Int) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, c.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            c, 2, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_flame)
            .setContentTitle(c.getString(R.string.notif_title))
            .setContentText(c.getString(R.string.notif_text_fmt, night))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID, n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val night = Chanukah.tonight()
        if (Reminder.enabled(context) && night in 1..8) Reminder.notifyNow(context, night)
        Reminder.schedule(context)
    }
}

/** Alarms are lost on reboot and on app update, so put them back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminder.schedule(context)
    }
}
