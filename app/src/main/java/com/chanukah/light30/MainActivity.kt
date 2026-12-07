package com.chanukah.light30

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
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
import android.telecom.TelecomManager
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {

    private enum class State { IDLE, RUNNING, DONE }

    companion object {
        const val TOTAL_MS = 30L * 60L * 1000L
        private const val GOLD = "#F5C451"
        private const val CREAM = "#F6EBD3"
    }

    private var state = State.IDLE
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: SharedPreferences

    private lateinit var root: FrameLayout
    private lateinit var column: LinearLayout
    private lateinit var menorah: MenorahView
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
    private var settingsDialog: AlertDialog? = null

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

        Reminder.schedule(this)
        askNotificationPermissionOnce()
        maybeAutoCheckForUpdates()
    }

    override fun onResume() {
        super.onResume()
        night = Chanukah.tonight()
        syncWithStoredSession()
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
            setOnClickListener { showSettings() }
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

    // ------------------------------------------------------------------ states

    private fun enterIdle() {
        state = State.IDLE
        handler.removeCallbacks(tick)
        nightTv.text = nightText()
        countdownTv.text = formatTime(TOTAL_MS)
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
        setBrightness(false)
        applySystemUiFlags()
    }

    private fun enterRunning(fresh: Boolean) {
        state = State.RUNNING
        nightTv.text = nightText()
        messageTv.text = getString(R.string.message)
        bodyTv.text = getString(R.string.body)
        badgeTv.visibility = View.VISIBLE
        startBtn.visibility = View.GONE
        emergencyBtn.visibility = View.VISIBLE
        closeBtn.visibility = View.GONE
        settingsBtn.visibility = View.GONE
        settingsDialog?.dismiss()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setBrightness(true)
        applySystemUiFlags()
        if (fresh) menorah.ignite() else menorah.igniteInstantly()
        handler.removeCallbacks(tick)
        handler.post(tick)
        window.decorView.post { applyLock() }
    }

    private fun enterDone() {
        state = State.DONE
        handler.removeCallbacks(tick)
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
        setBrightness(false)
        applySystemUiFlags()
    }

    // ------------------------------------------------------------------ the timer

    private fun bootCount(): Int =
        try { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (e: Exception) { -1 }

    private fun remainingMs(): Long {
        val boot = bootCount()
        // Same boot: use the monotonic clock so changing the phone's clock can't shorten the session.
        return if (boot >= 0 && boot == prefs.getInt("boot", -2)) {
            prefs.getLong("endElapsed", 0L) - SystemClock.elapsedRealtime()
        } else {
            prefs.getLong("endWall", 0L) - System.currentTimeMillis()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (state != State.RUNNING) return
            val rem = remainingMs()
            if (rem <= 0) { completeSession(); return }
            countdownTv.text = formatTime(rem)
            menorah.progress = 1f - rem.toFloat() / TOTAL_MS

            // If someone un-pins the screen, ask Android to pin it again.
            val now = SystemClock.uptimeMillis()
            if (windowFocused && !inEmergency && now - lastPinTry > 4000) {
                lastPinTry = now
                if (lockState() == ActivityManager.LOCK_TASK_MODE_NONE) applyLock()
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun startSession() {
        prefs.edit()
            .putBoolean("active", true)
            .putLong("endElapsed", SystemClock.elapsedRealtime() + TOTAL_MS)
            .putLong("endWall", System.currentTimeMillis() + TOTAL_MS)
            .putInt("boot", bootCount())
            .apply()
        inEmergency = false
        enterRunning(fresh = true)
    }

    private fun syncWithStoredSession() {
        if (!prefs.getBoolean("active", false)) return
        if (remainingMs() <= 0) {
            if (state != State.DONE) completeSession(chime = false)
        } else {
            inEmergency = false
            if (state != State.RUNNING) enterRunning(fresh = false)
            else window.decorView.post { applyLock() }
        }
    }

    private fun completeSession(chime: Boolean = true) {
        prefs.edit().putBoolean("active", false).apply()
        enterDone()
        if (chime) {
            try {
                RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
            } catch (e: Exception) { /* silent is fine */ }
            buzz()
        }
    }

    private fun buzz() {
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(VibratorManager::class.java).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1))
        } catch (e: Exception) { /* ignore */ }
    }

    // ------------------------------------------------------------------ locking

    private fun admin() = ComponentName(this, AdminReceiver::class.java)
    private fun dpm() = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private fun isDeviceOwner() = dpm().isDeviceOwnerApp(packageName)

    private fun lockState(): Int =
        getSystemService(ActivityManager::class.java).lockTaskModeState

    private fun defaultDialer(): String? =
        try { getSystemService(TelecomManager::class.java).defaultDialerPackage } catch (e: Exception) { null }

    /** Pins the app. With strict mode (device owner) there is no prompt and no way out. */
    private fun applyLock() {
        if (state != State.RUNNING) return
        try {
            if (isDeviceOwner()) {
                val pkgs = mutableListOf(packageName)
                defaultDialer()?.let { pkgs.add(it) }
                dpm().setLockTaskPackages(admin(), pkgs.toTypedArray())
                if (Build.VERSION.SDK_INT >= 28) {
                    dpm().setLockTaskFeatures(admin(), DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
                }
            }
            if (lockState() == ActivityManager.LOCK_TASK_MODE_NONE) startLockTask()
        } catch (e: Exception) { /* not allowed right now; the tick will retry */ }
    }

    private fun releaseLock() {
        try { stopLockTask() } catch (e: Exception) { /* wasn't pinned */ }
    }

    private fun pinningEnabled(): Boolean =
        try { Settings.System.getInt(contentResolver, "lock_to_app_enabled", 0) == 1 } catch (e: Exception) { false }

    // ------------------------------------------------------------------ start flow

    private fun dialogBuilder() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    private fun onStartClicked() {
        if (!isDeviceOwner() && !pinningEnabled()) {
            dialogBuilder()
                .setTitle(R.string.pin_title)
                .setMessage(R.string.pin_msg)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                }
                .setNegativeButton(R.string.start_anyway) { _, _ -> confirmStart() }
                .setNeutralButton(R.string.cancel, null)
                .show()
        } else {
            confirmStart()
        }
    }

    private fun confirmStart() {
        dialogBuilder()
            .setTitle(R.string.confirm_title)
            .setMessage(R.string.confirm_body)
            .setPositiveButton(R.string.confirm_start) { _, _ -> startSession() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ emergency

    private fun showEmergencyDialog() {
        val region = Locale.getDefault().country
        val lang = Locale.getDefault().language
        val items: List<Pair<String, String>> = when {
            region == "IL" || lang == "he" || lang == "iw" -> listOf(
                getString(R.string.em_police) to "100",
                getString(R.string.em_ambulance) to "101",
                getString(R.string.em_fire) to "102",
                getString(R.string.em_general) to "112"
            )
            region == "US" || region == "CA" -> listOf(getString(R.string.em_us) to "911")
            else -> listOf(getString(R.string.em_general) to "112")
        }
        dialogBuilder()
            .setTitle(R.string.emergency_title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> dial(items[which].second) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Opens the dialer with the number filled in; the person presses the green call button.
     * In strict mode the dialer is allowed inside the lock. With plain screen pinning Android
     * blocks other apps, so the pin is lifted for the call and re-applied when you come back.
     */
    private fun dial(number: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
        if (!isDeviceOwner()) {
            inEmergency = true
            releaseLock()
        }
        try { startActivity(intent) } catch (e: Exception) {
            inEmergency = false
            Toast.makeText(this, number, Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------------ settings

    private fun showSettings() {
        val pad = dp(20)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(8), pad, 0)
        }

        val sw = Switch(this).apply {
            text = getString(R.string.reminder_switch)
            isChecked = Reminder.enabled(this@MainActivity)
            setTextColor(Color.WHITE)
        }
        val timeBtn = Button(this).apply {
            isAllCaps = false
            text = getString(R.string.reminder_time_fmt, timeLabel())
        }
        sw.setOnCheckedChangeListener { _, on ->
            Reminder.setEnabled(this, on)
            if (on) askNotificationPermissionOnce()
        }
        timeBtn.setOnClickListener {
            TimePickerDialog(
                this, android.R.style.Theme_Material_Dialog_Alert,
                { _, h, m ->
                    Reminder.setTime(this, h, m)
                    timeBtn.text = getString(R.string.reminder_time_fmt, timeLabel())
                },
                Reminder.hour(this), Reminder.minute(this), DateFormat.is24HourFormat(this)
            ).show()
        }

        val updateBtn = Button(this).apply {
            isAllCaps = false
            text = getString(R.string.check_updates)
            setOnClickListener { checkForUpdates(manual = true) }
        }

        val info = TextView(this).apply {
            setTextColor(Color.parseColor("#AAAAAA"))
            textSize = 12f
            setPadding(0, dp(12), 0, dp(4))
            text = getString(R.string.version_fmt, BuildConfig.VERSION_NAME) + "\n" +
                getString(if (isDeviceOwner()) R.string.lock_mode_strict else R.string.lock_mode_pin)
        }

        box.addView(sw)
        box.addView(timeBtn)
        box.addView(updateBtn)
        box.addView(info)

        settingsDialog = dialogBuilder().setTitle(R.string.settings).setView(box)
            .setPositiveButton(R.string.close, null).show()
    }

    private fun timeLabel(): String {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, Reminder.hour(this))
        c.set(Calendar.MINUTE, Reminder.minute(this))
        return DateFormat.getTimeFormat(this).format(c.time)
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("asked_notif", false) &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit().putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 11)
        }
    }

    // ------------------------------------------------------------------ updates

    private fun maybeAutoCheckForUpdates() {
        val last = prefs.getLong("lastUpdateCheck", 0L)
        if (System.currentTimeMillis() - last > 6L * 3600_000L) checkForUpdates(manual = false)
    }

    private fun checkForUpdates(manual: Boolean) {
        if (!Updater.isConfigured()) {
            if (manual) Toast.makeText(this, R.string.update_not_configured, Toast.LENGTH_LONG).show()
            return
        }
        Thread {
            val result = runCatching { Updater.fetchLatest() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { rel ->
                    prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                    if (rel != null && Updater.isNewer(rel.versionName, BuildConfig.VERSION_NAME)) {
                        if (state != State.RUNNING) showUpdateDialog(rel)
                    } else if (manual) {
                        Toast.makeText(this, getString(R.string.up_to_date, BuildConfig.VERSION_NAME), Toast.LENGTH_LONG).show()
                    }
                }.onFailure {
                    if (manual) Toast.makeText(this, R.string.update_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun showUpdateDialog(rel: Updater.Release) {
        dialogBuilder()
            .setTitle(R.string.update_available)
            .setMessage(getString(R.string.update_msg, rel.versionName, rel.notes.take(600)))
            .setPositiveButton(R.string.update_now) { _, _ -> startDownload(rel) }
            .setNegativeButton(R.string.later, null)
            .show()
    }

    private fun startDownload(rel: Updater.Release) {
        if (!Updater.canInstall(this)) {
            dialogBuilder()
                .setTitle(R.string.allow_install_title)
                .setMessage(R.string.allow_install_msg)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                    )
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val progress = TextView(this).apply {
            text = getString(R.string.downloading, 0)
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        val dlg = dialogBuilder().setTitle(R.string.update_available).setView(progress).setCancelable(false).show()
        Thread {
            try {
                val apk = Updater.download(this, rel.apkUrl) { pct ->
                    runOnUiThread { progress.text = getString(R.string.downloading, pct) }
                }
                if (!Updater.looksValid(this, apk)) {
                    apk.delete()
                    runOnUiThread {
                        dlg.dismiss()
                        Toast.makeText(this, R.string.update_bad_file, Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                runOnUiThread { dlg.dismiss() }
                Updater.install(this, apk)
            } catch (e: Exception) {
                runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(this, R.string.update_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
