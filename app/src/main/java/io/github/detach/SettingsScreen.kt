package io.github.detach

import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Settings tab: clear grouped categories —
 * Security, Payments & UPI, Setup & Appearance, and Privacy & Diagnostics.
 */
internal object SettingsScreen {
    fun build(host: MainActivity, paused: Boolean): View {
        val ui = host.ui
        val enabled = host.serviceEnabled()
        val connected = enabled && DetachService.isRunning && !paused
        val setupFinished = host.setupPrefs.getBoolean("finished", false)
        val setupHealthy = isSetupHealthy(host, setupFinished, connected)

        return host.column().apply {
            if (!setupHealthy) {
                addView(ui.sectionHeader("Permissions"))
                addView(setupCard(host, setupHealthy = false).apply { tag = "setup" })
                addView(ui.space(20))
            }

            addView(ui.sectionHeader("Security"))
            addView(protectionCard(host).apply { tag = "protection" })
            addView(ui.space(20))

            addView(ui.sectionHeader("Payments & UPI"))
            addView(paymentsCard(host, paused).apply { tag = "payments" })
            addView(ui.space(20))

            addView(ui.sectionHeader("Preferences"))
            if (setupHealthy) {
                addView(setupCard(host, setupHealthy = true).apply { tag = "setup" })
                addView(ui.space(12))
            }
            addView(host.themeSelectorCard().apply { tag = "app-theme" })
            addView(ui.space(20))

            addView(ui.sectionHeader("Privacy & info"))
            addView(ui.card(16).apply {
                addView(privacyCard(host).apply { tag = "privacy" })
                addView(ui.hairline())
                addView(diagnosticsCard(host).apply { tag = "diagnostics" })
            })
            addView(ui.space(12))
            addView(aboutCard(host).apply { tag = "about" })
        }
    }

    private fun isSetupHealthy(host: MainActivity, setupFinished: Boolean, connected: Boolean): Boolean {
        val exempt = host.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(host.packageName)
        val restricted = host.getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
        return setupFinished && connected && exempt && !restricted
    }

