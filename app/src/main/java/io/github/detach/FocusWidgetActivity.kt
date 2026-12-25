package io.github.detach

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/** A short, excluded-from-recents sheet over the home screen. */
class FocusWidgetActivity : ThemedActivity() {
    private var picker: FocusDurationPicker? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val lastDuration = FocusSession.lastDurationSeconds(this)
        if (FocusSession.active(this)) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        if (intent.action == START_SAVED) {
            start(lastDuration)
            return
        }
        val ui = Ui(this)
        val duration = FocusDurationPicker(this, state?.getLong("draft", lastDuration) ?: lastDuration)
        picker = duration
        val preview = ui.display("", 30f, ui.accent).apply {
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
        }
        val start = ui.primary("Start Focus") { start(duration.seconds) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(14))
            addView(LinearLayout(this@FocusWidgetActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.icon(R.drawable.ic_sessions, 20, ui.fg))
                addView(ui.display("Focus duration", 20f).apply {
                    isAccessibilityHeading = true
                    setPaddingRelative(ui.dp(12), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(ui.space(10))
            addView(ui.note("Selected apps stay locked until the timer ends and cannot be ended early."))
            addView(ui.space(10))
            addView(preview)
            addView(ui.space(8))
            addView(duration.view)
            addView(ui.space(16))
            addView(start)
            addView(ui.space(6))
            addView(ui.quiet("Cancel") { finish() })
        }
        duration.onChange {
            preview.text = FocusWidgetProvider.widgetTime(it)
            start.isEnabled = it > 0L
        }
        ui.dialogPage(this, ScrollView(this).apply { addView(content) })
        setFinishOnTouchOutside(true)
    }

    private fun start(seconds: Long) {
        FocusEntry.start(this, seconds)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        picker?.let { outState.putLong("draft", it.seconds) }
    }

    companion object {
        const val CHOOSE_DURATION = "io.github.detach.action.CHOOSE_FOCUS_DURATION"
        const val START_SAVED = "io.github.detach.action.START_SAVED_FOCUS"
    }
}
