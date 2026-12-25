package io.github.detach

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.Toast

/** Shared duration wheels for Focus and individual app blocks. */
internal class FocusDurationPicker(activity: Activity, initialSeconds: Long) {
    private val ui = Ui(activity)
    private val changeListeners = mutableListOf<(Long) -> Unit>()
    private var showExtended = initialSeconds >= 86_400L || initialSeconds % 60L != 0L
    private val wheels = listOf(
        wheel(activity, "Days", 99, (initialSeconds / 86400).toInt()),
        wheel(activity, "Hours", 23, (initialSeconds / 3600 % 24).toInt()),
        wheel(activity, "Minutes", 59, (initialSeconds / 60 % 60).toInt()),
        wheel(activity, "Seconds", 59, (initialSeconds % 60).toInt()),
    )
    private val wheelColumns = wheels.map { picker ->
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(picker, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(136)))
            addView(ui.note(picker.contentDescription).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }
    }
    private val summary = ui.text("", 14.5f, ui.accent, strong = true).apply {
        gravity = Gravity.CENTER
        fontFeatureSettings = "tnum"
        setPadding(0, ui.dp(10), 0, ui.dp(4))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val presets = listOf(
        "15m" to 15 * 60L,
        "30m" to 30 * 60L,
        "1h" to 60 * 60L,
        "2h" to 2 * 60 * 60L,
    )
    private val presetRow = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        background = ui.shape(ui.fieldSurface, radius = 10)
        setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
    }
    private val toggleExtended = ui.quiet(if (showExtended) "Hide days & seconds" else "Show days & seconds") {
        setExtended(!showExtended)
    }

    val seconds: Long get() = wheels[0].value * 86400L + wheels[1].value * 3600L +
        wheels[2].value * 60L + wheels[3].value

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        presets.forEachIndexed { index, (label, presetSeconds) ->
            val button = ui.chip(label) { applySeconds(presetSeconds) }.apply {
                contentDescription = when (presetSeconds) {
                    900L -> "15 minutes"
                    1800L -> "30 minutes"
                    3600L -> "1 hour"
                    else -> "2 hours"
                }
                setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
            }
            presetRow.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index > 0) marginStart = ui.dp(6)
            })
        }
        addView(presetRow)
        addView(ui.space(12))
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = ui.shape(ui.fieldSurface, ui.cardBorder, 12)
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(12))
            wheelColumns.forEach { column ->
                addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        })
        addView(summary)
        addView(toggleExtended)
        applyExtendedVisibility()
        refreshSummary()
    }

    fun onChange(listener: (Long) -> Unit) {
        changeListeners.add(listener)
        listener(seconds)
    }

    private fun applySeconds(targetSeconds: Long) {
        val clamped = targetSeconds.coerceIn(0L, FocusSession.MAX_PICKER_SECONDS)
        wheels[0].value = (clamped / 86400).toInt()
        wheels[1].value = (clamped / 3600 % 24).toInt()
        wheels[2].value = (clamped / 60 % 60).toInt()
        wheels[3].value = (clamped % 60).toInt()
        notifyChanged()
    }

    private fun setExtended(visible: Boolean) {
        showExtended = visible
        toggleExtended.text = if (visible) "Hide days & seconds" else "Show days & seconds"
        applyExtendedVisibility()
    }

    private fun applyExtendedVisibility() {
        val vis = if (showExtended) View.VISIBLE else View.GONE
        wheelColumns[0].visibility = vis
        wheelColumns[3].visibility = vis
    }

    private fun notifyChanged() {
        refreshSummary()
        val current = seconds
        changeListeners.forEach { it(current) }
    }

    private fun refreshSummary() {
        val total = seconds
        summary.text = if (total <= 0L) "Pick a duration longer than 0" else "Duration: ${FocusSession.durationText(total)}"
        presets.forEachIndexed { index, (_, presetSeconds) ->
            val button = presetRow.getChildAt(index)
            button.isSelected = total == presetSeconds
        }
    }

    private fun wheel(activity: Activity, unit: String, max: Int, initial: Int) = NumberPicker(activity).apply {
        minValue = 0
        maxValue = max
        wrapSelectorWheel = true
        descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
        setFormatter { "%02d".format(it) }
        value = initial.coerceIn(0, max)
        contentDescription = unit
        if (Build.VERSION.SDK_INT >= 29) {
            textColor = ui.fg
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 26f, resources.displayMetrics)
            selectionDividerHeight = ui.dp(2)
        }
        setOnValueChangedListener { _, _, _ -> notifyChanged() }
    }

    companion object {
        fun show(activity: Activity, individual: Boolean = false, onStart: (Long) -> Unit) {
            val ui = Ui(activity)
            val picker = FocusDurationPicker(activity, FocusSession.lastDurationSeconds(activity))
            picker.view.setPadding(ui.dp(18), ui.dp(4), ui.dp(18), ui.dp(8))
            val dialog = AlertDialog.Builder(activity).setTitle(if (individual) "Block duration" else "Focus duration")
                .setMessage(if (individual) "The block starts as soon as you confirm. A longer existing block stays active."
                    else "Selected apps stay locked until the timer ends and cannot be ended early.")
                .setView(picker.view).setNegativeButton("Cancel", null)
                .setPositiveButton(if (individual) "Block apps" else "Start Focus", null).create()
            dialog.setOnShowListener {
                ui.style(dialog)
                val start = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                picker.onChange { start.isEnabled = it > 0L }
                start.setOnClickListener {
                    val seconds = picker.seconds
                    if (seconds > 0L) {
                        dialog.dismiss()
                        onStart(seconds)
                    }
                }
            }
            dialog.show()
        }
    }
}

/** Both widget and app entry points use the same saved blocklist and timer. */
internal object FocusEntry {
    fun start(activity: Activity, seconds: Long) {
        if (FocusSession.active(activity) || seconds !in 1..FocusSession.MAX_PICKER_SECONDS) return
        if (Settings(activity).focusBlockedPackages.isEmpty()) {
            Toast.makeText(activity, "Choose apps to block in Detach → Home first.", Toast.LENGTH_LONG).show()
            if (activity !is MainActivity) activity.startActivity(Intent(activity, MainActivity::class.java))
            return
        }
        if (!DetachService.isRunning || !Pause.isServiceEnabled(activity) || Pause.isPending(activity)) {
            if (Pause.isPending(activity)) {
                Toast.makeText(activity, "Resume protection before starting Focus.", Toast.LENGTH_LONG).show()
                activity.startActivity(Intent(activity, MainActivity::class.java))
            } else {
                Toast.makeText(activity, "Turn on Accessibility protection before starting Focus.", Toast.LENGTH_LONG).show()
                runCatching { activity.startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            return
        }
        FocusSession.startSeconds(activity, seconds)
        Pause.refreshNotification(activity)
        DetachService.refreshSettings()
        Toast.makeText(activity, "Focus started · ${FocusSession.remainingLabel(seconds * 1000)}", Toast.LENGTH_SHORT).show()
        if (activity !is MainActivity) activity.finish()
    }
}
