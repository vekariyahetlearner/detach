package io.github.detach

import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.Date

/**
 * Home tab: clear hierarchy —
 * 1. Focus session (timed whole-app lock)
 * 2. Active protection overview (taps through to Blocklist)
 * 3. Temporary feed unblock (daily allowance for Instagram/YouTube feeds)
 */
internal object HomeScreen {
    fun build(host: MainActivity): View {
        val ui = host.ui
        return host.column().apply {
            if (BlockPolicy.strictMidnightLockActive(host)) {
                addView(ui.card(16, fill = ui.peach, outline = ui.cardBorder).apply {
                    addView(host.cardHeading(
                        R.drawable.ic_lock,
                        "Strict midnight lock active",
                        "Today’s feed unblock allowance reached 0 min. Rule changes and App info stay locked until midnight.",
                    ))
                })
                addView(ui.space(16))
            }

            addView(focusCard(host).apply { tag = "focus" })
            addView(ui.space(16))
            addView(activeSummaryCard(host).apply { tag = "active-summary" })
            addView(ui.space(16))
            addView(BreatherControls.build(host) {
                DetachService.refreshSettings()
                Pause.refreshNotification(host)
                host.render()
            }.apply { tag = "breather" })
        }
    }

    private fun focusCard(host: MainActivity): View {
        val ui = host.ui
        val settings = host.settings
        val remaining = FocusSession.remainingMs(host)
        val active = remaining > 0L

        return ui.hero(host.column().apply {
            setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(16))

            addView(LinearLayout(host).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(host.column().apply {
                    addView(ui.text("Focus session", 18f, strong = true).apply { isAccessibilityHeading = true })
                    addView(ui.note(if (active) "Selected apps stay locked until the timer runs out"
                        else "Lock selected apps for a set time · cannot cancel early"))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.meta(if (active) "Locked in" else "Ready").apply {
                    if (active) setTextColor(ui.accent)
                })
            })

            addView(ui.space(16))

            val totalMs = FocusSession.totalDurationMs(host)
            val savedSeconds = FocusSession.lastDurationSeconds(host)
            val dialFraction = when {
                active && totalMs > 0L -> (remaining.toFloat() / totalMs.toFloat()).coerceIn(0.03f, 1f)
                active -> 0.5f
                else -> (savedSeconds.toFloat() / 7200f).coerceIn(0.12f, 1f)
            }
            val centerClock = if (active) FocusSession.remainingTime(remaining) else FocusWidgetProvider.widgetTime(savedSeconds)
            val dialCaption = when {
                active -> {
                    val endWall = FocusSession.endWallMs(host)
                    if (endWall > 0L) "Ends ${DateFormat.getTimeFormat(host).format(Date(endWall))}" else "Remaining"
                }
                else -> "Selected time"
            }
            addView(ui.focusDial(dialFraction, centerClock, dialCaption, active))
            addView(ui.space(16))

            if (!active) {
                val presets = listOf(
                    "15m" to 15 * 60L,
                    "30m" to 30 * 60L,
                    "1h" to 60 * 60L,
                    "2h" to 2 * 60 * 60L,
                )
                val labels = presets.map { it.first to (savedSeconds == it.second) } +
                    ("Custom" to presets.none { it.second == savedSeconds })
                addView(ui.segmented(
                    labels,
                    weights = listOf(1f, 1f, 1f, 1f, 1.25f),
                ) { index ->
                    if (index < presets.size) {
                        FocusSession.rememberDurationSeconds(host, presets[index].second)
                        host.render()
                    } else {
                        startOrPickFocus(host)
                    }
                })
                addView(ui.space(12))
            }

            addView(focusAppsRow(host))

            if (Targets.INSTAGRAM in settings.focusBlockedPackages && Targets.INSTAGRAM !in settings.permanentlyBlockedPackages) {
                val mode = if (settings.instagramChatOnly) "Chat only" else "Complete block"
                addView(ui.space(8))
                if (Targets.INSTAGRAM in settings.blockedPackages || Targets.INSTAGRAM in settings.timedBlocks) {
                    addView(ui.note("A separate Instagram block currently overrides Chat only."))
                    addView(ui.space(4))
                }
                if (active) {
                    addView(LinearLayout(host).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0)
                        addView(ui.note("Instagram during Focus"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(ui.meta(mode).apply { setTextColor(ui.fg) })
                    })
                } else {
                    addView(ui.secondary("Instagram · $mode · Edit") {
                        PaymentAppPicker.instagramMode(host) { settings.instagramChatOnly = it; host.render() }
                    })
                }
            }

            if (!active) {
                addView(ui.space(12))
                addView(ui.primary("Start Focus") {
                    startOrPickFocus(host)
                })
            }

            addView(ui.space(4))
            addView(ui.quiet("Add Focus home widget") {
                host.addHomeWidget(FocusWidgetProvider::class.java, "Focus timer")
            })
        })
    }

    private fun startOrPickFocus(host: MainActivity) {
        val settings = host.settings
        if (settings.focusBlockedPackages.isEmpty()) {
            host.toast("Choose at least one app to block first.")
            FocusAppPicker.show(host) {
                host.refreshFocusApps()
                if (settings.focusBlockedPackages.isNotEmpty()) host.chooseFocusDuration()
            }
        } else {
            host.chooseFocusDuration()
        }
    }

    private fun focusAppsRow(host: MainActivity): View {
        val ui = host.ui
        val settings = host.settings
        val selected = settings.focusBlockedPackages
        val apps = (selected - settings.permanentlyBlockedPackages).map(host::applicationLabel).sortedWith(String.CASE_INSENSITIVE_ORDER)
        val preview = apps.take(3).joinToString(", ")
        val summary = when {
            selected.isEmpty() -> "No apps chosen yet"
            apps.isEmpty() -> "${selected.size} selected"
            selected.size <= 3 -> preview
            else -> "$preview +${selected.size - minOf(3, apps.size)} more"
        }
        val active = FocusSession.active(host)
        return LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.ripple(ui.fieldSurface, ui.cardBorder, radius = 10)
            setPaddingRelative(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            minimumHeight = ui.dp(56)
            isFocusable = true
            contentDescription = "${if (active) "Add apps to Focus" else "Choose apps to block during Focus"}. ${selected.size} selected."
            addView(ui.icon(R.drawable.ic_apps, 20, ui.sub))
            addView(host.column().apply {
                setPaddingRelative(ui.dp(12), 0, ui.dp(8), 0)
                addView(ui.text(if (active) "Add apps to Focus" else "Apps locked in Focus", 14.5f, strong = true))
                addView(ui.note(summary).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (selected.isNotEmpty()) {
                addView(ui.meta("${selected.size}").apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                addView(View(host), LinearLayout.LayoutParams(ui.dp(8), 1))
            }
            addView(ui.icon(R.drawable.ic_chevron, 16, ui.sub).apply { rotation = -90f })
            setOnClickListener { FocusAppPicker.show(host, host::refreshFocusApps) }
        }
    }

    private fun activeSummaryCard(host: MainActivity): View {
        val ui = host.ui
        val settings = host.settings
        val entries = BlockPolicy.allBlockedEntries(host)
        val permanentCount = entries.count { BlockKind.PERMANENT in it.kinds }
        val timedCount = entries.count { BlockKind.TIMED in it.kinds }
        val alwaysCount = entries.count { BlockKind.ALWAYS in it.kinds }

        val appsDetail = if (entries.isEmpty()) "None"
        else buildList {
            if (alwaysCount > 0) add("$alwaysCount always")
            if (timedCount > 0) add("$timedCount timed")
            if (permanentCount > 0) add("$permanentCount permanent")
            if (FocusSession.active(host)) add("${settings.focusBlockedPackages.size} in Focus")
        }.joinToString(" · ")

        fun summaryRow(title: String, detail: String, active: Boolean): View = LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(12), 0, ui.dp(12))
            addView(host.column().apply {
                setPaddingRelative(0, 0, ui.dp(12), 0)
                addView(ui.text(title, 15f, strong = true))
                addView(ui.note(detail))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.meta(if (active) "On" else "Off").apply {
                setTextColor(if (active) ui.accent else ui.sub)
            })
        }

        return ui.card(16).apply {
            addView(LinearLayout(host).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("What’s blocked", 16f, strong = true).apply {
                    isAccessibilityHeading = true
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.quiet("Edit rules") { host.navigateTo(MainActivity.Page.BLOCKLIST) })
            })
            addView(ui.space(4))
            addView(summaryRow(
                "Instagram",
                BlockPolicy.summarizeInstagram(settings),
                settings.igEnabled,
            ))
            addView(ui.hairline())
            addView(summaryRow(
                "YouTube",
                if (settings.ytShorts) "Shorts blocked · Regular videos open" else "No limits applied",
                settings.ytShorts,
            ))
            addView(ui.hairline())
            addView(summaryRow(
                "Blocked apps",
                appsDetail,
                entries.isNotEmpty(),
            ))
        }
    }
}
