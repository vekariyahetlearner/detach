package io.github.detach

import android.content.Context
import android.view.View
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LegacyCleanupTest {
    @Test fun `retired report data is removed while unrelated settings remain`() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("screen_time", Context.MODE_PRIVATE).edit().putBoolean("enabled", true).commit()
        context.getSharedPreferences("usage_backup", Context.MODE_PRIVATE).edit().putLong("saved_at", 123L).commit()
        context.getSharedPreferences("breather_usage_history", Context.MODE_PRIVATE).edit().putLong("since", 456L).commit()
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("keep_me", true).commit()
        context.openOrCreateDatabase("screen-time.db", Context.MODE_PRIVATE, null).close()

        LegacyCleanup.run(context)

        assertFalse("screen-time.db" in context.databaseList())
        assertTrue(context.getSharedPreferences("screen_time", Context.MODE_PRIVATE).all.isEmpty())
        assertTrue(context.getSharedPreferences("usage_backup", Context.MODE_PRIVATE).all.isEmpty())
        assertTrue(context.getSharedPreferences("breather_usage_history", Context.MODE_PRIVATE).all.isEmpty())
        assertTrue(context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("keep_me", false))
    }

    @Test fun `navigation has no report or backup entry`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertNull(activity.window.decorView.findViewWithTag<View>("nav-screen_time"))
        assertNull(activity.window.decorView.findViewWithTag<View>("usage-backup"))
    }
}
