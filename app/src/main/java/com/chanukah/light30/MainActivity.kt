package com.chanukah.light30

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    private enum class State { IDLE, RUNNING, DONE }

    companion object {
        private const val GOLD = "#F5C451"
        private const val CREAM = "#F6EBD3"
        /** How long the candles stay on screen before the screen is put to sleep (fresh start / resume). */
        private const val CEREMONY_MS = 12_000L
        private const val RESUME_GRACE_MS = 1_500L
    }

    private var state = State.IDLE
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences

    private lateinit var root: FrameLayout
    private lateinit var column: LinearLayout
    private lateinit var menorah: MenorahView
    private lateinit var festive: FestiveView
    private lateinit var nightTv: TextView
    private lateinit var countdownTv: TextView
    private lateinit var messageTv: TextView
    private lateinit var bodyTv: TextView
    private lateinit var badgeTv: TextView
    private lateinit var startBtn: Button
    private lateinit var emergencyBtn: Button
    private lateinit var closeBtn: Button
    private lateinit var settingsBtn: TextView

    private var night = 0
    private var lastPinTry = 0L
    private var inEmergency = false
    private var windowFocused = false
    private var lastPhase = Session.Phase.NONE
    private var sleepAt = 0L // uptime at which to put the screen to sleep (SLEEP phase)

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("chanukah", Context.MODE_PRIVATE)
        night = Chanukah.tonight()

        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        applySystemUiFlags()
        buildUi()
        setContentView(root)
        root.requestApplyInsets()

        menorah.candles = if (night in 1..8) night else 8
        enterIdle()

        // If a session ended while we weren't around (crash, reboot), make sure Do Not Disturb is put back.
        if (!Session.active(this)) Dnd.restore(this)

        Diag.log("Main", "onCreate")
        Remote.event(this, "open")
        Remote.fetchConfig(this)
        Diag.retryPending(this)
        Diag.safe("Reminder") { Reminder.schedule(this) }
        UpdateUi.maybeAuto(this) { state != State.RUNNING }

        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked_notif", false) &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit().putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 11) // Android's own popup
        }

        if (Diag.crashedLastTime(this)) {
            Diag.clearCrashFlag(this)
            Diag.autoUpload(this, "crash")
            handler.post {
                dialogBuilder()
                    .setTitle(R.string.crash_title)
                    .setMessage(R.string.crash_msg)
                    .setPositiveButton(R.string.crash_send) { _, _ -> Diag.sendReport(this) }
                    .setNegativeButton(R.string.close, null)
                    .show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        night = Chanukah.tonight()
        syncWithStoredSession()
        if (gatePending) continueGate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        windowFocused = hasFocus
        if (hasFocus) applySystemUiFlags()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Deprecated("Back is disabled while the 30 minutes are running")
    override fun onBackPressed() {
        if (state == State.RUNNING) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    // ------------------------------------------------------------------ UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(text: CharSequence, sp: Float, color: String, tf: Typeface? = null): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(Color.parseColor(color))
            gravity = Gravity.CENTER
            if (tf != null) typeface = tf
        }

    private fun pill(fill: String?, stroke: String?, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            if (fill != null) setColor(Color.parseColor(fill)) else setColor(Color.TRANSPARENT)
            if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
        }

    private fun buildUi() {
        root = FrameLayout(this)
        root.addView(SkyView(this), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        festive = FestiveView(this)
        root.addView(festive, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(40), dp(24), dp(28))
        }

        val titleTv = label(getString(R.string.title), 15f, GOLD).apply { letterSpacing = 0.08f }
        val headlineTv = label(
            getString(R.string.headline), 30f, CREAM,
            Typeface.create(Typeface.SERIF, Typeface.BOLD)
        ).apply { setPadding(0, dp(6), 0, 0) }
        nightTv = label("", 14f, GOLD).apply { setPadding(0, dp(4), 0, 0) }

        countdownTv = label(
            "30:00", 72f, CREAM,
            Typeface.create("sans-serif-thin", Typeface.NORMAL)
        ).apply { setPadding(0, dp(14), 0, 0); includeFontPadding = false }

        messageTv = label(
            getString(R.string.message), 20f, GOLD,
            Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        ).apply { setPadding(0, dp(8), 0, 0) }

        bodyTv = label(getString(R.string.body), 15f, "#C9CCE0").apply {
            setPadding(dp(8), dp(10), dp(8), 0)
            setLineSpacing(0f, 1.1f)
        }

        badgeTv = label(getString(R.string.badge), 13f, GOLD).apply {
            setPadding(dp(16), dp(6), dp(16), dp(6))
            background = pill(null, GOLD, 20)
            letterSpacing = 0.06f
        }

        menorah = MenorahView(this)

        startBtn = Button(this).apply {
            text = getString(R.string.start)
            isAllCaps = false
            textSize = 17f
            letterSpacing = 0.08f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1A1030"))
            background = pill("#F5C451", null, 32)
            stateListAnimator = null
            setOnClickListener { onStartClicked() }
        }

        emergencyBtn = Button(this).apply {
            text = getString(R.string.emergency)
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.parseColor("#FF9E94"))
            background = pill(null, "#FF9E94", 24)
            stateListAnimator = null
            setOnClickListener { showEmergencyDialog() }
        }

        closeBtn = Button(this).apply {
            text = getString(R.string.close)
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.parseColor(GOLD))
            background = pill(null, GOLD, 28)
            stateListAnimator = null
            setOnClickListener { finish() }
        }

        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val match = LinearLayout.LayoutParams.MATCH_PARENT
        column.addView(titleTv, LinearLayout.LayoutParams(match, wrap))
        column.addView(headlineTv, LinearLayout.LayoutParams(match, wrap))
        column.addView(nightTv, LinearLayout.LayoutParams(match, wrap))
        column.addView(countdownTv, LinearLayout.LayoutParams(match, wrap))
        column.addView(messageTv, LinearLayout.LayoutParams(match, wrap))
        column.addView(bodyTv, LinearLayout.LayoutParams(match, wrap))
        column.addView(badgeTv, LinearLayout.LayoutParams(wrap, wrap).apply { topMargin = dp(14) })
        column.addView(menorah, LinearLayout.LayoutParams(match, 0, 1f).apply {
            topMargin = dp(8); bottomMargin = dp(8)
        })
        menorah.minimumHeight = dp(150)
        column.addView(startBtn, LinearLayout.LayoutParams(match, dp(58)))
        column.addView(emergencyBtn, LinearLayout.LayoutParams(match, dp(46)))
        column.addView(closeBtn, LinearLayout.LayoutParams(match, dp(52)))
        root.addView(column, FrameLayout.LayoutParams(match, match))

        settingsBtn = TextView(this).apply {
            text = "⚙"
            textSize = 24f
            setTextColor(Color.parseColor(GOLD))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            contentDescription = getString(R.string.settings)
            setOnClickListener { startActivity(Intent(this@MainActivity, SetupActivity::class.java)) }
        }
        root.addView(settingsBtn, FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(28)
        })

        // Keep content clear of the status/navigation bars (stable insets don't change when bars hide).
        @Suppress("DEPRECATION")
        root.setOnApplyWindowInsetsListener { _: View, insets: WindowInsets ->
            column.setPadding(dp(24), insets.stableInsetTop + dp(18), dp(24), insets.stableInsetBottom + dp(24))
            (settingsBtn.layoutParams as FrameLayout.LayoutParams).topMargin = insets.stableInsetTop + dp(4)
            settingsBtn.requestLayout()
            insets
        }
    }

    @Suppress("DEPRECATION")
    private fun applySystemUiFlags() {
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (state == State.RUNNING) {
            flags = flags or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        window.decorView.systemUiVisibility = flags
    }

    private fun nightText(): String =
        if (night in 1..8) getString(R.string.night_fmt, night) else getString(R.string.happy_chanukah)

    private fun formatTime(ms: Long): String {
        val secs = ((ms + 999) / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60)
    }

    private fun setBrightness(dim: Boolean) {
        val lp = window.attributes
        lp.screenBrightness = if (dim) 0.25f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }

    /** Show this app on top of the lock screen and wake the display (final minutes / done). */
    @Suppress("DEPRECATION")
    private fun showOverLock(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(on)
            setTurnScreenOn(on)
        } else {
            val f = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (on) window.addFlags(f) else window.clearFlags(f)
        }
    }

    // ------------------------------------------------------------------ states

    private fun enterIdle() {
        state = State.IDLE
        handler.removeCallbacks(tick)
        nightTv.text = nightText()
        countdownTv.text = formatTime(Session.TOTAL_MS)
        messageTv.text = getString(R.string.message)
        bodyTv.text = getString(R.string.body)
        badgeTv.visibility = View.GONE
        startBtn.visibility = View.VISIBLE
        emergencyBtn.visibility = View.GONE
        closeBtn.visibility = View.GONE
        settingsBtn.visibility = View.VISIBLE
        menorah.progress = 0f
        menorah.extinguish()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showOverLock(false)
        setBrightness(false)
        applySystemUiFlags()
    }

    private fun enterRunning(fresh: Boolean) {
        state = State.RUNNING
        nightTv.text = nightText()
        messageTv.text = getString(R.string.message)
        badgeTv.visibility = View.VISIBLE
        startBtn.visibility = View.GONE
        emergencyBtn.visibility = View.VISIBLE
        closeBtn.visibility = View.GONE
        settingsBtn.visibility = View.GONE
        if (fresh) menorah.ignite() else menorah.igniteInstantly()
        sleepAt = SystemClock.uptimeMillis() + if (fresh) CEREMONY_MS else RESUME_GRACE_MS
        lastPhase = Session.Phase.NONE
        applyPhaseUi()
        handler.removeCallbacks(tick)
        handler.post(tick)
        window.decorView.post { applyLock() }
    }

    /** Sets the screen up for whichever phase we're in. */
    private fun applyPhaseUi() {
        val ph = Session.phase(this)
        if (ph == Session.Phase.NONE) return
        val entering = ph != lastPhase
        if (entering) Diag.log("Main", "phase -> $ph")
        lastPhase = ph
        when (ph) {
            Session.Phase.SLEEP -> {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                showOverLock(false) // the real lock screen (and its emergency button) stays in charge
                bodyTv.text = getString(R.string.sleep_hint)
            }
            else -> {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                showOverLock(true)
                bodyTv.text = getString(R.string.body)
                if (entering) window.decorView.post { applyLock() }
            }
        }
        setBrightness(true)
        applySystemUiFlags()
    }

    private fun enterDone() {
        state = State.DONE
        handler.removeCallbacks(tick)
        Music.stop(this)
        festive.active = false
        releaseLock()
        countdownTv.text = formatTime(0)
        messageTv.text = getString(R.string.done_message)
        bodyTv.text = getString(R.string.done_body)
        badgeTv.visibility = View.GONE
        startBtn.visibility = View.GONE
        emergencyBtn.visibility = View.GONE
        closeBtn.visibility = View.VISIBLE
        settingsBtn.visibility = View.GONE
        menorah.progress = 1f
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showOverLock(true) // shown over the lock screen so the "all done" is the first thing you see
        setBrightness(false)
        applySystemUiFlags()
    }

    // ------------------------------------------------------------------ the timer

    private val tick = object : Runnable {
        override fun run() {
            if (state != State.RUNNING) return
            val rem = Session.remainingMs(this@MainActivity)
            if (rem <= 0) { completeSession(chime = true); return }
            countdownTv.text = formatTime(rem)
            menorah.progress = 1f - rem.toFloat() / Session.TOTAL_MS

            val ph = Session.phase(this@MainActivity)
            if (ph != lastPhase) applyPhaseUi()

            if (rem <= Session.FINAL_MS && Session.musicEnabled(this@MainActivity) && !Music.isWanted()) {
                Music.start(this@MainActivity)
            }
            festive.active = Music.isPlaying()

            val now = SystemClock.uptimeMillis()
            if (ph == Session.Phase.SLEEP) {
                // Candles have had their moment: let the real candles take over.
                if (windowFocused && sleepAt > 0 && now >= sleepAt) {
                    sleepAt = now + 4000
                    PhoneFreeService.instance?.lockScreen()
                }
            } else if (windowFocused && !inEmergency && now - lastPinTry > 4000) {
                // If someone un-pins the screen, ask Android to pin it again.
                lastPinTry = now
                if (lockState() == ActivityManager.LOCK_TASK_MODE_NONE) applyLock()
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun startSession() {
        Diag.log("Main", "START confirmed")
        Remote.event(this, "start")
        Diag.autoUpload(this, "start")
        Diag.safe("Session.start") { Session.start(this) }
        Diag.safe("Dnd.enable") { Dnd.enable(this) }
        inEmergency = false
        Diag.safe("enterRunning") { enterRunning(fresh = true) }
        Diag.log("Main", "session running, phase=${Session.phase(this)}")
    }

    private fun syncWithStoredSession() {
        if (!Session.active(this)) {
            if (state != State.DONE && Session.consumeDone(this)) {
                Remote.event(this, "complete")
        Diag.autoUpload(this, "complete")
                enterDone()
                chime()
            }
            return
        }
        if (Session.remainingMs(this) <= 0) {
            if (state != State.DONE) completeSession(chime = true)
            return
        }
        inEmergency = false
        Music.resume()
        if (state != State.RUNNING) enterRunning(fresh = false) else {
            sleepAt = SystemClock.uptimeMillis() + RESUME_GRACE_MS
            applyPhaseUi()
            window.decorView.post { applyLock() }
        }
    }

    private fun completeSession(chime: Boolean) {
        Remote.event(this, "complete")
        Diag.autoUpload(this, "complete")
        Session.finish(this) // alarms off, Do Not Disturb restored
        enterDone()
        if (chime) chime()
    }

    private fun chime() {
        try {
            RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
        } catch (e: Exception) { /* silent is fine */ }
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
        } catch (e: Exception) { /* ignore */ }
    }

    // ------------------------------------------------------------------ locking (screen pinning)

    private fun lockState(): Int =
        getSystemService(ActivityManager::class.java).lockTaskModeState

    private fun applyLock() {
        if (state != State.RUNNING) return
        try {
            if (lockState() == ActivityManager.LOCK_TASK_MODE_NONE) { Diag.log("Lock", "startLockTask"); startLockTask() }
        } catch (e: Exception) { Diag.error("Lock", "startLockTask failed", e) }
    }

    private fun releaseLock() {
        try { stopLockTask() } catch (e: Exception) { /* wasn't pinned */ }
    }

    // ------------------------------------------------------------------ start flow

    private fun dialogBuilder() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    private var gatePending = false
    private var gateDialog: AlertDialog? = null

    private fun onStartClicked() {
        Diag.log("Main", "START pressed; missing=${Perms.missing(this)}")
        gatePending = true
        continueGate()
    }

    /** Asks for each missing permission in turn. START only goes on once every one is on. */
    private fun continueGate() {
        if (!gatePending || state != State.IDLE) return
        gateDialog?.dismiss()
        val next = Perms.missing(this).firstOrNull()
        if (next == null) {
            gatePending = false
            confirmStart()
            return
        }
        gateDialog = dialogBuilder()
            .setTitle(R.string.gate_title)
            .setMessage(getString(R.string.gate_msg, Perms.label(this, next)))
            .setCancelable(false)
            .setPositiveButton(R.string.perm_allow) { _, _ -> Perms.request(this, next) }
            .setNegativeButton(R.string.cancel) { _, _ -> gatePending = false }
            .show()
    }

    private fun confirmStart() {
        val willSleep = Session.sleepPreferred(this) && Session.sleepPossible(this)
        dialogBuilder()
            .setTitle(R.string.confirm_title)
            .setMessage(if (willSleep) R.string.confirm_body_sleep else R.string.confirm_body)
            .setPositiveButton(R.string.confirm_start) { _, _ -> startSession() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ emergency

    /** Always shows every number, whatever language the phone is in. */
    private fun showEmergencyDialog() {
        val items = listOf(
            getString(R.string.em_police) to "100",
            getString(R.string.em_ambulance) to "101",
            getString(R.string.em_fire) to "102",
            getString(R.string.em_general) to "112",
            getString(R.string.em_us) to "911"
        )
        dialogBuilder()
            .setTitle(R.string.emergency_title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> dial(items[which].second) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Opens the dialer with the number filled in; the person presses the green call button.
     * Android blocks other apps while pinned, so the pin is lifted for the call and re-applied when
     * you come back. The helper service steps aside for a short while so it never gets in the way.
     */
    private fun dial(number: String) {
        inEmergency = true
        Remote.event(this, "emergency")
        Session.startEmergencyGrace(this)
        Music.pause()
        releaseLock()
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
        } catch (e: Exception) {
            inEmergency = false
            Toast.makeText(this, number, Toast.LENGTH_LONG).show()
        }
    }
}
