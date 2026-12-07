package com.chanukah.light30

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/**
 * The one source of truth for a running 30-minute session.
 *
 * Phases:
 *  - SLEEP : screen is allowed to sleep; any wake-up is put straight back to sleep (needs the helper service)
 *  - SCREEN: candles + countdown on screen, phone held on that screen (the last 5 minutes, or the whole
 *            session when screen-sleep is off)
 */
object Session {
    const val TOTAL_MS = 30L * 60L * 1000L
    const val FINAL_MS = 5L * 60L * 1000L
    const val ACTION_FINAL = "com.chanukah.light30.FINAL"
    const val ACTION_END = "com.chanukah.light30.END"

    enum class Phase { NONE, SLEEP, SCREEN }

    private fun p(c: Context) = c.getSharedPreferences("chanukah", Context.MODE_PRIVATE)

    fun bootCount(c: Context): Int =
        try { Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (e: Exception) { -1 }

    fun active(c: Context) = p(c).getBoolean("active", false)

    fun remainingMs(c: Context): Long {
        val boot = bootCount(c)
        // Same boot: monotonic clock, so changing the phone's clock can't shorten the session.
        return if (boot >= 0 && boot == p(c).getInt("boot", -2)) {
            p(c).getLong("endElapsed", 0L) - SystemClock.elapsedRealtime()
        } else {
            p(c).getLong("endWall", 0L) - System.currentTimeMillis()
        }
    }

    fun running(c: Context) = active(c) && remainingMs(c) > 0

    fun phase(c: Context): Phase {
        if (!running(c)) return Phase.NONE
        return if (p(c).getBoolean("sleep", false) && remainingMs(c) > FINAL_MS) Phase.SLEEP else Phase.SCREEN
    }

    // ---- user option -------------------------------------------------------
    fun sleepPreferred(c: Context) = p(c).getBoolean("sleep_mode", true)
    fun setSleepPreferred(c: Context, on: Boolean) = p(c).edit().putBoolean("sleep_mode", on).apply()
    fun musicEnabled(c: Context) = p(c).getBoolean("music", true)
    fun setMusicEnabled(c: Context, on: Boolean) = p(c).edit().putBoolean("music", on).apply()
    fun sleepPossible(c: Context) = Build.VERSION.SDK_INT >= 28 && PhoneFreeService.isEnabled(c)

    // ---- lifecycle ---------------------------------------------------------
    fun start(c: Context) {
        val sleep = sleepPreferred(c) && sleepPossible(c)
        p(c).edit()
            .putBoolean("active", true)
            .putBoolean("sleep", sleep)
            .putLong("endElapsed", SystemClock.elapsedRealtime() + TOTAL_MS)
            .putLong("endWall", System.currentTimeMillis() + TOTAL_MS)
            .putInt("boot", bootCount(c))
            .putLong("doneAt", 0L)
            .putLong("emergencyUntil", 0L)
            .apply()
        scheduleAlarms(c, sleep)
    }

    /** Ends the session and puts everything back (alarms, Do Not Disturb). Safe to call twice. */
    fun finish(c: Context) {
        p(c).edit().putBoolean("active", false).apply()
        cancelAlarms(c)
        Dnd.restore(c)
    }

    fun markDone(c: Context) {
        finish(c)
        p(c).edit().putLong("doneAt", System.currentTimeMillis()).apply()
    }

    /** True once if a session ended while the app wasn't looking. */
    fun consumeDone(c: Context): Boolean {
        val at = p(c).getLong("doneAt", 0L)
        if (at <= 0L) return false
        p(c).edit().putLong("doneAt", 0L).apply()
        return System.currentTimeMillis() - at < 15 * 60_000L
    }

    // ---- emergency grace: don't fight the person while they dial for help ---
    fun startEmergencyGrace(c: Context) =
        p(c).edit().putLong("emergencyUntil", System.currentTimeMillis() + 90_000L).apply()

    fun emergencyGrace(c: Context) = System.currentTimeMillis() < p(c).getLong("emergencyUntil", 0L)

    // ---- alarms (alarm-clock type: exact, works in Doze, needs no special permission) ----
    private fun op(c: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            c, code, Intent(c, SessionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun scheduleAlarms(c: Context, sleep: Boolean) {
        val am = c.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val rem = remainingMs(c)
        val show = PendingIntent.getActivity(
            c, 20, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        fun set(at: Long, pi: PendingIntent) {
            try {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
            } catch (e: Exception) {
                // Alarm-clock alarms refused on this phone: fall back so START never crashes.
                Diag.error("Alarm", "setAlarmClock failed, using fallback", e)
                Diag.safe("Alarm") { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            }
        }
        if (sleep && rem > FINAL_MS) set(now + rem - FINAL_MS, op(c, ACTION_FINAL, 11))
        set(now + rem, op(c, ACTION_END, 12))
    }

    private fun cancelAlarms(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        am.cancel(op(c, ACTION_FINAL, 11))
        am.cancel(op(c, ACTION_END, 12))
    }
}

/** Fires at "5 minutes left" (wake the screen, bring the candles back) and at the end (unlock everything). */
class SessionReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Session.ACTION_FINAL -> {
                if (!Session.running(context)) return
                wake(context)
                launch(context, done = false)
            }
            Session.ACTION_END -> {
                Music.stop(context)
                Session.markDone(context) // restores Do Not Disturb even if the screen can't be shown
                wake(context)
                launch(context, done = true)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun wake(c: Context) {
        try {
            val pm = c.getSystemService(PowerManager::class.java)
            pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "chanukah:wake"
            ).acquire(10_000L)
        } catch (e: Exception) { /* best effort */ }
    }

    private fun launch(c: Context, done: Boolean) {
        val i = Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("done", done)
        try {
            val svc = PhoneFreeService.instance
            if (svc != null) svc.launch(i) else c.startActivity(i)
        } catch (e: Exception) { /* the next unlock will bring the app back */ }
    }
}
