package io.github.detach

import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/**
 * Blocklist tab:
 * 1. Social feed filters (Instagram & YouTube Shorts)
 * 2. Whole-app blocks (Always, Timed, Permanent)
 */
internal object BlocklistScreen {
    fun build(host: MainActivity): View {
        val ui = host.ui
        return host.column().apply {
            addView(ui.sectionHeader("Social feed filters"))
            addView(instagramCard(host).apply { tag = "instagram" })
            addView(ui.space(12))
            addView(youtubeCard(host).apply { tag = "youtube" })
            addView(ui.space(20))
            addView(ui.sectionHeader("App blocker"))
            addView(blockedAppsCard(host).apply { tag = "blocked-apps" })
        }
    }

    private fun instagramCard(host: MainActivity) = host.ui.card(16).apply {
        val ui = host.ui
        val settings = host.settings
        val options = host.column()
        lateinit var detailView: TextView
        val refreshSummary = { detailView.text = BlockPolicy.summarizeInstagram(settings) }

        addView(host.appRow(
            R.drawable.ic_instagram_glyph,
            "Instagram",
            settings.igEnabled,
            { BlockPolicy.summarizeInstagram(settings, it) },
            onDetailView = { detailView = it },
        ) {
            settings.igEnabled = it
            host.setEnabledLook(options, it)
            DetachService.refreshSettings()
        })

        options.addView(ui.space(12))
        options.addView(ui.hairline())
        options.addView(ui.text("Hide inside Instagram (On = Blocked)", 13f, ui.sub, strong = true).apply {
            setPadding(0, ui.dp(12), 0, ui.dp(4))
        })
        options.addView(host.optionRow("Hide home feed", "Stories bar stays usable", settings.igFeed) {
            settings.igFeed = it; refreshSummary()
        })
        options.addView(host.optionRow("Block Reels tab", "Redirects Reels to DMs (or Home if DMs are off)", settings.igReelsTab) {
            settings.igReelsTab = it; refreshSummary()
        })
        options.addView(host.optionRow("Hide Explore & reels in search", "Account search stays open", settings.igExplore) {
            settings.igExplore = it; refreshSummary()
        })
        options.addView(host.optionRow("Hide others’ profile posts", "Name, bio, and message button stay visible", settings.igOtherProfiles) {
            settings.igOtherProfiles = it; refreshSummary()
        })

        options.addView(ui.space(4))
        options.addView(ui.hairline())
        options.addView(ui.text("Keep open inside Instagram (On = Allowed)", 13f, ui.sub, strong = true).apply {
            setPadding(0, ui.dp(12), 0, ui.dp(4))
        })
        options.addView(host.optionRow("Allow Stories", "Turn off to block Stories completely", settings.igStories) {
            settings.igStories = it; refreshSummary()
        })
        options.addView(host.optionRow("Allow DMs", "Inbox and direct chats stay open", settings.igMessages) {
            settings.igMessages = it; refreshSummary()
        })
        options.addView(host.optionRow("Allow reels sent in DMs", "Watch 1 shared reel; swiping to next stays blocked", settings.igSharedReels) {
            settings.igSharedReels = it; refreshSummary()
        })

        host.setEnabledLook(options, settings.igEnabled, animate = false)
        addView(ui.space(4))
        addView(host.disclosure("instagram-options", "Customize Instagram rules") { addView(options) })
    }

    private fun youtubeCard(host: MainActivity) = host.ui.card(16).apply {
        val settings = host.settings
        addView(host.appRow(
            R.drawable.ic_youtube_glyph,
            "YouTube",
            settings.ytShorts,
            { if (it) "Shorts blocked · Regular videos stay open" else "Off · Shorts and regular videos stay open" },
        ) {
            settings.ytShorts = it
            DetachService.refreshSettings()
        })
    }

    private fun blockedAppsCard(host: MainActivity) = host.ui.card(16).apply {
        val ui = host.ui
        val entries = BlockPolicy.allBlockedEntries(host)

        addView(host.cardHeading(
            R.drawable.ic_lock,
            "Blocked apps",
            "Block entire apps always, on a timer, or permanently",
        ))
        addView(ui.space(16))

        if (entries.isEmpty()) {
            addView(LinearLayout(host).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = ui.shape(ui.fieldSurface, radius = 10)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                addView(ui.note("No whole-app blocks added yet"))
            })
            addView(ui.space(16))
        } else {
            entries.forEachIndexed { index, entry ->
                if (index > 0) addView(ui.space(8))
                addView(appEntryRow(host, entry))
            }
            addView(ui.space(16))
        }

