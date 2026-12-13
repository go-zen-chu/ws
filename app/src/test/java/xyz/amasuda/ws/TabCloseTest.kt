package xyz.amasuda.ws

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Tab rows close by × on wide windows, by swiping on phones, and by a screen reader action everywhere. */
@RunWith(RobolectricTestRunner::class)
class TabCloseTest {
    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifThePhoneShowsTheTabList_itsRowsShouldHaveNoCloseButton() {
        val activity = launch(compact = true)
        assertNotNull(viewDescribedAs(activity, "Tab 1"))
        assertNull(viewDescribedAs(activity, "Close Tab 1"))
    }

    @Test
    @Config(qualifiers = AccessibilityTest.WIDE)
    fun ifAWideWindowShowsTheTabList_itsRowsShouldHaveACloseButton() {
        val activity = launch(compact = false)
        assertNotNull(viewDescribedAs(activity, "Close Tab 1"))
    }

    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifAScreenReaderRunsCloseTabOnARow_itShouldCloseThatTab() {
        val activity = launch(compact = true)
        val row = viewDescribedAs(activity, "Tab 1")!!
        val info = AccessibilityNodeInfo.obtain().also { row.onInitializeAccessibilityNodeInfo(it) }
        assertTrue(info.actionList.any { it.id == R.id.action_close_tab && it.label == "Close tab" })

        assertTrue(row.performAccessibilityAction(R.id.action_close_tab, null))
        ShadowLooper.idleMainLooper()

        assertNull(viewDescribedAs(activity, "Tab 1"))
        assertEquals(2, SessionStore(RuntimeEnvironment.getApplication()).loadCurrent()?.tabs?.size)
    }

    private fun launch(compact: Boolean): Activity {
        val app = RuntimeEnvironment.getApplication()
        SessionStore(app).saveCurrent(Session(null, List(3) { TabState("https://example$it.com", "Tab $it") }, 0, 0))
        if (compact) app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean("sidebar_visible_compact", true).commit()
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { ShadowLooper.idleMainLooper() }
    }

    private fun viewDescribedAs(activity: Activity, description: String): View? {
        fun find(view: View): View? {
            if (view.contentDescription?.toString() == description) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        return find(activity.window.decorView)
    }
}
