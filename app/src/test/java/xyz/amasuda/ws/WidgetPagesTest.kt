package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WidgetPagesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val board = "https://github.com/orgs/acme/projects/3"

    @Test
    fun ifTheTappedPageIsOpenInAnotherTab_itShouldSwitchToThatTab() {
        assertEquals(PageTarget.Switch(1), WidgetRouting.target(board, listOf("https://github.com", board, ""), 0))
    }

    @Test
    fun ifTheTappedPageIsOpenWithATrailingSlashOrFragment_itShouldStillSwitchToIt() {
        assertEquals(PageTarget.Switch(0), WidgetRouting.target(board, listOf("$board/#card-1"), 0))
    }

    @Test
    fun ifTheTappedPageIsOpenInSeveralTabs_itShouldPreferTheActiveOne() {
        assertEquals(PageTarget.Switch(2), WidgetRouting.target(board, listOf(board, "", board), 2))
    }

    @Test
    fun ifTheTappedPageIsNotOpen_itShouldOpenANewTab() {
        assertEquals(PageTarget.NewTab, WidgetRouting.target(board, listOf("https://github.com", "$board/views/2", ""), 0))
        assertEquals(PageTarget.NewTab, WidgetRouting.target(board, emptyList(), -1))
    }

    @Test
    fun ifAPageIsToggledTwice_itShouldBeOnThenOff() {
        val on = WidgetPages.toggled(emptyList(), board, "Board")
        assertEquals(listOf(WidgetPage(board, "Board")), on)
        assertEquals(emptyList<WidgetPage>(), WidgetPages.toggled(on, "$board/", "Board"))
    }

    @Test
    fun ifTheUrlIsNotAWebPage_itShouldNotBecomeAWidgetPage() {
        assertEquals(emptyList<WidgetPage>(), WidgetPages.toggled(emptyList(), "wsapp://settings", "Settings"))
        assertEquals(emptyList<WidgetPage>(), WidgetPages.toggled(emptyList(), "javascript:alert(1)", ""))
        assertFalse(WidgetPages.isEligible("https://a.example/" + "x".repeat(WidgetPages.MAX_URL)))
    }

    @Test
    fun ifManyPagesAreTurnedOn_itShouldKeepTheNewestUpToTheLimit() {
        val pages = (1..WidgetPages.MAX_PAGES + 5).fold(emptyList<WidgetPage>()) { acc, n -> WidgetPages.toggled(acc, "https://a.example/$n", "") }
        assertEquals(WidgetPages.MAX_PAGES, pages.size)
        assertEquals("https://a.example/${WidgetPages.MAX_PAGES + 5}", pages.first().url)
    }

    @Test
    fun ifStoredPagesAreGiven_theyShouldRoundTripAndSkipInvalidEntries() {
        val pages = listOf(WidgetPage(board, "Board"), WidgetPage("https://a.example", ""))
        assertEquals(pages, WidgetPages.decode(WidgetPages.encode(pages)))
        assertEquals(listOf(WidgetPage(board, "")), WidgetPages.decode("""[{"url":"$board"},{"url":"file:///etc/passwd"},3]"""))
        assertEquals(emptyList<WidgetPage>(), WidgetPages.decode("{oops"))
    }

    @Test
    fun ifASnapshotIsSavedForAPage_itShouldBeFoundUnderTheSamePageWithATrailingSlash() {
        val store = WidgetSnapshotStore(folder.newFolder("widgets"))
        val digest = PageDigest.bounded("Board", DigestKind.BOARD, listOf(DigestSection("Todo", listOf("a"))))!!
        val snapshot = WidgetSnapshot(board, 42, digest)
        store.save(snapshot)
        assertEquals(snapshot, store.load("$board/"))
        store.delete(board)
        assertNull(store.load(board))
    }

    @Test
    fun ifNoSnapshotWasSaved_loadingShouldGiveNull() {
        assertNull(WidgetSnapshotStore(folder.newFolder("empty")).load(board))
        assertTrue(folder.root.exists())
    }
}
