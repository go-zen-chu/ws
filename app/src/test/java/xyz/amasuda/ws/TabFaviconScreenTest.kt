package xyz.amasuda.ws

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.ImageView
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Drives MainActivity from a page's icon (WebChromeClient.onReceivedIcon) to the icon drawn in each tab row,
 * so a per-host lookup for tabs that have their own icon fails here, not only in [TabFaviconTest].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = AccessibilityTest.WIDE)
class TabFaviconScreenTest {
    @Test
    fun ifTwoTabsOnTheSameHostReceiveDifferentIcons_eachRowShouldKeepItsOwn() {
        val activity = launch()
        val issuesIcon = solidIcon(Color.RED)
        val docsIcon = solidIcon(Color.BLUE)

        receiveIcon(activity, issuesIcon)
        select(activity, "Docs")
        receiveIcon(activity, docsIcon)

        assertShows(activity, "Issues", issuesIcon)
        assertShows(activity, "Docs", docsIcon)
    }

    @Test
    fun ifATabOnAKnownHostHasNoIconYet_itsRowShouldShowTheCachedOne() {
        val activity = launch()
        val issuesIcon = solidIcon(Color.RED)

        receiveIcon(activity, issuesIcon)

        assertShows(activity, "Wiki", issuesIcon)
    }

    private fun launch(): Activity {
        val tabs = listOf(
            TabState("https://example.com/issues", "Issues"),
            TabState("https://example.com/docs", "Docs"),
            TabState("https://example.com/wiki", "Wiki"),
        )
        SessionStore(RuntimeEnvironment.getApplication()).saveCurrent(Session(null, tabs, 0, 0))
        return Robolectric.buildActivity(MainActivity::class.java).setup().get().also { ShadowLooper.idleMainLooper() }
    }

    private fun solidIcon(color: Int): Bitmap =
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    /** Sends [icon] the way WebView does for the page in the shown tab. */
    private fun receiveIcon(activity: Activity, icon: Bitmap) {
        val webView = required(views(activity.window.decorView).filterIsInstance<WebView>().singleOrNull { it.visibility == View.VISIBLE })
        shadowOf(webView).webChromeClient.onReceivedIcon(webView, icon)
        ShadowLooper.idleMainLooper()
    }

    private fun select(activity: Activity, tab: String) {
        assertTrue(row(activity, tab).performClick())
        ShadowLooper.idleMainLooper()
    }

    private fun assertShows(activity: Activity, tab: String, icon: Bitmap) {
        val image = views(row(activity, tab)).filterIsInstance<ImageView>().firstOrNull()
        val shown = (image?.drawable as? BitmapDrawable)?.bitmap
        assertTrue("$tab should show its own favicon", shown != null && shown.sameAs(icon))
    }

    private fun row(activity: Activity, tab: String): View =
        required(views(activity.window.decorView).firstOrNull { it.contentDescription?.toString() == tab })

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    private fun <T : Any> required(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
