package io.github.detach

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.hardware.biometrics.BiometricManager
import android.os.CountDownTimer
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowBiometricManager
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@Suppress("DEPRECATION")
class UiTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun reset() {
        Guard.clear()
        OnboardingGrace.clear()
        for (name in listOf("protection_setup", "appearance", "settings", "lock", "pause", "breather", "breather_budget", "timed_blocks")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        SystemSettings.Global.putInt(context.contentResolver, SystemSettings.Global.BOOT_COUNT, 9)
        SystemSettings.Global.putFloat(context.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 0f)
        SystemSettings.Secure.putString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            Shadow.extract<ShadowBiometricManager>(context.getSystemService(BiometricManager::class.java)).setCanAuthenticate(false)
        }
    }

    private fun markSetupFinished() {
        SettingsMigration.run(context)
        context.getSharedPreferences("protection_setup", Context.MODE_PRIVATE).edit().putBoolean("finished", true).commit()
    }

    @Test fun `permanent block names remain visible in Blocklist but stay out of Focus summaries`() {
        markSetupFinished()
        val settings = Settings(context)
        settings.addPermanentBlocks(setOf("example.privateapp"))
        settings.focusBlockedPackages = setOf("example.privateapp")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        val blocklistText = views(activity).filterIsInstance<TextView>().joinToString(" ") { it.text.toString() }
        assertTrue(blocklistText.contains("example.privateapp"))
        assertTrue(blocklistText.contains("Permanent"))
        assertTrue(blocklistText.contains("Locked"))

        navigate(activity, "home")
        val focusCard = views(activity).first { it.tag == "focus" }
        val focusText = descend(focusCard).filterIsInstance<TextView>().joinToString(" ") { it.text.toString() }
        assertFalse(focusText.contains("example.privateapp"))
        assertTrue(focusText.contains("1 selected"))
    }

    @Test fun `unified Blocked apps card lists Always, Timed, and Permanent blocks and removes Always blocks`() {
        markSetupFinished()
        val settings = Settings(context)
        settings.blockedPackages = setOf("example.always")
        settings.blockUntil(setOf("example.timed"), System.currentTimeMillis() + 60_000L)
        settings.addPermanentBlocks(setOf("example.perm"))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")

        val card = views(activity).first { it.tag == "blocked-apps" }
        val cardText = descend(card).filterIsInstance<TextView>().joinToString(" ") { it.text.toString() }
        assertTrue(cardText.contains("example.always"))
        assertTrue(cardText.contains("example.timed"))
        assertTrue(cardText.contains("example.perm"))

        descend(card).filterIsInstance<Button>().single { it.text == "Remove" }.performClick()
        assertTrue(Settings(activity).blockedPackages.isEmpty())
    }

    @Test fun `Settings links open the developer profile, repository and issue form externally`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        val profile = "https://github.com/vekariyahetlearner"
        for ((label, url) in listOf(
            "@vekariyahetlearner" to profile,
            "Star us on GitHub" to "$profile/detach",
            "Report an issue" to "$profile/detach/issues/new",
        )) {
            button(activity, label).performClick()
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(url, intent.dataString)
        }
    }

    @Test fun `Focus keeps Accessibility setup out of the app while Detach stays open`() {
        FocusSession.start(context, 1)
        val service = Robolectric.buildService(DetachService::class.java).create().get()
        try {
            ReflectionHelpers.setStaticField(DetachService::class.java, "instance", service)
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            assertFalse(activity.isFinishing)
            navigate(activity, "settings")
            assertFalse(views(activity).filterIsInstance<TextView>().any { it.text == "Open Accessibility" })
            assertFalse(views(activity).filterIsInstance<Button>().any { it.text == "Pause protection for payment" })
            assertTrue(views(activity).filterIsInstance<TextView>().any {
                it.text == "Payment pauses are unavailable while Focus mode is active."
            })
        } finally {
            service.onDestroy()
        }
    }

    @Test fun `all three Instagram allowances remain independently editable`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        disclosure(activity, "instagram-options").performClick()
        val settings = Settings(activity)
        toggle(activity, "Allow Stories").performClick()
        assertFalse(settings.igStories)
        assertTrue(settings.igMessages)
        assertTrue(settings.igSharedReels)
        toggle(activity, "Allow DMs").performClick()
        assertFalse(settings.igMessages)
        assertTrue(settings.igSharedReels)
        toggle(activity, "Allow reels sent in DMs").performClick()
        assertFalse(settings.igSharedReels)
    }

    @Test fun `exhausted budget prevents weakening Instagram and YouTube controls only in strict mode`() {
        assertTrue(BreatherBudget.charge(context, 30))
        Settings(context).lockStrictness = LockStrictness.STRICT_ACCOUNTABILITY
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        toggle(activity, "Instagram protection").performClick()
        toggle(activity, "YouTube protection").performClick()
        assertTrue(Settings(activity).igEnabled)
        assertTrue(Settings(activity).ytShorts)
        disclosure(activity, "instagram-options").performClick()
        toggle(activity, "Hide home feed").performClick()
        assertTrue(Settings(activity).igFeed)

        Settings(activity).lockStrictness = LockStrictness.STANDARD
        toggle(activity, "YouTube protection").performClick()
        assertFalse(Settings(activity).ytShorts)
    }

    @Test fun `active breather cannot permanently relax core scrolling controls`() {
        Lock(context).set(BreatherTestSupport.PASSWORD)
        assertEquals(true, BreatherTestSupport.start(
            BreatherTestSupport.activity(), 10, Breather.Feature.entries.toSet()
        ))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        disclosure(activity, "instagram-options").performClick()
        toggle(activity, "Hide home feed").performClick()
        assertTrue(Settings(activity).igFeed)
    }

    @Test fun `open screen refreshes when daily budget reaches midnight`() {
        markSetupFinished()
        assertTrue(BreatherBudget.charge(context, 30))
        val prefs = context.getSharedPreferences("breather_budget", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        prefs.edit().putLong("end", now + 3_000).commit()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Remaining today: 0 min" })
        val beforeReset = System.currentTimeMillis()
        prefs.edit().putLong("end", beforeReset - 1).putLong("started_wall", beforeReset - 2)
            .putInt("boot", 8).commit()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Remaining today: 30 min" })
    }

    @Test fun `master protection disables its child controls without changing stored allowances`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        disclosure(activity, "instagram-options").performClick()
        toggle(activity, "Instagram protection").performClick()
        assertFalse(Settings(activity).igEnabled)
        assertFalse(toggle(activity, "Allow Stories").isEnabled)
        assertTrue(Settings(activity).igStories)
        toggle(activity, "Instagram protection").performClick()
        assertTrue(toggle(activity, "Allow Stories").isEnabled)
    }

    @Test fun `protected switches revert until authentication succeeds`() {
        Lock(context).set("protected")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        val control = toggle(activity, "YouTube protection")
        control.performClick()
        assertTrue(control.isChecked)
        assertTrue(Settings(activity).ytShorts)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        assertTrue(Settings(activity).ytShorts)
    }

    @Test fun `payment selection and reminder adjustments are also password protected`() {
        Lock(context).set("protected")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        button(activity, "Choose payment & banking apps").performClick()
        var dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("Enter password", shadowOf(dialog).title.toString())
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        val before = Settings(activity).pauseMinutes
        views(activity).first { it.contentDescription == "Increase payment pause by one minute" }.performClick()
        assertEquals(before, Settings(activity).pauseMinutes)
        dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("Enter password", shadowOf(dialog).title.toString())
    }

    @Test fun `disclosures keep the same accessible control when toggled`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        val header = disclosure(activity, "instagram-options")
        assertFalse(header.isSelected)
        header.performClick()
        assertTrue(header.isSelected)
        assertSame(header, disclosure(activity, "instagram-options"))
        header.performClick()
        assertFalse(header.isSelected)
        assertSame(header, disclosure(activity, "instagram-options"))
    }

    @Test fun `disclosures expose working accessibility expand and collapse actions`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        val header = disclosure(activity, "instagram-options")
        assertTrue(header.performAccessibilityAction(AccessibilityNodeInfo.ACTION_EXPAND, null))
        assertTrue(header.isSelected)
        assertTrue(header.createAccessibilityNodeInfo().actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE))
        assertFalse(header.performAccessibilityAction(AccessibilityNodeInfo.ACTION_EXPAND, null))
        assertTrue(header.isSelected)
        assertTrue(header.performAccessibilityAction(AccessibilityNodeInfo.ACTION_COLLAPSE, null))
        assertFalse(header.isSelected)
    }

    @Test fun `expanded sections and scroll survive a settings rerender and recreation`() {
        markSetupFinished()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        var activity = controller.get()
        navigate(activity, "blocklist")
        disclosure(activity, "instagram-options").performClick()
        layout(activity, 600)
        var scroll = views(activity).filterIsInstance<ScrollView>().first()
        scroll.scrollTo(0, 120)
        assertEquals(120, scroll.scrollY)
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        layout(activity, 600)
        scroll.scrollTo(0, 160)
        assertEquals(160, scroll.scrollY)
        views(activity).first { it.contentDescription == "Increase payment pause by one minute" }.performClick()
        layout(activity, 600)
        assertTrue(disclosure(activity, "payment-options").isSelected)
        assertEquals(160, scroll.scrollY)
        controller.recreate()
        activity = controller.get()
        layout(activity, 600)
        scroll = views(activity).filterIsInstance<ScrollView>().first()
        assertTrue(disclosure(activity, "nav-settings").isSelected)
        assertTrue(disclosure(activity, "payment-options").isSelected)
        assertEquals(160, scroll.scrollY)
        navigate(activity, "blocklist")
        layout(activity, 600)
        assertTrue(disclosure(activity, "instagram-options").isSelected)
        assertEquals(120, scroll.scrollY)
    }

    @Test fun `reminder stepper exposes its bounds and never wraps`() {
        Settings(context).pauseMinutes = 1
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        assertFalse(views(activity).first { it.contentDescription == "Decrease payment pause by one minute" }.isEnabled)
        views(activity).first { it.contentDescription == "Increase payment pause by one minute" }.performClick()
        assertEquals(2, Settings(activity).pauseMinutes)
        assertTrue(disclosure(activity, "payment-options").isSelected)
    }

    @Test fun `auto pause can be changed without modifying selected payment apps`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        val before = Settings(activity).paymentPackages
        toggle(activity, "Auto-pause for payment apps").performClick()
        assertFalse(Settings(activity).autoPausePayments)
        assertEquals(before, Settings(activity).paymentPackages)
    }

    @Test fun `foreground monitoring stays opt in until disclosure is accepted with both grants`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        disclosure(activity, "usb-advanced").performClick()
        toggle(activity, "Resume when Instagram or YouTube opens").performClick()
        assertFalse(Settings(activity).resumeOnSocialForeground)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("Enable local app detection?", shadowOf(dialog).title.toString())
        assertEquals("Review setup", dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        assertFalse(Settings(activity).resumeOnSocialForeground)
    }

    @Test fun `monitor consent is revoked when the settings visit ends`() {
        shadowOf(context).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS, context.applicationInfo.uid, context.packageName, AppOpsManager.MODE_ALLOWED,
        )
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        disclosure(activity, "usb-advanced").performClick()
        toggle(activity, "Resume when Instagram or YouTube opens").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val enable = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        assertEquals("Enable", enable.text.toString())
        controller.pause().stop()
        controller.start().resume().visible()
        enable.performClick()
        assertFalse(dialog.isShowing)
        assertFalse(Settings(activity).resumeOnSocialForeground)
    }

    @Test fun `accepted monitor consent changes only the opt in without starting a watcher`() {
        shadowOf(context).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS, context.applicationInfo.uid, context.packageName, AppOpsManager.MODE_ALLOWED,
        )
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        disclosure(activity, "usb-advanced").performClick()
        toggle(activity, "Resume when Instagram or YouTube opens").performClick()
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(Settings(activity).resumeOnSocialForeground)
        assertFalse(Pause.isPending(activity))
        assertNull(shadowOf(context).nextStartedService)
    }

    @Test fun `paused status offers explicit resume and does not show setup as an error`() {
        context.getSharedPreferences("pause", Context.MODE_PRIVATE).edit()
            .putLong("until", System.currentTimeMillis() + 60_000).commit()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Protection is paused" })
        assertFalse(views(activity).filterIsInstance<TextView>().any { it.text == "Set up protection" })
        button(activity, "Resume protection").performClick()
        assertEquals(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        assertTrue(Pause.isPending(activity))
        assertTrue(context.getSharedPreferences("pause", Context.MODE_PRIVATE).getLong("resume_authorized_at", 0) > 0)
    }

    @Test fun `diagnostics notification cold launch reveals its report without resuming`() {
        context.getSharedPreferences("pause", Context.MODE_PRIVATE).edit()
            .putLong("until", System.currentTimeMillis() + 60_000).commit()
        val intent = Intent(context, MainActivity::class.java).setAction(Health.ACTION_DIAGNOSTICS)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        layout(activity, 600)
        assertTrue(disclosure(activity, "nav-settings").isSelected)
        assertTrue(disclosure(activity, "diagnostic-info").isSelected)
        assertTrue(views(activity).filterIsInstance<ScrollView>().first().scrollY > 0)
        assertTrue(Pause.isPending(activity))
        assertEquals(0L, context.getSharedPreferences("pause", Context.MODE_PRIVATE).getLong("resume_authorized_at", 0))
        assertEquals("", SystemSettings.Secure.getString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES))
    }

    @Test fun `diagnostics notification to an existing activity reveals its report without resuming`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        navigate(activity, "settings")
        layout(activity)
        assertFalse(disclosure(activity, "diagnostic-info").isSelected)
        controller.pause().newIntent(Intent(activity, MainActivity::class.java).setAction(Health.ACTION_DIAGNOSTICS)).resume()
        layout(activity, 600)
        assertTrue(disclosure(activity, "diagnostic-info").isSelected)
        assertTrue(views(activity).filterIsInstance<ScrollView>().first().scrollY > 0)
        assertEquals("", SystemSettings.Secure.getString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES))
    }

    @Test fun `unlock without credentials retains the full wait and enables only on completion`() {
        val activity = Robolectric.buildActivity(UnlockActivity::class.java).setup().get()
        val action = views(activity).filterIsInstance<Button>().first { it.text.toString().startsWith("Wait") }
        val timer = shadowOf(ReflectionHelpers.getField<CountDownTimer>(activity, "timer"))
        assertTrue(timer.hasStarted())
        assertEquals(30_000L, timer.millisInFuture)
        assertEquals(1_000L, timer.countDownInterval)
        assertFalse(action.isEnabled)
        timer.invokeTick(1_000)
        assertFalse(action.isEnabled)
        assertEquals("Wait 1", action.text.toString())
        timer.invokeFinish()
        assertTrue(action.isEnabled)
        assertEquals("Continue", action.text.toString())
    }

    @Test fun `leaving unlock cancels the wait instead of completing in the background`() {
        val controller = Robolectric.buildActivity(UnlockActivity::class.java).setup()
        val activity = controller.get()
        val timer = shadowOf(ReflectionHelpers.getField<CountDownTimer>(activity, "timer"))
        assertTrue(timer.hasStarted())
        controller.pause().stop()
        assertFalse(timer.hasStarted())
        assertTrue(activity.isFinishing)
    }

    @Test fun `unlock closes immediately during active focus`() {
        FocusSession.start(context, 1)
        val activity = Robolectric.buildActivity(UnlockActivity::class.java).setup().get()
        assertTrue(activity.isFinishing)
        assertFalse(Guard.isGranted())
    }

    @Test fun `password field remains masked and excluded from autofill after styling`() {
        val field = passwordEditText(context, "Password")
        field.setText("secret")
        assertSame(Asterisks, field.transformationMethod)
        assertEquals("******", field.transformationMethod.getTransformation(field.text, field).toString())
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO, field.importantForAutofill)
        assertTrue(field.minimumHeight >= Ui(context).dp(48))
    }

    @Test fun `disabled system animations leave entrance content immediately visible`() {
        val view = View(context).apply { alpha = 0.2f; translationY = 50f }
        assertFalse(Motion.enabled(context))
        Motion.enter(view, 1000)
        assertEquals(1f, view.alpha, 0f)
        assertEquals(0f, view.translationY, 0f)
    }

    @Test fun `enabled entrance motion is short and its stagger is bounded`() {
        SystemSettings.Global.putFloat(context.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 0.5f)
        val view = View(context)
        assertTrue(Motion.enabled(context))
        Motion.enter(view, 5000)
        assertEquals(240L, view.animate().duration)
        assertEquals(120L, view.animate().startDelay)
        assertTrue(view.translationY <= 8 * context.resources.displayMetrics.density)
        SystemSettings.Global.putFloat(context.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 0f)
        Motion.enter(view)
        assertEquals(1f, view.alpha, 0f)
        assertEquals(0f, view.translationY, 0f)
    }

    @Test fun `controls maintain accessible touch targets and descriptive labels`() {
        val ui = Ui(context)
        assertTrue(ui.primary("Continue") { }.minimumHeight >= ui.dp(48))
        assertTrue(ui.secondary("Cancel") { }.minimumHeight >= ui.dp(48))
        assertTrue(ui.quiet("Details") { }.minimumHeight >= ui.dp(48))
        assertTrue(ui.disclosure("Details", false) { }.minimumHeight >= ui.dp(48))
        val toggle = ui.toggle(true, "Block Shorts")
        assertTrue(toggle.minimumHeight >= ui.dp(48))
        assertEquals("Block Shorts", toggle.contentDescription)
    }

    @Test fun `decorative hero wraps its content inside a taller viewport`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val ui = Ui(activity)
        val content = ui.primary("Start Focus") {}
        val hero = ui.hero(content)
        hero.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(340), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(ui.dp(580), View.MeasureSpec.AT_MOST))
        assertEquals(content.measuredHeight + hero.paddingTop + hero.paddingBottom, hero.measuredHeight)
        assertTrue(hero.measuredHeight in ui.dp(48)..ui.dp(100))
    }

    @Test @Config(qualifiers = "night") fun `dark palette is deliberate and readable`() {
        val ui = Ui(context)
        assertNotEquals(ui.bg, ui.fg)
        assertNotEquals(ui.bg, ui.accent)
        assertTrue(android.graphics.Color.luminance(ui.fg) > android.graphics.Color.luminance(ui.bg))
        assertTrue(android.graphics.Color.luminance(ui.sub) > 0.3f)
    }

    @Test fun `payment preferences disclose the password bypass and manual resume tradeoff`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        val notice = views(activity).filterIsInstance<TextView>().first { it.text.contains("bypasses your password") }
        assertEquals(View.VISIBLE, notice.visibility)
        assertTrue(notice.text.contains("until resumed"))
        assertTrue(notice.text.contains("in-app checkouts do not"))
    }

    @Test fun `payment section exposes the widget action`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        disclosure(activity, "payment-options").performClick()
        assertNotNull(button(activity, "Add payment widget"))
    }

    @Test fun `navigation shows one destination at a time and back returns to Home`() {
        markSetupFinished()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(disclosure(activity, "nav-home").isSelected)
        assertNotNull(button(activity, "Start Focus"))
        assertTrue(views(activity).none { it.tag == "payments" || it.tag == "instagram" || it.tag == "setup" })
        navigate(activity, "blocklist")
        assertTrue(disclosure(activity, "nav-blocklist").isSelected)
        assertNotNull(views(activity).firstOrNull { it.tag == "instagram" })
        assertTrue(views(activity).none { it.tag == "focus" || it.tag == "payments" })
        navigate(activity, "settings")
        assertTrue(disclosure(activity, "nav-settings").isSelected)
        assertNotNull(views(activity).firstOrNull { it.tag == "payments" })
        assertTrue(views(activity).none { it.tag == "focus" || it.tag == "instagram" })
        activity.onBackPressed()
        assertTrue(disclosure(activity, "nav-home").isSelected)
        assertNotNull(button(activity, "Start Focus"))
    }

    @Test fun `Instagram card summarizes active rules and updates live when toggles change`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "blocklist")
        val allText = { views(activity).filterIsInstance<TextView>().joinToString("\n") { it.text.toString() } }
        assertTrue(allText().contains("Blocking Feed, Reels, Explore, Profiles · Stories, DMs, 1 DM reel open"))
        disclosure(activity, "instagram-options").performClick()
        assertTrue(allText().contains("Hide inside Instagram (On = Blocked)"))
        assertTrue(allText().contains("Keep open inside Instagram (On = Allowed)"))
        toggle(activity, "Allow Stories").performClick()
        assertTrue(allText().contains("Blocking Feed, Reels, Explore, Profiles, Stories · DMs, 1 DM reel open"))
    }

    @Test fun `protection lock truthfully explains fingerprint status when no password is set`() {
        Shadow.extract<ShadowBiometricManager>(context.getSystemService(BiometricManager::class.java)).setCanAuthenticate(true)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        val text = views(activity).filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
        assertTrue(text.contains("Fingerprint active · No backup password"))
        assertTrue(text.contains("Strict midnight lock"))
    }

    @Test @Config(sdk = [28, 35]) fun `app theme selection persists and can return to system`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        navigate(controller.get(), "settings")
        assertTrue(button(controller.get(), "System").isSelected)
        for (label in listOf("Light", "Dark", "System")) {
            button(controller.get(), label).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            controller.recreate()
            assertTrue(button(controller.get(), label).isSelected)
        }
    }

    @Test fun `enabling strict midnight lock when daily budget is empty asks for confirmation`() {
        markSetupFinished()
        assertTrue(BreatherBudget.charge(context, 30))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(activity, "settings")
        toggle(activity, "Strict midnight lock").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("Enable strict lock now?", shadowOf(dialog).title.toString())
        assertEquals(LockStrictness.STANDARD, Settings(activity).lockStrictness)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(LockStrictness.STANDARD, Settings(activity).lockStrictness)
        assertFalse(toggle(activity, "Strict midnight lock").isChecked)

        toggle(activity, "Strict midnight lock").performClick()
        val second = ShadowAlertDialog.getLatestAlertDialog()
        second.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(LockStrictness.STRICT_ACCOUNTABILITY, Settings(activity).lockStrictness)
        assertTrue(toggle(activity, "Strict midnight lock").isChecked)
    }

    @Test fun `settings puts setup card first when disconnected and collapses once ready even on Redmi`() {
        org.robolectric.shadows.ShadowBuild.setBrand("Redmi")
        markSetupFinished()
        val disconnected = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        navigate(disconnected, "settings")
        val all = views(disconnected)
        assertTrue(all.indexOf(disclosure(disconnected, "setup")) < all.indexOf(disclosure(disconnected, "protection")))

        SystemSettings.Secure.putString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "io.github.detach/io.github.detach.DetachService")
        val service = Robolectric.buildService(DetachService::class.java).create().get()
        try {
            ReflectionHelpers.setStaticField(DetachService::class.java, "instance", service)
            Shadow.extract<ShadowPowerManager>(context.getSystemService(PowerManager::class.java))
                .setIgnoringBatteryOptimizations(context.packageName, true)
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            navigate(activity, "settings")
            assertNotNull(disclosure(activity, "setup-details"))
        } finally {
            service.onDestroy()
        }
    }

    @Test fun `settings collapses permissions card once Accessibility and background optimization are ready`() {
        markSetupFinished()
        SystemSettings.Secure.putString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "io.github.detach/io.github.detach.DetachService")
        val service = Robolectric.buildService(DetachService::class.java).create().get()
        try {
            ReflectionHelpers.setStaticField(DetachService::class.java, "instance", service)
            Shadow.extract<ShadowPowerManager>(context.getSystemService(PowerManager::class.java))
                .setIgnoringBatteryOptimizations(context.packageName, true)
            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            navigate(activity, "settings")
            assertNotNull(disclosure(activity, "setup-details"))
        } finally {
            service.onDestroy()
        }
    }

    @Test fun `first run wizard steps through goal selection, permissions, and safeguards`() {
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = Targets.PAYMENT_DEFAULTS.first()
            applicationInfo = ApplicationInfo().apply {
                packageName = Targets.PAYMENT_DEFAULTS.first()
                flags = ApplicationInfo.FLAG_INSTALLED
            }
        })
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertNotNull(disclosure(activity, "welcome"))
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Step 1 of 3" })
        toggle(activity, "Block YouTube Shorts").performClick()
        assertFalse(Settings(activity).ytShorts)

        button(activity, "Continue").performClick()
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Step 2 of 3" })
        button(activity, "Open Accessibility").performClick()
        assertEquals(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        button(activity, "Battery settings").performClick()
        assertTrue(OnboardingGrace.isGranted(activity))
        button(activity, "Allow notifications").performClick()
        assertEquals(listOf(android.Manifest.permission.POST_NOTIFICATIONS),
            shadowOf(activity).lastRequestedPermission.requestedPermissions.toList())
        activity.onRequestPermissionsResult(1, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
            intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
        button(activity, "Notification settings").performClick()
        assertEquals(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(activity).nextStartedActivity.action)

        button(activity, "Continue without enabling").performClick()
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Step 3 of 3" })
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text == "Payment & UPI apps" })
        button(activity, "Start using Detach").performClick()
        assertFalse(views(activity).any { it.tag == "welcome" })
        assertFalse(OnboardingGrace.isGranted(activity))
        assertNotNull(button(activity, "Start Focus"))
    }

    @Test @Config(sdk = [28, 35]) fun `Redmi setup offers battery and autostart and handles unavailable MIUI screens`() {
        org.robolectric.shadows.ShadowBuild.setBrand("Redmi")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        button(activity, "Continue").performClick()
        button(activity, "Battery settings").performClick()
        assertEquals("com.miui.powerkeeper", shadowOf(activity).nextStartedActivity.component?.packageName)
        button(activity, "Autostart settings").performClick()
        assertEquals("com.miui.securitycenter", shadowOf(activity).nextStartedActivity.component?.packageName)
        shadowOf(context).checkActivities(true)
        try {
            button(activity, "Autostart settings").performClick()
        } finally {
            shadowOf(context).checkActivities(false)
        }
    }

    @Test fun `a stale accessibility switch shows recovery and detects a reconnect`() {
        SystemSettings.Secure.putString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "io.github.detach/io.github.detach.DetachService")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        button(activity, "Continue").performClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        fun shows(label: String) = views(activity).filterIsInstance<TextView>().any { it.text == label }
        assertTrue(shows("Accessibility disconnected"))
        val service = Robolectric.buildService(DetachService::class.java).create().get()
        try {
            ReflectionHelpers.setStaticField(DetachService::class.java, "instance", service)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue(shows("Protection is on"))
            button(activity, "Continue").performClick()
            button(activity, "Start using Detach").performClick()
            assertFalse(views(activity).any { it.tag == "welcome" })
        } finally {
            service.onDestroy()
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue(shows("Waiting for Android"))
    }

    @Test fun `enabled accessibility without a connected service never claims active protection`() {
        markSetupFinished()
        SystemSettings.Secure.putString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "io.github.detach/io.github.detach.DetachService")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val labels = views(activity).filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(labels.contains("Waiting for Android"))
        assertFalse(labels.contains("Protection is on"))
        assertFalse(labels.contains("Pause protection for payment"))
    }

    @Test fun `focus dial lays out countdown and caption cleanly inside its bounds`() {
        markSetupFinished()
        FocusSession.startSeconds(context, 1500L)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        layout(activity, 1600)
        val focusCard = views(activity).first { it.tag == "focus" }
        val textViews = descend(focusCard).filterIsInstance<TextView>()
        val timer = textViews.first { ":" in it.text }
        val caption = textViews.first { it.text.startsWith("Ends ") }
        assertEquals(View.VISIBLE, timer.visibility)
        assertEquals(View.VISIBLE, caption.visibility)
        assertTrue(timer.width > 0 && timer.height > 0)
        assertTrue(caption.width > 0 && caption.height > 0)
    }

    private fun descend(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { descend(view.getChildAt(it)) }
    } else emptyList()

    private fun views(activity: Activity): List<View> = descend(activity.window.decorView)

    private fun toggle(activity: Activity, label: String) = views(activity).filterIsInstance<Switch>().first { it.contentDescription == label }
    private fun button(activity: Activity, label: String) = views(activity).filterIsInstance<Button>().first { it.text == label }
    private fun disclosure(activity: Activity, key: String) = views(activity).first { it.tag == key }
    private fun navigate(activity: Activity, page: String) = disclosure(activity, "nav-$page").performClick()

    private fun layout(activity: Activity, height: Int = 1600) {
        val decor = activity.window.decorView
        decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        decor.layout(0, 0, 1080, height)
        decor.viewTreeObserver.dispatchOnPreDraw()
    }
}