    private fun protectionCard(host: MainActivity) = host.ui.card(16).apply {
        val ui = host.ui
        val lock = host.lock
        val settings = host.settings
        val bio = Auth.biometricAvailable(host)

        addView(LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(host.cardHeading(R.drawable.ic_lock, "App lock"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val (badge, color) = when {
                host.isUnlockedForVisit -> "Unlocked" to ui.caution
                lock.isSet || bio -> "Active" to ui.accent
                else -> "Off" to ui.sub
            }
            addView(ui.meta(badge).apply { setTextColor(color) })
        })
        addView(ui.space(12))
        addView(ui.text(when {
            host.isUnlockedForVisit -> "Unlocked for this visit"
            lock.isSet && bio -> "Password & fingerprint active"
            lock.isSet -> "Password lock active"
            bio -> "Fingerprint active · No backup password"
            else -> "No password or fingerprint set"
        }, 15.5f, strong = true))
        addView(ui.space(4))
        addView(ui.note(when {
            host.isUnlockedForVisit -> "Controls lock again automatically as soon as you leave Detach."
            lock.isSet && bio -> "Confirm with your fingerprint or Detach password before relaxing rules or opening App info."
            lock.isSet -> "Confirm with your Detach password before relaxing rules or opening App info."
            bio -> "Fingerprint protects feed passes, payment pauses, and App info. Add a Detach password to also lock rule switches."
            else -> "Rule switches can be edited freely. Feed passes require a Detach password or fingerprint; App info uses a 30-second wait."
        }))
        addView(ui.space(16))

        if (!lock.isSet) {
            addView(ui.secondary("Set password") { host.setPasswordDialog() })
        } else {
            addView(LinearLayout(host).apply {
                addView(ui.secondary("Change password") { host.setPasswordDialog() },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.quiet("Remove") { host.removePassword() })
            })
            addView(ui.space(8))
            addView(host.guardedOptionRow(
                "Require password for rule changes",
                "Ask before weakening Instagram, YouTube, or blocked apps",
                settings.lockRules,
                requireAlways = true,
                blockRelaxWhenStrict = true,
            ) { wanted ->
                settings.lockRules = wanted
            })
        }

        addView(host.guardedOptionRow(
            "Strict midnight lock",
            "Lock rule changes and App info until midnight if today's feed unblock budget hits 0 min",
            settings.lockStrictness == LockStrictness.STRICT_ACCOUNTABILITY,
            requireAlways = true,
            blockRelaxWhenStrict = true,
        ) { wanted ->
            if (wanted && BreatherBudget.restrictionsLocked(host)) {
                confirmImmediateStrictLock(host)
            } else {
                settings.lockStrictness = if (wanted) LockStrictness.STRICT_ACCOUNTABILITY else LockStrictness.STANDARD
            }
        })

        addView(host.disclosure("lock-info", "How protection lock works") {
            addView(ui.note("Detach’s Accessibility switch stays guarded while running; use Emergency access to reveal it for 2 minutes. When Strict midnight lock is on and today's unblock allowance hits 0, rule edits and App info stay locked until midnight. Otherwise App info unlocks via fingerprint, password, or a 30-second wait."))
        })
    }

    private fun paymentsCard(host: MainActivity, paused: Boolean) = host.ui.card(16).apply {
        val ui = host.ui
        val settings = host.settings

        addView(host.cardHeading(
            R.drawable.ic_payments,
            "Payment app compatibility",
            "Some UPI & banking apps refuse to open while Accessibility is on. Pause Detach briefly when paying.",
        ))
        if (FocusSession.active(host)) {
            addView(ui.space(12))
            addView(LinearLayout(host).apply {
                background = ui.shape(ui.fieldSurface, radius = 10)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                addView(ui.note("Payment pauses are unavailable while Focus mode is active."))
            })
        } else if (!paused && DetachService.isRunning) {
            addView(ui.space(16))
            addView(ui.primary("Pause protection for payment") {
                Auth.confirm(host, "Pause for payments") {
                    host.toast(if (DetachService.pauseForPayments()) "Protection paused. Your payment timer is set."
                        else "Could not pause protection. Check Accessibility or try again.")
                    host.render()
                }
            })
        }
        addView(ui.space(4))
        addView(host.disclosure("payment-options", "Payment preferences") {
            addView(host.optionRow(
                "Auto-pause for payment apps",
                "Checks selected package names only — never reads screen content",
                settings.autoPausePayments,
            ) { settings.autoPausePayments = it })
            addView(LinearLayout(host).apply {
                background = ui.shape(ui.fieldSurface, radius = 10)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                addView(ui.note("Opening a selected app bypasses your password and turns all protection off until resumed. Instagram, YouTube and uninstalling Detach are unrestricted during the pause. Only selected apps trigger this; in-app checkouts do not."))
            })
            addView(ui.space(12))
            addView(ui.secondary("Choose payment & banking apps") { host.requirePassword { host.choosePaymentApps() } })
            addView(ui.space(8))
            addView(ui.meta("${settings.paymentPackages.size} apps selected · 4 default UPI apps included"))
            addView(ui.space(8))
            addView(reminderRow(host))
            addView(host.optionRow(
                "Show protection status",
                if (DetachService.isXiaomi) "Keep this on to help protection stay alive if you clear Recents."
                else "Silent status notification with a quick payment-pause button",
                settings.pauseNotification,
            ) {
                settings.pauseNotification = it
                Pause.refreshNotification(host)
            })
            addView(ui.space(8))
            addView(ui.secondary("Add payment widget") {
                host.addHomeWidget(PaymentWidgetProvider::class.java, "Payment apps")
            })
            addView(ui.space(8))
            addView(host.disclosure("usb-advanced", "Advanced: Automatic Resume (USB)") {
                addView(ui.note("Android requires turning Use Detach back on manually after paying unless granted one-time USB permission below."))
                addView(ui.space(8))
                addView(LinearLayout(host).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.text("USB secure grant", 14.5f),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    val granted = Pause.canSelfEnable(host)
                    addView(ui.meta(if (granted) "Granted" else "Needed").apply {
                        setTextColor(if (granted) ui.accent else ui.sub)
                    })
                })
                addView(ui.space(8))
                addView(LinearLayout(host).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.text("Usage Access", 14.5f),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    val usage = PauseForegroundMonitor.hasUsageAccess(host)
                    addView(ui.meta(if (usage) "Allowed" else "Needed").apply {
                        setTextColor(if (usage) ui.accent else ui.sub)
                    })
                })
                addView(ui.space(8))
                addView(host.optionRow(
                    "Resume when Instagram or YouTube opens",
                    "Also resumes for blocked apps during payment pauses",
                    settings.resumeOnSocialForeground,
                ) { enabled ->
                    if (enabled) host.confirmForegroundResume() else {
                        settings.resumeOnSocialForeground = false
                        PauseForegroundMonitor.stop(host)
                        host.render()
                    }
                })
                if (settings.resumeOnSocialForeground && !PauseForegroundMonitor.hasUsageAccess(host)) {
                    addView(ui.note("App detection requires Usage Access. The payment timer still runs."))
                    addView(ui.quiet("Review Usage Access") { host.open(PauseForegroundMonitor.usageAccessIntent(host)) })
                }
                if (!Pause.canSelfEnable(host)) {
                    addView(ui.space(8))
                    addView(ui.note("Optional ADB command (run once from a computer over USB debugging):"))
                    addView(ui.space(8))
                    addView(ui.note(Pause.GRANT_COMMAND).apply {
                        typeface = Typeface.MONOSPACE
                        textSize = 12f
                        setTextIsSelectable(true)
                        background = ui.shape(ui.fieldSurface, ui.cardBorder, 10)
                        setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                    })
                }
            })
        })
    }

    private fun reminderRow(host: MainActivity): View {
        val ui = host.ui
        val settings = host.settings
        return LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(8), 0, ui.dp(8))
            addView(ui.text("Pause duration", 15f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fun adjust(label: String, delta: Int) = ui.secondary(label) {
                val next = (settings.pauseMinutes + delta).coerceIn(1, 60)
                if (next != settings.pauseMinutes) host.requirePassword {
                    if (next > settings.pauseMinutes && BlockPolicy.strictMidnightLockActive(host)) {
                        host.toast("Payment pause cannot be extended until the daily allowance resets.")
                    } else {
                        settings.pauseMinutes = next
                        host.render()
                    }
                }
            }.apply {
                contentDescription = if (delta < 0) "Decrease payment pause by one minute" else "Increase payment pause by one minute"
                isEnabled = if (delta < 0) settings.pauseMinutes > 1 else settings.pauseMinutes < 60
                setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            }
            addView(adjust("−", -1))
            addView(ui.text("${settings.pauseMinutes} min", 14.5f, strong = true).apply {
                gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                setPadding(ui.dp(12), 0, ui.dp(12), 0)
                contentDescription = "Payment pause for ${settings.pauseMinutes} minutes"
            })
            addView(adjust("+", 1))
        }
    }

    private fun confirmImmediateStrictLock(host: MainActivity) {
        val dialog = android.app.AlertDialog.Builder(host)
            .setTitle("Enable strict lock now?")
            .setMessage("Today's feed unblock budget is already 0 min. Enabling strict midnight lock now will lock rule edits and App info until midnight.")
            .setNegativeButton("Not now") { _, _ -> host.render() }
            .setOnCancelListener { host.render() }
            .setPositiveButton("Lock until midnight") { _, _ ->
                host.settings.lockStrictness = LockStrictness.STRICT_ACCOUNTABILITY
                host.render()
            }
            .create()
        host.protectDialog(dialog)
        dialog.show()
        host.ui.style(dialog)
    }

    private fun setupCard(host: MainActivity, setupHealthy: Boolean): View {
        val ui = host.ui
        if (!setupHealthy) return host.setupDetailsCard(firstRun = false)

        return ui.card(16).apply {
            addView(host.disclosure("setup-details", "Permissions & background · Connected") {
                addView(host.setupDetailsContent(firstRun = false))
            })
        }
    }

    private fun privacyCard(host: MainActivity) = host.disclosure("privacy-info", "Private by design") {
        addView(host.ui.note("Detach has no internet permission.\n\nScreen structure is inspected only in Instagram, YouTube, and Detach's own protected settings screens. Payment compatibility checks package names only.\n\nPreferences, hashed lock credentials, pause timers, and health counters remain strictly on your device."))
        addView(host.ui.space(12))
    }

    private fun diagnosticsCard(host: MainActivity) = host.disclosure("diagnostic-info", "Diagnostics") {
        val ui = host.ui
        val health = Health(host)
        addView(ui.note(health.friendlyReport()).apply {
            background = ui.shape(ui.fieldSurface, radius = 10)
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
        })
        addView(ui.space(8))
        addView(host.disclosure("diagnostic-raw", "Technical log (for bug reports)") {
            addView(ui.note(health.report()).apply {
                typeface = Typeface.MONOSPACE
                textSize = 12f
                setTextIsSelectable(true)
                background = ui.shape(ui.fieldSurface, ui.cardBorder, 10)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            })
        })
    }

    private fun aboutCard(host: MainActivity) = host.ui.card(16).apply {
        val ui = host.ui
        val profile = "https://github.com/vekariyahetlearner"
        val project = "$profile/detach"
        fun github(url: String) = host.open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))

        addView(host.cardHeading(R.drawable.ic_mark, "About Detach", "Version ${BuildConfig.VERSION_NAME} · MIT license"))
        addView(ui.space(16))
        addView(ui.hairline())
        addView(ui.space(12))
        addView(ui.text("Developed by Het Vekariya", 15f, strong = true).apply { gravity = Gravity.CENTER })
        addView(ui.quiet("@vekariyahetlearner") { github(profile) }.apply {
            contentDescription = "Open Het Vekariya’s GitHub profile"
        })
        addView(ui.space(4))
        addView(ui.secondary("Star us on GitHub") { github(project) }.apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_star, 0, 0, 0)
            compoundDrawableTintList = ui.colors(ui.fg)
            compoundDrawablePadding = ui.dp(8)
        })
        addView(ui.space(4))
        addView(ui.quiet("Report an issue") { github("$project/issues/new") })
    }
}
