package io.github.detach

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings as SystemSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@Suppress("DEPRECATION")
class BlockPolicyTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun reset() {
        for (name in listOf("settings", "protection_setup", "focus_session", "timed_blocks", "breather_budget")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        SystemSettings.Global.putInt(context.contentResolver, SystemSettings.Global.BOOT_COUNT, 4)
    }

    @Test fun `block resolution follows permanent over timed over always over focus precedence`() {
        val settings = Settings(context)
        val pkg = "com.example.target"
        settings.focusBlockedPackages = setOf(pkg)
        FocusSession.start(context, 10)
        assertTrue(BlockPolicy.resolve(context, pkg) is BlockReason.Focus)

        settings.blockedPackages = setOf(pkg)
        assertTrue(BlockPolicy.resolve(context, pkg) is BlockReason.Always)

        assertTrue(settings.blockUntil(setOf(pkg), System.currentTimeMillis() + 120_000L))
        assertTrue(BlockPolicy.resolve(context, pkg) is BlockReason.Timed)

        assertTrue(settings.addPermanentBlocks(setOf(pkg)))
        assertTrue(BlockPolicy.resolve(context, pkg) is BlockReason.Permanent)
    }

    @Test fun `chat-only Focus does not return a whole-app Focus block for Instagram`() {
        val settings = Settings(context)
        settings.focusBlockedPackages = setOf(Targets.INSTAGRAM)
        settings.instagramChatOnly = true
        FocusSession.start(context, 10)
        assertNull(BlockPolicy.resolve(context, Targets.INSTAGRAM))
    }

    @Test fun `strict midnight lock depends on LockStrictness setting`() {
        assertTrue(BreatherBudget.charge(context, 30))
        assertFalse(BlockPolicy.strictMidnightLockActive(context))
        Settings(context).lockStrictness = LockStrictness.STRICT_ACCOUNTABILITY
        assertTrue(BlockPolicy.strictMidnightLockActive(context))
    }

    @Test fun `upgrading pre-v2 configured installs preserves strict midnight lock while fresh installs get standard`() {
        SettingsMigration.run(context)
        assertEquals(LockStrictness.STANDARD, Settings(context).lockStrictness)

        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("protection_setup", Context.MODE_PRIVATE).edit().putBoolean("finished", true).commit()
        SettingsMigration.run(context)
        assertEquals(LockStrictness.STRICT_ACCOUNTABILITY, Settings(context).lockStrictness)
    }

    @Test fun `allBlockedEntries unifies all block kinds and keeps permanent names visible`() {
        val settings = Settings(context)
        settings.addPermanentBlocks(setOf("example.perm"))
        settings.blockedPackages = setOf("example.always")
        settings.blockUntil(setOf("example.timed"), System.currentTimeMillis() + 60_000L)
        settings.focusBlockedPackages = setOf("example.focus")
        FocusSession.start(context, 5)

        val entries = BlockPolicy.allBlockedEntries(context)
        assertEquals(listOf("example.perm", "example.timed", "example.always", "example.focus"), entries.map { it.packageName })
        assertEquals(setOf(BlockKind.PERMANENT), entries[0].kinds)
        assertNotNull(entries[1].timedUntilMs)
    }

    @Test fun `hasInstalledPaymentApps checks default UPI packages`() {
        assertFalse(BlockPolicy.hasInstalledPaymentApps(context))
        val upi = Targets.PAYMENT_DEFAULTS.first()
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = upi
            applicationInfo = ApplicationInfo().apply {
                packageName = upi
                flags = ApplicationInfo.FLAG_INSTALLED
            }
        })
        assertTrue(BlockPolicy.hasInstalledPaymentApps(context))
    }

    @Test fun `friendly health report reflects disabled filters instead of claiming waiting`() {
        val settings = Settings(context)
        settings.igEnabled = false
        settings.ytShorts = false
        val report = Health(context).friendlyReport()
        assertTrue(report.contains("Instagram filters: Off (disabled in Blocklist)"))
        assertTrue(report.contains("YouTube Shorts filter: Off (disabled in Blocklist)"))
    }
}
