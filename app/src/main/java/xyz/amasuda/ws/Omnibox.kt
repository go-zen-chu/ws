package xyz.amasuda.ws

/** A row of the address bar's suggestions. */
sealed interface Suggestion {
    /** Opens what was typed: the address it names, or a web search for it ([search]). */
    data class Go(val url: String, val search: Boolean) : Suggestion

    /** Switches to the open tab at [index] instead of opening its page again. */
    data class OpenTab(val index: Int, val title: String, val url: String) : Suggestion

    /** A page from the browsing history, last visited at [lastVisit], [visits] times in all. */
    data class Page(val url: String, val title: String, val lastVisit: Long, val visits: Int) : Suggestion
}

/** Picks the address bar's suggestions: what was typed, then matching open tabs, then matching history pages. */
object Omnibox {
    const val LIMIT = 8

    /**
     * The suggestions for [input]: first the typed address or search, then the open [tabs] (other than [active])
     * and the [history] pages whose title or URL contains every word, one row per URL and none for pages open in a
     * tab, at most [limit] rows. Rows whose address or title starts with the input come first; history pages are
     * then ranked by how often and how recently they were visited at [now].
     */
    fun suggest(input: String, tabs: List<TabState>, active: Int, history: List<Visit>, now: Long, limit: Int = LIMIT): List<Suggestion> {
        val go = UrlInput.resolve(input)?.let { Suggestion.Go(it, UrlInput.isSearch(it)) } ?: return emptyList()
        val query = input.trim().lowercase()
        val openTabs = TabSearch.filter(tabs, query)
            .filter { it != active && tabs[it].url.isNotBlank() }
            .distinctBy { tabs[it].url }
            .sortedByDescending { startsWith(tabs[it].url, tabs[it].title, query) }
            .map { Suggestion.OpenTab(it, tabs[it].title, tabs[it].url) }
        val openUrls = tabs.map { it.url }.toSet()
        val pages = BrowsingHistory.search(history, query)
            .filter { it.url !in openUrls }
            .groupBy { it.url }
            .map { (url, visits) ->
                val newest = visits.sortedByDescending { it.time }
                val page = Suggestion.Page(url, newest.firstOrNull { it.title.isNotBlank() }?.title.orEmpty(), newest.first().time, visits.size)
                page to visits.sumOf { weight(now - it.time) }
            }
            .sortedWith(
                compareByDescending<Pair<Suggestion.Page, Double>> { startsWith(it.first.url, it.first.title, query) }
                    .thenByDescending { it.second }
                    .thenByDescending { it.first.lastVisit },
            )
            .map { it.first }
        return (listOf(go) + openTabs + pages).take(limit)
    }

    /** How much one visit [age] ms ago counts: recent visits count more, old ones still a little. */
    fun weight(age: Long): Double = when {
        age < HistoryRetention.DAY_MS -> 4.0
        age < 7 * HistoryRetention.DAY_MS -> 2.0
        age < 30 * HistoryRetention.DAY_MS -> 1.0
        else -> 0.5
    }

    /** Whether the address (without its scheme and "www.") or the title starts with [query] (lowercase). */
    private fun startsWith(url: String, title: String, query: String): Boolean {
        val address = url.lowercase().substringAfter("://").removePrefix("www.")
        return address.startsWith(query) || title.lowercase().startsWith(query)
    }
}
