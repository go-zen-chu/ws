package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabFaviconTest {
    private class MemoryCache : HostIconCache<String> {
        val icons = mutableMapOf<String, String>()
        override fun load(url: String): String? = Favicons.keyFor(url)?.let { icons[it] }
        override fun save(url: String, icon: String) {
            Favicons.keyFor(url)?.let { icons[it] = icon }
        }
    }

    private fun tabFavicon() = TabFavicon<String> { a, b -> a == b }

    @Test
    fun tabsOnTheSameHostKeepTheirOwnIcons() {
        val cache = MemoryCache()
        val issues = tabFavicon()
        val docs = tabFavicon()
        issues.receive("https://example.com/issues", "issues-icon", cache)
        docs.receive("https://example.com/docs", "docs-icon", cache)

        assertEquals("issues-icon", issues.shown("https://example.com/issues", cache))
        assertEquals("docs-icon", docs.shown("https://example.com/docs", cache))
    }

    @Test
    fun aNewTabOnAKnownHostShowsTheCachedIcon() {
        val cache = MemoryCache()
        tabFavicon().receive("https://example.com/a", "a-icon", cache)

        assertEquals("a-icon", tabFavicon().shown("https://example.com/b", cache))
        assertNull(tabFavicon().shown("https://other.example/", cache))
    }

    @Test
    fun receivingTheSameIconAgainNeedsNoRedraw() {
        val cache = MemoryCache()
        val tab = tabFavicon()
        assertTrue(tab.receive("https://example.com/", "icon", cache))
        assertFalse(tab.receive("https://example.com/", "icon", cache))
        assertTrue(tab.receive("https://example.com/", "new-icon", cache))
    }

    @Test
    fun theOwnIconStaysWithinTheHostAndIsDroppedWhenLeavingIt() {
        val cache = MemoryCache()
        val tab = tabFavicon()
        tab.receive("https://example.com/a", "a-icon", cache)
        tabFavicon().receive("https://example.com/b", "b-icon", cache)

        tab.navigated("https://example.com/c")
        assertEquals("a-icon", tab.shown("https://example.com/c", cache))

        tab.navigated("https://other.example/")
        assertNull(tab.shown("https://other.example/", cache))
    }
}
