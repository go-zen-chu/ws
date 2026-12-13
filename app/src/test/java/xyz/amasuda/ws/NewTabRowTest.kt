package xyz.amasuda.ws

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The "New tab" row at the end of the vertical tab list. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = AccessibilityTest.WIDE)
class NewTabRowTest {
    @Test
    fun ifTheTabListIsShown_itShouldEndWithANewTabRowBelowTheLastTab() {
        val activity = launch(TabDisplay.ICON_AND_TITLE)
        val row = described(activity, ROW)
        val lastTab = described(activity, "Tab 2")
        assertNotNull(row)
        assertTrue(top(row!!) >= top(lastTab!!) + lastTab.height)
    }

    @Test
    fun ifTheNewTabRowIsTapped_itShouldOpenANewTabAtTheEnd() {
        val activity = launch(TabDisplay.ICON_AND_TITLE)
        described(activity, ROW)!!.performClick()
        ShadowLooper.idleMainLooper()
        val saved = SessionStore(RuntimeEnvironment.getApplication()).loadCurrent()!!
        assertEquals(4, saved.tabs.size)
        assertEquals("", saved.tabs.last().url)
        assertEquals(3, saved.activeIndex)
    }

    @Test
    fun ifTheNewTabRowIsLongPressed_itShouldNotStartADrag() {
        val row = described(launch(TabDisplay.ICON_AND_TITLE), ROW)!!
        assertFalse(row.isLongClickable)
    }

    @Test
    fun ifTheTabListIsShown_itsHeaderShouldHaveNoNewTabButton() {
        val activity = launch(TabDisplay.ICON_AND_TITLE)
        fun count(view: View): Int = (if (view.contentDescription?.toString() == ROW) 1 else 0) +
            (if (view is ViewGroup) (0 until view.childCount).sumOf { count(view.getChildAt(it)) } else 0)
        assertEquals(1, count(activity.window.decorView))
    }

    @Test
    fun ifTabsShowAsAnIconRail_theNewTabRowShouldStillBeThere() {
        assertNotNull(described(launch(TabDisplay.ICON), ROW))
    }

    private fun launch(display: TabDisplay): Activity {
        SessionStore(RuntimeEnvironment.getApplication()).saveCurrent(
            Session(null, List(3) { TabState("https://example$it.com", "Tab $it") }, 0, 0, tabDisplay = display),
        )
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { ShadowLooper.idleMainLooper() }
    }

    private fun top(view: View) = IntArray(2).also { view.getLocationInWindow(it) }[1]

    private fun described(activity: Activity, description: String): View? {
        fun find(view: View): View? {
            if (view.contentDescription?.toString() == description) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        return find(activity.window.decorView)
    }

    private companion object {
        const val ROW = "New tab (Ctrl+T)"
    }
}
