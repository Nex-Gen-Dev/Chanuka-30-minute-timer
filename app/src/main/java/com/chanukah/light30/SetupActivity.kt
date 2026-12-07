package com.chanukah.light30

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.Calendar

/** Setup: a short list of permissions (tap Allow) and a few switches. */
class SetupActivity : Activity() {

    private companion object {
        const val GOLD = "#F5C451"
        const val CREAM = "#F6EBD3"
        const val SOFT = "#C9CCE0"
        const val NOTIF_REQ = 12
    }

    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        val root = FrameLayout(this)
        root.addView(SkyView(this), ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        scroll = ScrollView(this).apply { isFillViewport = true }
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(32))
        }
        scroll.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)

        @Suppress("DEPRECATION")
        root.setOnApplyWindowInsetsListener { _: View, insets: WindowInsets ->
            list.setPadding(dp(20), insets.stableInsetTop + dp(16), dp(20), insets.stableInsetBottom + dp(28))
            insets
        }
        root.requestApplyInsets()
    }

    override fun onResume() {
        super.onResume()
        val y = scroll.scrollY
        render()
        scroll.post { scroll.scrollTo(0, y) }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIF_REQ) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            // Android stops showing its popup after a couple of refusals; then send them to the setting.
            if (!granted && Build.VERSION.SDK_INT >= 33 &&
                !shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)
            ) {
                try {
                    startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    )
                } catch (e: Exception) { /* nothing more to try */ }
            }
            render()
        }
    }

    // ---------------------------------------------------------------- building blocks

    private fun text(s: CharSequence, sp: Float, color: String, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = s
            textSize = sp
            setTextColor(Color.parseColor(color))
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.12f)
        }

    private fun bg(fill: String?, stroke: String?, radius: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(if (fill != null) Color.parseColor(fill) else Color.TRANSPARENT)
        if (stroke != null) setStroke(dp(1), Color.parseColor(stroke))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = bg("#CC141C45", "#33F5C451", 16)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
    }

    private fun outlineButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(Color.parseColor(GOLD))
        background = bg(null, GOLD, 22)
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
        ).apply { bottomMargin = dp(10) }
    }

    /** One line: name on the left, a tick or an Allow button on the right. */
    private fun permRow(card: LinearLayout, name: Int, granted: Boolean, onAllow: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        row.addView(text(getString(name), 16f, CREAM), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (granted) {
            row.addView(text(getString(R.string.perm_on), 15f, "#7FE0A0", true))
        } else {
            row.addView(Button(this).apply {
                text = getString(R.string.perm_allow)
                isAllCaps = false
                textSize = 14f
                setTextColor(Color.parseColor("#1A1030"))
                background = bg(GOLD, null, 20)
                stateListAnimator = null
                setPadding(dp(20), 0, dp(20), 0)
                minHeight = 0
                minimumHeight = 0
                setOnClickListener { onAllow() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)))
        }
        card.addView(row)
    }

    private fun switchRow(card: LinearLayout, label: Int, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
        card.addView(Switch(this).apply {
            text = getString(label)
            setTextColor(Color.parseColor(CREAM))
            textSize = 15f
            isEnabled = enabled
            isChecked = on
            setPadding(0, dp(12), 0, dp(12))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        })
    }

    // ---------------------------------------------------------------- the screen

    private fun render() {
        list.removeAllViews()

        list.addView(text("‹", 30f, GOLD).apply {
            setPadding(dp(8), 0, dp(24), dp(4))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        list.addView(text(getString(R.string.setup_title), 26f, CREAM).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            setPadding(0, 0, 0, dp(14))
        })

        // Permissions
        val perms = card()
        permRow(perms, R.string.perm_helper, PhoneFreeService.isEnabled(this)) { Perms.request(this, Perms.P.HELPER) }
        permRow(perms, R.string.perm_dnd, Dnd.hasAccess(this)) { Perms.request(this, Perms.P.DND) }
        val notifOn = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        permRow(perms, R.string.perm_notif, notifOn) {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), NOTIF_REQ)
        }
        permRow(perms, R.string.perm_install, Updater.canInstall(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
        list.addView(perms)

        // Switches
        val opts = card()
        val canSleep = Session.sleepPossible(this)
        switchRow(opts, R.string.option_sleep, canSleep && Session.sleepPreferred(this), canSleep) {
            Session.setSleepPreferred(this, it)
        }
        switchRow(opts, R.string.option_stats, Remote.statsEnabled(this)) { Remote.setStatsEnabled(this, it) }
        switchRow(opts, R.string.option_music, Session.musicEnabled(this)) { Session.setMusicEnabled(this, it) }
        switchRow(opts, R.string.reminder_switch, Reminder.enabled(this)) { Reminder.setEnabled(this, it) }
        val timeBtn = outlineButton(getString(R.string.reminder_time_fmt, timeLabel())) {}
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
        (timeBtn.layoutParams as LinearLayout.LayoutParams).topMargin = dp(2)
        opts.addView(timeBtn)
        list.addView(opts)

        list.addView(outlineButton(getString(R.string.how_title)) { showHow() })
        list.addView(outlineButton(getString(R.string.check_updates)) { UpdateUi.check(this, manual = true) })
        list.addView(outlineButton(getString(R.string.send_log)) { Diag.sendReport(this) })
        list.addView(text(getString(R.string.version_fmt, BuildConfig.VERSION_NAME), 12f, SOFT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        })
    }

    private fun timeLabel(): String {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, Reminder.hour(this))
        c.set(Calendar.MINUTE, Reminder.minute(this))
        return DateFormat.getTimeFormat(this).format(c.time)
    }

    private fun showHow() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.how_title)
            .setMessage(R.string.how_body)
            .setPositiveButton(R.string.close, null)
            .show()
    }
}
