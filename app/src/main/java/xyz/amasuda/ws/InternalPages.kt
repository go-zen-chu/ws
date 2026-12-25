package xyz.amasuda.ws

/**
 * The app's own pages (settings, history, user scripts), drawn natively in a tab at an internal address that shows
 * in the address bar. Web pages can never load or open them: they have no WebView, so nothing on them is reachable
 * from JavaScript.
 */
enum class InternalPage(val path: String, val titleRes: Int, val iconRes: Int) {
    SETTINGS("settings", R.string.settings, R.drawable.ic_settings),
    HISTORY("history", R.string.history, R.drawable.ic_history),
    USER_SCRIPTS("userscripts", R.string.user_scripts, R.drawable.ic_code),
    ;

    val url: String get() = PREFIX + path

    companion object {
        /** The only place that names the address form, so it can be renamed. Not `ws://`, which reads as WebSocket. */
        const val PREFIX = "wsapp://"

        /** The page [url] names (any case, with or without a trailing slash), or null for any other address. */
        fun of(url: String): InternalPage? {
            if (!isInternal(url)) return null
            val path = url.trim().substring(PREFIX.length).trimEnd('/').lowercase()
            return entries.firstOrNull { it.path == path }
        }

        /** Whether [url] is in the app's own address space, known page or not; a WebView must never load one. */
        fun isInternal(url: String): Boolean = url.trim().startsWith(PREFIX, ignoreCase = true)
    }
}

/** Where an internal page opens, like Chrome's settings: the shown Home tab, the tab already showing it, or a new tab. */
sealed interface PageTarget {
    data object Current : PageTarget
    data class Switch(val index: Int) : PageTarget
    data object NewTab : PageTarget
}

object InternalPages {
    /** Decides where [page] opens given the open tabs' [urls], the active tab and whether it is Home. */
    fun target(page: InternalPage, urls: List<String>, activeIndex: Int, activeIsHome: Boolean): PageTarget {
        val open = urls.indexOfFirst { InternalPage.of(it) == page }
        return when {
            open >= 0 -> PageTarget.Switch(open)
            activeIsHome && activeIndex in urls.indices -> PageTarget.Current
            else -> PageTarget.NewTab
        }
    }
}
