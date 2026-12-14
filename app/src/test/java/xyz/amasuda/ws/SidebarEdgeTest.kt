package xyz.amasuda.ws

import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarEdgeTest {
    @Test
    fun ifAnySidebarWidthIsGiven_theGrabStripShouldStraddleTheEdge() {
        for (compact in listOf(false, true)) {
            for (width in listOf(SidebarWidth.MIN_DP, SidebarWidth.DEFAULT_DP, SidebarWidth.MAX_DP)) {
                val start = SidebarEdge.startDp(width)
                val end = start + SidebarEdge.widthDp(compact)
                assertTrue("starts inside the sidebar ($width, $compact)", start in 1 until width)
                assertTrue("reaches past the edge ($width, $compact)", end > width)
            }
        }
    }

    @Test
    fun ifTheWindowIsAPhone_theStripShouldBeAtLeastAFingerWide() {
        assertTrue(SidebarEdge.widthDp(compact = true) >= 32)
        assertTrue(SidebarEdge.outsideDp(compact = true) > SidebarEdge.outsideDp(compact = false))
    }
}
