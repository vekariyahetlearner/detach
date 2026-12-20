package io.github.detach

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * An opaque, touch-blocking panel for whole apps, Instagram content and YouTube Shorts.
 * Must only be used from the main thread.
 */
class FeedCover(
    private val service: AccessibilityService,
    private val onBackToStories: () -> Unit,
    private val onBackToSearch: () -> Unit,
) {

    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var shown: Rect? = null
    private var shownLabel: String? = null
    private var labelView: TextView? = null
    private var headingView: TextView? = null
    private var artView: ImageView? = null
    private var remainingView: TextView? = null
    private var backButton: Button? = null
    private var buttonAction: (() -> Unit)? = null
    enum class Scene(val artwork: Int, val heading: String) {
        APP(R.drawable.overlay_roadblock, "Bear with me."),
        INSTAGRAM(R.drawable.ig_catnap, "Time to paws."),
        SHORTS(R.drawable.overlay_intermission, "Intermission."),
        FOCUS_BEAR(R.drawable.overlay_roadblock, "Bear with me."),
        FOCUS_CAT(R.drawable.ig_catnap, "Time to paws."),
        FOCUS_BIRD(R.drawable.overlay_intermission, "Intermission."),
        FOCUS_OWL(R.drawable.overlay_guard, "Stay with your focus."),
    }

    companion object {
        val focusScenes = listOf(Scene.FOCUS_BEAR, Scene.FOCUS_CAT, Scene.FOCUS_BIRD, Scene.FOCUS_OWL)
    }

    private var shownScene: Scene? = null
    private var shownButtonLabel: String? = null

    val isShowing get() = view != null

    fun show(
        r: Rect,
        label: String = "Hidden by Detach",
        backToTop: Boolean = false,
        backToSearch: Boolean = false,
        scene: Scene = Scene.APP,
        remainingMs: Long? = null,
    ) {
        if (r.height() < 40 || r.width() <= 0) { hide(); return }
        val button = when {
            backToSearch -> "Back to search" to onBackToSearch
            backToTop -> "Back to stories" to onBackToStories
            else -> null
        }
        buttonAction = button?.second
        backButton?.text = button?.first.orEmpty()
        backButton?.visibility = if (button == null) View.GONE else View.VISIBLE
        updateRemaining(remainingMs)
        if (r == shown && label == shownLabel && button?.first == shownButtonLabel && shownScene == scene) return
        val lp = (view?.layoutParams as? WindowManager.LayoutParams) ?: WindowManager.LayoutParams(
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Detach feed cover"
            windowAnimations = 0
            alpha = 1f
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
        lp.x = r.left; lp.y = r.top; lp.width = r.width(); lp.height = r.height()
        val v = view ?: build()
        updateRemaining(remainingMs)
        if (scene != shownScene) {
            headingView?.text = scene.heading
            artView?.setImageResource(scene.artwork)
        }
        labelView?.text = label
        if (view == null) {
            backButton?.text = button?.first.orEmpty()
            backButton?.visibility = if (button == null) View.GONE else View.VISIBLE
            if (runCatching { wm.addView(v, lp) }.isFailure) return
            view = v
        } else {
            // Same window, new text/size: no gap where content could flash through
            v.requestLayout()
            if (runCatching { wm.updateViewLayout(v, lp) }.isFailure) { hide(); return }
        }
        shownScene = scene
        shown = Rect(r)
        shownLabel = label
        shownButtonLabel = button?.first
    }

    fun updateRemaining(milliseconds: Long?) {
        remainingView?.apply {
            text = milliseconds?.let { "Focus · ${FocusSession.remainingLabel(it)}" }.orEmpty()
            visibility = if (milliseconds != null && milliseconds > 0L) View.VISIBLE else View.GONE
        }
    }

    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        shown = null
        shownLabel = null
        shownButtonLabel = null
        buttonAction = null
        labelView = null
        headingView = null
        artView = null
        remainingView = null
        shownScene = null
        backButton = null
    }

    private fun build(): View {
        val ui = Ui(service)
        val art = ImageView(service).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            scaleType = ImageView.ScaleType.FIT_CENTER
            artView = this
        }
        val heading = ui.display("", 34f).apply {
            headingView = this
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(6))
        }
        val message = ui.text("", 15f, ui.sub).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(ui.dp(24), 0, ui.dp(24), ui.dp(12))
            labelView = this
        }
        val remaining = ui.text("", 18f, strong = true).apply {
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(14))
            visibility = View.GONE
            remainingView = this
        }
        val content = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(art, LinearLayout.LayoutParams(ui.dp(320), ui.dp(246)))
            addView(heading, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(message, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(remaining, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        return object : LinearLayout(service) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // Reserve space for real text and actions first, even with large fonts or split screen.
                val width = MeasureSpec.getSize(widthMeasureSpec)
                val height = MeasureSpec.getSize(heightMeasureSpec)
                val wrap = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                val limit = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST)
                message.measure(widthMeasureSpec, wrap)
                if (remaining.visibility == VISIBLE) remaining.measure(widthMeasureSpec, wrap)
                val button = getChildAt(1)
                var room = height - message.measuredHeight -
                    (if (remaining.visibility == VISIBLE) remaining.measuredHeight else 0) - ui.dp(24)
                if (button.visibility == VISIBLE) {
                    button.measure(limit, wrap)
                    room -= button.measuredHeight
                }
                heading.measure(widthMeasureSpec, wrap)
                val artWidth = minOf(ui.dp(320), width - ui.dp(32), (room - heading.measuredHeight) * 320 / 246)
                val decorate = artWidth >= ui.dp(146)
                art.visibility = if (decorate) VISIBLE else GONE
                heading.visibility = art.visibility
                if (decorate) {
                    art.layoutParams.width = artWidth
                    art.layoutParams.height = artWidth * 246 / 320
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(ui.bg)
            isClickable = true // swallow every touch on the feed area
            isFocusable = false
            addView(content, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(ui.secondary("") { buttonAction?.invoke() }.apply {
                backButton = this
            })
        }
    }

}
