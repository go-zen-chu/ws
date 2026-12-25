package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TermuxPlacementTest {
    private fun window(left: Int = 100, top: Int = 50, width: Int = 1600, height: Int = 900) =
        WindowBounds(left, top, left + width, top + height)

    @Test
    fun ifBottomIsChosen_termuxShouldTakeTheBottomHalfOfTheWsWindow() {
        assertEquals(WindowBounds(100, 500, 1700, 950), TermuxPlacement.BOTTOM.launchBounds(window()))
    }

    @Test
    fun ifTheWindowHasAnOddHeight_theTopHalfShouldKeepTheSmallerPart() {
        assertEquals(WindowBounds(0, 3, 10, 7), TermuxPlacement.BOTTOM.launchBounds(window(left = 0, top = 0, width = 10, height = 7)))
    }

    @Test
    fun ifRightIsChosen_itShouldLeaveThePlacementToLaunchAdjacent() {
        assertNull(TermuxPlacement.RIGHT.launchBounds(window()))
    }

    @Test
    fun ifTheWindowIsEmpty_itShouldNotGiveBounds() {
        assertNull(TermuxPlacement.BOTTOM.launchBounds(window(width = 0)))
        assertNull(TermuxPlacement.BOTTOM.launchBounds(window(height = 1)))
        assertNull(TermuxPlacement.BOTTOM.launchBounds(WindowBounds(10, 10, 0, 0)))
    }

    @Test
    fun ifTheStoredValueIsMissingOrUnknown_itShouldOpenOnTheRight() {
        assertEquals(TermuxPlacement.RIGHT, TermuxPlacement.decode(null))
        assertEquals(TermuxPlacement.RIGHT, TermuxPlacement.decode("LEFT"))
        assertEquals(TermuxPlacement.BOTTOM, TermuxPlacement.decode("BOTTOM"))
    }
}
