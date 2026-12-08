package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSnapshotsTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    @Test
    fun keysAreFileNameSafeAndOnlyForWebPages() {
        val key = PageSnapshots.keyFor("https://github.com/notifications")!!
        assertTrue(key.matches(Regex("^[0-9a-f]{64}$")))
        assertEquals(key, PageSnapshots.keyFor("https://github.com/notifications"))
        assertNotEquals(key, PageSnapshots.keyFor("https://github.com/pulls"))
        assertTrue(PageSnapshots.keyFor("http://localhost:3000/") != null)
        assertNull(PageSnapshots.keyFor(""))
        assertNull(PageSnapshots.keyFor("about:blank"))
        assertNull(PageSnapshots.keyFor("data:text/html,hi"))
    }

    @Test
    fun snapshotsExpireAfterTheMaximumAge() {
        assertTrue(PageSnapshots.isFresh(now - 1, now))
        assertTrue(PageSnapshots.isFresh(now - PageSnapshots.MAX_AGE_MS, now))
        assertFalse(PageSnapshots.isFresh(now - PageSnapshots.MAX_AGE_MS - 1, now))
        // A clock moved backwards makes the age unknown.
        assertFalse(PageSnapshots.isFresh(now + day, now))
    }

    @Test
    fun snapshotsOnlyFitAboutTheSameSize() {
        assertTrue(PageSnapshots.fits(2000, 1000, 2000, 1000))
        assertTrue(PageSnapshots.fits(2000, 1000, 2030, 950))
        assertFalse(PageSnapshots.fits(2000, 1000, 1080, 2200))
        assertFalse(PageSnapshots.fits(2000, 1000, 1500, 1000))
        assertFalse(PageSnapshots.fits(2000, 1000, 2000, 1300))
        assertFalse(PageSnapshots.fits(2000, 1000, 0, 0))
    }

    @Test
    fun expiredDropsOldOnesAndKeepsTheNewest() {
        val files = (0 until PageSnapshots.MAX_FILES + 2).map { "f$it" to now - it * 1000L } + ("old" to now - 30 * day)
        val expired = PageSnapshots.expired(files, now) { it.second }.map { it.first }
        assertEquals(listOf("old", "f${PageSnapshots.MAX_FILES}", "f${PageSnapshots.MAX_FILES + 1}"), expired)
        assertEquals(emptyList<Pair<String, Long>>(), PageSnapshots.expired(files.take(3), now) { it.second })
    }
}
