package io.github.detach

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.os.Build
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.Toast
import java.util.Date
import android.provider.Settings as SystemSettings

/**
 * Daily feed unblock pass: temporarily pauses Instagram & YouTube feed filters using a
 * daily minute budget so the user can view blocked feeds deliberately without weakening rules
 * or unlocking whole-app blocks.
 */
object BreatherControls {
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = BreatherBudget.MAX_MINUTES
    const val DEFAULT_MINUTES = 10

    fun build(activity: Activity, onChanged: () -> Unit): View {
        val ui = Ui(activity)
        val column = ui.card(16).apply {
            tag = "breather-controls"
        }
        var optionsOpen = false

        fun render() {
            column.removeAllViews()
            val remaining = Breather.remainingMs(activity)
            val budget = BreatherBudget.status(activity)
            val strictLock = Settings(activity).lockStrictness == LockStrictness.STRICT_ACCOUNTABILITY

            column.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(ui.text("Unblock feeds briefly", 16f, strong = true).apply { isAccessibilityHeading = true })
                    addView(ui.note("Pause Instagram & YouTube feed filters temporarily · blocked apps stay locked"))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (budget != null) {
                    val low = budget.available <= 5 || budget.available * 5 <= budget.dailyLimit
                    addView(ui.meta("${budget.available}m left").apply {
                        setTextColor(if (low) ui.coral else ui.fg)
                        setPaddingRelative(ui.dp(12), 0, 0, 0)
                    })
                }
            })

            column.addView(ui.space(12))
            column.addView(ui.text(
                if (budget == null) "Allowance unavailable" else "Remaining today: ${budget.available} min",
                14.5f,
                strong = true,
            ).apply {
                fontFeatureSettings = "tnum"
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })

            if (budget != null && budget.dailyLimit > 0) {
                column.addView(ui.space(8))
                val low = budget.available <= 5 || budget.available * 5 <= budget.dailyLimit
                column.addView(ui.meter(if (low) ui.coral else ui.accent).apply {
                    progress = budget.available * 1000 / budget.dailyLimit
                })
                column.addView(ui.space(8))
            }

            column.addView(ui.note(when {
                budget == null -> "Allowance cannot be verified yet after a restart. Keep your phone unlocked briefly, then refresh."
                budget.available == 0 && strictLock -> "Today’s ${budget.dailyLimit} min budget used up · Strict midnight lock is active"
                budget.available == 0 -> "Today’s ${budget.dailyLimit} min budget used up · Resets at midnight"
                strictLock -> "Used ${budget.used} of ${budget.dailyLimit} min · Hitting 0 locks rules until midnight"
                else -> "Used ${budget.used} of ${budget.dailyLimit} min today · Requires lock to start"
            }))

