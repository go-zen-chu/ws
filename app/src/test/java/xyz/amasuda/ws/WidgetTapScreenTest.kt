package xyz.amasuda.ws

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Taps a page widget (sends the intent its PendingIntent carries) and checks which tab ws shows, as the saved session says. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = AccessibilityTest.WIDE)
class WidgetTapScreenTest {
    private val board = "https://github.com/orgs/acme/projects/3"

    @Test
    fun ifTheWidgetPageIsAlreadyOpen_tappingTheWidgetShouldSwitchToItsTab() {
        val activity = launch(Session(null, listOf(TabState("https://github.com", "GitHub"), TabState(board, "Board")), 0, 0))
        tap(activity, board)
        val saved = savedSession()
        assertEquals(listOf("https://github.com", board), saved.tabs.map { it.url })
        assertEquals(1, saved.activeIndex)
    }

    @Test
    fun ifTheWidgetPageIsNotOpen_tappingTheWidgetShouldOpenItInANewTab() {
        val activity = launch(Session(null, listOf(TabState("https://github.com", "GitHub")), 0, 0))
        tap(activity, board)
        val saved = savedSession()
        assertEquals(listOf("https://github.com", board), saved.tabs.map { it.url })
        assertEquals(1, saved.activeIndex)
    }

    @Test
    fun ifTheAppIsStartedByATap_itShouldOpenThePage() {
        SessionStore(context()).saveCurrent(Session(null, listOf(TabState("https://github.com", "GitHub")), 0, 0))
        Robolectric.buildActivity(MainActivity::class.java, openIntent(board)).setup()
        ShadowLooper.idleMainLooper()
        assertEquals(board, savedSession().tabs[savedSession().activeIndex].url)
    }

    @Test
    fun ifTheTapCarriesAnAppPageAddress_itShouldBeIgnored() {
        val activity = launch(Session(null, listOf(TabState("https://github.com", "GitHub")), 0, 0))
        tap(activity, InternalPage.SETTINGS.url)
        val saved = savedSession()
        assertEquals(listOf("https://github.com"), saved.tabs.map { it.url })
        assertNull(InternalPage.of(saved.tabs.single().url))
    }

    private fun context(): Context = RuntimeEnvironment.getApplication()

    private fun savedSession(): Session = SessionStore(context()).loadCurrent()!!

    private fun openIntent(url: String) = Intent(context(), MainActivity::class.java)
        .setAction(PageWidgets.ACTION_OPEN_PAGE)
        .setData(Uri.parse(url))

    private fun launch(session: Session): ActivityController<MainActivity> {
        SessionStore(context()).saveCurrent(session)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        ShadowLooper.idleMainLooper()
        return controller
    }

    /** Delivers the widget's intent to the running app, as Android does for a singleTask activity. */
    private fun tap(controller: ActivityController<MainActivity>, url: String) {
        controller.newIntent(openIntent(url))
        ShadowLooper.idleMainLooper()
        // The session is saved on leaving the app, like every tab change that persist() does not catch at once.
        controller.pause().stop()
    }
}
