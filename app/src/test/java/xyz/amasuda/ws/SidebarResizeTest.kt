package xyz.amasuda.ws

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Drags that start around the sidebar's edge, on top of tab rows, should resize the sidebar. */
@RunWith(RobolectricTestRunner::class)
class SidebarResizeTest {
    @Test
    @Config(qualifiers = AccessibilityTest.WIDE)
    fun ifADragStartsOnEitherSideOfTheEdgeOnAWideWindow_itShouldResizeTheSidebar() {
        val activity = launch(compact = false)
        for (offsetDp in listOf(-10, -4, 0, 2, 6)) {
            assertEquals("drag starting ${offsetDp}dp from the edge", DRAG_DP + SidebarWidth.DEFAULT_DP, dragFromEdge(activity, offsetDp))
        }
    }

    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifADragStartsOnEitherSideOfTheEdgeOnAPhone_itShouldResizeTheDrawer() {
        val activity = launch(compact = true)
        for (offsetDp in listOf(-10, 0, 10, 20)) {
            assertEquals("drag starting ${offsetDp}dp from the edge", DRAG_DP + SidebarWidth.DEFAULT_DP, dragFromEdge(activity, offsetDp))
        }
    }

    @Test
    @Config(qualifiers = AccessibilityTest.WIDE)
    fun ifADragStartsWellInsideTheSidebar_itShouldNotResizeIt() {
        val activity = launch(compact = false)
        assertEquals(SidebarWidth.DEFAULT_DP, dragFromEdge(activity, -40))
    }

    private fun prefs() = RuntimeEnvironment.getApplication().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun launch(compact: Boolean): Activity {
        SessionStore(RuntimeEnvironment.getApplication()).saveCurrent(
            Session(null, List(8) { TabState("https://example$it.com", "Tab $it") }, 0, 0),
        )
        if (compact) prefs().edit().putBoolean("sidebar_visible_compact", true).commit()
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { ShadowLooper.idleMainLooper() }
    }

    /** Drags horizontally by [DRAG_DP] from [offsetDp] past the sidebar's edge, halfway down, and returns the stored width. */
    private fun dragFromEdge(activity: Activity, offsetDp: Int): Int {
        prefs().edit().putInt("sidebar_width", SidebarWidth.DEFAULT_DP).commit()
        activity.recreate()
        ShadowLooper.idleMainLooper()
        val density = activity.resources.displayMetrics.density
        val sidebar = activity.findViewById<View>(R.id.sidebar)
        val location = IntArray(2).also { sidebar.getLocationInWindow(it) }
        val x = location[0] + sidebar.width + offsetDp * density
        val y = (location[1] + sidebar.height / 2).toFloat()
        val time = SystemClock.uptimeMillis()
        fun send(action: Int, dx: Float) =
            MotionEvent.obtain(time, time, action, x + dx, y, 0).also { activity.window.decorView.dispatchTouchEvent(it) }.recycle()
        send(MotionEvent.ACTION_DOWN, 0f)
        repeat(STEPS) { send(MotionEvent.ACTION_MOVE, (it + 1) * DRAG_DP * density / STEPS) }
        send(MotionEvent.ACTION_UP, DRAG_DP * density)
        ShadowLooper.idleMainLooper()
        return prefs().getInt("sidebar_width", -1)
    }

    private companion object {
        const val DRAG_DP = 40
        const val STEPS = 8
    }
}
