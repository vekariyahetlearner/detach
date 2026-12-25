package io.github.detach

import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SysSettings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

@Suppress("DEPRECATION")
class MainActivity : ThemedActivity() {
    internal enum class Page(val label: String, val description: String, val icon: Int) {
        HOME("Home", "Focus sessions, active limits, and temporary feed passes", R.drawable.ic_sessions),
        BLOCKLIST("Blocklist", "Choose what Detach hides in apps and blocks completely", R.drawable.ic_limits),
        SETTINGS("Settings", "Locks, payment pauses, setup, and diagnostics", R.drawable.ic_settings),
    }

    internal lateinit var settings: Settings
    internal lateinit var lock: Lock
    internal val ui by lazy { Ui(this) }
    internal val setupPrefs by lazy { getSharedPreferences("protection_setup", MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var navigation: LinearLayout
    private var unlocked = false
    private var silent = false
    private var rendered = false
    private var page = Page.HOME
    private val pageScroll = mutableMapOf<Page, Int>()
    private var pageChanged = true
    private var revealDiagnostics = false
    private var lastStatus: String? = null
    private var pendingPreDraw: ViewTreeObserver.OnPreDrawListener? = null
    private val expanded = mutableSetOf<String>()
    private val protectedDialogs = mutableSetOf<AlertDialog>()
    private var authorizationVisit = 0L
    private var visitActive = false
    private var backCallback: android.window.OnBackInvokedCallback? = null

    internal val isUnlockedForVisit: Boolean get() = unlocked

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LegacyCleanup.run(this)
        SettingsMigration.run(this)
        settings = Settings(this)
        lock = Lock(this)
        expanded.addAll(savedInstanceState?.getStringArrayList("expanded") ?: emptyList())
        page = Page.entries.find { it.name == savedInstanceState?.getString("page") } ?: Page.HOME
        Page.entries.forEach { pageScroll[it] = savedInstanceState?.getInt("scroll-${it.name}") ?: 0 }
        revealDiagnostics = savedInstanceState?.getBoolean("revealDiagnostics") ?: (intent?.action == Health.ACTION_DIAGNOSTICS)
        if (revealDiagnostics) {
            page = Page.SETTINGS
            expanded.add("diagnostic-info")
        }
        ui.systemBars(window)
        window.decorView.setBackgroundColor(ui.bg)
        root = column().apply {
            val side = maxOf(ui.dp(20), ui.dp((resources.configuration.screenWidthDp - 640) / 2))
            setPadding(side, ui.dp(16), side, ui.dp(24))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isSaveEnabled = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(root)
        }
        val navSide = maxOf(ui.dp(12), ui.dp((resources.configuration.screenWidthDp - 640) / 2))
        navigation = LinearLayout(this).apply {
            setPadding(navSide, ui.dp(6), navSide, ui.dp(6))
            setBackgroundColor(ui.surface)
        }
        val shell = column().apply {
            setBackgroundColor(ui.bg)
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(ui.hairline())
            addView(navigation, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        setContentView(shell)
        buildNavigation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("expanded", ArrayList(expanded))
        rememberScroll()
        outState.putString("page", page.name)
        pageScroll.forEach { (key, offset) -> outState.putInt("scroll-${key.name}", offset) }
        outState.putBoolean("revealDiagnostics", revealDiagnostics)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Health.ACTION_DIAGNOSTICS) {
            expanded.add("diagnostic-info")
            revealDiagnostics = true
            navigateTo(Page.SETTINGS)
        }
    }

    @Deprecated("Used by Android versions before predictive Back")
    override fun onBackPressed() {
        if (page == Page.HOME) super.onBackPressed() else navigateTo(Page.HOME)
    }

    private fun rememberScroll() {
        if (!pageChanged && pendingPreDraw == null) pageScroll[page] = scroll.scrollY
    }

    internal fun navigateTo(destination: Page) {
        if (destination != page) {
            rememberScroll()
            page = destination
            pageChanged = true
            updateNavigation()
        } else if (!revealDiagnostics) return
        render()
    }

    internal fun scrollToTop() {
        scroll.scrollTo(0, 0)
        pageScroll[page] = 0
    }

    internal fun completeOnboarding() {
        setupPrefs.edit().putBoolean("finished", true).remove("onboarding_step").apply()
        OnboardingGrace.clear()
        scrollToTop()
        render()
    }

    private fun buildNavigation() {
        Page.entries.forEach { destination ->
            val item = column().apply {
                gravity = Gravity.CENTER
                minimumHeight = ui.dp(56)
                setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6))
                isFocusable = true
                contentDescription = destination.label
                tag = "nav-${destination.name.lowercase(java.util.Locale.ROOT)}"
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = android.widget.Button::class.java.name
                    }
                }
                addView(FrameLayout(this@MainActivity).apply {
                    addView(ui.icon(destination.icon, 20), FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
                }, LinearLayout.LayoutParams(ui.dp(48), ui.dp(24)))
                addView(ui.text(destination.label, 12f, strong = true).apply {
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1f)
                    setPadding(0, ui.dp(4), 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
                setOnClickListener { navigateTo(destination) }
            }
            navigation.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = ui.dp(4)
                marginEnd = ui.dp(4)
            })
        }
        updateNavigation()
    }

    private fun updateNavigation() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
            backCallback = if (page == Page.HOME) null else android.window.OnBackInvokedCallback { navigateTo(Page.HOME) }
            backCallback?.let {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        }
        Page.entries.forEachIndexed { index, destination ->
            val item = navigation.getChildAt(index) as LinearLayout
            val selected = destination == page
            item.isSelected = selected
            item.background = ui.ripple(if (selected) ui.fieldSurface else Color.TRANSPARENT, radius = 10)
            val indicator = item.getChildAt(0) as ViewGroup
            (indicator.getChildAt(0) as ImageView).imageTintList =
                ui.colors(if (selected) ui.accent else ui.sub)
            (item.getChildAt(1) as TextView).setTextColor(if (selected) ui.fg else ui.sub)
        }
    }

    private val pauseTick = Runnable {
        Pause.resumeIfDue(this)
        render()
    }

    private var waitingSince: Long? = null
    private var lastRunning = false
    private var watchingConnection = false
    internal fun needsRecovery() = waitingSince?.let { android.os.SystemClock.elapsedRealtime() - it >= 10_000L } == true

    private val connectionTick = object : Runnable {
        override fun run() {
            if (!watchingConnection || isFinishing || isDestroyed) return
            if (lastRunning != DetachService.isRunning ||
                (lastStatus == "connecting" && (needsRecovery() || !serviceEnabled()))) {
                render()
            } else root.postDelayed(this, 1000L)
        }
    }
    private val breatherTick = Runnable { DetachService.refreshSettings(); render() }
    private val focusTick = Runnable { render() }

    override fun onResume() {
        super.onResume()
        if (setupPrefs.getBoolean("finished", false)) OnboardingGrace.clear()
        visitActive = true
        watchingConnection = true
        Pause.resumeIfDue(this)
        Pause.refreshNotification(this)
        render()
    }

    override fun onPause() {
        watchingConnection = false
        root.removeCallbacks(pauseTick)
        root.removeCallbacks(connectionTick)
        root.removeCallbacks(breatherTick)
        root.removeCallbacks(focusTick)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isFinishing) ui.systemBars(window)
    }

    override fun onStop() {
        visitActive = false
        authorizationVisit++
        protectedDialogs.toList().forEach { it.dismiss() }
        unlocked = false
        super.onStop()
        DetachService.refreshSettings()
        Auth.cancel()
    }

    internal fun render() {
        pendingPreDraw?.let { root.viewTreeObserver.removeOnPreDrawListener(it) }
        val samePage = rendered && !pageChanged && pendingPreDraw == null
        val previousY = if (samePage) scroll.scrollY else pageScroll[page] ?: 0
        val anchor = (0 until (if (samePage) root.childCount else 0)).map { root.getChildAt(it) }
            .firstOrNull { it.bottom > previousY && it.tag is String }
        val anchorTag = anchor?.tag
        val anchorOffset = anchor?.let { previousY - it.top } ?: 0
        android.transition.TransitionManager.endTransitions(root)
        root.removeCallbacks(pauseTick)
        root.removeCallbacks(connectionTick)
        root.removeCallbacks(breatherTick)
        root.removeCallbacks(focusTick)
        root.removeAllViews()

        val paused = Pause.isPending(this)
        val enabled = serviceEnabled()
        lastRunning = DetachService.isRunning
        waitingSince = if (enabled && !lastRunning && !paused)
            waitingSince ?: android.os.SystemClock.elapsedRealtime() else null
        val currentStatus = when {
            paused -> if (Pause.isExpired(this)) "reminder-due" else "paused"
            enabled && lastRunning -> "active"
            enabled -> if (needsRecovery()) "disconnected" else "connecting"
            else -> "off"
        }
        val guide = page == Page.HOME && !paused && !FocusSession.active(this) &&
            !setupPrefs.getBoolean("finished", false)

        if (!guide) {
            root.addView(pageHeading(currentStatus, paused).apply { tag = "page-heading" })
            root.addView(ui.space(16))
        }
        val showStatusCard = !guide && (
            paused ||
                currentStatus != "active" ||
                (page == Page.HOME && Breather.remainingMs(this) > 0L)
            )
        if (showStatusCard) {
            root.addView(status(paused).apply {
                tag = "status"
                if (rendered && currentStatus != lastStatus && !revealDiagnostics) Motion.enter(this)
            })
            root.addView(ui.space(16))
        }
        lastStatus = currentStatus
        if (paused && !Pause.isExpired(this)) {
            root.postDelayed(pauseTick, (Pause.until(this) - System.currentTimeMillis()).coerceAtLeast(0) + 1000)
        }
        if (watchingConnection) root.postDelayed(connectionTick, 1000L)
        val focusLeft = FocusSession.remainingMs(this)
        val nextBlock = settings.timedBlocks.values.minOrNull()?.minus(System.currentTimeMillis())
        listOfNotNull(nextBlock, focusLeft.takeIf { it > 0 }?.let { if (page == Page.HOME) minOf(it, 1000L) else it })
            .minOrNull()?.let { root.postDelayed(focusTick, it.coerceAtLeast(1L)) }
        val breatherRemaining = Breather.remainingMs(this)
        val budget = BreatherBudget.status(this)
        val cooldownRemaining = budget?.cooldownRemainingMs ?: 0L
        val resetRemaining = budget?.let { (it.periodEnd - System.currentTimeMillis()).coerceAtLeast(1L) } ?: 0L
        val nextBreatherChange = listOf(breatherRemaining, cooldownRemaining, resetRemaining).filter { it > 0 }.minOrNull()
        if (nextBreatherChange != null) root.postDelayed(breatherTick, nextBreatherChange + 1L)

        when (page) {
            Page.HOME -> if (guide) {
                root.addView(OnboardingView.build(this).apply { tag = "welcome" })
            } else {
                root.addView(HomeScreen.build(this))
            }
            Page.BLOCKLIST -> root.addView(BlocklistScreen.build(this))
            Page.SETTINGS -> root.addView(SettingsScreen.build(this, paused))
        }

        val animateReveal = rendered && Motion.enabled(this)
        pendingPreDraw = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                pendingPreDraw = null
                val replacement = anchorTag?.let { root.findViewWithTag<View>(it) }
                scroll.scrollTo(0, replacement?.let { it.top + anchorOffset } ?: previousY)
                if (revealDiagnostics) {
                    revealDiagnostics = false
                    val position = android.graphics.Rect().also { rect ->
                        val diagnostics = root.findViewWithTag<View>("diagnostics")
                        diagnostics.getDrawingRect(rect)
                        root.offsetDescendantRectToMyCoords(diagnostics, rect)
                    }.top
                    if (animateReveal) scroll.smoothScrollTo(0, position) else scroll.scrollTo(0, position)
                    root.findViewWithTag<View>("diagnostic-info").sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
                }
                pageScroll[page] = scroll.scrollY
                return true
            }
        }
        root.viewTreeObserver.addOnPreDrawListener(pendingPreDraw)
        if (!rendered && previousY == 0 && !revealDiagnostics) {
            for (index in 0 until minOf(4, root.childCount)) Motion.enter(root.getChildAt(index), index * 24L)
        }
        rendered = true
        pageChanged = false
    }

    private fun status(paused: Boolean): View {
        val active = serviceEnabled() && DetachService.isRunning && !paused
        val connecting = serviceEnabled() && !DetachService.isRunning && !paused
        val fill = if (active) ui.surface else ui.sunshine
        val iconTint = if (active) ui.accent else ui.caution
        val title = when {
            paused -> "Protection is paused"
            active -> "Feeds unblocked temporarily"
            connecting && needsRecovery() -> "Accessibility disconnected"
            connecting -> "Waiting for Android"
            else -> "Protection is off"
        }
        val detail = when {
            paused && serviceEnabled() -> "Resume requested. Waiting for Android to reconnect."
            paused && Pause.isExpired(this) -> "Payment pause timer ended. Tap below to turn filtering back on."
            paused && Pause.canSelfEnable(this) -> "Resumes automatically after ${Pause.untilText(this)}, or resume now."
            paused -> "Reminder set for ${Pause.untilText(this)}. Tap below to turn Detach back on."
            active && Breather.remainingMs(this) > 0 -> "Instagram and YouTube feed filters are paused until your pass ends. Whole-app blocks stay locked."
            active -> null
            connecting && needsRecovery() -> "The Android switch is on, but background protection stopped. Review battery settings."
            connecting -> "Accessibility is enabled and Android is starting the service."
            else -> "Turn on Accessibility in Settings to start filtering feeds and blocking apps."
        }
        return ui.card(16, fill = fill, outline = ui.cardBorder).apply {
            addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.TOP
                addView(ui.icon(if (paused) R.drawable.ic_pause else R.drawable.ic_shield, 20, iconTint).apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.topMargin = ui.dp(2)
                })
                addView(column().apply {
                    setPaddingRelative(ui.dp(12), 0, 0, 0)
                    addView(ui.text(title, 15.5f, strong = true).apply { isAccessibilityHeading = true })
                    if (detail != null) {
                        addView(ui.space(4))
                        addView(ui.note(detail))
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            })
            if (connecting || (!active && !paused) || paused) {
                addView(ui.space(12))
            }
            if (connecting && page != Page.SETTINGS) {
                addView(ui.secondary("Review setup") { navigateTo(Page.SETTINGS) })
            } else if (!active && !connecting && !paused && page != Page.SETTINGS) {
                addView(ui.primary("Set up protection") { navigateTo(Page.SETTINGS) })
            }
            if (paused) {
                addView(ui.primary("Resume protection") {
                    if (Pause.resume(this@MainActivity)) {
                        toast("Resume requested. Waiting for Android.")
                        render()
                    } else {
                        Toast.makeText(this@MainActivity, "Turn Use Detach back on in Accessibility settings.", Toast.LENGTH_LONG).show()
                        open(Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                })
                addView(ui.space(8))
                addView(ui.note(if (Pause.canSelfEnable(this@MainActivity)) "Resumes automatically after timer unless you switch back sooner."
                    else "Opens Android Accessibility settings so you can switch Use Detach back on."))
            }
        }
    }

    internal fun themeSelectorCard() = ui.card(16).apply {
        addView(ui.text("Appearance", 16f, strong = true).apply { isAccessibilityHeading = true })
        addView(ui.space(4))
        addView(ui.note("Light, dark, or match device"))
        addView(ui.space(12))
        val stacked = resources.configuration.run { screenWidthDp < 340 || fontScale > 1.2f }
        val current = appTheme
        addView(ui.segmented(
            AppTheme.entries.map { it.label to (it == current) },
            stacked = stacked,
        ) { index ->
            val theme = AppTheme.entries[index]
            if (theme != current) {
                selectTheme(theme)
                if (Build.VERSION.SDK_INT >= 31) render()
            }
        })
    }

    internal fun setupDetailsCard(firstRun: Boolean = false) = ui.card(16).apply {
        addView(setupDetailsContent(firstRun))
    }

    internal fun setupDetailsContent(firstRun: Boolean = false): View = column().apply {
        val enabled = serviceEnabled()
        val paused = Pause.isPending(this@MainActivity)
        val connected = enabled && DetachService.isRunning && !paused
        val xiaomi = DetachService.isXiaomi

        val state = when {
            paused -> "Protection is paused"
            connected -> "Protection is on"
            needsRecovery() -> "Accessibility disconnected"
            enabled -> "Waiting for Android"
            else -> "Set up protection"
        }
        addView(LinearLayout(this@MainActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.text(state, 16f, strong = true).apply { isAccessibilityHeading = true },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ui.meta(when {
                connected -> "Active"
                paused -> "Paused"
                else -> "Action needed"
            }).apply {
                setTextColor(if (connected) ui.accent else ui.caution)
            })
        })
        if (paused) {
            addView(ui.space(8))
            addView(ui.note("Use Resume protection on Home before turning Accessibility back on."))
            return@apply
        }
        fun step(title: String, statusLabel: String, ready: Boolean, detail: String) {
            addView(ui.space(12))
            addView(ui.hairline())
            addView(ui.space(12))
            addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text(title, 15f, strong = true),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.meta(statusLabel).apply {
                    setTextColor(if (ready) ui.accent else ui.caution)
                })
            })
            addView(ui.space(4))
            addView(ui.note(detail))
            addView(ui.space(8))
        }
        step(
            "1. Accessibility",
            when {
                connected -> "Connected"
                enabled -> "Connecting"
                else -> "Required"
            },
            connected,
            when {
                connected -> "Connected. Open Blocklist to customize filters or Home to start Focus."
                needsRecovery() -> "Android shows the switch on, but protection is inactive. Review step 2, then toggle Use Detach off and on."
                enabled -> "Waiting for Android to connect the service."
                else -> "Open Accessibility → Downloaded apps (or Installed services) → Detach → Use Detach.\n\nDetach inspects only supported social feeds and its own protection screens on-device."
            },
        )
        if (!FocusSession.active(this@MainActivity) && (!firstRun || !connected)) {
            addView(ui.primary("Open Accessibility") { open(Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS)) })
        }
        if (!enabled && Build.VERSION.SDK_INT >= 33) {
            addView(disclosure("restricted", "Android says Restricted setting?") {
                addView(ui.note("Open App info → ⋮ (top right) → Allow restricted settings, then return to Accessibility."))
                addView(ui.space(8))
                addView(ui.secondary("Open App info") { open(appInfo()) })
            })
        }

        val exempt = getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val restricted = getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted
        val bgReady = exempt && !restricted && !xiaomi
        step(
            "2. Background activity",
            if (exempt && !restricted) "Ready" else "Recommended",
            exempt && !restricted,
            when {
                xiaomi -> "On Redmi, Xiaomi or POCO, set Battery saver → No restrictions and turn on Autostart under Settings → Apps → Permissions."
                restricted -> "Android restricts Detach in the background. Open App info → Battery and allow background activity."
                exempt -> "Battery optimization is disabled for reliable background protection."
                else -> "Turn off battery optimization so Android doesn’t stop protection when you switch apps."
            },
        )
        if (xiaomi || restricted || !exempt || !bgReady) {
            if (xiaomi || restricted || !exempt) {
                addView(ui.secondary("Battery settings") { openBatterySettings(xiaomi, restricted) })
            }
            if (xiaomi) {
                addView(ui.space(8))
                addView(ui.secondary("Autostart settings") { openAutostartSettings() })
            }
            if (connected && !firstRun) {
                addView(ui.space(8))
                addView(ui.note("If Detach’s protection lock appears over App info, use its unlock option to continue."))
            }
        }
        val notifications = getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() &&
            !needsNotificationPermission()
        step(
            "3. Notifications",
            if (notifications) "Allowed" else "Optional",
            notifications,
            if (notifications) "Enabled for Focus timers, payment reminders, and health alerts."
            else "Shows active Focus timers, payment reminders, and protection status.",
        )
        if (!notifications) addNotificationPermissionButton(this, grantGrace = false)
    }

    internal fun addNotificationPermissionButton(container: LinearLayout, grantGrace: Boolean) {
        val ask = needsNotificationPermission() && (!setupPrefs.getBoolean("notifications_asked", false) ||
            shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS))
        container.addView(ui.secondary(if (ask) "Allow notifications" else "Notification settings") {
            if (ask && Build.VERSION.SDK_INT >= 33) {
                setupPrefs.edit().putBoolean("notifications_asked", true).apply()
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            } else {
                if (grantGrace) OnboardingGrace.grant(this)
                openOrFallback(Intent(SysSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(SysSettings.EXTRA_APP_PACKAGE, packageName), appInfo())
            }
        })
    }

    internal fun openBatterySettings(xiaomi: Boolean, restricted: Boolean) {
        if (xiaomi) openOrFallback(Intent().setClassName("com.miui.powerkeeper",
            "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
            .putExtra("package_name", packageName).putExtra("package_label", getString(R.string.app_name)), appInfo())
        else if (restricted) open(appInfo())
        else openOrFallback(Intent(SysSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appInfo())
    }

    internal fun openAutostartSettings() {
        openOrFallback(Intent().setClassName("com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity"), Intent(SysSettings.ACTION_SETTINGS))
    }

    internal fun appInfo() = Intent(SysSettings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))

    internal fun openOrFallback(intent: Intent, fallback: Intent) {
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            open(fallback)
        } catch (_: SecurityException) {
            open(fallback)
        }
    }

    internal fun refreshFocusApps() {
        DetachService.refreshSettings()
        render()
    }

    internal fun chooseFocusDuration() = FocusDurationPicker.show(this) { seconds ->
        FocusEntry.start(this, seconds)
        render()
    }

    internal fun chooseBlockEnd(save: (Long) -> Unit) {
        AlertDialog.Builder(this).setTitle("Block apps until…")
            .setItems(arrayOf("For a duration", "On a date and time")) { _, choice ->
                if (choice == 0) FocusDurationPicker.show(this, individual = true) { save(System.currentTimeMillis() + it * 1000L) }
                else {
                    val now = java.time.LocalDateTime.now()
                    android.app.DatePickerDialog(this, { _, year, month, day ->
                        android.app.TimePickerDialog(this, { _, hour, minute ->
                            val target = java.time.LocalDateTime.of(year, month + 1, day, hour, minute)
                            val local = target.atZone(java.time.ZoneId.systemDefault())
                            if (local.toLocalDateTime() != target) toast("That time doesn’t exist on this date.")
                            else save(local.toInstant().toEpochMilli())
                        }, now.hour, now.minute, android.text.format.DateFormat.is24HourFormat(this)).show()
                    }, now.year, now.monthValue - 1, now.dayOfMonth).apply {
                        datePicker.minDate = System.currentTimeMillis()
                    }.show()
                }
            }.setNegativeButton("Cancel", null).show().also { ui.style(it) }
    }

    internal fun applicationLabel(packageName: String): String =
        BlockPolicy.applicationLabel(packageManager, packageName)

    internal fun refreshBlocks() {
        DetachService.refreshSettings()
        render()
    }

    internal fun reviewPermanentBlocks(packages: Set<String>) {
        val visit = authorizationVisit
        if (!visitActive || packages.isEmpty()) return
        val dialog = PermanentBlockConfirmation.create(this, packages.sorted().map { pkg ->
            val name = applicationLabel(pkg)
            if (name == pkg) pkg else "$name · $pkg"
        }) confirm@{
            if (!visitActive || visit != authorizationVisit) return@confirm false
            if (settings.addPermanentBlocks(packages)) {
                refreshBlocks()
                true
            } else {
                toast("Couldn’t save the blocks. Try again.")
                false
            }
        }
        protectDialog(dialog)
        dialog.show()
    }

    internal fun choosePaymentApps() {
        PaymentAppPicker.show(this) {
            DetachService.refreshSettings()
            PaymentWidgetProvider.updateAll(this)
            toast("Payment apps saved on this device")
            render()
        }
    }

    internal fun confirmForegroundResume() {
        val visit = authorizationVisit
        val ready = Pause.canSelfEnable(this) && PauseForegroundMonitor.hasUsageAccess(this)
        val detail = "While payment protection is paused, a separate local monitor checks foreground app packages about every 2 seconds while your screen is unlocked. It does not read screen content, save app history, or send data anywhere. It stops after resume and does not poll while the screen is off or locked. Android can delay detection or prevent it from starting.\n\nThis needs Usage Access and the optional USB grant. Timer-only mode has no app monitor and cannot know whether you are still banking. Enabling applies to your next payment pause."
        val dialog = AlertDialog.Builder(this)
            .setTitle("Enable local app detection?")
            .setMessage(detail)
            .setNegativeButton("Not now") { _, _ -> render() }
            .setOnCancelListener { render() }
            .setPositiveButton(if (ready) "Enable" else "Review setup") { _, _ ->
                if (!visitActive || authorizationVisit != visit || isFinishing || isDestroyed) return@setPositiveButton
                if (ready && Pause.canSelfEnable(this) && PauseForegroundMonitor.hasUsageAccess(this)) {
                    settings.resumeOnSocialForeground = true
                    render()
                } else {
                    expanded.add("payment-options")
                    expanded.add("usb-advanced")
                    render()
                    if (!PauseForegroundMonitor.hasUsageAccess(this)) open(PauseForegroundMonitor.usageAccessIntent(this))
                    else toast("Complete the optional USB grant, then enable app detection.")
                }
            }
            .create()
        protectDialog(dialog)
        dialog.show()
        ui.style(dialog)
    }

    internal fun protectDialog(dialog: AlertDialog) {
        protectedDialogs.add(dialog)
        dialog.setOnDismissListener { protectedDialogs.remove(dialog) }
    }

    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun pageHeading(currentStatus: String, paused: Boolean): View {
        val statusLabel = when {
            paused -> "Paused"
            currentStatus == "active" && Breather.remainingMs(this) > 0L -> "Feeds open"
            currentStatus == "active" -> "Protected"
            currentStatus == "connecting" -> "Connecting"
            else -> "Setup needed"
        }
        val dotColor = when {
            currentStatus == "active" && Breather.remainingMs(this) == 0L -> ui.accent
            paused || currentStatus == "connecting" || Breather.remainingMs(this) > 0L -> ui.caution
            else -> ui.coral
        }
        val statusView = ui.statusDot(
            statusLabel,
            dotColor,
            if (currentStatus == "active" && Breather.remainingMs(this) == 0L) ui.fg else ui.sub,
        ).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Protection status: $statusLabel"
            setOnClickListener {
                if (currentStatus != "active") navigateTo(Page.SETTINGS)
            }
        }

        return column().apply {
            setPadding(0, ui.dp(4), 0, 0)
            if (page == Page.HOME) {
                addView(LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.icon(R.drawable.ic_mark, 20, ui.fg))
                    addView(ui.display("Detach", 22f).apply {
                        isAccessibilityHeading = true
                        setPaddingRelative(ui.dp(8), 0, ui.dp(8), 0)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(statusView)
                })
            } else {
                addView(LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ui.display(page.label, 28f).apply { isAccessibilityHeading = true },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(statusView)
                })
                addView(ui.space(4))
                addView(ui.note(page.description))
            }
        }
    }

    internal fun cardHeading(icon: Int, title: String, detail: String? = null) = LinearLayout(this).apply {
        gravity = if (detail == null) Gravity.CENTER_VERTICAL else Gravity.TOP
        addView(ui.icon(icon, 20, ui.sub).apply {
            if (detail != null) (layoutParams as? LinearLayout.LayoutParams)?.topMargin = ui.dp(2)
        })
        addView(column().apply {
            setPaddingRelative(ui.dp(12), 0, 0, 0)
            addView(ui.text(title, 16f, strong = true).apply { isAccessibilityHeading = true })
            if (detail != null) {
                addView(ui.space(4))
                addView(ui.note(detail))
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    internal fun disclosure(key: String, label: String, content: LinearLayout.() -> Unit): View {
        val box = column()
        val body = column().apply {
            content()
            visibility = if (key in expanded) View.VISIBLE else View.GONE
        }
        lateinit var header: ViewGroup
        header = ui.disclosure(label, key in expanded) {
            val opening = key !in expanded
            if (opening) expanded.add(key) else expanded.remove(key)
            Motion.section(root)
            body.visibility = if (opening) View.VISIBLE else View.GONE
            ui.updateDisclosure(header, opening)
        }.apply { tag = key }
        box.addView(header)
        box.addView(body)
        return box
    }

    internal fun appRow(
        icon: Int,
        title: String,
        value: Boolean,
        subtitle: (Boolean) -> String,
        onDetailView: (TextView) -> Unit = {},
        change: (Boolean) -> Unit,
    ): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.dp(52)
        }
        row.addView(ui.icon(icon, 20, ui.sub))
        val labels = column().apply { setPaddingRelative(ui.dp(12), 0, ui.dp(8), 0) }
        labels.addView(ui.text(title, 16f, strong = true))
        val detail = ui.note(subtitle(value))
        onDetailView(detail)
        labels.addView(detail)
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(guardedSwitch(value, "$title protection") {
            change(it)
            detail.text = subtitle(it)
        })
        return row
    }

    internal fun optionRow(title: String, hint: String, value: Boolean, change: (Boolean) -> Unit) =
        guardedOptionRow(title, hint, value, requireAlways = false, blockRelaxWhenStrict = true, change = change)

    internal fun guardedOptionRow(
        title: String,
        hint: String,
        value: Boolean,
        requireAlways: Boolean,
        blockRelaxWhenStrict: Boolean,
        change: (Boolean) -> Unit,
    ) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, ui.dp(12), 0, ui.dp(12))
        val labels = column().apply {
            setPadding(0, 0, ui.dp(12), 0)
            addView(ui.text(title, 15f))
            addView(ui.note(hint).apply { setPadding(0, ui.dp(2), 0, 0) })
        }
        addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(guardedSwitch(value, title, requireAlways, blockRelaxWhenStrict) {
            change(it)
            DetachService.refreshSettings()
        })
    }

    private fun guardedSwitch(
        value: Boolean,
        label: String,
        requireAlways: Boolean = false,
        blockRelaxWhenStrict: Boolean = true,
        change: (Boolean) -> Unit,
    ): Switch = ui.toggle(value, label).apply {
        setOnCheckedChangeListener { control, wanted ->
            if (silent) return@setOnCheckedChangeListener
            val relaxes = when (label) {
                "Instagram protection", "YouTube protection", "Filter Instagram", "Block YouTube Shorts",
                "Hide home feed", "Block Reels tab", "Hide Explore & reels in search", "Hide others’ profile posts",
                "Resume when Instagram or YouTube opens", "Require password for rule changes",
                "Strict midnight lock" -> !wanted
                "Allow Stories", "Allow DMs", "Allow reels sent in DMs" -> wanted
                "Auto-pause for payment apps" -> wanted
                else -> false
            }
            val coreScrollProtection = label in setOf(
                "Instagram protection", "Filter Instagram", "Hide home feed", "Block Reels tab",
                "Hide Explore & reels in search", "Hide others’ profile posts",
            )
            val lockedForActiveBreather = coreScrollProtection && Breather.remainingMs(this@MainActivity) > 0L
            val strictBlocked = blockRelaxWhenStrict && relaxes && BlockPolicy.strictMidnightLockActive(this@MainActivity)
            if (strictBlocked || (relaxes && lockedForActiveBreather)) {
                flip(control as Switch, !wanted)
                toast(if (lockedForActiveBreather) "Core scrolling blocks stay on until the feed pass ends."
                    else "Restrictions are locked until midnight.")
                return@setOnCheckedChangeListener
            }
            val needsAuth = lock.isSet && !unlocked && (requireAlways || settings.lockRules)
            if (!needsAuth) {
                change(wanted)
            } else {
                flip(control as Switch, !wanted)
                requirePassword(ignoreLockRules = requireAlways) {
                    val stillLockedForBreather = coreScrollProtection && Breather.remainingMs(this@MainActivity) > 0L
                    val stillStrictBlocked = blockRelaxWhenStrict && relaxes && BlockPolicy.strictMidnightLockActive(this@MainActivity)
                    if (stillStrictBlocked || (relaxes && stillLockedForBreather)) {
                        toast(if (stillLockedForBreather) "Core scrolling blocks stay on until the feed pass ends."
                            else "Restrictions are locked until midnight.")
                    } else {
                        flip(control, wanted)
                        change(wanted)
                    }
                }
            }
        }
    }

    private fun flip(control: Switch, value: Boolean) {
        silent = true
        control.isChecked = value
        silent = false
    }

    internal fun setEnabledLook(group: ViewGroup, enabled: Boolean, animate: Boolean = true) {
        fun walk(view: View) {
            view.isEnabled = enabled
            if (view is ViewGroup) for (index in 0 until view.childCount) walk(view.getChildAt(index))
        }
        walk(group)
        if (animate) Motion.emphasis(group, enabled) else group.alpha = 1f
    }

    internal fun requirePassword(alwaysAsk: Boolean = false, ignoreLockRules: Boolean = false, action: () -> Unit) {
        if (!visitActive) return
        if (!lock.isSet || (!alwaysAsk && !ignoreLockRules && !settings.lockRules) || (unlocked && !alwaysAsk)) {
            action()
            return
        }
        val visit = authorizationVisit
        val confirmed = {
            if (visitActive && authorizationVisit == visit && !isFinishing && !isDestroyed) {
                if (!alwaysAsk) unlocked = true
                action()
                render()
            }
        }
        if (alwaysAsk) Auth.passwordDialog(this, positive = "Continue", onSuccess = confirmed)
        else Auth.confirm(this, "Unlock Detach's switches", onSuccess = confirmed)
    }

    internal fun removePassword() = requirePassword(alwaysAsk = true) {
        lock.clear()
        unlocked = false
        toast("Password removed")
    }

    internal fun setPasswordDialog() {
        val visit = authorizationVisit
        val changing = lock.isSet
        val current = if (changing) passwordEditText(this, "Current password") else null
        val first = passwordEditText(this, "New password (at least 4 characters)")
        val second = passwordEditText(this, "Repeat new password")
        val box = column().apply {
            setPadding(ui.dp(24), ui.dp(8), ui.dp(24), 0)
            current?.let {
                addView(it)
                addView(ui.space(8))
            }
            addView(first)
            addView(ui.space(8))
            addView(second)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (changing) "Change password" else "Set a password")
            .setMessage("Required to change rules and unlock protected settings. Reinstalling Detach resets it if forgotten.")
            .setView(box)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create()
        protectDialog(dialog)
        dialog.setOnShowListener {
            ui.style(dialog)
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            save.setOnClickListener {
                if (!visitActive || authorizationVisit != visit || dialog !in protectedDialogs) return@setOnClickListener
                val password = first.text.toString()
                val repeated = second.text.toString()
                when {
                    password.length < 4 -> { first.error = "At least 4 characters"; return@setOnClickListener }
                    password != repeated -> { second.error = "Doesn't match"; return@setOnClickListener }
                }
                if (current != null && lock.lockoutSeconds() > 0) {
                    current.error = "Too many tries. Wait ${lock.lockoutSeconds()} s"
                    return@setOnClickListener
                }
                val old = current?.text?.toString()
                save.isEnabled = false
                HashWorker.run(first, {
                    if (old != null && !lock.verify(old)) false else { lock.set(password); true }
                }) { saved ->
                    save.isEnabled = true
                    if (saved) {
                        unlocked = false
                        dialog.dismiss()
                        toast(if (changing) "Password changed" else "Password saved")
                        render()
                    } else {
                        current?.text?.clear()
                        val wait = lock.lockoutSeconds()
                        current?.error = if (wait > 0) "Too many tries. Wait $wait s" else "Wrong current password"
                    }
                }
            }
        }
        dialog.show()
        (current ?: first).requestFocus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1) Pause.refreshNotification(this)
        render()
    }

    internal fun needsNotificationPermission() = Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    internal fun addHomeWidget(providerClass: Class<out android.appwidget.AppWidgetProvider>, label: String) {
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, providerClass)
        if (manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(provider, null, null)) return
        val dialog = AlertDialog.Builder(this)
            .setTitle("Add $label to Home")
            .setMessage("Touch and hold an empty area of your home screen, choose Widgets, find Detach, then drag $label onto the home screen.")
            .setPositiveButton("Got it", null)
            .create()
        dialog.setOnShowListener { ui.style(dialog) }
        dialog.show()
    }

    internal fun serviceEnabled(): Boolean {
        val services = SysSettings.Secure.getString(contentResolver, SysSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return services.split(':').any { it.startsWith("$packageName/") }
    }

    internal fun open(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast("Couldn't open that screen on this phone") }
    }

    internal fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
