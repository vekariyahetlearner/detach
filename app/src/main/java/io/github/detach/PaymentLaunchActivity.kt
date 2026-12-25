package io.github.detach

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/** Brief hand-off screen used by the widget. The bank app is never started until Detach is off. */
class PaymentLaunchActivity : ThemedActivity() {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var startedAt = 0L
    private lateinit var progress: ProgressBar
    private lateinit var title: TextView
    private lateinit var message: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (closeDuringFocus()) return
        val packageName = intent.getStringExtra(EXTRA_PACKAGE)
        if (packageName == null || packageName !in Settings(this).paymentPackages ||
            this.packageManager.getLaunchIntentForPackage(packageName) == null) {
            finish()
            return
        }
        showPreparing(packageName)
        startedAt = SystemClock.elapsedRealtime()
        handler.post { begin(packageName) }
    }

    private fun begin(packageName: String) {
        if (isFinishing || isDestroyed || closeDuringFocus()) return
        if (packageName in Settings(this).enforcedBlockedPackages) {
            showError("This app is blocked in Detach.")
            return
        }
        if (Pause.isPending(this) && !Pause.isServiceEnabled(this)) {
            launch(packageName)
            return
        }
        if (!DetachService.pauseForPayments(packageName)) {
            showError("Detach needs to be active before it can prepare a payment app.")
            return
        }
        awaitDisabled(packageName)
    }

    private fun awaitDisabled(packageName: String) {
        if (!Pause.isServiceEnabled(this)) {
            val remaining = (120L - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(0L)
            handler.postDelayed({ launch(packageName) }, remaining)
        } else if (SystemClock.elapsedRealtime() - startedAt < DISABLE_TIMEOUT_MS) {
            handler.postDelayed({ awaitDisabled(packageName) }, CHECK_INTERVAL_MS)
        } else {
            showError("Detach took too long to pause. Your payment app was not opened.")
        }
    }

    private fun launch(packageName: String) {
        if (isFinishing || isDestroyed || closeDuringFocus()) return
        if (Pause.isServiceEnabled(this)) {
            showError("Protection resumed before the payment app could open. Try the shortcut again.")
            return
        }
        if (packageName in Settings(this).enforcedBlockedPackages) {
            showError("This app is blocked in Detach.")
            return
        }
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch == null || packageName !in Settings(this).paymentPackages) {
            showError("This payment app is no longer available.")
            return
        }
        runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
            .onFailure { showError("Couldn’t open this payment app.") }
            .onSuccess { finish() }
    }

    private fun closeDuringFocus(): Boolean {
        if (!FocusSession.active(this)) return false
        Toast.makeText(this, "Payment shortcuts are available after Focus ends.", Toast.LENGTH_SHORT).show()
        finish()
        return true
    }

    private fun showPreparing(packageName: String) {
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault("your payment app")
        val ui = Ui(this)
        val padding = ui.dp(24)
        val card = ui.card(24).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            progress = ProgressBar(this@PaymentLaunchActivity).apply { isIndeterminate = true }
            addView(progress, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            title = ui.display("Preparing $label", 22f).apply {
                gravity = Gravity.CENTER
                setPadding(0, ui.dp(20), 0, ui.dp(8))
                isAccessibilityHeading = true
            }
            addView(title)
            message = ui.note("Turning off Detach briefly before opening your payment app.").apply {
                gravity = Gravity.CENTER
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            addView(message)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(padding, padding, padding, padding)
            setBackgroundColor(ui.bg)
            addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        setContentView(root)
    }

    private fun showError(errorMessage: String) {
        progress.visibility = View.GONE
        title.text = "Payment app couldn’t open"
        message.text = errorMessage
        val ui = Ui(this)
        (message.parent as LinearLayout).addView(
            ui.primary("Close") { finish() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(20) },
        )
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PACKAGE = "payment_package"
        private const val CHECK_INTERVAL_MS = 16L
        private const val DISABLE_TIMEOUT_MS = 2_000L
    }
}
