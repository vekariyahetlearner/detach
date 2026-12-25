package io.github.detach

import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** User toggles. Stored only in this app's private storage on the phone. */
class Settings(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // Instagram: master switch + individual blocks
    var igEnabled by flag("ig_enabled")
    var igFeed by flag("ig_feed")
    var igReelsTab by flag("ig_reels_tab")
    var igExplore by flag("ig_explore")
    var igOtherProfiles by flag("ig_other_profiles")
    /** Parts of Instagram that remain deliberately usable by default. */
    var igStories by flag("ig_stories")
    var igMessages by flag("ig_messages")
    var igSharedReels by flag("ig_shared_reels")

    // YouTube: Shorts is the only thing blocked
    var ytShorts by flag("yt_shorts")

    // The ongoing "Detach is on. Tap to pause for payments" notification
    var pauseNotification by flag("pause_notification")

    var autoPausePayments by flag("auto_pause_payments")

    var resumeOnSocialForeground: Boolean
        get() = runCatching { p.getBoolean("resume_on_social_foreground", false) }.getOrDefault(false)
        set(value) {
            p.edit().putBoolean("resume_on_social_foreground", value).apply()
            if (!value) PauseForegroundMonitor.stop(app)
        }

    private val app = context.applicationContext

    var paymentPackages: Set<String>
        get() = runCatching { p.getStringSet("payment_packages", Targets.PAYMENT_DEFAULTS) }
            .getOrDefault(Targets.PAYMENT_DEFAULTS).orEmpty().filterTo(mutableSetOf()) { validPaymentPackage(it) }
        set(value) { p.edit().putStringSet("payment_packages", value.filterTo(mutableSetOf()) { validPaymentPackage(it) }).apply() }

    var blockedPackages: Set<String>
        get() = runCatching { p.getStringSet("blocked_packages", emptySet()) }.getOrDefault(emptySet())
            .orEmpty().filterTo(mutableSetOf()) { validBlockedPackage(it) }
        set(value) { p.edit().putStringSet("blocked_packages", value.filterTo(mutableSetOf()) { validBlockedPackage(it) }).apply() }

    val permanentlyBlockedPackages: Set<String>
        get() = runCatching { p.getStringSet("permanently_blocked_packages", emptySet()) }
            .getOrDefault(emptySet()).orEmpty().filterTo(mutableSetOf(), ::canPermanentlyBlock)

    private val timers = app.getSharedPreferences("timed_blocks", Context.MODE_PRIVATE)
    val timedBlocks: Map<String, Long>
        get() {
            val now = System.currentTimeMillis()
            return timers.all.mapNotNull { (pkg, end) ->
                if (end is Long && end > now && canBlockInFocus(pkg)) pkg to end else null
            }.toMap()
        }

    fun blockUntil(packages: Set<String>, end: Long): Boolean = synchronized(focusBlockLock) {
        if (end <= System.currentTimeMillis() || packages.isEmpty() || !packages.all(::canBlockInFocus))
            return@synchronized false
        val active = timedBlocks
        val edit = timers.edit().clear()
        active.forEach { (pkg, until) -> edit.putLong(pkg, until) }
        packages.forEach { edit.putLong(it, maxOf(end, active[it] ?: 0L)) }
        edit.apply()
        true
    }

    var instagramChatOnly: Boolean
        get() = p.getBoolean("focus_ig_chat", false)
        set(value) {
            if (!FocusSession.active(app) || Targets.INSTAGRAM !in focusBlockedPackages)
                p.edit().putBoolean("focus_ig_chat", value).apply()
        }
    val chatFocus get() = instagramChatOnly && FocusSession.active(app) && Targets.INSTAGRAM in focusBlockedPackages
    val enforcedBlockedPackages: Set<String>
        get() = blockedPackages + permanentlyBlockedPackages + timedBlocks.keys +
            when {
                !FocusSession.active(app) -> emptySet()
                chatFocus -> focusBlockedPackages - Targets.INSTAGRAM
                else -> focusBlockedPackages
            }

    internal fun canPermanentlyBlock(packageName: String) =
        validBlockedPackage(packageName) && packageName !in Targets.GUARDED

    internal fun addPermanentBlocks(packages: Set<String>): Boolean = synchronized(permanentBlockLock) {
        if (packages.isEmpty() || !packages.all(::canPermanentlyBlock)) return@synchronized false
        p.edit().putStringSet("permanently_blocked_packages", permanentlyBlockedPackages + packages).commit()
    }

    // Old focus_allowed_packages entries have the opposite meaning and must never become blocks.
    var focusBlockedPackages: Set<String>
        get() = p.getStringSet("focus_blocked_packages", emptySet()).orEmpty().filterTo(mutableSetOf(), ::canBlockInFocus)
        set(value) = synchronized(focusBlockLock) {
            val valid = value.filterTo(mutableSetOf(), ::canBlockInFocus)
            val next = if (FocusSession.active(app)) focusBlockedPackages + valid else valid
            p.edit().putStringSet("focus_blocked_packages", next).apply()
        }

    internal fun canBlockInFocus(pkg: String) = validBlockedPackage(pkg) && pkg !in Targets.GUARDED

    private fun validBlockedPackage(value: String) = value.length <= 255 && value.matches(PACKAGE_NAME) &&
        value != app.packageName && value !in Targets.SYSTEM_UI

    fun eventPackages(): Set<String> = Targets.READABLE + Targets.SYSTEM_UI +
        if (autoPausePayments) paymentPackages else emptySet()

    private fun validPaymentPackage(value: String): Boolean =
        value.length <= 255 && value.matches(PACKAGE_NAME) &&
            value !in Targets.READABLE && value !in Targets.SYSTEM_UI && value != "io.github.detach"

    /** Whether changing rules requires the Detach password when one is set. */
    var lockRules by flag("lock_rules", default = true)

    /** Whether exhausting the daily break budget locks rules and App info until midnight. */
    var lockStrictness: LockStrictness
        get() = runCatching {
            LockStrictness.valueOf(p.getString("lock_strictness", LockStrictness.STANDARD.name) ?: LockStrictness.STANDARD.name)
        }.getOrDefault(LockStrictness.STANDARD)
        set(value) { p.edit().putString("lock_strictness", value.name).apply() }

    /** How long a pause for payments lasts, in minutes (1 to 60). */
    var pauseMinutes: Int
        get() = runCatching { p.getInt("pause_minutes", 5) }.getOrDefault(5).coerceIn(1, 60)
        set(value) { p.edit().putInt("pause_minutes", value.coerceIn(1, 60)).apply() }

    private fun flag(key: String, default: Boolean = true) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) =
            runCatching { p.getBoolean(key, default) }.getOrDefault(default)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            p.edit().putBoolean(key, value).apply()
        }
    }

    private companion object {
        val permanentBlockLock = Any()
        val focusBlockLock = Any()
        val PACKAGE_NAME = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")
    }
}
