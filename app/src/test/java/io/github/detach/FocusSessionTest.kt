package io.github.detach

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class FocusSessionTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun reset() {
        context.getSharedPreferences("focus_session", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun `one minute test session is active and expires automatically`() {
        FocusSession.start(context, 1)
        assertTrue(FocusSession.active(context))
        assertTrue(FocusSession.remainingMs(context) in 1..60_000)
        context.getSharedPreferences("focus_session", Context.MODE_PRIVATE).edit()
            .putLong("end_wall", System.currentTimeMillis() - 1).commit()
        assertFalse(FocusSession.active(context))
    }

    @Test fun `timed blocks expire independently and cannot shorten a longer block`() {
        val settings = Settings(context)
        val now = System.currentTimeMillis()
        assertFalse(settings.blockUntil(setOf("example.first"), now - 1))
        assertTrue(settings.blockUntil(setOf("example.first"), now + 60000))
        assertTrue(settings.blockUntil(setOf("example.first", "example.second"), now + 5000))
        assertEquals(now + 60000, Settings(context).timedBlocks["example.first"])
        // Deadlines use wall time, independent of Android's uptime clock.
        context.getSharedPreferences("timed_blocks", Context.MODE_PRIVATE).edit()
            .putLong("example.second", now - 1).commit()
        assertEquals(setOf("example.first"), Settings(context).enforcedBlockedPackages)
    }

    @Test fun `previously allowed apps never become Focus blocks`() {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putStringSet("focus_allowed_packages", setOf("com.whatsapp")).commit()
        assertTrue(Settings(context).focusBlockedPackages.isEmpty())
        FocusSession.start(context, 1)
        assertFalse("com.whatsapp" in Settings(context).enforcedBlockedPackages)
    }

    @Test fun `countdown rounds partial seconds and displays hours for long sessions`() {
        assertEquals("1:00 remaining", FocusSession.remainingLabel(59_999))
        assertEquals("0:01 remaining", FocusSession.remainingLabel(1))
        assertEquals("1:01:01 remaining", FocusSession.remainingLabel(3_660_001))
    }

    @Test fun `active Focus accepts additions but never removes selected apps`() {
        val settings = Settings(context)
        settings.blockedPackages = setOf("example.regular")
        settings.focusBlockedPackages = setOf("example.focus", "com.android.settings", "com.android.systemui", context.packageName)
        assertEquals(setOf("example.regular"), settings.enforcedBlockedPackages)
        FocusSession.start(context, 1)
        settings.focusBlockedPackages = emptySet()
        assertEquals(setOf("example.regular", "example.focus"), Settings(context).enforcedBlockedPackages)
        settings.focusBlockedPackages = setOf("example.added")
        assertEquals(setOf("example.focus", "example.added"), settings.focusBlockedPackages)
        assertEquals(setOf("example.regular", "example.focus", "example.added"), settings.enforcedBlockedPackages)
        FocusSession.end(context)
        assertEquals(setOf("example.regular"), settings.enforcedBlockedPackages)
        assertEquals(setOf("example.focus", "example.added"), settings.focusBlockedPackages)
    }

    @Test fun `Detach stays accessible during Focus`() {
        FocusSession.start(context, 1)
        val active = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertFalse(active.isFinishing)
        assertTrue(FocusSession.active(context))
        FocusSession.end(context)
        assertFalse(Robolectric.buildActivity(MainActivity::class.java).setup().get().isFinishing)
    }

    @Test fun `widget cannot start an empty session or restart an active one`() {
        val activity = Robolectric.buildActivity(FocusWidgetActivity::class.java).setup().get()
        FocusEntry.start(activity, 3600L)
        assertFalse(FocusSession.active(context))
        FocusSession.startSeconds(context, 30)
        FocusEntry.start(activity, 3600L)
        assertEquals(30L, FocusSession.lastDurationSeconds(context))
        assertTrue(Robolectric.buildActivity(FocusWidgetActivity::class.java).setup().get().isFinishing)
    }
}
