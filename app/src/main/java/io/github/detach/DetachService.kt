package io.github.detach

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicLong

/**
 * Flow: event → (throttled) read the active window → rules decide → cover the feed and/or
 * perform one action (switch to DMs, Back, tap Home). Every action must be decided twice,
 * ~250 ms apart, before it runs, so half-loaded screens don't cause wrong moves.
 */
class DetachService : AccessibilityService() {

    private lateinit var settings: Settings
    private lateinit var health: Health
    private lateinit var ig: InstagramRules
    private lateinit var yt: YouTubeRules
    private lateinit var cover: FeedCover
    private lateinit var guard: GuardOverlay
    private val switchAccess = SwitchAccess()
    private val checkSwitch = Runnable { if (!pausing) requestEval(immediate = true) }

    private fun showSwitch() {
        main.removeCallbacks(checkSwitch)
        main.postDelayed(checkSwitch, SwitchAccess.WINDOW)
        requestEval(immediate = true)
    }

    private val recoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (pausing || intent.action != SwitchAccess.RECOVER) return
            switchAccess.recover()
            showSwitch()
        }
    }
    private lateinit var lock: Lock
    private val coverState = CoverState()
    private val coverRevision = AtomicLong()
    private val guardRevision = AtomicLong()
    @Volatile private var coverPackage: String? = null
    private var focusCoverScene: FeedCover.Scene? = null
    @Volatile private var guardPackage: String? = null

    private val main = Handler(Looper.getMainLooper())
    private lateinit var thread: HandlerThread
    private lateinit var worker: Handler

    // --- worker-thread state ---
    private var evalQueued = false
    private var lastEval = 0L
    private var pending: Action? = null
    private var pendingPackage: String? = null
    private var pendingAt = 0L
    private var cooldownUntil = 0L
    private var pausedUntil = 0L
    private var loadingSince = 0L
    private var lastFocusCountdownSecond = -1L
    private var lastFeedbackAt = 0L
    private var lastFeedbackText: String? = null
    private val recentActions = ArrayDeque<Long>()
    @Volatile private var coverOn = false
    @Volatile private var guardOn = false
    /** Set when the service is switching itself off for a pause: no more overlays. */
    @Volatile private var pausing = false

    // What the protection panel offers; worked out each time it comes up
    private var guardPassword = false
    private var guardBiometric = false

    private val evalRunnable = Runnable {
        evalQueued = false
        lastEval = SystemClock.uptimeMillis()
        runCatching { evaluate() }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (pausing || !coverOn && !guardOn) return
            val pkg = foreground()
            if ((coverOn && pkg != coverPackage) || (guardOn && pkg != guardPackage)) {
                requestEval(immediate = true)
            }
            worker.postDelayed(this, WATCHDOG_MS)
        }
    }

    // Cold launches sometimes report the previous window or no window on the first event.
    // Retry by package name only, and release a stationary cover at the persisted deadline.
    private val focusWatchdog = object : Runnable {
        override fun run() {
            if (pausing) return
            val left = FocusSession.remainingMs(this@DetachService)
            if (left > 0L) {
                val seconds = left / 1_000L
                if (seconds != lastFocusCountdownSecond) {
                    if (lastFocusCountdownSecond < 0 || seconds / 3600 != lastFocusCountdownSecond / 3600) {
                        main.post { FocusWidgetProvider.updateAll(this@DetachService) }
                    }
                    lastFocusCountdownSecond = seconds
                    main.post {
                        if (cover.isShowing && coverPackage in settings.focusBlockedPackages && !(
                            coverPackage == Targets.INSTAGRAM && settings.chatFocus))
                            cover.updateRemaining(FocusSession.remainingMs(this@DetachService))
                    }
                }
                if (!coverOn) {
                    val pkg = foreground()
                    if (pkg in settings.focusBlockedPackages && !(pkg == Targets.INSTAGRAM && settings.chatFocus))
                        requestEval(immediate = true)
                }
                worker.postDelayed(this, minOf(left, WATCHDOG_MS))
            } else main.post {
                if (!pausing) {
                    lastFocusCountdownSecond = -1L
                    Pause.refreshNotification(this@DetachService)
                    updateEventFilter()
                    requestEval(immediate = true)
                }
            }
        }
    }

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (pausing) return
            updateEventFilter()
            Pause.refreshNotification(context)
            requestEval(immediate = true)
        }
    }

    private val inspectReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!BuildConfig.DEBUG || pausing || !::worker.isInitialized) return
            when (intent.action) {
                Inspector.ACTION_DUMP -> worker.post {
                    if (!pausing) {
                        val root = rootInActiveWindow
                        val pkg = root?.packageName?.toString()
                        if (!pauseIfPayment(pkg) && pkg in Targets.PACKAGES) Inspector.dump(root)
                    }
                }
                Inspector.ACTION_TRACE -> Inspector.tracing = intent.getBooleanExtra("on", true)
            }
        }
    }

    override fun onServiceConnected() {
        if (Pause.isPending(this) && !Pause.consumeResumeAuthorization(this)) {
            stopProtection()
            Pause.refreshNotification(this)
            disableSelf()
            return
        }
        settings = Settings(this)
        val startupPackage = foreground()
        if (!FocusSession.active(this) && startupPackage !in settings.enforcedBlockedPackages &&
            Pause.shouldAutoPausePayment(this, startupPackage) && Pause.begin(this, startupPackage)) {
            stopProtection()
            disableSelf()
            return
        }
        health = Health(this)
        ig = InstagramRules(settings, health) { Breather.activeFeatures(this) }
        yt = YouTubeRules(settings, health) { Breather.activeFeatures(this) }
        cover = FeedCover(this, onBackToStories = { backToStories() }, onBackToSearch = { backToSearch() })
        lock = Lock(this)
        guard = GuardOverlay(this, onUnlock = { openUnlock() }, onGoBack = { leaveProtectedPage() },
            onSwitchAccess = { showSwitch() }, access = switchAccess)
        thread = HandlerThread("detach").also { it.start() }
        worker = Handler(thread.looper)
        val recovery = IntentFilter(SwitchAccess.RECOVER)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(recoveryReceiver, recovery, android.Manifest.permission.DUMP, null, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(recoveryReceiver, recovery, android.Manifest.permission.DUMP, null)
        }
        registerReceiver(clockReceiver, IntentFilter(Intent.ACTION_TIME_CHANGED).apply {
            addAction(Intent.ACTION_SCREEN_ON)
        })
        updateEventFilter()

        if (BuildConfig.DEBUG) {
            val filter = IntentFilter().apply {
                addAction(Inspector.ACTION_DUMP)
                addAction(Inspector.ACTION_TRACE)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(inspectReceiver, filter, android.Manifest.permission.DUMP, null, RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(inspectReceiver, filter, android.Manifest.permission.DUMP, null)
            }
        }

        pausing = false
        instance = this
        // Running again: any pause is over, and the "on" notification goes (back) up.
        Pause.onServiceStarted(this)
        refreshBreather()
    }

    /**
     * "Pause for payments": records the pause, schedules the reminder, swaps the notification,
     * takes down the overlays and switches this service off. Main thread only.
     */
    private fun pauseNow(paymentPackage: String? = null): Boolean {
        if (pausing || FocusSession.active(this)) return false
        if (!Pause.begin(this, paymentPackage)) {
            if (paymentPackage != null) onInterrupt()
            return false
        }
        stopProtection()
        if (::health.isInitialized) health.lastAction("paused for payments")
        disableSelf()
        return true
    }

    private val breatherExpiry = Runnable { refreshBreather() }

    private fun refreshBreather() {
        if (pausing || !::worker.isInitialized) return
        main.removeCallbacks(breatherExpiry)
        val remaining = Breather.remainingMs(this)
        // A budget reset can release the strict Settings guard even if no accessibility event
        // arrives at midnight, so schedule that transition independently of a breather expiry.
        val untilReset = BreatherBudget.status(this)?.let {
            (it.periodEnd - System.currentTimeMillis()).coerceAtLeast(1L)
        } ?: 0L
        worker.post {
            if (!pausing) {
                ig.reset()
                coverState.clear()
                pending = null
                pendingPackage = null
                requestEval(immediate = true)
            }
        }
        listOf(remaining, untilReset).filter { it > 0L }.minOrNull()?.let {
            main.postDelayed(breatherExpiry, it + 1L)
        }
        Pause.refreshNotification(this)
    }

    private var foregroundStatus = false

    // Promote only an already connected service. Android still owns binding,
    // and disabling Accessibility or pausing protection ends promotion.
    private fun updateForegroundStatus(notification: Notification?): Boolean {
        if (notification == null || pausing) {
            if (foregroundStatus) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                foregroundStatus = false
            }
            return false
        }
        if (foregroundStatus) return false // NotificationManager updates the existing notification.
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Pause.NOTIFICATION_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else startForeground(Pause.NOTIFICATION_ID, notification)
            foregroundStatus = true
            return true
        } catch (_: IllegalStateException) {
            // Background launch restrictions can deny promotion. Keep normal filtering.
            return false
        } catch (_: SecurityException) {
            return false
        }
    }

    private fun stopProtection() {
        updateForegroundStatus(null)
        pausing = true
        coverRevision.incrementAndGet()
        guardRevision.incrementAndGet()
        coverOn = false
        guardOn = false
        coverPackage = null
        guardPackage = null
        main.removeCallbacksAndMessages(null)
        if (::worker.isInitialized) worker.removeCallbacksAndMessages(null)
        if (::cover.isInitialized) cover.hide()
        if (::guard.isInitialized) guard.hide()
        coverState.clear()
        pending = null
        pendingPackage = null
        if (instance === this) instance = null
        if (::thread.isInitialized) thread.quitSafely()
    }

    private val timedExpiry = Runnable {
        if (!pausing) {
            updateEventFilter()
            requestEval(immediate = true)
        }
    }

    private fun updateEventFilter() {
        main.removeCallbacks(timedExpiry)
        settings.timedBlocks.values.minOrNull()?.let { end ->
            main.postDelayed(timedExpiry, (end - System.currentTimeMillis()).coerceAtLeast(1L))
        }
        worker.removeCallbacks(focusWatchdog)
        val left = FocusSession.remainingMs(this)
        if (left > 0L) worker.postDelayed(focusWatchdog, minOf(left, WATCHDOG_MS))
        serviceInfo?.let { info ->
            info.packageNames = (settings.eventPackages() + settings.enforcedBlockedPackages).toTypedArray()
            info.notificationTimeout = 16
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (pausing || !::worker.isInitialized) return
        val pkg = event.packageName?.toString() ?: return
        // Videos and animated feeds can send dozens of content changes per second.
        // Coalesce those before any cross-process window read on the main thread.
        // evaluate() rechecks the actual foreground app, payment rules and blocklist.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && pkg in Targets.READABLE) {
            requestEval(gap = if (coverOn) 120L else 48L)
            return
        }
        val activePackage = foreground()
        val blocked = settings.enforcedBlockedPackages
        if (activePackage in blocked || pkg in blocked || coverOn && coverPackage in blocked) {
            val changed = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || activePackage != coverPackage
            requestEval(immediate = changed, gap = 120)
            return
        }
        if (pauseIfPayment(activePackage)) return
        if (pkg in Targets.SYSTEM_UI) {
            if (activePackage == pkg) {
                coverRevision.incrementAndGet()
                guardRevision.incrementAndGet()
                cover.hide()
                guard.hide()
                worker.post {
                    if (foreground() == pkg) {
                        hideCover()
                        hideGuard()
                        pending = null
                    }
                    requestEval(120)
                }
            }
            return
        }
        if (pkg !in Targets.READABLE) return
        if (activePackage != pkg) {
            requestEval(immediate = true)
            return
        }
        Inspector.trace(event)
        val now = SystemClock.uptimeMillis()
        if (pkg == Targets.INSTAGRAM && event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val source = event.source
            val instagramSource = source?.takeIf { it.packageName?.toString() == Targets.INSTAGRAM && !it.isPassword }
            val id = instagramSource?.viewIdResourceName.orEmpty()
            val description = instagramSource?.contentDescription?.toString().orEmpty()
            if (id.endsWith("reels_tray_container") || description.contains("'s story", ignoreCase = true)) {
                worker.post { ig.onStoryTrayTapped(now) }
            }
        }
        val windowChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED || event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        if (pkg == Targets.INSTAGRAM && event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            val source = event.source
            if (source?.packageName?.toString() == Targets.INSTAGRAM && !source.isPassword &&
                source.viewIdResourceName?.endsWith("clips_viewer_view_pager") == true
            ) worker.post { ig.onClipsScrolled(now) }
        }
        // New screens: right away. Scrolling: fast, so covers keep up. Other content changes
        // (videos playing, counters updating): slower, to save battery.
        val gap = if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) 16L else 48L
        requestEval(immediate = windowChanged, gap = gap)
    }

    /** Package of the focused window. Only the name is read, never its content. */
    private fun foreground(): String? = rootInActiveWindow?.packageName?.toString()

    private fun pauseIfPayment(pkg: String?): Boolean {
        if (FocusSession.active(this) || !Pause.shouldAutoPausePayment(this, pkg)) return false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (foreground() == pkg) pauseNow(pkg)
        } else {
            main.post {
                if (!pausing && foreground() == pkg && Pause.shouldAutoPausePayment(this, pkg)) pauseNow(pkg)
            }
        }
        return true
    }

    /** Run an evaluation soon: right away if [immediate], otherwise at most one per [gap] ms. */
    private fun requestEval(delay: Long = 0, immediate: Boolean = false, gap: Long = 48) {
        if (pausing || !::worker.isInitialized) return
        worker.postDelayed({
            if (immediate) {
                worker.removeCallbacks(evalRunnable)
                evalQueued = true
                worker.post(evalRunnable)
                return@postDelayed
            }
            if (evalQueued) return@postDelayed
            evalQueued = true
            val wait = (lastEval + gap - SystemClock.uptimeMillis()).coerceAtLeast(0)
            worker.postDelayed(evalRunnable, wait)
        }, delay)
    }

    private fun evaluate() {
        if (pausing) return
        val root = rootInActiveWindow
        // Whole-app blocks use package name and geometry only.
        val pkg = root?.packageName?.toString()
        if (pkg != null && pkg in settings.enforcedBlockedPackages) {
            hideGuard()
            coverState.clear()
            pending = null
            pendingPackage = null
            val (width, height) = screenSize()
            val bounds = Rect().also { root.getBoundsInScreen(it) }
            if (bounds.intersect(wholeAppScreenBounds(width, height)) && !bounds.isEmpty) {
                showCover(CoverFrame(pkg, bounds, wholeAppLabel(pkg), wholeApp = true))
            } else hideCover()
            return
        }
        if (pauseIfPayment(pkg)) return
        if (pkg in Targets.SYSTEM_UI) {
            hideCover()
            hideGuard()
            pending = null
            requestEval(250)
            return
        }
        if (root == null || pkg !in Targets.READABLE) {
            hideCover()
            hideGuard()
            coverState.clear()
            pending = null
            pendingPackage = null
            ig.reset()
            loadingSince = 0L
            return
        }
        val (w, h) = screenSize()
        // The app's own window (smaller than the screen in split-screen / pop-up view).
        val win = Rect().also { root.getBoundsInScreen(it) }
        if (!win.intersect(safeScreenBounds(w, h)) || win.isEmpty) {
            hideCover()
            hideGuard()
            coverState.clear()
            pending = null
            return
        }
        if (pkg in Targets.GUARDED) {
            hideCover()
            coverState.clear()
            pending = null
            ig.reset()
            val snap = Snap(root, w, h)
            val switchPage = Guard.isDetachAccessibilityPage(snap)
            val locked = if (switchPage) !switchAccess.granted()
                else Guard.isProtectedScreen(snap) && (
                    FocusSession.active(this) ||
                    BlockPolicy.strictMidnightLockActive(this) ||
                    (!Guard.isGranted() && !OnboardingGrace.isGranted(this))
                )
            if (locked) {
                showGuard(pkg!!, win, switchPage)
            } else hideGuard()
            return
        }
        hideGuard()
        val t0 = SystemClock.uptimeMillis()
        val snap = Snap(root, w, h)
        val now = SystemClock.uptimeMillis()
        val loading = snap.all.asSequence().drop(1).none { it.onScreen && (it.id != null || it.label().isNotBlank() || it.clickable) }
        if (pkg != Targets.INSTAGRAM) ig.reset()
        val protectionEnabled = if (pkg == Targets.INSTAGRAM) settings.igEnabled || settings.chatFocus else settings.ytShorts
        val d = if (loading && protectionEnabled) Decision.NONE else if (pkg == Targets.INSTAGRAM) {
            ig.evaluate(snap, now)
        } else {
            yt.evaluate(snap)
        }
        if (BuildConfig.DEBUG && Inspector.tracing) {
            android.util.Log.i(Inspector.TAG, "EVAL $pkg nodes=${snap.all.size} ${SystemClock.uptimeMillis() - t0}ms " +
                "cover=${d.cover} action=${d.action?.reason}")
        }

        // Never let a cover reach outside the app's own window (e.g. over a UPI app in split-screen).
        val frame = coverState.update(pkg!!, win, d, now, loading && protectionEnabled)
        if (frame != null) showCover(frame) else hideCover()
        if (loading) {
            if (loadingSince == 0L) loadingSince = now
            if (now - loadingSince < 500) requestEval(48)
        } else loadingSince = 0L

        val a = d.action
        if (a == null) {
            pending = null
            return
        }
        if (now < pausedUntil || now < cooldownUntil) {
            requestEval(maxOf(pausedUntil, cooldownUntil) - now + 20)
            return
        }
        if (pkg == pendingPackage && a.sameKind(pending)) {
            val waited = now - pendingAt
            if (waited >= 250) {
                pending = null
                execute(a, snap, now)
            } else {
                requestEval(250 - waited + 10)
            }
        } else {
            pending = a
            pendingPackage = pkg
            pendingAt = now
            requestEval(300) // confirm before acting
        }
    }

    private fun execute(a: Action, snap: Snap, now: Long) {
        if (pausing || snap.pkg in settings.enforcedBlockedPackages || foreground() != snap.pkg) return
        while (recentActions.isNotEmpty() && now - recentActions.first() > 6000) recentActions.removeFirst()
        recentActions.addLast(now)
        if (recentActions.size > 8) {
            // Something is ping-ponging; step aside for a bit rather than trapping the user.
            pausedUntil = now + 15_000
            recentActions.clear()
            health.lastAction("paused 15 s (loop guard) after: ${a.reason}")
            return
        }
        // The user may have switched apps since the screen was read: never act on another app.
        if (foreground() != snap.pkg) return
        cooldownUntil = now + 700
        health.lastAction(a.reason)
        if (BuildConfig.DEBUG && Inspector.tracing) android.util.Log.i(Inspector.TAG, "ACTION ${a::class.simpleName}: ${a.reason}")
        val acted = when (a) {
            is Action.Back -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                true
            }
            is Action.ToDms -> {
                goToDms(snap)
                true
            }
            is Action.Click -> if (runCatching { a.node.node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
                true
            } else if (!pausing && foreground() == snap.pkg) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                true
            } else false
        }
        if (acted) showActionFeedback(a, now)
        requestEval(80)
    }

    private fun wholeAppLabel(pkg: String): String =
        BlockPolicy.resolve(this, pkg)?.coverText(this) ?: WHOLE_APP_LABEL

    private fun showActionFeedback(action: Action, now: Long) {
        val message = action.feedbackText()
        if (now - lastFeedbackAt < 1_200L) return
        if (message == lastFeedbackText && now - lastFeedbackAt < 2_500L) return
        lastFeedbackAt = now
        lastFeedbackText = message
        main.post {
            if (pausing || Pause.isPending(this)) return@post
            val current = foreground()
            if (current in settings.paymentPackages || current in Targets.PAYMENT_DEFAULTS) return@post
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun goToDms(snap: Snap) {
        if (pausing || !messagesAllowed() || foreground() != Targets.INSTAGRAM) return
        val tab = ig.tabNodes(snap)[InstagramRules.Tab.MESSAGES]
        if (tab != null && runCatching { tab.node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) return
        if (pausing || !messagesAllowed() || foreground() != Targets.INSTAGRAM) return
        val ok = runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("instagram://direct-inbox"))
                    .setPackage(Targets.INSTAGRAM)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        if (!ok && foreground() == Targets.INSTAGRAM) performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun messagesAllowed() = settings.chatFocus || settings.igMessages || Breather.allows(this, Breather.Feature.IG_DMS)

    /** "Back to stories" on the cover: re-tapping Home makes Instagram scroll to the top. */
    private fun backToStories() {
        worker.post {
            if (pausing || Targets.INSTAGRAM in settings.enforcedBlockedPackages || foreground() != Targets.INSTAGRAM) return@post
            val root = rootInActiveWindow ?: return@post
            if (root.packageName?.toString() != Targets.INSTAGRAM) return@post
            val (w, h) = screenSize()
            val snap = Snap(root, w, h)
            if (!ig.evaluate(snap, SystemClock.uptimeMillis()).coverBackToTop || foreground() != snap.pkg) return@post
            runCatching { ig.tabNodes(snap)[InstagramRules.Tab.HOME]?.node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            requestEval(48)
        }
    }

    private fun backToSearch() {
        worker.post {
            if (pausing || Targets.INSTAGRAM in settings.enforcedBlockedPackages || foreground() != Targets.INSTAGRAM) return@post
            val root = rootInActiveWindow ?: return@post
            if (root.packageName?.toString() != Targets.INSTAGRAM) return@post
            val (w, h) = screenSize()
            val snap = Snap(root, w, h)
            if (!ig.evaluate(snap, SystemClock.uptimeMillis()).coverBackToSearch || foreground() != snap.pkg) return@post
            val clicked = runCatching {
                ig.tabNodes(snap)[InstagramRules.Tab.SEARCH]?.node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }.getOrDefault(false)
            if (!clicked && !pausing && foreground() == snap.pkg) performGlobalAction(GLOBAL_ACTION_BACK)
            requestEval(48)
        }
    }

    private fun showGuard(pkg: String, win: Rect, switchPage: Boolean) {
        if (pausing) return
        val first = !guardOn
        guardOn = true
        guardPackage = pkg
        if (first) {
            guardPassword = lock.isSet
            guardBiometric = Auth.biometricAvailable(this)
        }
        val pw = guardPassword
        val bio = guardBiometric
        val revision = guardRevision.incrementAndGet()
        main.post {
            if (pausing || revision != guardRevision.get()) return@post
            val root = rootInActiveWindow
            if (root?.packageName?.toString() != pkg) {
                guard.hide()
                guardOn = false
                return@post
            }
            val window = Rect().also { root.getBoundsInScreen(it) }
            val (width, height) = screenSize()
            if (!window.intersect(safeScreenBounds(width, height)) || !window.intersect(win)) {
                guard.hide()
                guardOn = false
                return@post
            }
            if (pausing || revision != guardRevision.get()) return@post
            if (switchPage && switchAccess.granted()) {
                requestEval(immediate = true)
                return@post
            }
            guard.show(pw, bio, window, BlockPolicy.strictMidnightLockActive(this), switchPage, FocusSession.active(this))
        }
        if (first && !coverOn) worker.postDelayed(watchdog, WATCHDOG_MS)
        if (first) health.lastAction("protected Detach's settings page")
    }

    private fun hideGuard() {
        guardOn = false
        guardPackage = null
        val revision = guardRevision.incrementAndGet()
        if (!coverOn) worker.removeCallbacks(watchdog)
        main.post { if (revision == guardRevision.get()) guard.hide() }
    }

    private fun openUnlock() {
        if (pausing || foreground() !in Targets.GUARDED) return
        val root = rootInActiveWindow
        if (root != null && Guard.isDetachAccessibilityPage(
                Snap(root, screenSize().first, screenSize().second))) {
            requestEval(immediate = true)
            return
        }
        if (FocusSession.active(this)) {
            android.widget.Toast.makeText(this, "Detach settings are locked while Focus is active.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (BlockPolicy.strictMidnightLockActive(this)) {
            android.widget.Toast.makeText(this, "Detach settings are locked until the daily allowance resets.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val ok = runCatching {
            startActivity(Intent(this, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (ok) {
            hideGuard()
        } else {
            main.post {
                android.widget.Toast.makeText(this, "Open the Detach app to unlock", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    /** "Go back": leave the protected page; if Back doesn't get out of it, go Home. */
    private fun leaveProtectedPage() {
        if (pausing || foreground() !in Targets.GUARDED) return
        performGlobalAction(GLOBAL_ACTION_BACK)
        worker.postDelayed({
            if (pausing) return@postDelayed
            val root = rootInActiveWindow
            val pkg = root?.packageName?.toString()
            if (root != null && pkg in Targets.GUARDED) {
                val (w, h) = screenSize()
                if (Guard.isProtectedScreen(Snap(root, w, h)) && !pausing && foreground() == pkg) performGlobalAction(GLOBAL_ACTION_HOME)
            }
            requestEval()
        }, 350)
    }

    private fun showCover(frame: CoverFrame) {
        if (pausing) return
        val first = !coverOn
        if (first || coverPackage != frame.pkg) focusCoverScene = null
        coverOn = true
        coverPackage = frame.pkg
        val revision = coverRevision.incrementAndGet()
        main.post {
            if (pausing || revision != coverRevision.get()) return@post
            val root = rootInActiveWindow
            if (root?.packageName?.toString() != frame.pkg) {
                cover.hide()
                coverOn = false
                return@post
            }
            val blocked = frame.pkg in settings.enforcedBlockedPackages
            if (blocked != frame.wholeApp) {
                requestEval(immediate = true)
                return@post
            }
            val window = Rect().also { root.getBoundsInScreen(it) }
            val (width, height) = screenSize()
            val bounds = Rect(frame.bounds)
            val screen = if (blocked) wholeAppScreenBounds(width, height)
                else safeScreenBounds(width, height)
            if (!window.intersect(screen) || !bounds.intersect(window)) {
                cover.hide()
                coverOn = false
                return@post
            }
            if (pausing || revision != coverRevision.get()) return@post
            val focusBlocked = blocked && FocusSession.active(this) && frame.pkg in settings.focusBlockedPackages
            val scene = when {
                focusBlocked -> (focusCoverScene ?: FeedCover.focusScenes.random().also { focusCoverScene = it })
                blocked -> FeedCover.Scene.APP
                frame.pkg == Targets.INSTAGRAM -> FeedCover.Scene.INSTAGRAM
                frame.pkg == Targets.YOUTUBE -> FeedCover.Scene.SHORTS
                else -> FeedCover.Scene.APP
            }
            cover.show(bounds, frame.label, frame.backToStories, frame.backToSearch, scene,
                if (focusBlocked) FocusSession.remainingMs(this) else null)
            if (!cover.isShowing) coverOn = false
        }
        if (first && !guardOn) worker.postDelayed(watchdog, WATCHDOG_MS)
    }

    private fun hideCover() {
        coverOn = false
        focusCoverScene = null
        coverPackage = null
        val revision = coverRevision.incrementAndGet()
        if (!guardOn) worker.removeCallbacks(watchdog)
        main.post { if (revision == coverRevision.get()) cover.hide() }
    }

    private fun safeScreenBounds(width: Int, height: Int): Rect {
        val wm = getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= 30) {
            val insets = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return Rect(insets.left, insets.top, width - insets.right, height - insets.bottom)
        }
        val usable = DisplayMetrics()
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        @Suppress("DEPRECATION")
        display.getMetrics(usable)
        val statusId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusHeight = if (statusId == 0) 0 else resources.getDimensionPixelSize(statusId)
        val navigationWidth = (width - usable.widthPixels).coerceAtLeast(0)
        @Suppress("DEPRECATION")
        val navigationOnLeft = display.rotation == Surface.ROTATION_270
        return Rect(
            if (navigationOnLeft) navigationWidth else 0,
            statusHeight,
            if (navigationOnLeft) width else width - navigationWidth,
            minOf(height, usable.heightPixels),
        )
    }

    // Whole-app covers must include display-cutout areas where the app can draw in landscape.
    // The actual application window still bounds the cover, including in split-screen mode.
    private fun wholeAppScreenBounds(width: Int, height: Int) = Rect(0, 0, width, height)

    private fun screenSize(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    companion object {
        const val HOME_LABEL = "Feed hidden by Detach"
        internal const val WHOLE_APP_LABEL = "App blocked by Detach"

        /** While a cover/panel is up, how often to check the app is still in front. */
        const val WATCHDOG_MS = 120L

        /**
         * The connected service, for the rest of the app (same process) to talk to. Set in
         * onServiceConnected, cleared when Android unbinds or destroys the service.
         */
        @Volatile private var instance: DetachService? = null

        val isRunning: Boolean get() = instance != null

        internal val isXiaomi: Boolean get() = listOf(Build.MANUFACTURER, Build.BRAND).any {
            it.lowercase(java.util.Locale.ROOT) in setOf("xiaomi", "redmi", "poco")
        }

        internal fun promoteStatus(notification: Notification?): Boolean =
            isXiaomi && instance?.updateForegroundStatus(notification) == true

        /**
         * Asks the running service to switch itself off for the set pause time. Call on the
         * main thread, after the user has been confirmed. False if the service isn't running.
         */
        fun pauseForPayments(paymentPackage: String? = null): Boolean {
            val s = instance ?: return false
            return runCatching { s.pauseNow(paymentPackage) }.getOrDefault(false)
        }

        fun refreshSettings() {
            val service = instance ?: return
            service.main.post {
                if (!service.pausing) {
                    service.updateEventFilter()
                    service.refreshBreather()
                }
            }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopProtection()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
        val coverVersion = coverRevision.incrementAndGet()
        val guardVersion = guardRevision.incrementAndGet()
        main.post {
            if (::cover.isInitialized && coverVersion == coverRevision.get()) cover.hide()
            if (::guard.isInitialized && guardVersion == guardRevision.get()) guard.hide()
        }
        coverOn = false
        guardOn = false
    }

    override fun onDestroy() {
        stopProtection()
        // Switched off for some other reason than a pause: the "on" notification goes away.
        // (During a pause this leaves the "paused until…" notification alone.)
        Pause.refreshNotification(this)
        runCatching { unregisterReceiver(inspectReceiver) }
        runCatching { unregisterReceiver(clockReceiver) }
        runCatching { unregisterReceiver(recoveryReceiver) }
        super.onDestroy()
    }
}
