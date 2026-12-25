package xyz.amasuda.ws

import android.app.Activity
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Checks where the browser bar is drawn by default, after picking a position in Settings, and after a restart. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = AccessibilityTest.WIDE)
class BarPositionScreenTest {
    @Test
    fun ifNothingWasChosen_theBarShouldBeBelowThePage() {
        assertEquals(listOf(Row.PAGE, Row.PROGRESS, Row.BAR), rows(launch()))
    }

    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifNothingWasChosenOnAPhone_theBarShouldBeBelowThePage() {
        assertEquals(listOf(Row.PAGE, Row.PROGRESS, Row.BAR), rows(launch()))
    }

    @Test
    fun ifTopIsPickedInSettings_theBarShouldMoveAboveThePageRightAwayAndBeSaved() {
        val activity = launch()
        openSettings(activity)
        option(activity, "Top").performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(Row.BAR, Row.PROGRESS, Row.PAGE), rows(activity))
        assertEquals("TOP", prefs().getString("bar_position", null))
    }

    @Test
    fun ifBottomIsPickedAfterTop_theBarShouldMoveBackBelowThePage() {
        val activity = launch()
        openSettings(activity)
        option(activity, "Top").performClick()
        option(activity, "Bottom").performClick()
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(Row.PAGE, Row.PROGRESS, Row.BAR), rows(activity))
        assertEquals("BOTTOM", prefs().getString("bar_position", null))
    }

    @Test
    fun ifTopWasSaved_theBarShouldStartAboveThePageAndSettingsShouldShowTop() {
        prefs().edit().putString("bar_position", "TOP").commit()
        val activity = launch()
        assertEquals(listOf(Row.BAR, Row.PROGRESS, Row.PAGE), rows(activity))
        openSettings(activity)
        assertTrue(option(activity, "Top").isChecked)
    }

    private enum class Row { BAR, PROGRESS, PAGE }

    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun launch(): Activity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        return activity
    }

    /** The window's rows from top to bottom: the bar holds the address field, the page holds the sidebar. */
    private fun rows(activity: Activity): List<Row> {
        val root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as LinearLayout
        return List(root.childCount) { i ->
            val child = root.getChildAt(i)
            when {
                child.findViewById<View>(R.id.sidebar) != null -> Row.PAGE
                descendants(child).any { it is EditText } -> Row.BAR
                else -> Row.PROGRESS
            }
        }
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private fun option(activity: Activity, label: String): RadioButton =
        descendants(activity.window.decorView).filterIsInstance<RadioButton>().single { it.text == label }

    private fun openSettings(activity: Activity) {
        val down = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_COMMA, 0, KeyEvent.META_CTRL_ON)
        activity.dispatchKeyEvent(down)
        activity.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        ShadowLooper.idleMainLooper()
    }
}
