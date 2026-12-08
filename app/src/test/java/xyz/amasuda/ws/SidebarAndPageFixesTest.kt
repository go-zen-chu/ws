package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarAndPageFixesTest {
    @Test
    fun sidebarWidthStaysWithinBounds() {
        assertEquals(184, SidebarWidth.clamp(184, 1920, compact = false))
        assertEquals(SidebarWidth.MIN_DP, SidebarWidth.clamp(10, 1920, compact = false))
        assertEquals(SidebarWidth.MAX_DP, SidebarWidth.clamp(2000, 1920, compact = false))
    }

    @Test
    fun sidebarLeavesRoomForThePage() {
        assertEquals(480, SidebarWidth.clamp(1000, 800, compact = false))
        assertEquals(306, SidebarWidth.clamp(1000, 360, compact = true))
        // A tiny window still gets the minimum.
        assertEquals(SidebarWidth.MIN_DP, SidebarWidth.clamp(300, 100, compact = true))
    }

    @Test
    fun aDraggedWidthSaysWhichBoundItReached() {
        // If the width is the minimum, it should report MIN.
        assertEquals(SidebarWidth.Limit.MIN, SidebarWidth.limitOf(SidebarWidth.MIN_DP, 1920, compact = false))
        // If the width is the window's share (60% of 800 on wide), it should report MAX.
        assertEquals(SidebarWidth.Limit.MAX, SidebarWidth.limitOf(480, 800, compact = false))
        // If the width is the absolute maximum on a big window, it should report MAX.
        assertEquals(SidebarWidth.Limit.MAX, SidebarWidth.limitOf(SidebarWidth.MAX_DP, 1920, compact = false))
        // If the width is between the bounds, it should report NONE.
        assertEquals(SidebarWidth.Limit.NONE, SidebarWidth.limitOf(300, 1920, compact = false))
        // If the window is so small that min and max meet, it should report MIN.
        assertEquals(SidebarWidth.Limit.MIN, SidebarWidth.limitOf(SidebarWidth.MIN_DP, 100, compact = true))
    }

    @Test
    fun iconOnlyTabsUseTheNarrowRail() {
        assertEquals(SidebarWidth.RAIL_DP, SidebarWidth.of(TabDisplay.ICON, 300, 1920, compact = false))
        assertEquals(300, SidebarWidth.of(TabDisplay.ICON_AND_TITLE, 300, 1920, compact = false))
        assertEquals(SidebarWidth.MIN_DP, SidebarWidth.of(TabDisplay.TITLE, 10, 1920, compact = true))
    }

    @Test
    fun githubGetsTheCodeViewFix() {
        val script = PageFixes.scriptFor("https://github.com/go-zen-chu/ws/blob/main/README.md")
        assertNotNull(script)
        assertTrue(script!!.contains("read-only-cursor-text-area"))
        // The CSS is embedded in a single-quoted JS string.
        assertFalse(PageFixes.cssFor("https://github.com/")!!.contains('\''))
    }

    @Test
    fun pagesCanOnlyOpenWebLinksInNewTabs() {
        assertTrue(LinkClicks.isOpenable("https://github.com/go-zen-chu/ws"))
        assertTrue(LinkClicks.isOpenable("HTTP://localhost:3000/"))
        assertFalse(LinkClicks.isOpenable("javascript:alert(1)"))
        assertFalse(LinkClicks.isOpenable("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(LinkClicks.isOpenable("file:///sdcard/a.html"))
        assertFalse(LinkClicks.isOpenable(null))
        assertTrue(LinkClicks.SCRIPT.contains("window.${LinkClicks.INTERFACE}.open"))
    }

    @Test
    fun otherSitesAreLeftAlone() {
        assertNull(PageFixes.scriptFor("https://github.dev/go-zen-chu/ws"))
        assertNull(PageFixes.scriptFor("https://claude.ai/"))
        assertNull(PageFixes.scriptFor("about:blank"))
        assertNull(PageFixes.scriptFor(null))
        assertNull(PageFixes.scriptFor("not a url"))
    }
}
