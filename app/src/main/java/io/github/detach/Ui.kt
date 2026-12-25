package io.github.detach

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.provider.Settings
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView

/**
 * Core visual system: neutral surface hierarchy, strict 4dp spacing rhythm,
 * nested corners (16dp cards -> 10dp controls), and Figtree typography.
 */
@Suppress("DEPRECATION")
class Ui(private val context: Context) {
    val bg = context.getColor(R.color.window)
    val fg = context.getColor(R.color.ink)
    val sub = context.getColor(R.color.secondary_ink)
    val line = context.getColor(R.color.hairline)
    val cardBorder = context.getColor(R.color.card_border)
    val surface = context.getColor(R.color.surface)
    val accent = context.getColor(R.color.accent)
    val onAccent = context.getColor(R.color.on_accent)
    val accentSurface = context.getColor(R.color.accent_surface)
    val primaryFill = context.getColor(R.color.primary_fill)
    val onPrimaryFill = context.getColor(R.color.on_primary_fill)
    val fieldSurface = context.getColor(R.color.field_surface)
    val disabledInk = context.getColor(R.color.disabled_ink)
    val disabledSurface = context.getColor(R.color.disabled_surface)
    val controlOutline = context.getColor(R.color.control_outline)
    val caution = context.getColor(R.color.caution)
    val error = context.getColor(R.color.error)
    val yellow = context.getColor(R.color.sunshine)
    val sunshine = yellow
    val mint = context.getColor(R.color.mint)
    val peach = context.getColor(R.color.peach)
    val sky = context.getColor(R.color.sky)
    val coral = context.getColor(R.color.coral)

    private fun face(weight: Int): Typeface = Typeface.Builder(context.assets, "figtree.ttf")
        .setFontVariationSettings("'wght' $weight").setWeight(weight).build()
        ?: Typeface.create(Typeface.DEFAULT, weight, false)

