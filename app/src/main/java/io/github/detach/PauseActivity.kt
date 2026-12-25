package io.github.detach

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * Opened from the "Detach is on" notification. Confirms with fingerprint or password (if either
 * exists), then asks the running service to switch itself off for a few minutes.
 */
class PauseActivity : ThemedActivity() {

    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (closeDuringFocus()) return
        if (!DetachService.isRunning) {
            Toast.makeText(
                this,
                if (Pause.isPending(this)) "Detach is already paused" else "Detach isn't running",
                Toast.LENGTH_SHORT,
            ).show()
            finish()
            return
        }
        val ui = Ui(this)
        val minutes = Settings(this).pauseMinutes

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(24), ui.dp(24), ui.dp(24), ui.dp(18))
        }
        col.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.icon(R.drawable.ic_pause, 20, ui.caution))
            addView(LinearLayout(this@PauseActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(ui.dp(12), 0, 0, 0)
                addView(ui.display("Pause for a payment", 20f).apply { isAccessibilityHeading = true })
                addView(ui.meta("$minutes ${if (minutes == 1) "minute" else "minutes"} pause"))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        col.addView(ui.space(16))
        val monitored = Settings(this).resumeOnSocialForeground && Pause.canSelfEnable(this) &&
            PauseForegroundMonitor.hasUsageAccess(this)
        col.addView(ui.text(if (monitored) {
            "Accessibility and overlays turn off briefly. Your local monitor will resume protection when Instagram or YouTube opens."
        } else {
            "Accessibility and overlays turn off completely during the pause. No app monitor runs in timer-only mode."
        }, 14.5f, ui.sub))
        col.addView(ui.space(14))
        col.addView(ui.note(if (Pause.canSelfEnable(this)) {
            "Automatic resume after $minutes ${if (minutes == 1) "minute" else "minutes"}. Android may slightly delay the timer."
        } else {
            "Reminder after $minutes ${if (minutes == 1) "minute" else "minutes"}. Automatic resume needs the optional USB setup; otherwise turn Detach back on in Accessibility."
        }).apply {
            background = ui.shape(ui.fieldSurface, ui.cardBorder, 10)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
        })
        col.addView(ui.space(12))
        col.addView(ui.text("You can always resume sooner inside Detach.", 14.5f, strong = true))
        col.addView(ui.space(20))
        col.addView(ui.primary("Pause protection") { confirm() })
        col.addView(ui.space(6))
        col.addView(ui.quiet("Keep protection on") { finish() })
        ui.dialogPage(this, ScrollView(this).apply { addView(col) })
    }

    /** Ask as soon as the window is really in front; the fingerprint prompt needs that. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !asked && !isFinishing && Auth.available(this)) {
            asked = true
            confirm()
        }
    }

    private fun confirm() {
        if (!closeDuringFocus()) Auth.confirm(this, "Pause for payments") { pause() }
    }

    private fun pause() {
        if (closeDuringFocus()) return
        val ok = DetachService.pauseForPayments()
        Toast.makeText(
            this,
            if (ok) "Protection paused. Your payment timer is set." else "Could not pause protection. Check Accessibility or try again.",
            Toast.LENGTH_SHORT,
        ).show()
        finish()
    }

    private fun closeDuringFocus(): Boolean {
        if (!FocusSession.active(this)) return false
        Toast.makeText(this, "You can pause for payments after Focus ends.", Toast.LENGTH_SHORT).show()
        finish()
        return true
    }

    override fun onStop() {
        super.onStop()
        Auth.cancel()
        if (!isFinishing) finish()
    }
}
