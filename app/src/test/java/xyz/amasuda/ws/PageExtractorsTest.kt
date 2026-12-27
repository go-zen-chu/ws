package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageExtractorsTest {
    private fun testdata(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("testdata/widget/$name")) { name }.readText()

    @Test
    fun ifAGitHubProjectUrlIsGiven_onlyProjectPagesShouldBeHandledByTheBoardExtractor() {
        assertTrue(GitHubProjectExtractor.handles("https://github.com/orgs/acme/projects/3"))
        assertTrue(GitHubProjectExtractor.handles("https://github.com/users/go-zen-chu/projects/1/views/2"))
        assertTrue(GitHubProjectExtractor.handles("https://github.com/users/go-zen-chu/projects/1?pane=issue"))
        assertFalse(GitHubProjectExtractor.handles("https://github.com/go-zen-chu/ws/projects"))
        assertFalse(GitHubProjectExtractor.handles("https://github.com/orgs/acme/projects"))
        assertFalse(GitHubProjectExtractor.handles("https://example.com/orgs/acme/projects/3"))
    }

    @Test
    fun ifABoardResultIsGiven_itShouldBecomeColumnsWithTheirCardTitlesAndCounts() {
        val digest = GitHubProjectExtractor.parse(testdata("github-board.json"))!!
        assertEquals("ws roadmap", digest.title)
        assertEquals(DigestKind.BOARD, digest.kind)
        assertEquals(
            listOf(
                DigestSection("Todo", listOf("Add a home screen widget", "Command palette", "Suggest stars in the address bar"), 3),
                DigestSection("In progress", listOf("Bottom browser bar"), 1),
                DigestSection("Done", emptyList()),
            ),
            digest.sections,
        )
    }

    @Test
    fun ifTheBoardResultHasNoColumns_itShouldGiveNullSoTheGenericExtractorTakesOver() {
        assertNull(GitHubProjectExtractor.parse("""{"title":"Table view","columns":[]}"""))
        assertNull(GitHubProjectExtractor.parse("null"))
        assertNull(GitHubProjectExtractor.parse("not json"))
        assertNull(GitHubProjectExtractor.parse(null))
    }

    @Test
    fun ifAGenericResultIsGiven_itShouldKeepHeadingsWithTheirItemsAndDropBlankParts() {
        val digest = GenericExtractor.parse(testdata("generic-page.json"))!!
        assertEquals("Release notes", digest.title)
        assertEquals(DigestKind.OUTLINE, digest.kind)
        assertEquals(
            listOf(
                DigestSection("", listOf("Intro line")),
                DigestSection("v0.2", listOf("Widgets", "Stars · in the address bar")),
                DigestSection("Known issues", emptyList()),
            ),
            digest.sections,
        )
    }

    @Test
    fun ifTheResultHasWrongTypes_itShouldSkipThemInsteadOfFailing() {
        val digest = GenericExtractor.parse("""{"title":5,"sections":[{"heading":"H","items":["a",1,null,{"x":1},"b"]},"junk"]}""")!!
        assertEquals(listOf(DigestSection("H", listOf("a", "b"))), digest.sections)
    }

    @Test
    fun ifThePageShowedNothing_theGenericExtractorShouldGiveNull() {
        assertNull(GenericExtractor.parse("""{"title":"Empty","sections":[]}"""))
    }

    @Test
    fun ifTheBoardExtractorFindsNothing_theCaptureShouldFallBackToTheGenericExtractor() {
        val ran = mutableListOf<String>()
        var result: PageDigest? = null
        DigestCapture(PageExtractors.DEFAULT).capture(
            "https://github.com/orgs/acme/projects/3",
            { script, answer ->
                ran += script
                answer(if (script == GitHubProjectExtractor.script) """{"columns":[]}""" else testdata("generic-page.json"))
            },
        ) { result = it }
        assertEquals(listOf(GitHubProjectExtractor.script, GenericExtractor.script), ran)
        assertEquals(DigestKind.OUTLINE, result?.kind)
    }

    @Test
    fun ifTheBoardExtractorFindsColumns_theCaptureShouldNotRunTheGenericOne() {
        val ran = mutableListOf<String>()
        var result: PageDigest? = null
        DigestCapture(PageExtractors.DEFAULT).capture(
            "https://github.com/orgs/acme/projects/3",
            { script, answer -> ran += script; answer(testdata("github-board.json")) },
        ) { result = it }
        assertEquals(listOf(GitHubProjectExtractor.script), ran)
        assertEquals(DigestKind.BOARD, result?.kind)
    }

    @Test
    fun ifThePageIsNotAWebPage_theCaptureShouldRunNothingAndGiveNull() {
        var called = false
        var result: PageDigest? = PageDigest("x", DigestKind.OUTLINE, emptyList())
        DigestCapture(PageExtractors.DEFAULT).capture("wsapp://settings", { _, _ -> called = true }) { result = it }
        assertFalse(called)
        assertNull(result)
    }
}
