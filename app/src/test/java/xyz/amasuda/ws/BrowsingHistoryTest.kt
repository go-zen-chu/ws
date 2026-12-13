package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Robolectric provides org.json, which the store's file format uses.
@RunWith(RobolectricTestRunner::class)
class BrowsingHistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val day = HistoryRetention.DAY_MS

    private fun visit(id: Long, url: String, time: Long, title: String = "") = Visit(id, url, title, time)

    @Test
    fun ifAUrlIsNotAWebPage_itShouldNotBeRecorded() {
        listOf("", "about:blank", "data:text/html,hi", "javascript:void(0)", "blob:https://a.example/1", "file:///sdcard/x").forEach {
            assertFalse(it, BrowsingHistory.isRecordable(it))
        }
        assertTrue(BrowsingHistory.isRecordable("https://github.com/pulls"))
        assertTrue(BrowsingHistory.isRecordable("http://localhost:3000/"))
    }

    @Test
    fun ifATabOpensANewPage_itShouldBeAddedNewestFirst() {
        val first = visit(1, "https://a.example", 0)
        val (visits, added) = BrowsingHistory.record(listOf(first), first, "https://b.example", "B", 10_000)
        assertEquals(listOf("https://b.example", "https://a.example"), visits.map { it.url })
        assertEquals(2L, added.id)
    }

    @Test
    fun ifATabReloadsItsPage_itShouldUpdateTheVisitInsteadOfAddingOne() {
        val first = visit(1, "https://a.example", 0, "A")
        val other = visit(2, "https://b.example", 5_000)
        val (visits, updated) = BrowsingHistory.record(listOf(other, first), first, "https://a.example", "", 60_000)
        assertEquals(2, visits.size)
        assertEquals(Visit(1, "https://a.example", "A", 60_000), updated)
        assertEquals(updated, visits.first())
    }

    @Test
    fun ifAPageRedirectsQuickly_onlyTheTargetShouldBeKept() {
        val first = visit(1, "https://a.example/login", 0)
        val (visits, _) = BrowsingHistory.record(listOf(first), first, "https://a.example/home", "", BrowsingHistory.REDIRECT_MS - 1)
        assertEquals(listOf("https://a.example/home"), visits.map { it.url })
    }

    @Test
    fun ifAnotherTabOpensTheSameUrl_itShouldBeASeparateVisit() {
        val first = visit(1, "https://a.example", 0)
        val (visits, _) = BrowsingHistory.record(listOf(first), null, "https://a.example", "", 100)
        assertEquals(2, visits.size)
    }

    @Test
    fun ifTheHistoryIsFull_theOldestVisitShouldBeDropped() {
        val full = (BrowsingHistory.MAX_VISITS downTo 1).map { visit(it.toLong(), "https://a.example/$it", it * 10_000L) }
        val (visits, _) = BrowsingHistory.record(full, null, "https://new.example", "", Long.MAX_VALUE)
        assertEquals(BrowsingHistory.MAX_VISITS, visits.size)
        assertEquals("https://new.example", visits.first().url)
        assertFalse(visits.any { it.url == "https://a.example/1" })
    }

    @Test
    fun ifATitleArrivesLater_itShouldBeSetOnTheVisit() {
        val visits = BrowsingHistory.retitle(listOf(visit(1, "https://a.example", 0), visit(2, "https://b.example", 0)), 1, "A")
        assertEquals(listOf("A", ""), visits.map { it.title })
    }

    @Test
    fun ifVisitsAreOlderThanTheRetention_theyShouldBePruned() {
        val now = 100 * day
        val visits = listOf(visit(3, "https://new.example", now - day), visit(2, "https://edge.example", now - 60 * day), visit(1, "https://old.example", now - 61 * day))
        assertEquals(listOf(3L, 2L), BrowsingHistory.prune(visits, now, HistoryRetention.DEFAULT).map { it.id })
        assertEquals(listOf(3L), BrowsingHistory.prune(visits, now, HistoryRetention.WEEK).map { it.id })
        assertEquals(visits, BrowsingHistory.prune(visits, now, HistoryRetention.FOREVER))
    }

    @Test
    fun ifTheRetentionWasNeverChosen_itShouldKeep60Days() {
        assertEquals(60, HistoryRetention.decode(null).days)
        assertEquals(HistoryRetention.WEEK, HistoryRetention.decode("WEEK"))
        assertEquals(HistoryRetention.DEFAULT, HistoryRetention.decode("unknown"))
    }

    @Test
    fun ifTheLastHourIsCleared_olderVisitsShouldStay() {
        val visits = listOf(visit(2, "https://new.example", 5_000), visit(1, "https://old.example", 1_000))
        assertEquals(listOf(1L), BrowsingHistory.clearSince(visits, 2_000).map { it.id })
        assertTrue(BrowsingHistory.clearSince(visits, 0).isEmpty())
    }

    @Test
    fun ifASearchHasSeveralWords_itShouldMatchVisitsWithAllOfThemInTitleOrUrl() {
        val visits = listOf(visit(1, "https://github.com/pulls", 0, "Pull requests"), visit(2, "https://github.com/issues", 0, "Issues"))
        assertEquals(listOf(1L), BrowsingHistory.search(visits, "GITHUB pull").map { it.id })
        assertEquals(visits, BrowsingHistory.search(visits, "  "))
    }

    @Test
    fun ifTheTabSearchLooksInTheHistory_itShouldListEachUrlOnceNewestFirstAndSkipOpenTabs() {
        val visits = listOf(
            visit(5, "https://github.com/pulls", 500, "Pull requests"),
            visit(4, "https://github.com/issues", 400, "Issues"),
            visit(3, "https://github.com/pulls", 300, "Pull requests"),
            visit(2, "https://github.com/notifications", 900, "Notifications"),
            visit(1, "https://example.com", 100, "Example"),
        )
        val found = BrowsingHistory.searchBesideTabs(visits, "github", openUrls = setOf("https://github.com/issues"), limit = 10)
        assertEquals(listOf(2L, 5L), found.map { it.id })
    }

    @Test
    fun ifTheTabSearchQueryIsBlankOrTheLimitIsSmall_itShouldListAtMostThatMany() {
        val visits = (1..20).map { visit(it.toLong(), "https://a.example/$it", it.toLong()) }
        assertTrue(BrowsingHistory.searchBesideTabs(visits, " ", emptySet(), 8).isEmpty())
        assertEquals(listOf(20L, 19L, 18L), BrowsingHistory.searchBesideTabs(visits, "a.example", emptySet(), 3).map { it.id })
    }

    @Test
    fun ifVisitsSpanSeveralDays_theyShouldBeGroupedByDayNewestFirst() {
        val visits = listOf(visit(3, "https://c.example", 2 * day + 10), visit(2, "https://b.example", 2 * day), visit(1, "https://a.example", day))
        val days = BrowsingHistory.byDay(visits, ZoneOffset.UTC)
        assertEquals(listOf(LocalDate.of(1970, 1, 3), LocalDate.of(1970, 1, 2)), days.map { it.first })
        assertEquals(listOf(3L, 2L), days.first().second.map { it.id })
    }

    @Test
    fun ifTheHistoryIsEncoded_itShouldDecodeTheSameAndSkipBrokenEntries() {
        val visits = listOf(visit(2, "https://b.example", 2_000, "B"), visit(1, "https://a.example", 1_000))
        assertEquals(visits, BrowsingHistory.decode(BrowsingHistory.encode(visits)))
        assertEquals(listOf(1L), BrowsingHistory.decode("""[{"id":1,"url":"https://a.example","time":1},{"url":"x"}]""").map { it.id })
    }

    @Test
    fun ifTheStoreRecordsAndFlushes_theVisitsShouldBeReadBackFromTheFile() {
        val file = folder.root.resolve("history.json")
        var now = 10 * day
        val tab = Any()
        writeThenRead(file, { now }) { store ->
            store.record(tab, "about:blank", "")
            store.record(tab, "https://a.example", "")
            store.retitle(tab, "https://a.example", "A")
            now += 60_000
            store.record(tab, "https://b.example", "B")
        }.also { assertEquals(listOf("B" to "https://b.example", "A" to "https://a.example"), it.map { v -> v.title to v.url }) }

        now += 61 * day
        writeThenRead(file, { now }) { store -> store.prune() }.also { assertTrue(it.isEmpty()) }
    }

    /** Runs [changes] on a store over [file], waits for it to be written and returns what the file holds. */
    private fun writeThenRead(file: java.io.File, clock: () -> Long, changes: (HistoryStore) -> Unit): List<Visit> {
        val io = Executors.newSingleThreadScheduledExecutor()
        val store = HistoryStore(file, io, clock, HistoryRetention.DEFAULT)
        changes(store)
        store.flush()
        io.shutdown()
        assertTrue(io.awaitTermination(10, TimeUnit.SECONDS))
        return if (file.isFile) BrowsingHistory.decode(file.readText()) else emptyList()
    }
}
