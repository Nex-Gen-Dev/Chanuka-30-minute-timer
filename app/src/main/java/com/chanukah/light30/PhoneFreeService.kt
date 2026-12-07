package com.chanukah.light30

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

/**
 * The "Phone-free helper". It can only see WHICH app is in front (no screen content, no text typed).
 * During a session it:
 *  - SLEEP phase: puts the screen back to sleep whenever the phone is unlocked or another app opens
 *  - SCREEN phase: brings the candles app back to the front if another app opens
 * It always steps aside for phone calls, the dialer, the alarm clock and the keyboard.
 */
class PhoneFreeService : AccessibilityService() {

    companion object {
        @Volatile var instance: PhoneFreeService? = null

        fun isEnabled(c: Context): Boolean {
            val s = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            val cn = ComponentName(c, PhoneFreeService::class.java)
            return s.split(':').any {
                it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true)
            }
        }

        private val ALLOWED_EXACT = setOf("com.android.systemui", "android", "com.android.phone", "com.android.server.telecom")
        private val ALLOWED_PARTS = listOf("dialer", "incallui", "telecom", "emergency", "deskclock", "clock", "alarm")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastFront = 0L

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // Phone was just unlocked. Small delay so the lock screen's own emergency button stays usable first.
            handler.postDelayed({ enforce() }, 600)
        }
    }

    override fun onServiceConnected() {
        instance = this
        registerReceiver(wakeReceiver, IntentFilter(Intent.ACTION_USER_PRESENT))
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        try { unregisterReceiver(wakeReceiver) } catch (e: Exception) { /* not registered */ }
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (!Session.running(this) || allowed(pkg)) return
        Diag.log("Helper", "blocked window from $pkg")
        Remote.event(this, "lockout")
        Diag.safe("Helper.enforce") { enforce() }
    }

    private fun allowed(pkg: String): Boolean {
        if (pkg == packageName || pkg in ALLOWED_EXACT) return true
        if (ALLOWED_PARTS.any { pkg.contains(it, ignoreCase = true) }) return true
        return try {
            getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == pkg }
        } catch (e: Exception) { false }
    }

    private fun inCall(): Boolean {
        val m = getSystemService(AudioManager::class.java).mode
        return m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION || m == AudioManager.MODE_RINGTONE
    }

    fun enforce() {
        if (!Session.running(this) || inCall() || Session.emergencyGrace(this)) return
        when (Session.phase(this)) {
            Session.Phase.SLEEP -> lockScreen()
            Session.Phase.SCREEN -> bringToFront()
            else -> Unit
        }
    }

    /** Same as pressing the power button: screen off and locked. */
    fun lockScreen() {
        Diag.log("Helper", "lock screen")
        if (Build.VERSION.SDK_INT >= 28) Diag.safe("Helper.lock") { performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }
    }

    private fun bringToFront() {
        val now = SystemClock.uptimeMillis()
        if (now - lastFront < 1500) return
        lastFront = now
        launch(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    /** Accessibility services may start activities from the background. */
    fun launch(intent: Intent) {
        try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { /* ignore */ }
    }
}
