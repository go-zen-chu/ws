package xyz.amasuda.ws

import android.app.Activity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowPopupMenu

/** Opens the menu ⋮ the way a user does and checks that phones, which hide ← / →, can still go back and forward. */
@RunWith(RobolectricTestRunner::class)
class BackForwardMenuScreenTest {
    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifAPhoneTabHasNoHistory_theMenuShouldShowBackAndForwardGreyedOut() {
        val activity = launch()
        val items = openMenu(activity)
        assertFalse(required(item(items, "Back")).isEnabled)
        assertFalse(required(item(items, "Forward")).isEnabled)
        assertNull(item(items, "Back to…"))
        assertNull(item(items, "Forward to…"))
    }

    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifAPhoneTabHasPagesBehind_backInTheMenuShouldGoBackAndThenForwardShouldReturn() {
        val activity = launch()
        val webView = shownWebView(activity)
        listOf("a", "b", "c").forEach { visit(webView, "https://example.com/$it") }

        val items = openMenu(activity)
        assertNotNull("Two pages behind should also offer the list", item(items, "Back to…"))
        assertFalse(required(item(items, "Forward")).isEnabled)
        click(required(item(items, "Back")))
        assertEquals("https://example.com/b", webView.url)

        val forward = required(item(openMenu(activity), "Forward"))
        assertTrue(forward.isEnabled)
        click(forward)
        assertEquals("https://example.com/c", webView.url)
    }

    @Test
    @Config(qualifiers = AccessibilityTest.COMPACT)
    fun ifAPhoneTabHasPagesBehind_theSystemBackShouldStillGoBack() {
        val activity = launch()
        val webView = shownWebView(activity)
        listOf("a", "b").forEach { visit(webView, "https://example.com/$it") }

        @Suppress("DEPRECATION")
        activity.onBackPressed()
        ShadowLooper.idleMainLooper()

        assertEquals("https://example.com/a", webView.url)
    }

    @Test
    @Config(qualifiers = AccessibilityTest.WIDE)
    fun ifTheWindowIsWide_theMenuShouldLeaveBackAndForwardToTheToolbar() {
        val items = openMenu(launch())
        assertNull(item(items, "Back"))
        assertNull(item(items, "Forward"))
    }

    private fun launch(): Activity {
        SessionStore(RuntimeEnvironment.getApplication())
            .saveCurrent(Session(null, listOf(TabState("https://example.com/a", "A")), 0, 0))
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { ShadowLooper.idleMainLooper() }
    }

    private fun shownWebView(activity: Activity): WebView =
        required(views(activity.window.decorView).filterIsInstance<WebView>().singleOrNull { it.visibility == View.VISIBLE })

    /** Puts [url] in [webView]'s history the way a followed link does (Robolectric's loadUrl keeps no history). */
    private fun visit(webView: WebView, url: String) {
        shadowOf(webView).pushEntryToHistory(url)
        ShadowLooper.idleMainLooper()
    }

    /** Taps ⋮ and returns the top level of the menu it opens. */
    private fun openMenu(activity: Activity): List<MenuItem> {
        val button = required(views(activity.window.decorView).firstOrNull { it.contentDescription?.toString() == "Menu" })
        assertTrue(button.performClick())
        ShadowLooper.idleMainLooper()
        val menu = ShadowPopupMenu.getLatestPopupMenu().menu
        return (0 until menu.size()).map { menu.getItem(it) }
    }

    /** The item whose label is [label], ignoring the shortcut shown after it. */
    private fun item(items: List<MenuItem>, label: String): MenuItem? =
        items.firstOrNull { it.title.toString().substringBefore(" (") == label }

    private fun click(item: MenuItem) {
        assertTrue(item.isEnabled)
        // The items share Menu.NONE as their id, so performIdentifierAction cannot tell them apart; MenuItemImpl.invoke
        // is what a tap on the row runs.
        item.javaClass.getMethod("invoke").invoke(item)
        ShadowLooper.idleMainLooper()
    }

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    private fun <T : Any> required(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
