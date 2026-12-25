package io.github.detach

import android.content.Context
import android.content.pm.PackageManager
import android.text.format.DateFormat
import java.util.Date

enum class LockStrictness {
    /** Daily break limit disables only further breaks; switches and App info obey Protection Lock. */
    STANDARD,

    /** Exhausting daily break allowance locks rule weakening and App info until midnight. */
    STRICT_ACCOUNTABILITY,
}

sealed class BlockReason(val pkg: String) {
    class Permanent(pkg: String) : BlockReason(pkg)
    class Timed(pkg: String, val untilMs: Long) : BlockReason(pkg)
    class Always(pkg: String) : BlockReason(pkg)
    class Focus(pkg: String, val remainingMs: Long) : BlockReason(pkg)

    fun coverText(context: Context): String = when (this) {
        is Permanent -> "Permanently blocked in Detach"
        is Timed -> "Timed block until ${DateFormat.getTimeFormat(context).format(Date(untilMs))}"
        is Always -> "Blocked in Detach → Blocklist"
        is Focus -> "Blocked for this Focus session"
    }
}

enum class BlockKind {
    PERMANENT,
    TIMED,
    ALWAYS,
    FOCUS,
}

data class AppBlockEntry(
    val packageName: String,
    val label: String,
    val kinds: Set<BlockKind>,
    val timedUntilMs: Long?,
)

/**
 * Single policy evaluator and UI summary provider across Settings, FocusSession, and BreatherBudget.
 */
object BlockPolicy {
    fun resolve(context: Context, pkg: String): BlockReason? {
        val settings = Settings(context)
        if (pkg in settings.permanentlyBlockedPackages) return BlockReason.Permanent(pkg)
        settings.timedBlocks[pkg]?.let { return BlockReason.Timed(pkg, it) }
        if (pkg in settings.blockedPackages) return BlockReason.Always(pkg)
        val remaining = FocusSession.remainingMs(context)
        if (remaining > 0L && pkg in settings.focusBlockedPackages && !(pkg == Targets.INSTAGRAM && settings.chatFocus)) {
            return BlockReason.Focus(pkg, remaining)
        }
        return null
    }

    fun strictMidnightLockActive(context: Context): Boolean =
        Settings(context).lockStrictness == LockStrictness.STRICT_ACCOUNTABILITY &&
            BreatherBudget.restrictionsLocked(context)

    fun applicationLabel(packageManager: PackageManager, packageName: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    fun allBlockedEntries(context: Context): List<AppBlockEntry> {
        val settings = Settings(context)
        val pm = context.packageManager
        val permanent = settings.permanentlyBlockedPackages
        val timed = settings.timedBlocks
        val always = settings.blockedPackages - permanent
        val focus = if (FocusSession.active(context)) settings.focusBlockedPackages else emptySet()
        val all = (permanent + timed.keys + always + focus)
        return all.map { pkg ->
            val kinds = buildSet {
                if (pkg in permanent) add(BlockKind.PERMANENT)
                if (pkg in timed) add(BlockKind.TIMED)
                if (pkg in always) add(BlockKind.ALWAYS)
                if (pkg in focus) add(BlockKind.FOCUS)
            }
            AppBlockEntry(
                packageName = pkg,
                label = applicationLabel(pm, pkg),
                kinds = kinds,
                timedUntilMs = timed[pkg],
            )
        }.sortedWith(compareBy<AppBlockEntry> {
            when {
                BlockKind.PERMANENT in it.kinds -> 0
                BlockKind.TIMED in it.kinds -> 1
                BlockKind.ALWAYS in it.kinds -> 2
                else -> 3
            }
        }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    fun hasInstalledPaymentApps(context: Context): Boolean {
        val pm = context.packageManager
        return Targets.PAYMENT_DEFAULTS.any { pkg ->
            runCatching {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }.isSuccess
        }
    }

    fun summarizeInstagram(settings: Settings, enabled: Boolean = settings.igEnabled): String {
        if (!enabled) return "No limits applied"
        val blocked = buildList {
            if (settings.igFeed) add("Feed")
            if (settings.igReelsTab) add("Reels")
            if (settings.igExplore) add("Explore")
            if (settings.igOtherProfiles) add("Profiles")
            if (!settings.igStories) add("Stories")
            if (!settings.igMessages) add("DMs")
            if (!settings.igSharedReels) add("DM reels")
        }
        val open = buildList {
            if (settings.igStories) add("Stories")
            if (settings.igMessages) add("DMs")
            if (settings.igSharedReels) add("1 DM reel")
        }
        val left = if (blocked.isEmpty()) "All Instagram blocks off" else "Blocking ${blocked.joinToString(", ")}"
        return if (open.isEmpty() || blocked.isEmpty()) left else "$left · ${open.joinToString(", ")} open"
    }

    fun summarizeLimits(context: Context): String {
        val settings = Settings(context)
        val parts = mutableListOf<String>()
        if (settings.igEnabled) parts += "Instagram filtered"
        if (settings.ytShorts) parts += "YouTube Shorts blocked"
        val appCount = (settings.blockedPackages + settings.permanentlyBlockedPackages + settings.timedBlocks.keys).size
        if (appCount > 0) parts += "$appCount ${if (appCount == 1) "app" else "apps"} blocked"
        if (FocusSession.active(context)) {
            val focusCount = settings.focusBlockedPackages.size
            parts += "Focus active ($focusCount ${if (focusCount == 1) "app" else "apps"})"
        }
        return if (parts.isEmpty()) "No limits active yet" else parts.joinToString(" · ")
    }
}

/** Migrates installs created prior to policy_version 2 without weakening prior strict commitments. */
internal object SettingsMigration {
    private const val CURRENT_POLICY_VERSION = 2

    fun run(context: Context) {
        val setup = context.getSharedPreferences("protection_setup", Context.MODE_PRIVATE)
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val version = prefs.getInt("policy_version", 1)
        if (version >= CURRENT_POLICY_VERSION) return
        val wasConfigured = setup.getBoolean("finished", false) ||
            prefs.contains("ig_enabled") ||
            prefs.contains("blocked_packages") ||
            prefs.contains("permanently_blocked_packages")
        if (wasConfigured && !prefs.contains("lock_strictness")) {
            prefs.edit().putString("lock_strictness", LockStrictness.STRICT_ACCOUNTABILITY.name).apply()
        }
        prefs.edit().putInt("policy_version", CURRENT_POLICY_VERSION).apply()
    }
}
