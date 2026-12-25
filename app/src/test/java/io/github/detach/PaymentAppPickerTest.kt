package io.github.detach

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.Checkable
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@Suppress("DEPRECATION")
class PaymentAppPickerTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.packageManager
    private val launcher get() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    @Before fun reset() {
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("focus_session", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("breather_budget", Context.MODE_PRIVATE).edit().clear().commit()
        android.provider.Settings.Global.putInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 9)
        shadowOf(manager).setResolveInfosForIntent(launcher, emptyList())
    }

    @Test fun `catalog contains real installed application names once in alphabetical order`() {
        install("bank.zebra", "Zebra Bank")
        install("bank.alpha", "Alpha Bank")
        addLauncher("bank.alpha", "Duplicate launcher label")
        val apps = PaymentAppPicker.loadApps(manager, context.packageName, emptySet())
        assertEquals(listOf("Alpha Bank", "Zebra Bank"), apps.map { it.name })
        assertEquals(2, apps.size)
    }

    @Test fun `uninstalled defaults and saved packages never become package label rows`() {
        install("bank.actual", "Actual Bank")
        val apps = PaymentAppPicker.loadApps(manager, context.packageName, setOf("bank.uninstalled"))
        assertEquals(listOf("Actual Bank"), apps.map { it.name })
        assertTrue(apps.none { it.name == it.info.packageName })
    }

    @Test fun `installed saved apps without launcher activities can still be selected`() {
        install("bank.hidden", "Hidden Bank", launchable = false)
        val apps = PaymentAppPicker.loadApps(manager, context.packageName, setOf("bank.hidden"))
        assertEquals(listOf("Hidden Bank"), apps.map { it.name })
    }

    @Test fun `blocked packages blank names package fallback labels and absent icons are omitted`() {
        install(Targets.INSTAGRAM, "Instagram")
        install(Targets.SYSTEM_UI.first(), "System UI")
        install("bank.blank", " ")
        install("bank.fallback", "bank.fallback")
        install("bank.packageish", "different.package.label")
        install("bank.noicon", "No Icon", icon = 0)
        install("bank.removed", "Removed", installed = false)
        addLauncher(context.packageName, "Detach")
        assertEquals(emptyList<String>(), PaymentAppPicker.loadApps(manager, context.packageName, emptySet()).map { it.name })
    }

    @Test fun `block picker keeps launchable apps even with missing icons and package labels`() {
        install("example.noicon", "No Icon", icon = 0)
        install("example.package", "example.package")
        install(Targets.INSTAGRAM, "Instagram")
        val names = PaymentAppPicker.loadApps(manager, context.packageName, emptySet(), blocking = true).map { it.name }
        assertTrue(names.containsAll(listOf("No Icon", "example.package", "Instagram")))
    }

    @Test fun `uninstalled blocked app is hidden but remains selected after reinstall`() {
        val packageName = "example.reinstall"
        Settings(context).blockedPackages = setOf(packageName)
        val absent = PaymentAppPicker.loadApps(manager, context.packageName, Settings(context).blockedPackages, blocking = true)
        assertTrue(absent.isEmpty())
        assertEquals(setOf(packageName), Settings(context).blockedPackages)
        install(packageName, "Reinstalled app")
        val restored = PaymentAppPicker.loadApps(manager, context.packageName, Settings(context).blockedPackages, blocking = true)
        assertEquals("Reinstalled app", restored.single().name)
        assertEquals(setOf(packageName), Settings(context).blockedPackages)
    }

    @Test fun `permanent blocks require typed confirmation and hide existing app names`() {
        val old = "example.already"
        val added = "example.reader"
        install(old, "Already")
        install(added, "Reader")
        val host = activity()
        assertTrue(Settings(context).addPermanentBlocks(setOf(old)))
        PaymentAppPicker.showPermanentBlocks(host) { packages ->
            PermanentBlockConfirmation.create(host, listOf("Reader")) {
                Settings(context).addPermanentBlocks(packages)
            }.show()
        }
        val picker = loadedDialog("permanent-app") { dialog ->
            dialog.window!!.decorView.findViewWithTag<ListView>("permanent-app-list").count == 1
        }
        val list = picker.window!!.decorView.findViewWithTag<ListView>("permanent-app-list")
        assertEquals(1, list.count)
        assertEquals("Reader, example.reader", row(list, 0).contentDescription)
        assertFalse(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled)
        click(list, 0)
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val confirmation = ShadowAlertDialog.getLatestAlertDialog()
        val field = descendants(confirmation.window!!.decorView).filterIsInstance<EditText>().single()
        val confirm = confirmation.getButton(AlertDialog.BUTTON_POSITIVE)
        assertEquals(setOf(old), Settings(context).enforcedBlockedPackages)
        field.setText("BLOC")
        assertFalse(confirm.isEnabled)
        field.setText("BLOCK")
        assertTrue(confirm.isEnabled)
        confirm.performClick()

        PaymentAppPicker.showBlockedApps(host) {}
        val ordinary = loadedDialog("payment-app")
        val ordinaryList = ordinary.window!!.decorView.findViewWithTag<ListView>("payment-app-list")
        assertEquals(0, ordinaryList.count)
        ordinary.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf(old, added), Settings(context).enforcedBlockedPackages)
        assertTrue(Settings(context).blockedPackages.isEmpty())
    }

    @Test fun `Focus offers launchable choices that can be saved and preserves separate apps with the same name`() {
        install("example.reader", "Reader")
        install("example.readerpro", "Reader")
        install("example.hidden", "Hidden", launchable = false)
        install("com.android.settings", "Settings")
        Settings(context).focusBlockedPackages = setOf("example.hidden")
        FocusAppPicker.show(activity()) {}
        val dialog = loadedDialog("focus-app")
        val list = dialog.window!!.decorView.findViewWithTag<ListView>("focus-app-list")
        assertEquals(listOf("Reader, example.reader", "Reader, example.readerpro"),
            (0 until list.count).map { row(list, it).contentDescription })
        click(list, 0)
        click(list, 1)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(Settings(context).focusBlockedPackages.containsAll(listOf("example.reader", "example.readerpro", "example.hidden")))
    }

    @Test fun `Instagram mode is editable in the Focus draft and saved with the app list`() {
        install(Targets.INSTAGRAM, "Instagram")
        install("example.reader", "Reader")
        FocusAppPicker.show(activity()) {}
        val dialog = loadedDialog("focus-app")
        val list = dialog.window!!.decorView.findViewWithTag<ListView>("focus-app-list")
        val settings = Settings(context)
        fun open(): AlertDialog {
            click(list, 0)
            return ShadowAlertDialog.getLatestAlertDialog()
        }
        fun chat(dialog: AlertDialog) = descendants(dialog.window!!.decorView)
            .filterIsInstance<android.widget.RadioButton>().single { it.text.startsWith("Chat only") }
        click(list, 1)
        open().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse((row(list, 0) as Checkable).isChecked)
        assertTrue((row(list, 1) as Checkable).isChecked)
        val first = open()
        chat(first).performClick()
        first.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Instagram, Chat only", row(list, 0).contentDescription)
        assertFalse(settings.instagramChatOnly)
        val second = open()
        assertTrue(chat(second).isChecked)
        second.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse((row(list, 0) as Checkable).isChecked)
        open().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(settings.instagramChatOnly)
        assertEquals(setOf(Targets.INSTAGRAM, "example.reader"), settings.focusBlockedPackages)
    }

    @Test fun `Focus can block WhatsApp and clear all choices`() {
        install("com.whatsapp", "WhatsApp")
        install("example.reader", "Reader")
        Settings(context).focusBlockedPackages = setOf("example.reader")
        FocusAppPicker.show(activity()) {}
        val dialog = loadedDialog("focus-app")
        val list = dialog.window!!.decorView.findViewWithTag<ListView>("focus-app-list")
        assertTrue(list.adapter.isEnabled(1))
        click(list, 1)
        assertTrue((row(list, 1) as Checkable).isChecked)
        descendants(dialog.window!!.decorView).filterIsInstance<TextView>()
            .single { it.text == "Clear all" }.performClick()
        assertFalse((row(list, 0) as Checkable).isChecked)
        assertFalse((row(list, 1) as Checkable).isChecked)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(Settings(context).focusBlockedPackages.isEmpty())
    }

    @Test fun `Focus picker adds apps during a session and cannot unselect them`() {
        install("example.first", "First")
        install("example.second", "Second")
        Settings(context).focusBlockedPackages = setOf("example.first")
        FocusSession.start(context, 1)
        FocusAppPicker.show(activity()) {}
        val dialog = loadedDialog("focus-app")
        val list = dialog.window!!.decorView.findViewWithTag<ListView>("focus-app-list")
        assertFalse(list.adapter.isEnabled(0))
        assertTrue((row(list, 0) as Checkable).isChecked)
        click(list, 1)
        assertFalse(list.adapter.isEnabled(1))
        assertTrue(descendants(dialog.window!!.decorView).filterIsInstance<TextView>().none { it.text == "Clear all" })
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf("example.first", "example.second"), Settings(context).focusBlockedPackages)
    }

    @Test fun `reinstalled Focus app remains blocked by its saved package name`() {
        val pkg = "example.reinstalled"
        Settings(context).focusBlockedPackages = setOf(pkg)
        FocusSession.start(context, 1)
        assertTrue(pkg in Settings(context).enforcedBlockedPackages)
        assertTrue(FocusAppPicker.pickableApps(context, Settings(context).focusBlockedPackages).isEmpty())
        install(pkg, "Reinstalled")
        assertTrue(pkg in Settings(context).enforcedBlockedPackages)
        assertEquals("Reinstalled", FocusAppPicker.pickableApps(context, Settings(context).focusBlockedPackages).single().name)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `icon raster preserves authentic local colors and aspect ratio`() {
        val app = install("bank.colors", "Color Bank")
        val bitmap = PaymentAppPicker.loadIcon(manager, app, 48)
        assertNotNull(bitmap)
        assertEquals(48, bitmap!!.width)
        assertEquals(48, bitmap.height)
        assertEquals(Color.RED, bitmap.getPixel(12, 24))
        assertEquals(Color.BLUE, bitmap.getPixel(36, 24))
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(12, 2))
    }

    @Test fun `missing authentic icon is not replaced with a generic app logo`() {
        val app = install("bank.badicon", "Bad Icon", icon = 12345)
        assertNull(PaymentAppPicker.loadIcon(manager, app, 48))
    }

    @Test fun `save keeps unresolved selections and adds only explicitly selected installed apps`() {
        install("bank.actual", "Actual Bank")
        val saved = setOf("bank.uninstalled", Targets.PAYMENT_DEFAULTS.first())
        Settings(context).paymentPackages = saved
        val activity = activity()
        var savedCalls = 0
        PaymentAppPicker.show(activity) { savedCalls++ }
        val dialog = loadedDialog()
        val list = list(dialog)
        click(list, 0)
        assertEquals(saved, Settings(context).paymentPackages)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(saved + "bank.actual", Settings(context).paymentPackages)
        assertEquals(1, savedCalls)
        assertFalse(dialog.isShowing)
    }

    @Test fun `exhausted allowance prevents removing blocked apps and adding payment apps in strict mode`() {
        install("bank.actual", "Actual Bank")
        val settings = Settings(context)
        settings.lockStrictness = LockStrictness.STRICT_ACCOUNTABILITY
        settings.blockedPackages = setOf("bank.actual")
        settings.paymentPackages = emptySet()
        assertTrue(BreatherBudget.charge(context, 30))
        val activity = activity()
        PaymentAppPicker.showBlockedApps(activity) {}
        var dialog = loadedDialog()
        click(list(dialog), 0)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf("bank.actual"), Settings(context).blockedPackages)
        PaymentAppPicker.show(activity) {}
        dialog = loadedDialog()
        click(list(dialog), 0)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(Settings(context).paymentPackages.isEmpty())
    }

    @Test fun `standard mode keeps blocked and payment pickers editable when daily break allowance is exhausted`() {
        install("bank.actual", "Actual Bank")
        val settings = Settings(context)
        assertEquals(LockStrictness.STANDARD, settings.lockStrictness)
        settings.blockedPackages = setOf("bank.actual")
        settings.paymentPackages = emptySet()
        assertTrue(BreatherBudget.charge(context, 30))
        val activity = activity()
        PaymentAppPicker.showBlockedApps(activity) {}
        val blockedDialog = loadedDialog()
        click(list(blockedDialog), 0)
        blockedDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(Settings(context).blockedPackages.isEmpty())

        PaymentAppPicker.show(activity) {}
        val paymentDialog = loadedDialog()
        click(list(paymentDialog), 0)
        paymentDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf("bank.actual"), Settings(context).paymentPackages)
    }

    @Test fun `cancel leaves all original selections untouched and does not call onSaved`() {
        install("bank.actual", "Actual Bank")
        Settings(context).paymentPackages = setOf("bank.uninstalled")
        val activity = activity()
        var savedCalls = 0
        PaymentAppPicker.show(activity) { savedCalls++ }
        val dialog = loadedDialog()
        click(list(dialog), 0)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        assertEquals(setOf("bank.uninstalled"), Settings(context).paymentPackages)
        assertEquals(0, savedCalls)
    }

    @Test fun `name search is case insensitive and never searches package identifiers`() {
        install("secret.identifier.alpha", "Alpha Bank")
        install("secret.identifier.beta", "Beta Wallet")
        val activity = activity()
        PaymentAppPicker.show(activity) {}
        val dialog = loadedDialog()
        val list = list(dialog)
        val search = dialog.window!!.decorView.findViewWithTag<EditText>("payment-app-search")
        search.setText("  ALPHA  ")
        assertEquals(1, list.adapter.count)
        assertEquals("Alpha Bank", row(list, 0).contentDescription)
        search.setText("secret.identifier")
        assertEquals(0, list.adapter.count)
        assertEquals("No matching apps", status(dialog).text)
        search.setText("")
        assertEquals(2, list.adapter.count)
        dialog.dismiss()
    }

    @Test fun `filter changes and recycled rows retain checkbox selection by package`() {
        install("bank.alpha", "Alpha Bank")
        install("bank.beta", "Beta Bank")
        Settings(context).paymentPackages = setOf("bank.alpha")
        val activity = activity()
        PaymentAppPicker.show(activity) {}
        val dialog = loadedDialog()
        val list = list(dialog)
        val recycled = row(list, 0)
        assertTrue((recycled as Checkable).isChecked)
        val rebound = list.adapter.getView(1, recycled, list)
        assertFalse((rebound as Checkable).isChecked)
        val search = dialog.window!!.decorView.findViewWithTag<EditText>("payment-app-search")
        search.setText("Beta")
        click(list, 0)
        search.setText("Alpha")
        click(list, 0)
        search.setText("")
        assertFalse((row(list, 0) as Checkable).isChecked)
        assertTrue((row(list, 1) as Checkable).isChecked)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf("bank.beta"), Settings(context).paymentPackages)
    }

    @Test fun `rows expose app name and checkbox state with native minimum touch sizes`() {
        install("bank.actual", "Actual Bank")
        Settings(context).paymentPackages = setOf("bank.actual")
        val activity = activity()
        PaymentAppPicker.show(activity) {}
        val dialog = loadedDialog()
        val decor = dialog.window!!.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 1080, 1800)
        val row = list(dialog).getChildAt(0)
        val node = row.createAccessibilityNodeInfo()
        assertEquals("Actual Bank", node.contentDescription)
        assertTrue(node.isCheckable)
        assertTrue(node.isChecked)
        assertEquals(CheckBox::class.java.name, node.className)
        val minimum = (48 * activity.resources.displayMetrics.density).toInt()
        assertTrue(row.minimumHeight >= minimum)
        val checkbox = descendants(row).filterIsInstance<CheckBox>().single()
        assertTrue(checkbox.minimumWidth >= minimum)
        assertTrue(checkbox.minimumHeight >= minimum)
        assertFalse(checkbox.isFocusable)
        assertFalse(checkbox.isClickable)
        assertTrue(descendants(row).filterIsInstance<TextView>().none { "bank.actual" in it.text })
        assertNull(descendants(row).filterIsInstance<ImageView>().single().imageTintList)
        assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).minimumHeight >= minimum)
        assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertFalse((row as Checkable).isChecked)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(emptySet<String>(), Settings(activity).paymentPackages)
    }

    @Test fun `failed icon loading removes its row without deleting the saved selection`() {
        install("bank.badicon", "Bad Icon", icon = 12345)
        Settings(context).paymentPackages = setOf("bank.badicon")
        val activity = activity()
        PaymentAppPicker.show(activity) {}
        val dialog = loadedDialog()
        val list = list(dialog)
        if (list.adapter.count > 0) row(list, 0)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (list.adapter.count != 0 && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        assertEquals(0, list.adapter.count)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf("bank.badicon"), Settings(activity).paymentPackages)
    }

    @Test fun `empty catalog may save without deleting unavailable saved selections`() {
        Settings(context).paymentPackages = setOf("bank.uninstalled")
        val activity = activity()
        PaymentAppPicker.show(activity) {}
        val dialog = loadedDialog()
        assertEquals(0, list(dialog).adapter.count)
        assertEquals("No installed apps available", status(dialog).text)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(setOf("bank.uninstalled"), Settings(context).paymentPackages)
    }

    @Test fun `destroyed host dismisses picker without saving or delivering callbacks`() {
        install("bank.actual", "Actual Bank")
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        controller.get().setTheme(R.style.Theme_Detach)
        var savedCalls = 0
        PaymentAppPicker.show(controller.get()) { savedCalls++ }
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertEquals(0, savedCalls)
        assertNull(list(dialog).adapter)
    }

    @Test fun `stopping host revokes a loaded picker and stale Save cannot change selections`() {
        install("bank.actual", "Actual Bank")
        val before = Settings(context).paymentPackages
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        controller.get().setTheme(R.style.Theme_Detach)
        var savedCalls = 0
        PaymentAppPicker.show(controller.get()) { savedCalls++ }
        val dialog = loadedDialog()
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val appList = list(dialog)
        appList.performItemClick(appList.adapter.getView(0, null, appList), 0, 0L)
        controller.pause().stop()
        controller.start().resume().visible()
        save.performClick()
        assertFalse(dialog.isShowing)
        assertEquals(before, Settings(context).paymentPackages)
        assertEquals(0, savedCalls)
    }

    @Test fun `dismiss during loading drops late results and does not save`() {
        repeat(40) { index -> install("bank.item$index", "Bank $index") }
        val activity = activity()
        var savedCalls = 0
        PaymentAppPicker.show(activity) { savedCalls++ }
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertFalse(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled)
        dialog.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(list(dialog).adapter)
        assertEquals(0, savedCalls)
    }

    @Test @Config(qualifiers = "night")
    fun `night theme keeps native controls readable without tinting app logos`() {
        install("bank.actual", "Actual Bank")
        val activity = activity()
        PaymentAppPicker.show(activity) {}
        val dialog = loadedDialog()
        val row = row(list(dialog), 0)
        val label = descendants(row).filterIsInstance<TextView>().first { it.text == "Actual Bank" }
        assertEquals(activity.getColor(R.color.ink), label.currentTextColor)
        assertEquals(activity.getColor(R.color.on_primary_fill), dialog.getButton(AlertDialog.BUTTON_POSITIVE).currentTextColor)
        assertEquals(activity.getColor(R.color.accent), dialog.getButton(AlertDialog.BUTTON_NEGATIVE).currentTextColor)
        assertNull(descendants(row).filterIsInstance<ImageView>().single().imageTintList)
        dialog.dismiss()
    }

    private fun activity() = Robolectric.buildActivity(Activity::class.java).setup().get().apply {
        setTheme(R.style.Theme_Detach)
    }

    private fun loadedDialog(
        tagPrefix: String = "payment-app",
        ready: (AlertDialog) -> Boolean = { it.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled },
    ): AlertDialog {
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!ready(dialog) && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
        val status = dialog.window!!.decorView.findViewWithTag<TextView>("$tagPrefix-status")
        assertTrue("Picker did not finish loading: ${status.text}", ready(dialog))
        return dialog
    }

    private fun list(dialog: AlertDialog) = dialog.window!!.decorView.findViewWithTag<ListView>("payment-app-list")
    private fun status(dialog: AlertDialog) = dialog.window!!.decorView.findViewWithTag<TextView>("payment-app-status")
    private fun row(list: ListView, position: Int) = list.adapter.getView(position, null, list)
    private fun click(list: ListView, position: Int) {
        list.performItemClick(row(list, position), position, list.adapter.getItemId(position))
    }

    private fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) }
    } else emptyList()

    private fun install(
        packageName: String,
        name: String,
        launchable: Boolean = true,
        icon: Int = R.drawable.ic_mark,
        installed: Boolean = true,
    ): PaymentAppPicker.App {
        val info = ApplicationInfo().apply {
            this.packageName = packageName
            nonLocalizedLabel = name
            this.icon = icon
            flags = if (installed) ApplicationInfo.FLAG_INSTALLED else 0
            sourceDir = context.applicationInfo.sourceDir
            publicSourceDir = context.applicationInfo.publicSourceDir
        }
        shadowOf(manager).installPackage(PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = info
        })
        if (icon == R.drawable.ic_mark) {
            val pixels = IntArray(48 * 24) { index -> if (index % 48 < 24) Color.RED else Color.BLUE }
            val bitmap = Bitmap.createBitmap(pixels, 48, 24, Bitmap.Config.ARGB_8888)
            shadowOf(manager).addDrawableResolution(packageName, icon, BitmapDrawable(context.resources, bitmap))
        }
        if (launchable) addLauncher(packageName, name)
        if (!installed) {
            shadowOf(manager).getInternalMutablePackageInfo(packageName).applicationInfo!!.flags = 0
        }
        return PaymentAppPicker.App(info, name)
    }

    private fun addLauncher(packageName: String, name: String) {
        val info = ResolveInfo().apply {
            nonLocalizedLabel = name
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                this.name = "$packageName.Launcher"
                applicationInfo = manager.getApplicationInfo(packageName, 0)
            }
        }
        shadowOf(manager).addResolveInfoForIntent(launcher, info)
        shadowOf(manager).addResolveInfoForIntent(launcher.setPackage(packageName), info)
    }
}