            if (budget != null && remaining > 0) {
                column.addView(ui.space(12))
                column.addView(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ui.shape(ui.accentSurface, radius = 10)
                    setPaddingRelative(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                    addView(ui.text("Feeds unblocked · ${(remaining + 59_999L) / 60_000L} min left", 14f, ui.accent, strong = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
            } else if (budget != null && budget.cooldownRemainingMs > 0) {
                column.addView(ui.space(12))
                column.addView(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = ui.shape(ui.sunshine, radius = 10)
                    setPaddingRelative(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                    addView(ui.text("Cooldown · Next pass available in ${(budget.cooldownRemainingMs + 59_999L) / 60_000L} min", 14f, ui.caution, strong = true))
                })
            }

            column.addView(ui.space(16))
            column.addView(ui.secondary(if (remaining > 0) "Extend feed pass" else "Unblock feeds briefly") {
                if (!Auth.available(activity)) {
                    authenticationRequired(activity)
                } else {
                    choose(activity) {
                        render()
                        onChanged()
                    }
                }
            }.apply { isEnabled = budget != null && budget.available > 0 && budget.cooldownRemainingMs == 0L },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            if (remaining > 0) {
                column.addView(ui.space(8))
                column.addView(ui.primary("Lock feeds again") {
                    Breather.end(activity)
                    render()
                    onChanged()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }

            column.addView(ui.space(8))
            val body = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                visibility = if (optionsOpen) View.VISIBLE else View.GONE
            }
            lateinit var header: ViewGroup
            header = ui.disclosure("Daily limit, cooldown & history", optionsOpen) {
                optionsOpen = !optionsOpen
                Motion.section(column)
                body.visibility = if (optionsOpen) View.VISIBLE else View.GONE
                ui.updateDisclosure(header, optionsOpen)
            }.apply { tag = "breather-options" }

            body.addView(ui.space(4))
            body.addView(ui.secondary(
                if (budget != null && budget.nextLimit != budget.dailyLimit) {
                    "Daily allowance · Today ${budget.dailyLimit}m → Tomorrow ${budget.nextLimit}m"
                } else {
                    "Daily allowance · ${budget?.dailyLimit ?: 30} min"
                },
            ) { chooseDailyAllowance(activity) { render(); onChanged() } }.apply {
                isEnabled = budget != null && budget.dailyChanged.not()
                contentDescription = "Set tomorrow's daily feed unblock allowance"
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val secondaryActions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                tag = "breather-secondary-actions"
            }
            secondaryActions.addView(ui.quiet(if (budget?.cooldownEnabled == true) "15-min wait: On" else "15-min wait: Off") {
                val current = budget ?: return@quiet
                if (BreatherBudget.setCooldown(activity, !current.cooldownEnabled)) {
                    render()
                    onChanged()
                } else {
                    Toast.makeText(activity, "Wait setting locks after today's first feed pass.", Toast.LENGTH_LONG).show()
                }
            }.apply {
                isEnabled = budget != null && budget.used == 0 && budget.cooldownRemainingMs == 0L
                contentDescription = "15 minute wait between passes ${if (budget?.cooldownEnabled == true) "on" else "off"}"
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.35f).apply { marginEnd = ui.dp(4) })

            secondaryActions.addView(ui.quiet("Today’s log") { showHistory(activity) }.apply {
                contentDescription = "Today's feed unblock log"
                isEnabled = budget != null
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f).apply { marginStart = ui.dp(4) })

            body.addView(secondaryActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = ui.dp(4)
            })

            if (budget != null) {
                val meta = if (budget.used > 0) "Wait setting locked after today’s first feed pass"
                else "Daily limit changes apply tomorrow at midnight"
                body.addView(ui.meta(meta).apply { setPadding(0, ui.dp(4), 0, 0) })
            }

            column.addView(header)
            column.addView(body)
        }
        render()
        return column
    }

    private fun authenticationRequired(activity: Activity) {
        val builder = AlertDialog.Builder(activity)
            .setTitle("Authentication required")
            .setMessage(if (Build.VERSION.SDK_INT >= 29) {
                "Temporary feed passes require your fingerprint or Detach password every time so they can’t be triggered on impulse. Set a Detach password in Settings, or enroll biometrics on your phone."
            } else {
                "Temporary feed passes require your Detach password every time so they can’t be triggered on impulse. Set a Detach password in Settings first."
            })
            .setNegativeButton("Back", null)
        if (Build.VERSION.SDK_INT >= 29) {
            builder.setPositiveButton("Enroll biometrics") { _, _ ->
                val intent = if (Build.VERSION.SDK_INT >= 30) {
                    Intent(SystemSettings.ACTION_BIOMETRIC_ENROLL).putExtra(
                        SystemSettings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                        BiometricManager.Authenticators.BIOMETRIC_WEAK,
                    )
                } else {
                    Intent(SystemSettings.ACTION_SECURITY_SETTINGS)
                }
                runCatching { activity.startActivity(intent) }.onFailure {
                    Toast.makeText(activity, "Open Android security settings to enroll biometrics, or set a Detach password.", Toast.LENGTH_LONG).show()
                }
            }
        }
        val dialog = builder.create()
        dialog.setOnShowListener { Ui(activity).style(dialog) }
        dialog.show()
    }

    /** The native wheel used to pick a pass length; exposed for tests. */
    internal fun minutePicker(activity: Activity, ui: Ui, initial: Int, maximum: Int = MAX_MINUTES, minimum: Int = MIN_MINUTES) = NumberPicker(activity).apply {
        tag = "breather-minutes"
        minValue = minimum.coerceIn(0, MAX_MINUTES)
        maxValue = maximum.coerceIn(minValue, MAX_MINUTES)
        value = initial.coerceIn(minValue, maxValue)
        wrapSelectorWheel = false
        descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
        contentDescription = "Feed unblock length in minutes"
        if (Build.VERSION.SDK_INT >= 29) {
            textColor = ui.fg
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 26f, resources.displayMetrics)
            selectionDividerHeight = ui.dp(2)
        }
    }

    private fun endsAt(activity: Activity, minutes: Int): String =
        "Locks back at ${DateFormat.getTimeFormat(activity).format(Date(System.currentTimeMillis() + minutes * 60_000L))}"

    private fun choose(activity: Activity, onChanged: () -> Unit) {
        val ui = Ui(activity)
        val available = BreatherBudget.status(activity)?.available ?: 0
        if (available < 1) return
        val remaining = Breather.remainingMs(activity)
        val initial = if (remaining > 0) ((remaining + 59_999L) / 60_000L).toInt() else DEFAULT_MINUTES
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(24), ui.dp(4), ui.dp(24), ui.dp(8))
        }
        content.addView(ui.note(if (remaining > 0) {
            "Pick a new duration. It replaces the remaining time and deducts the full chosen duration from today’s allowance."
        } else {
            "Temporarily pauses Instagram and YouTube feed filters (whole-app blocks stay locked). The full selected minutes count toward today’s allowance."
        }))
        val picker = minutePicker(activity, ui, initial, available)
        val unit = ui.text("min", 18f, ui.sub, strong = true).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val wheel = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(12), 0, ui.dp(4))
            addView(picker, LinearLayout.LayoutParams(ui.dp(96), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(unit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = ui.dp(4)
            })
        }
        content.addView(wheel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val summary = ui.text(endsAt(activity, picker.value), 14.5f, ui.accent, strong = true).apply {
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
            tag = "breather-ends"
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.addView(summary, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        picker.setOnValueChangedListener { _, _, value -> summary.text = endsAt(activity, value) }

        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (remaining > 0) "Extend feed pass" else "Unblock feeds briefly")
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton("Authenticate & unblock", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            ui.style(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val minutes = picker.value.coerceIn(MIN_MINUTES, MAX_MINUTES)
                dialog.dismiss()
                if (!Auth.available(activity)) {
                    authenticationRequired(activity)
                    return@setOnClickListener
                }
                Breather.confirmAndBegin(activity, minutes, Breather.Feature.entries.toSet()) { started ->
                    if (started) {
                        onChanged()
                        BreatherIntro.play(activity, minutes)
                    } else {
                        Toast.makeText(activity, "Feed pass not started.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun chooseDailyAllowance(activity: Activity, onChanged: () -> Unit) {
        val status = BreatherBudget.status(activity) ?: return
        if (status.dailyChanged) return
        val ui = Ui(activity)
        val picker = minutePicker(activity, ui, status.dailyLimit, MAX_MINUTES, minimum = 0).apply {
            contentDescription = "Tomorrow's daily feed unblock allowance in minutes"
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0)
            addView(ui.note("Set tomorrow’s daily feed unblock limit (0 to 60 min). Today’s budget cannot be increased."))
            addView(picker, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER })
        }
        val preview = ui.text("Today: ${status.dailyLimit} min · Tomorrow: ${picker.value} min", 14.5f, ui.accent, strong = true).apply {
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
            tag = "breather-limit-preview"
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, ui.dp(4), 0, ui.dp(4))
        }
        content.addView(preview)
        content.addView(ui.note("Editable once per day · Takes effect at local midnight.").apply {
            setPadding(0, ui.dp(8), 0, 0)
        })
        picker.setOnValueChangedListener { _, _, value -> preview.text = "Today: ${status.dailyLimit} min · Tomorrow: $value min" }
        val dialog = AlertDialog.Builder(activity).setTitle("Daily allowance").setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                if (BreatherBudget.setDailyLimit(activity, picker.value)) onChanged()
                else Toast.makeText(activity, "Could not save daily limit.", Toast.LENGTH_LONG).show()
            }.create()
        dialog.setOnShowListener { ui.style(dialog) }
        dialog.show()
    }

    private fun showHistory(activity: Activity) {
        val entries = BreatherBudget.history(activity)
        val format = DateFormat.getTimeFormat(activity)
        val message = if (entries.isEmpty()) "No feed passes used today." else entries.joinToString("\n") {
            "${format.format(Date(it.startedAt))} · ${it.minutes} min"
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Today’s feed passes").setMessage(message)
            .setPositiveButton("Done", null).create()
        dialog.setOnShowListener { Ui(activity).style(dialog) }
        dialog.show()
    }
}
