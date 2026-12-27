package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageDigestTest {
    private fun section(heading: String, items: Int) = DigestSection(heading, List(items) { "item $it" })

    @Test
    fun ifTextIsLongOrSpreadOverLines_itShouldBecomeOneCutLine() {
        assertEquals("a b c", PageDigest.clean("  a\n\tb   c \u0000", 100))
        val cut = PageDigest.clean("x".repeat(500), PageDigest.MAX_TEXT)
        assertEquals(PageDigest.MAX_TEXT, cut.length)
        assertTrue(cut.endsWith("…"))
    }

    @Test
    fun ifThereAreTooManySectionsOrItems_itShouldKeepWithinTheLimits() {
        val digest = PageDigest.bounded("t", DigestKind.OUTLINE, List(40) { section("h$it", 30) })!!
        assertTrue(digest.sections.size <= PageDigest.MAX_SECTIONS)
        assertTrue(digest.sections.all { it.items.size <= PageDigest.MAX_ITEMS_PER_SECTION })
        assertEquals(PageDigest.MAX_ITEMS, digest.sections.sumOf { it.items.size })
    }

    @Test
    fun ifOneSectionIsHuge_itShouldBeCutToThePerSectionLimit() {
        val digest = PageDigest.bounded("t", DigestKind.BOARD, listOf(section("Todo", 500), section("Done", 2)))!!
        assertEquals(listOf(PageDigest.MAX_ITEMS_PER_SECTION, 2), digest.sections.map { it.items.size })
    }

    @Test
    fun ifACountIsOutOfRange_itShouldBeDropped() {
        val digest = PageDigest.bounded("t", DigestKind.BOARD, listOf(DigestSection("A", listOf("x"), -1), DigestSection("B", listOf("y"), 4)))!!
        assertEquals(listOf(null, 4), digest.sections.map { it.count })
    }

    @Test
    fun ifNothingIsLeft_itShouldGiveNull() {
        assertNull(PageDigest.bounded("t", DigestKind.OUTLINE, listOf(DigestSection(" ", listOf("", "\n")))))
    }

    @Test
    fun ifASnapshotIsSaved_itShouldReadBackTheSame() {
        val digest = PageDigest.bounded("Board", DigestKind.BOARD, listOf(DigestSection("Todo", listOf("a", "b"), 2), section("Done", 0)))!!
        val snapshot = WidgetSnapshot("https://github.com/orgs/acme/projects/3", 1_700_000_000_000, digest)
        assertEquals(snapshot, WidgetSnapshot.decode(snapshot.encode()))
    }

    @Test
    fun ifASnapshotFileIsBrokenOrForeign_itShouldNotBeRead() {
        assertNull(WidgetSnapshot.decode("{"))
        assertNull(WidgetSnapshot.decode("""{"version":2,"url":"https://a.example","savedAt":1,"title":"t","kind":"OUTLINE","sections":[{"heading":"h","items":[]}]}"""))
        assertNull(WidgetSnapshot.decode("""{"version":1,"url":"javascript:alert(1)","savedAt":1,"title":"t","kind":"OUTLINE","sections":[{"heading":"h","items":[]}]}"""))
        assertNull(WidgetSnapshot.decode("""{"version":1,"url":"https://a.example","savedAt":1,"title":"t","kind":"PIE","sections":[{"heading":"h","items":[]}]}"""))
        assertNull(WidgetSnapshot.decode("x".repeat(WidgetSnapshot.MAX_BYTES + 1)))
    }

    @Test
    fun ifABoardDigestIsLaidOut_itShouldListEachColumnNameBeforeItsCards() {
        val digest = PageDigest("B", DigestKind.BOARD, listOf(DigestSection("Todo", listOf("a"), 1), DigestSection("", listOf("b"))))
        assertEquals(
            listOf(
                WidgetRow(WidgetRow.Type.HEADING, "Todo", 1),
                WidgetRow(WidgetRow.Type.CARD, "a"),
                WidgetRow(WidgetRow.Type.CARD, "b"),
            ),
            WidgetRows.of(digest),
        )
    }

    @Test
    fun ifAnOutlineDigestIsLaidOut_itsItemsShouldBePlainRows() {
        val digest = PageDigest("P", DigestKind.OUTLINE, listOf(DigestSection("H", listOf("a"))))
        assertEquals(listOf(WidgetRow(WidgetRow.Type.HEADING, "H"), WidgetRow(WidgetRow.Type.ITEM, "a")), WidgetRows.of(digest))
    }
}