        addView(ui.primary("Block an app") {
            host.requirePassword { chooseBlockType(host) }
        })
        if (entries.any { BlockKind.ALWAYS in it.kinds && BlockKind.PERMANENT !in it.kinds }) {
            addView(ui.space(8))
            addView(ui.quiet("Edit always-blocked list") {
                host.requirePassword {
                    PaymentAppPicker.showBlockedApps(host, host::refreshBlocks)
                }
            })
        }
    }

    private fun appEntryRow(host: MainActivity, entry: AppBlockEntry): View {
        val ui = host.ui
        val settings = host.settings
        val appDrawable = runCatching {
            host.packageManager.getApplicationIcon(entry.packageName)
        }.getOrNull()
        val installed = appDrawable != null
        val badges = buildList {
            if (BlockKind.PERMANENT in entry.kinds) add("Permanent")
            entry.timedUntilMs?.let {
                add("Until ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))}")
            }
            if (BlockKind.ALWAYS in entry.kinds && BlockKind.PERMANENT !in entry.kinds) add("Always")
            if (BlockKind.FOCUS in entry.kinds) add("Focus active")
            if (!installed) add("Not installed")
        }.joinToString(" · ")

        return LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.shape(ui.fieldSurface, ui.cardBorder, radius = 10)
            setPaddingRelative(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            if (appDrawable != null) {
                addView(ImageView(host).apply {
                    setImageDrawable(appDrawable)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)).apply { marginEnd = ui.dp(12) })
            } else {
                addView(ui.icon(R.drawable.ic_apps, 20, ui.sub).apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.apply {
                        marginStart = ui.dp(4)
                        marginEnd = ui.dp(16)
                    }
                })
            }
            addView(host.column().apply {
                setPaddingRelative(0, 0, ui.dp(8), 0)
                addView(ui.text(entry.label, 15f, strong = true))
                addView(ui.meta(badges))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            when {
                BlockKind.PERMANENT in entry.kinds -> addView(ui.meta("Locked"))
                BlockKind.ALWAYS in entry.kinds -> addView(ui.quiet("Remove") {
                    host.requirePassword {
                        if (BlockPolicy.strictMidnightLockActive(host)) {
                            host.toast("Blocked apps are locked until midnight.")
                        } else {
                            settings.blockedPackages = settings.blockedPackages - entry.packageName
                            host.refreshBlocks()
                        }
                    }
                })
                BlockKind.TIMED in entry.kinds -> addView(ui.meta("Timed").apply { setTextColor(ui.accent) })
                BlockKind.FOCUS in entry.kinds -> addView(ui.meta("In Focus").apply { setTextColor(ui.accent) })
            }
        }
    }

    private fun chooseBlockType(host: MainActivity) {
        val ui = host.ui
        lateinit var dialog: AlertDialog
        val list = host.column().apply {
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(8))
        }
        fun option(title: String, detail: String, kindLabel: String, caution: Boolean = false, onSelect: () -> Unit) =
            LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ui.ripple(ui.fieldSurface, ui.cardBorder, radius = 10)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
                minimumHeight = ui.dp(60)
                isFocusable = true
                addView(host.column().apply {
                    setPaddingRelative(0, 0, ui.dp(12), 0)
                    addView(ui.text(title, 15f, strong = true))
                    addView(ui.space(2))
                    addView(ui.note(detail))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.meta(kindLabel).apply {
                    setTextColor(if (caution) ui.caution else ui.accent)
                })
                setOnClickListener {
                    dialog.dismiss()
                    onSelect()
                }
            }

        list.addView(option(
            "Block until turned off",
            "Blocked whenever protection is active. Editable anytime.",
            "Flexible",
        ) {
            PaymentAppPicker.showBlockedApps(host, host::refreshBlocks)
        })
        list.addView(ui.space(8))
        list.addView(option(
            "Block for a set time",
            "Pick a duration or end date and time",
            "Timer",
        ) {
            PaymentAppPicker.showTimed(host) { packages ->
                host.chooseBlockEnd { end ->
                    if (host.settings.blockUntil(packages, end)) host.refreshBlocks()
                    else host.toast("Choose a future time.")
                }
            }
        })
        list.addView(ui.space(8))
        list.addView(option(
            "Block permanently",
            "Cannot be removed inside Detach. Requires typing BLOCK.",
            "Permanent",
            caution = true,
        ) {
            PaymentAppPicker.showPermanentBlocks(host, host::reviewPermanentBlocks)
        })

        dialog = AlertDialog.Builder(host)
            .setTitle("Choose how to block")
            .setView(ScrollView(host).apply { addView(list) })
            .setNegativeButton("Cancel", null)
            .create()
        host.protectDialog(dialog)
        dialog.show()
        ui.style(dialog)
    }
}
