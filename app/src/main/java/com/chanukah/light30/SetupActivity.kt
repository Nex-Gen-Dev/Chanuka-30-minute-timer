package com.chanukah.light30

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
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

/** "Set up your 30 minutes": how it works, plus every permission explained in the app's own words. */
class SetupActivity : Activity() {

    private companion object {
        const val GOLD = "#F5C451"
        const val CREAM = "#F6EBD3"
        const val SOFT = "#C9CCE0"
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
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun goldButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(Color.parseColor("#1A1030"))
        background = bg(GOLD, null, 22)
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
        ).apply { topMargin = dp(10) }
        setPadding(dp(22), 0, dp(22), 0)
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
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)
        ).apply { topMargin = dp(10) }
        setPadding(dp(22), 0, dp(22), 0)
    }

    private fun permCard(title: Int, why: Int, granted: Boolean, onTurnOn: () -> Unit) {
        val c = card()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(text(getString(title), 16f, GOLD, true), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (granted) head.addView(text(getString(R.string.perm_on), 13f, "#7FE0A0", true))
        c.addView(head)
        c.addView(text(getString(why), 13.5f, SOFT).apply { setPadding(0, dp(6), 0, 0) })
        if (!granted) c.addView(goldButton(getString(R.string.perm_turn_on), onTurnOn))
        list.addView(c)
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
        })
        list.addView(text(getString(R.string.setup_intro), 14f, SOFT).apply {
            setPadding(0, dp(6), 0, dp(16))
        })

        // How it works
        val how = card()
        how.addView(text(getString(R.string.how_title), 16f, GOLD, true))
        how.addView(text(getString(R.string.how_body), 13.5f, CREAM).apply { setPadding(0, dp(8), 0, 0) })
        list.addView(how)

        // Permissions
        val pinOn = try { Settings.System.getInt(contentResolver, "lock_to_app_enabled", 0) == 1 } catch (e: Exception) { false }
        permCard(R.string.perm_a11y_title, R.string.perm_a11y_why, PhoneFreeService.isEnabled(this)) { showAccessibilityGuide() }
        permCard(R.string.perm_pin_title, R.string.perm_pin_why, pinOn) {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        }
        permCard(R.string.perm_dnd_title, R.string.perm_dnd_why, Dnd.hasAccess(this)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        val notifOn = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        permCard(R.string.perm_notif_title, R.string.perm_notif_why, notifOn) {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 12)
        }
        permCard(R.string.perm_install_title, R.string.perm_install_why, Updater.canInstall(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }

        // Options
        val opts = card()
        val canSleep = Session.sleepPossible(this)
        val sleepSwitch = Switch(this).apply {
            text = getString(R.string.option_sleep)
            setTextColor(Color.parseColor(CREAM))
            isEnabled = canSleep
            isChecked = canSleep && Session.sleepPreferred(this@SetupActivity)
            setOnCheckedChangeListener { _, on -> Session.setSleepPreferred(this@SetupActivity, on) }
        }
        opts.addView(sleepSwitch)
        if (!canSleep) opts.addView(text(getString(R.string.option_sleep_need), 12f, SOFT).apply { setPadding(0, dp(4), 0, 0) })

        val remSwitch = Switch(this).apply {
            text = getString(R.string.reminder_switch)
            setTextColor(Color.parseColor(CREAM))
            isChecked = Reminder.enabled(this@SetupActivity)
            setPadding(0, dp(16), 0, 0)
        }
        val timeBtn = outlineButton(getString(R.string.reminder_time_fmt, timeLabel())) {}
        remSwitch.setOnCheckedChangeListener { _, on -> Reminder.setEnabled(this, on) }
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
        opts.addView(remSwitch)
        opts.addView(timeBtn)
        opts.addView(outlineButton(getString(R.string.check_updates)) { UpdateUi.check(this, manual = true) })
        opts.addView(text(getString(R.string.version_fmt, BuildConfig.VERSION_NAME), 12f, SOFT).apply {
            setPadding(0, dp(12), 0, 0)
        })
        list.addView(opts)
    }

    private fun timeLabel(): String {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, Reminder.hour(this))
        c.set(Calendar.MINUTE, Reminder.minute(this))
        return DateFormat.getTimeFormat(this).format(c.time)
    }

    private fun showAccessibilityGuide() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(R.string.a11y_guide_title)
            .setMessage(R.string.a11y_guide_msg)
            .setPositiveButton(R.string.a11y_open) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton(R.string.a11y_restricted) { _, _ ->
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
