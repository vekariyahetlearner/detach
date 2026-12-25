package io.github.detach

import android.content.Intent
import android.os.Build
import android.provider.Settings as SysSettings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Progressive 3-step first-run onboarding shown on Home until setup completes.
 */
internal object OnboardingView {
    private const val STEP_KEY = "onboarding_step"

    fun build(host: MainActivity): View {
        val ui = host.ui
        val settings = host.settings
        val step = host.setupPrefs.getInt(STEP_KEY, 1).coerceIn(1, 3)

        fun setStep(next: Int) {
            host.setupPrefs.edit().putInt(STEP_KEY, next.coerceIn(1, 3)).apply()
            host.scrollToTop()
            host.render()
        }

        return host.column().apply {
            addView(LinearLayout(host).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.meta("Step $step of 3"))
                addView(View(host), LinearLayout.LayoutParams(0, 1, 1f))
                addView(ui.quiet("Skip setup") { host.completeOnboarding() })
            })
            addView(ui.space(8))
            addView(ui.meter(ui.accent).apply { progress = step * 1000 / 3 })
            addView(ui.space(16))

            when (step) {
                1 -> addView(buildStep1(host, ::setStep))
                2 -> addView(buildStep2(host, ::setStep))
                else -> addView(buildStep3(host, ::setStep, settings))
            }
        }
    }

    private fun buildStep1(host: MainActivity, setStep: (Int) -> Unit): View {
        val ui = host.ui
        val settings = host.settings
        return ui.card(20).apply {
            addView(LinearLayout(host).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.icon(R.drawable.ic_mark, 22, ui.fg))
                addView(host.column().apply {
                    setPaddingRelative(ui.dp(12), 0, 0, 0)
                    addView(ui.display("Welcome to Detach", 22f).apply { isAccessibilityHeading = true })
                    addView(ui.note("Keep DMs, Stories, and normal videos · hide Reels and Shorts"))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(ui.space(16))
            addView(ui.text("Choose what Detach filters right away", 15f, strong = true))
            addView(ui.space(8))
            addView(host.optionRow(
                "Filter Instagram",
                "Hides Feed, Reels & Explore · Keeps Stories & DMs",
                settings.igEnabled,
            ) { settings.igEnabled = it })
            addView(ui.hairline())
            addView(host.optionRow(
                "Block YouTube Shorts",
                "Hides Shorts tab & Shorts player · Regular videos stay open",
                settings.ytShorts,
            ) { settings.ytShorts = it })
            addView(ui.space(12))
            addView(ui.note("You can customize individual filters or lock whole apps anytime under Blocklist."))
            addView(ui.space(16))
            addView(ui.primary("Continue") { setStep(2) })
        }
    }

    private fun buildStep2(host: MainActivity, setStep: (Int) -> Unit): View {
        val ui = host.ui
        val enabled = host.serviceEnabled()
        val connected = enabled && DetachService.isRunning && !Pause.isPending(host)
        val xiaomi = DetachService.isXiaomi

        val stateTitle = when {
            connected -> "Protection is on"
            host.needsRecovery() -> "Accessibility disconnected"
            enabled -> "Waiting for Android"
            else -> "Turn on protection"
        }

        return ui.card(20).apply {
            addView(LinearLayout(host).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.display(stateTitle, 22f).apply { isAccessibilityHeading = true },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.meta(when {
                    connected -> "Ready"
                    enabled -> "Waiting"
                    else -> "Required"
                }).apply {
                    setTextColor(if (connected) ui.accent else ui.caution)
                })
            })
            addView(ui.space(8))
            addView(ui.note(when {
                connected -> "Detach is actively protecting your device. Review optional background settings below, then continue."
                host.needsRecovery() -> "Android shows Use Detach on, but background access stopped. Allow background activity below, then toggle Use Detach off and back on."
                enabled -> "Android is starting the service…"
                else -> "Detach uses Android Accessibility to recognize feeds completely on-device — nothing ever leaves your phone."
            }))
            addView(ui.space(16))

            if (!FocusSession.active(host) && !connected) {
                addView(ui.primary("Open Accessibility") { host.open(Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) })
                addView(ui.space(8))
                addView(ui.note("Go to Accessibility → Downloaded apps (or Installed services) → Detach → Use Detach."))
            }
            if (!enabled && Build.VERSION.SDK_INT >= 33) {
                addView(ui.space(8))
                addView(host.disclosure("restricted", "Android says Restricted setting?") {
                    addView(ui.note("Open App info → ⋮ (top right) → Allow restricted settings, then come back to Accessibility."))
                    addView(ui.space(8))
                    addView(ui.secondary("Open App info") {
                        OnboardingGrace.grant(host)
                        host.open(host.appInfo())
                    })
                })
            }

            val exempt = host.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(host.packageName)
            val restricted = host.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
            if (xiaomi || restricted || !exempt) {
                addView(ui.space(16))
                addView(ui.hairline())
                addView(ui.space(12))
                addView(LinearLayout(host).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.text("Background reliability", 15f, strong = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(ui.meta("Recommended").apply { setTextColor(ui.caution) })
                })
                addView(ui.space(4))
                addView(ui.note(when {
                    xiaomi -> "On Redmi, Xiaomi & POCO, set Battery saver → No restrictions and turn on Autostart so Android keeps protection alive."
                    restricted -> "Background activity is restricted. Open App info → Battery and allow background activity."
                    else -> "Turn off battery optimization so protection keeps running smoothly when you switch apps."
                }))
                addView(ui.space(12))
                addView(ui.secondary("Battery settings") {
                    OnboardingGrace.grant(host)
                    host.openBatterySettings(xiaomi, restricted)
                })
                if (xiaomi) {
                    addView(ui.space(8))
                    addView(ui.secondary("Autostart settings") {
                        OnboardingGrace.grant(host)
                        host.openAutostartSettings()
                    })
                }
            }

            val notifications = host.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() &&
                !host.needsNotificationPermission()
            if (!notifications) {
                addView(ui.space(16))
                addView(ui.hairline())
                addView(ui.space(12))
                addView(LinearLayout(host).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.text("Notifications", 15f, strong = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(ui.meta("Optional"))
                })
                addView(ui.space(4))
                addView(ui.note("Shows live Focus countdowns and payment-pause reminders."))
                addView(ui.space(12))
                host.addNotificationPermissionButton(this, grantGrace = true)
            }

            addView(ui.space(16))
            if (connected) {
                addView(ui.primary("Continue") { setStep(3) })
            } else {
                addView(ui.secondary("Continue without enabling") { setStep(3) })
            }
            addView(ui.space(4))
            addView(ui.quiet("Back") { setStep(1) })
        }
    }

    private fun buildStep3(host: MainActivity, setStep: (Int) -> Unit, settings: Settings): View {
        val ui = host.ui
        return ui.card(20).apply {
            addView(ui.display("Safeguards & payments", 22f).apply { isAccessibilityHeading = true })
            addView(ui.space(12))

            if (BlockPolicy.hasInstalledPaymentApps(host)) {
                addView(LinearLayout(host).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.text("Payment & UPI apps", 15f, strong = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(ui.meta("Detected").apply { setTextColor(ui.accent) })
                })
                addView(ui.space(4))
                addView(ui.note("UPI apps like GPay or PhonePe refuse to open if an Accessibility service is on. Auto-pause turns Detach off briefly when paying (bypasses lock until resumed)."))
                addView(host.optionRow("Auto-pause for payment apps", "Off keeps blocking strict; use manual pause when needed", settings.autoPausePayments) {
                    settings.autoPausePayments = it
                })
                addView(ui.space(8))
                addView(ui.hairline())
                addView(ui.space(12))
            } else {
                addView(ui.note("If a banking app ever asks you to pause Accessibility, use Pause for payments under Settings."))
                addView(ui.space(12))
            }

            addView(ui.text("Accountability lock (optional)", 15f, strong = true))
            addView(ui.space(4))
            addView(ui.note("Add a password so you can't weaken blocks on impulse."))
            addView(ui.space(12))
            addView(ui.secondary(if (host.lock.isSet) "Change password (set)" else "Set password") { host.setPasswordDialog() })
            addView(ui.space(8))
            addView(host.optionRow(
                "Strict midnight lock",
                "Locks rule edits & App info until midnight if today's unblock allowance hits 0 min",
                settings.lockStrictness == LockStrictness.STRICT_ACCOUNTABILITY,
            ) { enabled ->
                settings.lockStrictness = if (enabled) LockStrictness.STRICT_ACCOUNTABILITY else LockStrictness.STANDARD
            })

            addView(ui.space(16))
            addView(ui.primary("Start using Detach") { host.completeOnboarding() })
            addView(ui.space(4))
            addView(ui.quiet("Back") { setStep(2) })
        }
    }
}