    val regular = face(400)
    val medium = face(520)
    private val displayFace = face(600)

    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun colors(enabled: Int, disabled: Int = disabledInk) = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(disabled, enabled),
    )

    fun text(label: CharSequence, size: Float = 15f, color: Int = fg, strong: Boolean = false) = TextView(context).apply {
        text = label
        textSize = size
        setTextColor(colors(color))
        typeface = if (strong) medium else regular
        letterSpacing = 0f
        includeFontPadding = true
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    fun note(label: CharSequence) = text(label, 13.5f, sub)

    fun meta(label: CharSequence) = text(label, 12.5f, sub).apply {
        fontFeatureSettings = "tnum"
    }

    fun display(label: CharSequence, size: Float = 28f, color: Int = fg) = text(label, size, color, true).apply {
        typeface = displayFace
        letterSpacing = if (size >= 28f) -0.02f else 0f
        includeFontPadding = false
    }

    fun sectionHeader(label: String) = text(label, 13.5f, sub, strong = true).apply {
        isAccessibilityHeading = true
        setPadding(dp(4), dp(4), dp(4), dp(8))
    }

    fun shape(
        fill: Int = surface,
        stroke: Int? = null,
        radius: Int = 10,
        strokeWidthDp: Int = 1,
    ) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(strokeWidthDp).coerceAtLeast(1), stroke)
    }

    fun ripple(
        fill: Int = Color.TRANSPARENT,
        stroke: Int? = null,
        highlight: Int = context.getColor(R.color.press),
        radius: Int = 10,
        strokeWidthDp: Int = 1,
    ) = RippleDrawable(
        ColorStateList.valueOf(highlight),
        shape(fill, stroke, radius, strokeWidthDp),
        shape(Color.WHITE, radius = radius),
    )

    fun raised(fill: Int, radius: Int = 16, outline: Int = cardBorder) =
        shape(fill, outline, radius, strokeWidthDp = 1)

    fun card(padding: Int = 16, fill: Int = surface, outline: Int = cardBorder) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = raised(fill, 16, outline)
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    }

    fun hero(content: View): View = card(0, surface, outline = cardBorder).apply {
        addView(content)
    }

    fun pill(label: CharSequence, textColor: Int = sub, fillColor: Int = fieldSurface, strokeColor: Int? = null) =
        TextView(context).apply {
            text = label
            textSize = 12f
            typeface = medium
            fontFeatureSettings = "tnum"
            setTextColor(colors(textColor))
            background = shape(fillColor, strokeColor, radius = 6)
            setPaddingRelative(dp(8), dp(4), dp(8), dp(4))
            includeFontPadding = false
            gravity = Gravity.CENTER
            maxLines = 1
        }

    fun statusDot(label: CharSequence, dotColor: Int, textColor: Int = sub) =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(8), dp(4), dp(4), dp(4))
            addView(View(context).apply {
                background = shape(dotColor, radius = 999)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
            addView(text(label, 13f, textColor, strong = true).apply {
                fontFeatureSettings = "tnum"
                includeFontPadding = false
                maxLines = 1
            })
        }

    fun meter(fill: Int = accent, track: Int = fieldSurface) = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = false
        max = 1000
        progressDrawable = LayerDrawable(arrayOf(
            shape(track, null, 4),
            ClipDrawable(shape(fill, null, 4), Gravity.START, ClipDrawable.HORIZONTAL),
        )).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        minimumHeight = dp(8)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
    }

    private fun button(label: String, action: () -> Unit) = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
        text = label
        textSize = 14.5f
        typeface = medium
        letterSpacing = 0f
        isAllCaps = false
        isSingleLine = false
        includeFontPadding = true
        gravity = Gravity.CENTER
        minHeight = dp(48)
        minimumHeight = dp(48)
        minWidth = dp(48)
        minimumWidth = dp(48)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        stateListAnimator = null
        backgroundTintList = null
        setOnClickListener { action() }
    }

    fun primary(label: String, action: () -> Unit) = button(label, action).apply { asPrimary(this) }

    fun secondary(label: String, action: () -> Unit) = button(label, action).apply { asSecondary(this) }

    fun quiet(label: String, action: () -> Unit) = button(label, action).apply { asQuiet(this) }

    fun chip(label: String, selected: Boolean = false, action: () -> Unit) = button(label, action).apply {
        resetChrome(this)
        textSize = 13.5f
        fontFeatureSettings = "tnum"
        isSelected = selected
        minHeight = dp(44)
        minimumHeight = dp(44)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setTextColor(ColorStateList(
            arrayOf(
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf(android.R.attr.state_selected),
                intArrayOf(),
            ),
            intArrayOf(disabledInk, fg, sub),
        ))
        background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), shape(disabledSurface, null, 8))
            addState(intArrayOf(android.R.attr.state_selected), ripple(surface, cardBorder, radius = 8, strokeWidthDp = 1))
            addState(intArrayOf(), ripple(Color.TRANSPARENT, null, radius = 8))
        }
    }

    /**
     * Reusable segmented control bar (e.g. duration presets or light/dark theme selector).
     */
    fun segmented(
        options: List<Pair<String, Boolean>>,
        stacked: Boolean = false,
        weights: List<Float>? = null,
        onSelect: (Int) -> Unit,
    ) = LinearLayout(context).apply {
        orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        background = shape(fieldSurface, radius = 12)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        options.forEachIndexed { index, (label, selected) ->
            val btn = chip(label, selected) { onSelect(index) }
            val w = weights?.getOrNull(index) ?: 1f
            val lp = if (stacked) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (index > 0) topMargin = dp(4)
                }
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w).apply {
                    if (index > 0) marginStart = dp(4)
                }
            }
            addView(btn, lp)
        }
    }

    /**
     * Button looks are applied as complete fill + label pairs so OEM/dynamic-color themes
     * never render unreadable native chrome.
     */
    private fun asPrimary(button: Button) = button.apply {
        resetChrome(this)
        setTextColor(colors(onPrimaryFill))
        background = buttonBackground(
            fill = primaryFill,
            stroke = null,
            disabledFill = disabledSurface,
            focusStroke = accent,
            highlight = context.getColor(R.color.primary_press),
        )
    }

    private fun asSecondary(button: Button) = button.apply {
        resetChrome(this)
        setTextColor(colors(fg))
        background = buttonBackground(
            fill = fieldSurface,
            stroke = cardBorder,
            disabledFill = disabledSurface,
            focusStroke = accent,
        )
    }

    private fun asQuiet(button: Button) = button.apply {
        resetChrome(this)
        setTextColor(colors(accent))
        background = buttonBackground()
    }

    private fun resetChrome(button: Button) = button.apply {
        backgroundTintList = null
        stateListAnimator = null
        elevation = 0f
        translationZ = 0f
        typeface = medium
        letterSpacing = 0f
        isAllCaps = false
    }

    private fun buttonBackground(
        fill: Int = Color.TRANSPARENT,
        stroke: Int? = null,
        disabledFill: Int = Color.TRANSPARENT,
        focusStroke: Int = accent,
        highlight: Int = context.getColor(R.color.press),
    ) = StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled), shape(disabledFill, stroke, 10))
        fun feedback(border: Int?) = ripple(fill, border, highlight, radius = 10)
        addState(intArrayOf(android.R.attr.state_focused), feedback(focusStroke))
        addState(intArrayOf(), feedback(stroke))
    }

    fun toggle(checked: Boolean, label: String) = Switch(context).apply {
        isChecked = checked
        contentDescription = label
        minHeight = dp(48)
        minimumHeight = dp(48)
        minimumWidth = dp(56)
        setPaddingRelative(dp(8), 0, 0, 0)
        splitTrack = false
        trackDrawable = LayerDrawable(arrayOf(shape(Color.WHITE, radius = 14).apply {
            setSize(-1, dp(28))
        })).apply {
            setLayerInsetRelative(0, dp(2), 0, dp(2), 0)
            setLayerGravity(0, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
        }
        thumbDrawable = LayerDrawable(arrayOf(shape(Color.WHITE, radius = 999).apply {
            setSize(dp(20), dp(20))
        })).apply {
            setLayerInsetRelative(0, dp(4), dp(4), dp(4), dp(4))
        }
        val checkedState = intArrayOf(android.R.attr.state_checked)
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_enabled),
            checkedState,
            intArrayOf(),
        )
        trackTintList = ColorStateList(
            states,
            intArrayOf(context.getColor(R.color.disabled_checked_track), disabledSurface, accent, controlOutline),
        )
        thumbTintList = ColorStateList(
            states,
            intArrayOf(context.getColor(R.color.disabled_checked_thumb), disabledInk, onAccent, bg),
        )
    }

    fun focusDial(progressFraction: Float, centerText: String, captionText: String, active: Boolean) = LinearLayout(context).apply {
        val diameter = dp(164)
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(diameter, diameter).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = if (active) "$centerText $captionText" else "$centerText selected"

        val ringTrack = cardBorder
        val ringArc = if (active) accent else sub
        val trackStroke = dp(4).toFloat()
        val arcStroke = dp(5).toFloat()
        val inset = dp(6).toFloat()
        background = object : Drawable() {
            private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = trackStroke
                color = ringTrack
            }
            private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = arcStroke
                strokeCap = Paint.Cap.ROUND
                color = ringArc
            }
            private val rect = RectF()

            override fun draw(canvas: Canvas) {
                rect.set(
                    bounds.left + inset,
                    bounds.top + inset,
                    bounds.right - inset,
                    bounds.bottom - inset,
                )
                canvas.drawArc(rect, 0f, 360f, false, trackPaint)
                val sweep = (progressFraction.coerceIn(0.02f, 1f)) * 360f
                canvas.drawArc(rect, -90f, sweep, false, arcPaint)
            }

            override fun setAlpha(alpha: Int) {
                trackPaint.alpha = alpha
                arcPaint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                trackPaint.colorFilter = colorFilter
                arcPaint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity() = PixelFormat.TRANSLUCENT
        }

        addView(display(centerText, if (centerText.length > 7) 19f else 28f, fg).apply {
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
            maxLines = 1
        })
        addView(space(4))
        addView(meta(captionText).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        })
    }

    fun illustration(resource: Int, width: Int) = ImageView(context).apply {
        setImageResource(resource)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(width), dp(width * 246 / 320))
    }

    fun icon(resource: Int, size: Int = 20, tint: Int = sub) = ImageView(context).apply {
        setImageResource(resource)
        imageTintList = colors(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    fun hairline() = View(context).apply {
        setBackgroundColor(line)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1))
    }

    fun space(height: Int) = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    fun disclosure(label: String, expanded: Boolean, action: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        background = ripple(radius = 10)
        isClickable = true
        isFocusable = true
        addView(text(label, 14.5f, accent, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(icon(R.drawable.ic_chevron, 18, accent).apply { rotation = if (expanded) 180f else 0f })
        isSelected = expanded
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                info.addAction(if (host.isSelected) AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE else AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_EXPAND) return !host.isSelected && host.performClick()
                if (action == AccessibilityNodeInfo.ACTION_COLLAPSE) return host.isSelected && host.performClick()
                return super.performAccessibilityAction(host, action, args)
            }
        }
        if (Build.VERSION.SDK_INT >= 30) stateDescription = if (expanded) "Expanded" else "Collapsed"
        setOnClickListener { action() }
    }

    fun updateDisclosure(header: ViewGroup, expanded: Boolean) {
        header.isSelected = expanded
        if (Build.VERSION.SDK_INT >= 30) header.stateDescription = if (expanded) "Expanded" else "Collapsed"
        val chevron = header.getChildAt(1)
        chevron.animate().cancel()
        if (Motion.enabled(context)) chevron.animate().rotation(if (expanded) 180f else 0f).setDuration(180).setStartDelay(0).start()
        else chevron.rotation = if (expanded) 180f else 0f
    }

    fun panel() = shape(surface, cardBorder, 20)

    fun style(field: EditText) = field.apply {
        setTextColor(colors(fg))
        setHintTextColor(colors(sub))
        textSize = 15f
        typeface = regular
        minimumHeight = dp(48)
        backgroundTintList = ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(disabledInk, accent, controlOutline),
        )
        setPaddingRelative(dp(8), dp(12), dp(8), dp(12))
    }

    fun styleInputBox(field: EditText) = field.apply {
        style(this)
        backgroundTintList = null
        background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), shape(disabledSurface, null, 10))
            addState(intArrayOf(android.R.attr.state_focused), shape(fieldSurface, accent, 10, strokeWidthDp = 2))
            addState(intArrayOf(), shape(fieldSurface, cardBorder, 10, strokeWidthDp = 1))
        }
        setPaddingRelative(dp(12), dp(12), dp(12), dp(12))
    }

    fun style(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(panel())
        for (which in intArrayOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
            dialog.getButton(which)?.apply {
                if (which == AlertDialog.BUTTON_POSITIVE) asPrimary(this) else asQuiet(this)
                isSingleLine = false
                includeFontPadding = true
                minimumHeight = dp(48)
                setPaddingRelative(dp(16), dp(8), dp(16), dp(8))
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { positive ->
            (positive.layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart = dp(8)
            (positive.parent as? ViewGroup)?.setPaddingRelative(dp(16), dp(8), dp(16), dp(16))
        }
        dialog.findViewById<TextView>(android.R.id.message)?.apply {
            setTextColor(sub)
            textSize = 14f
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        val titleId = context.resources.getIdentifier("alertTitle", "id", "android")
        dialog.findViewById<TextView>(titleId)?.apply {
            setTextColor(fg)
            typeface = displayFace
            textSize = 19f
            isSingleLine = false
            maxLines = Int.MAX_VALUE
        }
        dialog.window?.let { window ->
            systemBars(window)
            window.setSoftInputMode(window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv() or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        if (context.resources.configuration.screenWidthDp < 360 || context.resources.configuration.fontScale >= 1.3f) {
            val buttons = listOf(AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_POSITIVE)
                .mapNotNull { dialog.getButton(it) }
            (buttons.firstOrNull()?.parent as? LinearLayout)?.apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                for (index in 0 until childCount) {
                    if (getChildAt(index) !is Button) getChildAt(index).visibility = View.GONE
                }
                buttons.forEachIndexed { index, button ->
                    button.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { if (index > 0) topMargin = dp(8) }
                }
            }
        }
    }

    fun systemBars(window: Window) {
        val decor = window.decorView
        val light = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = true
        if (Build.VERSION.SDK_INT >= 30) {
            val appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.apply {
                show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                setSystemBarsAppearance(if (light) appearance else 0, appearance)
            }
        } else {
            val appearance = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val hidden = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            decor.systemUiVisibility = decor.systemUiVisibility and (hidden or appearance).inv() or
                (if (light) appearance else 0)
        }
    }

    fun dialogPage(activity: Activity, content: View) {
        activity.window.setBackgroundDrawable(panel())
        systemBars(activity.window)
        val viewport = object : FrameLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = (dp(resources.configuration.screenHeightDp) - dp(48)).coerceAtLeast(1)
                val height = if (View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.UNSPECIFIED) available
                else minOf(available, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
            }
        }.apply {
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        activity.setContentView(viewport)
        val available = dp(context.resources.configuration.screenWidthDp).coerceAtLeast(1)
        activity.window.setLayout(minOf((available - dp(32)).coerceAtLeast(1), dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT)
        activity.window.setSoftInputMode(activity.window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv() or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        Motion.enter(content)
    }
}

object Motion {
    private val easing = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    fun enabled(context: Context): Boolean = ValueAnimator.areAnimatorsEnabled() &&
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

    fun enter(view: View, delay: Long = 0) {
        view.animate().cancel()
        view.alpha = 1f
        view.translationY = 0f
        if (!enabled(view.context)) return
        view.alpha = 0f
        view.translationY = 8 * view.resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay.coerceIn(0, 120))
            .setDuration(240).setInterpolator(easing).start()
    }

    fun section(container: ViewGroup) {
        TransitionManager.endTransitions(container)
        if (enabled(container.context)) {
            TransitionManager.beginDelayedTransition(container, TransitionSet().apply {
                ordering = TransitionSet.ORDERING_TOGETHER
                addTransition(ChangeBounds())
                addTransition(Fade())
                duration = 180
                interpolator = easing
            })
        }
    }

    fun emphasis(view: View, usable: Boolean) {
        view.animate().cancel()
        view.isEnabled = usable
        view.alpha = 1f
    }
}
