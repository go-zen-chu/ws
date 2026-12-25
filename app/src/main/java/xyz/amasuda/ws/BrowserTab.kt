package xyz.amasuda.ws

import android.graphics.Bitmap
import android.view.View
import android.webkit.WebView

/** A tab. The WebView is created lazily, so restored sessions only load the tab you look at. */
class BrowserTab(
    var url: String = "",
    var title: String = "",
    var textZoom: Int = TextZoom.DEFAULT,
    var pinned: Boolean = false,
    var group: String? = null,
) {
    var webView: WebView? = null

    /** The user scripts of the tab's WebView; replaced with it. */
    var userScripts: UserScriptBridge? = null

    /** The page's last snapshot, covering [webView] while it loads again after the app or its renderer was ended. */
    var snapshot: View? = null

    /**
     * The page's input mode as a script (the Vim keys) last reported it, or null when none has on this page,
     * e.g. when the script is off there. Not saved.
     */
    var inputMode: InputMode? = null

    /** The favicon this tab's page sent, kept apart from other tabs on the same host. */
    val favicon = TabFavicon<Bitmap>(Bitmap::sameAs)

    /** A tab with nothing loaded shows the home screen. */
    val isHome: Boolean get() = webView == null && url.isBlank()

    /** The app page this tab shows instead of a web page; never one with a WebView, so a page cannot pose as it. */
    val page: InternalPage? get() = if (webView == null) InternalPage.of(url) else null

    /** Title and URL, for tooltips on tabs that may show only an icon. */
    fun details(home: String): String = listOf(label(home), url).filter { it.isNotBlank() }.distinct().joinToString("\n")

    fun label(home: String): String = title.ifBlank { url.ifBlank { home } }

    fun state() = TabState(url, title, textZoom, pinned, group)

    fun slot() = TabSlot(pinned, group)
}

/** Turns a stored tab back into a tab; its page loads when it is first shown. */
fun TabState.toTab() = BrowserTab(url, title, textZoom, pinned, group)
