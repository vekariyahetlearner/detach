package io.github.detach

import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedCoverTest {
    private lateinit var cover: FeedCover
    private var storiesClicks = 0
    private var searchClicks = 0

    @Before fun setup() {
        val service = Robolectric.buildService(DetachService::class.java).create().get()
        cover = FeedCover(service, { storiesClicks++ }, { searchClicks++ })
    }

    @After fun cleanup() {
        cover.hide()
    }

    private fun view(): LinearLayout = FeedCover::class.java.getDeclaredField("view")
        .apply { isAccessible = true }.get(cover) as LinearLayout

    @Test fun `the overlay is opaque and has no animated or out of bounds layout`() {
        val bounds = Rect(100, 200, 500, 1000)
        cover.show(bounds)
        val view = view()
        val layout = view.layoutParams as WindowManager.LayoutParams
        assertTrue(view.isOpaque)
        assertTrue(view.isClickable)
        assertFalse(view.isFocusable)
        assertEquals(PixelFormat.OPAQUE, layout.format)
        assertEquals(1f, layout.alpha)
        assertEquals(0, layout.windowAnimations)
        assertEquals(0, layout.flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        assertEquals(bounds.left, layout.x)
        assertEquals(bounds.top, layout.y)
        assertEquals(bounds.width(), layout.width)
        assertEquals(bounds.height(), layout.height)
    }

    @Test fun `focus countdown updates without replacing the blocking window`() {
        val bounds = Rect(0, 0, 400, 800)
        cover.show(bounds, scene = FeedCover.Scene.FOCUS_OWL, remainingMs = 91_000L)
        val panel = view()
        val content = panel.getChildAt(0) as LinearLayout
        val remaining = content.getChildAt(3) as android.widget.TextView
        assertEquals("Focus · 1:31 remaining", remaining.text.toString())
        assertEquals(View.VISIBLE, remaining.visibility)
        cover.updateRemaining(90_000L)
        assertSame(panel, view())
        assertEquals("Focus · 1:30 remaining", remaining.text.toString())
        cover.show(bounds, scene = FeedCover.Scene.APP)
        assertEquals(View.GONE, remaining.visibility)
        assertEquals(4, FeedCover.focusScenes.map { it.artwork }.distinct().size)
    }

    @Test fun `resizing and relabelling reuse one window without uncovering the app`() {
        cover.show(Rect(0, 200, 500, 1000), "Feed", backToTop = true)
        val original = view()
        cover.show(Rect(0, 150, 500, 1200), "Explore", backToSearch = true)
        assertSame(original, view())
        (original.getChildAt(1) as Button).performClick()
        assertEquals(0, storiesClicks)
        assertEquals(1, searchClicks)
    }

    @Test fun `removing navigation controls also removes their previous action`() {
        cover.show(Rect(0, 200, 500, 1000), backToTop = true)
        val button = view().getChildAt(1) as Button
        cover.show(Rect(0, 200, 500, 1000))
        assertEquals(View.GONE, button.visibility)
        button.performClick()
        assertEquals(0, storiesClicks)
    }

    @Test fun `hiding invalidates callbacks held by an old overlay window`() {
        cover.show(Rect(0, 200, 500, 1000), backToTop = true)
        val button = view().getChildAt(1) as Button
        cover.hide()
        button.performClick()
        assertEquals(0, storiesClicks)
        assertFalse(cover.isShowing)
    }

    @Test fun `invalid widths remove an existing overlay instead of asking for a full width window`() {
        cover.show(Rect(0, 200, 500, 1000))
        cover.show(Rect(500, 200, 500, 1000))
        assertFalse(cover.isShowing)
        cover.show(Rect(500, 200, 499, 1000))
        assertFalse(cover.isShowing)
    }

    @Test fun `Instagram art gives way to controls in short windows and resets for other apps`() {
        val full = Rect(0, 0, 400, 800)
        cover.show(full, "Feed", backToTop = true, scene = FeedCover.Scene.INSTAGRAM)
        val panel = view()
        val content = panel.getChildAt(0) as LinearLayout
        val button = panel.getChildAt(1) as Button
        fun layout(height: Int) {
            panel.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            panel.layout(0, 0, 400, height)
        }
        layout(800)
        assertEquals(View.VISIBLE, content.getChildAt(0).visibility)
        assertEquals(View.VISIBLE, content.getChildAt(1).visibility)
        assertEquals(400, content.getChildAt(2).width)
        cover.show(Rect(0, 0, 400, 140), "Explore", backToSearch = true, scene = FeedCover.Scene.INSTAGRAM)
        layout(140)
        assertEquals(View.GONE, content.getChildAt(0).visibility)
        assertEquals(View.GONE, content.getChildAt(1).visibility)
        assertTrue(button.bottom <= 140 && button.top >= 0)
        button.performClick()
        assertEquals(1, searchClicks)
        cover.show(full, "Feed", scene = FeedCover.Scene.INSTAGRAM)
        layout(800)
        assertEquals(View.VISIBLE, content.getChildAt(0).visibility)
        cover.show(full, "Feed")
        layout(800)
        assertSame(panel, view())
        val art = content.getChildAt(0) as android.widget.ImageView
        val heading = content.getChildAt(1) as android.widget.TextView
        assertEquals(View.VISIBLE, art.visibility)
        assertEquals("Bear with me.", heading.text.toString())
        val bear = art.drawable
        cover.show(full, "Feed", scene = FeedCover.Scene.SHORTS)
        layout(800)
        assertSame(panel, view())
        assertEquals("Intermission.", heading.text.toString())
        assertTrue(art.drawable != null && art.drawable !== bear)
    }

    @Test fun `click confirmation includes the current target identity and geometry`() {
        val first = Screen(Targets.YOUTUBE).node(id = "home_tab", desc = "Home", l = 0, t = 2500, r = 300, b = 2600)
            .snap().visibleId("home_tab")!!
        val changed = Screen(Targets.YOUTUBE).node(id = "other_tab", desc = "Home", l = 0, t = 2500, r = 300, b = 2600)
            .snap().visibleId("other_tab")!!
        val moved = Screen(Targets.YOUTUBE).node(id = "home_tab", desc = "Home", l = 300, t = 2500, r = 600, b = 2600)
            .snap().visibleId("home_tab")!!
        val action = Action.Click(first, "Shorts")
        assertTrue(action.sameKind(Action.Click(first, "Shorts")))
        assertFalse(action.sameKind(Action.Click(changed, "Shorts")))
        assertFalse(action.sameKind(Action.Click(moved, "Shorts")))
    }

    @Test fun `cover uses the shared palette and accessible navigation targets`() {
        cover.show(Rect(0, 200, 500, 1000), backToTop = true)
        val panel = view()
        val ui = Ui(panel.context)
        assertEquals(ui.bg, (panel.background as android.graphics.drawable.ColorDrawable).color)
        val button = panel.getChildAt(1) as Button
        assertEquals("Back to stories", button.text.toString())
        assertTrue(button.minimumHeight >= ui.dp(48))
        assertEquals(1f, panel.alpha)
    }
}
