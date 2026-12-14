package xyz.amasuda.ws

import android.app.Activity
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Opens the app's own pages the way a user does and checks which tabs end up open (as the saved session shows). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = AccessibilityTest.WIDE)
class InternalPagesScreenTest {
    @Test
    fun ifHomeIsShown_ctrlHShouldOpenHistoryInTheHomeTab() {
        val activity = launch(Session(null, listOf(TabState("https://github.com", "GitHub"), TabState("", "")), 1, 0))
        press(activity, KeyEvent.KEYCODE_H)
        val saved = savedSession()
        assertEquals(listOf("https://github.com", InternalPage.HISTORY.url), saved.tabs.map { it.url })
        assertEquals(1, saved.activeIndex)
    }

    @Test
    fun ifTheSettingsShortcutIsPressedTwiceFromAWebPage_itShouldOpenOneSettingsTabAndSwitchBackToIt() {
        val activity = launch(Session(null, listOf(TabState("https://github.com", "GitHub")), 0, 0))
        press(activity, KeyEvent.KEYCODE_COMMA)
        press(activity, KeyEvent.KEYCODE_TAB)
        press(activity, KeyEvent.KEYCODE_COMMA)
        val saved = savedSession()
        assertEquals(listOf("https://github.com", InternalPage.SETTINGS.url), saved.tabs.map { it.url })
        assertEquals(1, saved.activeIndex)
        assertEquals("Settings", saved.tabs[1].title)
    }

    @Test
    fun ifTheSessionIsRestoredOnAnAppPage_itShouldShowThatPageAgain() {
        launch(Session(null, listOf(TabState(InternalPage.USER_SCRIPTS.url, "")), 0, 0))
        val saved = savedSession()
        assertEquals(InternalPage.USER_SCRIPTS.url, saved.tabs.single().url)
        assertEquals("User scripts", saved.tabs.single().title)
    }

    private fun savedSession(): Session = SessionStore(RuntimeEnvironment.getApplication()).loadCurrent()!!

    private fun launch(session: Session): Activity {
        SessionStore(RuntimeEnvironment.getApplication()).saveCurrent(session)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        return activity
    }

    /** Presses Ctrl and [keyCode]. */
    private fun press(activity: Activity, keyCode: Int) {
        val down = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, KeyEvent.META_CTRL_ON)
        activity.dispatchKeyEvent(down)
        activity.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        ShadowLooper.idleMainLooper()
    }
}
