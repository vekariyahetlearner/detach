package io.github.detach

import android.os.SystemClock

/** Access to the Detach service switch is separate from ordinary settings authentication. */
internal class SwitchAccess {
    @Volatile private var until = 0L

    fun granted() = SystemClock.elapsedRealtime() < until

    fun recover() {
        until = SystemClock.elapsedRealtime() + WINDOW
    }

    companion object {
        const val WINDOW = 120_000L
        const val RECOVER = "io.github.detach.action.RECOVER_SWITCH"
    }
}
