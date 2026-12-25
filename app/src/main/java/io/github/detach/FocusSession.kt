package io.github.detach

import android.content.Context
import kotlin.random.Random

/** Persisted, wall-clock based Focus session. It survives activity recreation and process death. */
object FocusSession {
    private const val PREFS = "focus_session"
    private const val END = "end_wall"
    private const val LAST_DURATION = "last_duration_seconds"
    private const val TOTAL_DURATION_MS = "total_duration_ms"
    private const val MASCOT = "mascot"
    const val MAX_PICKER_SECONDS = 100 * 86_400L - 1
    private const val DEFAULT_SECONDS = 25 * 60L

    fun start(context: Context, minutes: Int) {
        startSeconds(context, minutes.coerceAtLeast(1) * 60L)
    }

    fun startSeconds(context: Context, seconds: Long) {
        val clamped = seconds.coerceIn(1L, MAX_PICKER_SECONDS)
        val duration = clamped * 1_000L
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(END, System.currentTimeMillis() + duration)
            .putLong(TOTAL_DURATION_MS, duration)
            .putInt(MASCOT, Random.nextInt(FeedCover.focusScenes.size))
            .putLong(LAST_DURATION, clamped).apply()
    }

    fun rememberDurationSeconds(context: Context, seconds: Long) {
        val clamped = seconds.coerceIn(1L, MAX_PICKER_SECONDS)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(LAST_DURATION, clamped).apply()
    }

    fun end(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .remove(END).remove(TOTAL_DURATION_MS).apply()

    fun endWallMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(END, 0L)

    fun totalDurationMs(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(TOTAL_DURATION_MS, 0L)

    fun lastDurationSeconds(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getLong(LAST_DURATION, DEFAULT_SECONDS).coerceIn(1L, MAX_PICKER_SECONDS)

    fun durationText(seconds: Long) = (if (seconds >= 86_400) "%02dd ".format(seconds / 86_400) else "") +
        "%02d:%02d:%02d".format(seconds / 3600 % 24, seconds / 60 % 60, seconds % 60)

    fun remainingMs(context: Context): Long {
        val remaining = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(END, 0L) - System.currentTimeMillis()
        return remaining.coerceAtLeast(0L)
    }

    fun active(context: Context) = remainingMs(context) > 0L

    fun mascotArtwork(context: Context): Int = FeedCover.focusScenes[
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(MASCOT, 0)
            .coerceIn(0, FeedCover.focusScenes.lastIndex)
    ].artwork

    fun remainingLabel(milliseconds: Long) = "${remainingTime(milliseconds)} remaining"

    fun remainingTime(milliseconds: Long): String {
        val seconds = (milliseconds + 999L) / 1_000L
        return if (seconds >= 86_400L) durationText(seconds) else if (seconds >= 3_600L) {
            "%d:%02d:%02d".format(seconds / 3_600L, seconds / 60L % 60L, seconds % 60L)
        } else {
            "%d:%02d".format(seconds / 60L, seconds % 60L)
        }
    }
}
