package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabSwipeTest {
    private val slop = 8f
    private val reveal = 42f
    private val width = 200f

    /** Starts a press at the right end of a row [rowWidth] wide. */
    private fun pressed(rowWidth: Float = width): TabSwipe = TabSwipe(slop, reveal).apply { down(rowWidth, 0f, rowWidth) }

    /** Presses a row and drags it [distance] to the left (past the slop). */
    private fun swipedLeft(distance: Float, rowWidth: Float = width): TabSwipe =
        pressed(rowWidth).apply { move(rowWidth - slop - distance, 0f) }

    @Test
    fun ifTheRowIsDraggedPastFortyPercentToTheLeftItShouldCloseOnRelease() {
        val swipe = swipedLeft(width * 0.4f)
        assertTrue(swipe.swiping)
        assertTrue(swipe.armed)
        assertEquals(-width * 0.4f, swipe.offset, 0.001f)
        assertTrue(swipe.up())
        assertFalse(swipe.swiping)
        assertEquals(0f, swipe.offset, 0.001f)
    }

    @Test
    fun ifTheRowIsReleasedBeforeTheThresholdItShouldSpringBackWithoutClosing() {
        val swipe = swipedLeft(width * 0.3f)
        assertTrue(swipe.swiping)
        assertFalse(swipe.armed)
        assertFalse(swipe.up())
    }

    @Test
    fun ifTheSwipeGoesBackRightItShouldDisarm() {
        val swipe = swipedLeft(width * 0.5f)
        assertTrue(swipe.armed)
        swipe.move(width, 0f)
        assertEquals(0f, swipe.offset, 0.001f)
        assertFalse(swipe.armed)
        assertFalse(swipe.up())
    }

    @Test
    fun ifTheRowIsNarrowItShouldWaitUntilTheWholeTrashIsShown() {
        val rail = 48f
        assertFalse(swipedLeft(rail * 0.4f, rail).armed)
        assertTrue(swipedLeft(reveal, rail).armed)
    }

    @Test
    fun ifTheDragGoesFurtherThanTheRowItShouldStopAtTheRowWidth() {
        val swipe = swipedLeft(width * 3)
        assertEquals(-width, swipe.offset, 0.001f)
        assertTrue(swipe.up())
    }

    @Test
    fun ifTheFirstMoveIsVerticalItShouldLeaveTheDragToTheList() {
        val swipe = pressed()
        swipe.move(width - 5f, 30f)
        assertFalse(swipe.swiping)
        swipe.move(0f, 30f)
        assertFalse(swipe.swiping)
        assertFalse(swipe.up())
    }

    @Test
    fun ifTheFirstMoveIsToTheRightItShouldNotSwipe() {
        val swipe = pressed(width).apply { down(0f, 0f, width) }
        swipe.move(slop * 2, 0f)
        swipe.move(-width, 0f)
        assertFalse(swipe.swiping)
        assertFalse(swipe.up())
    }

    @Test
    fun ifTheMoveStaysWithinTheSlopItShouldStillBeATap() {
        val swipe = pressed()
        swipe.move(width - slop / 2, 1f)
        assertFalse(swipe.swiping)
        assertEquals(0f, swipe.offset, 0.001f)
    }

    @Test
    fun ifTheSwipeIsCancelledItShouldNotClose() {
        val swipe = swipedLeft(width * 0.8f)
        swipe.cancel()
        assertFalse(swipe.swiping)
        assertFalse(swipe.up())
    }
}
