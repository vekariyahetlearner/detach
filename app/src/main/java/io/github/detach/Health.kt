package io.github.detach

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.LocalDate

/**
 * Keeps track of whether Detach can still recognise Instagram's and YouTube's screens.
 * If an app update changes the layout so much that none of the detection methods work,
 * this posts a local notification instead of failing silently.
 * Only timestamps and counters are stored, on the phone, in private app storage.
 */
class Health(private val context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val p = context.getSharedPreferences("health", Context.MODE_PRIVATE)

    @Volatile private var dirty = false
    private var lastFlush = 0L

    // in-memory copies, flushed at most once a minute
    private val stamps = HashMap<String, Long>()
    private var day = p.getString("day", "") ?: ""
    private var firstIg = p.getLong("ig_first_eval", 0)
    private var firstYt = p.getLong("yt_first_eval", 0)
    private var igEvals = p.getInt("ig_evals", 0)
    private var igTabHits = p.getInt("ig_tab_hits", 0)
    private var ytEvals = p.getInt("yt_evals", 0)
    private var ytBarHits = p.getInt("yt_bar_hits", 0)

    init {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel("ig".hashCode())
        manager.cancel("yt".hashCode())
    }

    fun seen(signal: String) {
        stamps[signal] = clock()
        dirty = true
    }

    @Synchronized
    fun igEval(tabBarFound: Boolean) {
        rollDay()
        val now = clock()
        if (firstIg !in 1L..now) firstIg = now
        igEvals++
        if (tabBarFound) {
            igTabHits++
            recover("ig")
        }
        dirty = true
        maybeFlush("ig", now)
    }

    @Synchronized
    fun ytEval(navBarFound: Boolean) {
        rollDay()
        val now = clock()
        if (firstYt !in 1L..now) firstYt = now
        ytEvals++
        if (navBarFound) {
            ytBarHits++
            recover("yt")
        }
        dirty = true
        maybeFlush("yt", now)
    }

    private fun rollDay() {
        val today = LocalDate.now().toString()
        if (today != day) {
            day = today
            firstIg = 0L; firstYt = 0L
            igEvals = 0; igTabHits = 0; ytEvals = 0; ytBarHits = 0
        }
    }

    private fun maybeFlush(source: String, now: Long) {
        if (!dirty || now >= lastFlush && now - lastFlush < 60_000) return
        lastFlush = now
        dirty = false
        p.edit().apply {
            putString("day", day)
            putLong("ig_first_eval", firstIg); putLong("yt_first_eval", firstYt)
            putInt("ig_evals", igEvals); putInt("ig_tab_hits", igTabHits)
            putInt("yt_evals", ytEvals); putInt("yt_bar_hits", ytBarHits)
            stamps.forEach { (k, v) -> putLong("seen_$k", v) }
        }.apply()
        // One animated screen can produce hundreds of events before the first minute
        // elapses. Require observations of the same app at least three minutes apart.
        if (source == "ig" && igEvals >= 300 && igTabHits == 0 && now - firstIg >= 180_000L) alert("ig")
        if (source == "yt" && ytEvals >= 300 && ytBarHits == 0 && now - firstYt >= 180_000L) alert("yt")
    }

    private fun alert(key: String) {
        if (Pause.isPending(context)) return
        if (p.getBoolean("alert_active_$key", false)) return
        val now = clock()
        val last = p.getLong("alerted_$key", 0)
        if (last > 0 && now >= last && now - last < 12 * 3600_000L) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        p.edit().putLong("alerted_$key", now).putBoolean("alert_active_$key", true).apply()
        refreshAlert()
    }

    private fun recover(key: String) {
        if (!p.getBoolean("alert_active_$key", false)) return
        p.edit().putBoolean("alert_active_$key", false).apply()
        refreshAlert(allowPost = false)
    }

    private fun refreshAlert(allowPost: Boolean = true) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel("ig".hashCode())
        nm.cancel("yt".hashCode())
        if (!p.getBoolean("alert_active_ig", false) && !p.getBoolean("alert_active_yt", false)) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        if (!allowPost && nm.activeNotifications.none { it.id == NOTIFICATION_ID }) return
        nm.createNotificationChannel(
            NotificationChannel("health", "Protection checks", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Alerts when Detach may no longer recognise a supported screen"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
        )
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_DIAGNOSTICS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = "Detach couldn’t recognize some screens. Open diagnostics to check the filters. This alert doesn’t mean Accessibility turned off."
        val publicVersion = Notification.Builder(context, "health")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Detach")
            .setContentText("Open Detach to review protection.")
            .setContentIntent(open)
            .setLocalOnly(true)
            .setShowWhen(false)
            .build()
        val notification = Notification.Builder(context, "health")
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Protection needs a check")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setPublicVersion(publicVersion)
            .addAction(Notification.Action.Builder(null, "Open diagnostics", open).build())
            .setLocalOnly(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_ERROR)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            nm.cancel(NOTIFICATION_ID)
            p.edit().remove("alert_active_ig").remove("alert_active_yt")
                .remove("alerted_ig").remove("alerted_yt").apply()
        }
    }

    /** Plain-English status summary for Settings. */
    fun friendlyReport(): String {
        fun stamp(key: String): Long = stamps[key] ?: p.getLong("seen_$key", 0)
        fun ago(time: Long): String {
            val m = (clock() - time) / 60_000
            return if (m < 1) "just now" else if (m < 120) "$m min ago" else "${m / 60} h ago"
        }
        val settings = Settings(context)
        val igLatest = maxOf(stamp("ig_tab_id"), stamp("ig_tab_label"))
        val ytLatest = maxOf(stamp("yt_bar"), stamp("yt_shorts"))
        val igStatus = when {
            !settings.igEnabled && !settings.chatFocus -> "Off (disabled in Blocklist)"
            p.getBoolean("alert_active_ig", false) -> "Needs check — Instagram screen layout may have changed"
            igLatest > 0L -> "Working (verified ${ago(igLatest)})"
            else -> "Waiting — open Instagram to verify"
        }
        val ytStatus = when {
            !settings.ytShorts -> "Off (disabled in Blocklist)"
            p.getBoolean("alert_active_yt", false) -> "Needs check — YouTube screen layout may have changed"
            ytLatest > 0L -> "Working (verified ${ago(ytLatest)})"
            else -> "Waiting — open YouTube to verify"
        }
        val last = p.getString("last_action", "none")
        return "Instagram filters: $igStatus\nYouTube Shorts filter: $ytStatus\nLast action: $last"
    }

    /** For the status screen and technical bug reports. */
    fun report(): String {
        fun ago(key: String): String {
            val t = stamps[key] ?: p.getLong("seen_$key", 0)
            if (t == 0L) return "not yet"
            val m = (clock() - t) / 60_000
            return if (m < 1) "just now" else if (m < 120) "$m min ago" else "${m / 60} h ago"
        }
        return buildString {
            appendLine("Instagram tabs (by id):        ${ago("ig_tab_id")}")
            appendLine("Instagram tabs (by label):     ${ago("ig_tab_label")}")
            appendLine("Instagram stories row:         ${ago("ig_tray")}")
            appendLine("Instagram reel viewer:         ${ago("ig_clips")}")
            appendLine("YouTube tabs:                  ${ago("yt_bar")}")
            appendLine("YouTube Shorts player:         ${ago("yt_shorts")}")
            appendLine()
            append("Last action: ${p.getString("last_action", "none")}")
        }
    }

    fun lastAction(what: String) {
        p.edit().putString("last_action", "$what (${java.time.LocalTime.now().withNano(0)})").apply()
    }

    companion object {
        const val ACTION_DIAGNOSTICS = "io.github.detach.action.DIAGNOSTICS"
        private const val NOTIFICATION_ID = 7003
    }
}
