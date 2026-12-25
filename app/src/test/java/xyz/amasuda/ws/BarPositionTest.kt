package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Test

class BarPositionTest {
    /** A 1000px tall content area with a 60px address bar at the top (y 0..60) or the bottom (y 940..1000). */
    private fun place(position: BarPosition, contentHeight: Int): DropdownPlacement {
        val anchorTop = if (position == BarPosition.TOP) 0 else 940
        return position.suggestionPlacement(anchorTop, anchorTop + 60, areaTop = 0, areaBottom = 1000, contentHeight = contentHeight)
    }

    @Test
    fun ifNothingWasSaved_theBarShouldBeAtTheBottom() {
        assertEquals(BarPosition.BOTTOM, BarPosition.DEFAULT)
        assertEquals(BarPosition.BOTTOM, BarPosition.decode(null))
    }

    @Test
    fun ifAnUnknownValueWasSaved_theBarShouldFallBackToTheBottom() {
        assertEquals(BarPosition.BOTTOM, BarPosition.decode("MIDDLE"))
        assertEquals(BarPosition.BOTTOM, BarPosition.decode(""))
    }

    @Test
    fun ifASavedNameIsDecoded_itShouldGiveThatPosition() {
        BarPosition.entries.forEach { assertEquals(it, BarPosition.decode(it.name)) }
    }

    @Test
    fun ifTheBarIsAtTheTop_itShouldComeFirstWithTheProgressBarBetweenItAndThePage() {
        assertEquals(listOf("bar", "progress", "page"), BarPosition.TOP.stack("bar", "progress", "page"))
    }

    @Test
    fun ifTheBarIsAtTheBottom_itShouldComeLastWithTheProgressBarBetweenThePageAndIt() {
        assertEquals(listOf("page", "progress", "bar"), BarPosition.BOTTOM.stack("bar", "progress", "page"))
    }

    @Test
    fun ifTheBarIsAtTheTop_suggestionsShouldOpenRightBelowIt() {
        assertEquals(DropdownPlacement(0, 300), place(BarPosition.TOP, 300))
    }

    @Test
    fun ifTheBarIsAtTheBottom_suggestionsShouldOpenRightAboveIt() {
        // Shifted up by the bar's height plus the list's own, so the list ends where the bar starts.
        assertEquals(DropdownPlacement(-360, 300), place(BarPosition.BOTTOM, 300))
    }

    @Test
    fun ifSuggestionsAreTallerThanTheRoom_theyShouldBeCutToFitAndScroll() {
        assertEquals(DropdownPlacement(0, 940), place(BarPosition.TOP, 5000))
        assertEquals(DropdownPlacement(-1000, 940), place(BarPosition.BOTTOM, 5000))
    }

    @Test
    fun ifThereIsNoRoomAtAll_theListShouldBeEmptyRatherThanNegative() {
        assertEquals(DropdownPlacement(0, 0), BarPosition.TOP.suggestionPlacement(0, 60, 0, 40, 300))
        assertEquals(DropdownPlacement(-60, 0), BarPosition.BOTTOM.suggestionPlacement(0, 60, 10, 1000, 300))
    }
}
