package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OmniboxTest {
    private val day = HistoryRetention.DAY_MS
    private val now = 100 * day

    private fun tab(url: String, title: String = "") = TabState(url, title)

    private fun visit(id: Long, url: String, age: Long, title: String = "") = Visit(id, url, title, now - age)

    private fun suggest(input: String, tabs: List<TabState> = emptyList(), active: Int = -1, history: List<Visit> = emptyList(), limit: Int = Omnibox.LIMIT) =
        Omnibox.suggest(input, tabs, active, history, now, limit)

    @Test
    fun ifNothingIsTyped_itShouldSuggestNothing() {
        assertTrue(suggest("  ", listOf(tab("https://github.com"))).isEmpty())
    }

    @Test
    fun ifAnAddressIsTyped_theFirstRowShouldOpenIt() {
        assertEquals(Suggestion.Go("https://github.com/pulls", search = false), suggest("github.com/pulls").first())
    }

    @Test
    fun ifWordsAreTyped_theFirstRowShouldSearchForThem() {
        val go = suggest("kotlin flow").first() as Suggestion.Go
        assertTrue(go.search)
    }

    @Test
    fun ifTabsAndHistoryMatch_tabsShouldComeBeforeHistory() {
        val tabs = listOf(tab("https://github.com/pulls", "Pull requests"))
        val history = listOf(visit(1, "https://github.com/issues", 0, "Issues"))
        val rows = suggest("github", tabs, history = history)
        assertEquals(listOf(Suggestion.Go::class, Suggestion.OpenTab::class, Suggestion.Page::class), rows.map { it::class })
    }

    @Test
    fun ifAPageIsOpenInATab_itShouldOnlyBeSuggestedAsTheTab() {
        val tabs = listOf(tab("https://github.com/pulls", "Pull requests"), tab("https://github.com/pulls", "Pull requests"))
        val history = listOf(visit(1, "https://github.com/pulls", 0, "Pull requests"))
        val rows = suggest("pull", tabs, history = history).drop(1)
        assertEquals(listOf(Suggestion.OpenTab(0, "Pull requests", "https://github.com/pulls")), rows)
    }

    @Test
    fun ifTheMatchingTabIsTheActiveOne_itShouldNotBeSuggested() {
        val tabs = listOf(tab("https://github.com", "GitHub"), tab("https://github.dev", "github.dev"))
        assertEquals(listOf(1), suggest("github", tabs, active = 0).filterIsInstance<Suggestion.OpenTab>().map { it.index })
    }

    @Test
    fun ifAPageWasVisitedSeveralTimes_itShouldBeOneRowWithItsLatestVisitAndTitle() {
        val history = listOf(
            visit(3, "https://a.example", 2 * day, ""),
            visit(2, "https://a.example", day / 2, "A"),
            visit(1, "https://a.example", 10 * day, "Old A"),
        )
        val page = suggest("a.example", history = history).filterIsInstance<Suggestion.Page>().single()
        assertEquals(Suggestion.Page("https://a.example", "A", now - day / 2, 3), page)
    }

    @Test
    fun ifHistoryPagesMatch_frequentAndRecentOnesShouldRankFirst() {
        val history = listOf(
            visit(4, "https://docs.example/old", 40 * day, "Docs old"),
            visit(3, "https://docs.example/often", 3 * day, "Docs often"),
            visit(2, "https://docs.example/often", 4 * day, "Docs often"),
            visit(1, "https://docs.example/today", 0, "Docs today"),
        )
        val urls = suggest("docs", history = history).filterIsInstance<Suggestion.Page>().map { it.url }
        assertEquals(listOf("https://docs.example/today", "https://docs.example/often", "https://docs.example/old"), urls)
    }

    @Test
    fun ifAnAddressStartsWithWhatWasTyped_itShouldRankAboveOtherMatches() {
        val history = listOf(
            visit(2, "https://news.example/about-github", 0, "News"),
            visit(1, "https://www.github.com/settings", 20 * day, "Settings"),
        )
        val urls = suggest("github", history = history).filterIsInstance<Suggestion.Page>().map { it.url }
        assertEquals("https://www.github.com/settings", urls.first())
    }

    @Test
    fun ifManyRowsMatch_theListShouldStopAtTheLimit() {
        val history = (1..20).map { visit(it.toLong(), "https://a.example/$it", it * 1000L) }
        assertEquals(5, suggest("a.example", history = history, limit = 5).size)
    }
}
