package io.github.detach

import android.app.Activity
import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
class BreatherControlsTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun reset() = BreatherTestSupport.reset()

    @Test fun `unblock button sits above expandable settings and secondary controls`() {
        val activity = build()
        val start = button(activity, "Unblock feeds briefly")
        val disclosure = activity.window.decorView.findViewWithTag<View>("breather-options")
        disclosure.performClick()
        val daily = buttonPrefix(activity, "Daily allowance")
        val cooldown = button(activity, "15-min wait: Off")
        val history = button(activity, "Today’s log")
        val controls = start.parent as LinearLayout
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, start.layoutParams.width)
        assertEquals(LinearLayout.VERTICAL, controls.orientation)
        assertTrue(controls.indexOfChild(start) < controls.indexOfChild(disclosure))
        assertTrue(cooldown.parent === history.parent)
        assertEquals(LinearLayout.HORIZONTAL, (cooldown.parent as LinearLayout).orientation)
        assertTrue(listOf(start, daily, cooldown, history).all { it.minimumHeight >= Ui(context).dp(48) })
    }

    @Test fun `daily allowance editor clearly applies tomorrow and locks after saving`() {
        val activity = build()
        activity.window.decorView.findViewWithTag<View>("breather-options").performClick()
        buttonPrefix(activity, "Daily allowance").performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("Daily allowance", shadowOf(dialog).title.toString())
        val text = views(dialog.window!!.decorView).filterIsInstance<TextView>().joinToString(" ") { it.text }
        assertTrue(text.contains("Today’s budget cannot be increased"))
        val picker = views(dialog.window!!.decorView).filterIsInstance<NumberPicker>().single()
        picker.value = 45
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(45, BreatherBudget.status(context)!!.nextLimit)
        activity.window.decorView.findViewWithTag<View>("breather-options").performClick()
        assertFalse(buttonPrefix(activity, "Daily allowance").isEnabled)
    }

    @Test fun `breather picker cannot exceed remaining allowance`() {
        assertTrue(BreatherBudget.charge(context, 25))
        Lock(context).set(BreatherTestSupport.PASSWORD)
        val activity = build()
        button(activity, "Unblock feeds briefly").performClick()
        val picker = views(ShadowAlertDialog.getLatestAlertDialog().window!!.decorView).filterIsInstance<NumberPicker>().single()
        assertEquals(5, picker.maxValue)
    }

    @Test fun `card explains scope and cooldown lock after today's first feed pass`() {
        val before = build()
        val initialText = views(before.window.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
        assertTrue(initialText.contains("blocked apps stay locked"))
        assertTrue(initialText.contains("Daily limit changes apply tomorrow at midnight"))

        assertTrue(BreatherBudget.charge(context, 5))
        val after = build()
        after.window.decorView.findViewWithTag<View>("breather-options").performClick()
        val lockedText = views(after.window.decorView).filterIsInstance<TextView>().joinToString("\n") { it.text }
        assertFalse(button(after, "15-min wait: Off").isEnabled)
        assertTrue(lockedText.contains("Wait setting locked after today’s first feed pass"))
    }

    private fun build(): Activity = BreatherTestSupport.activity().also { activity ->
        activity.setContentView(BreatherControls.build(activity) {})
    }
    private fun button(activity: Activity, text: String) = views(activity.window.decorView).filterIsInstance<Button>().single { it.text == text }
    private fun buttonPrefix(activity: Activity, prefix: String) = views(activity.window.decorView).filterIsInstance<Button>().single { it.text.startsWith(prefix) }
    private fun views(root: View): List<View> = listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
}
