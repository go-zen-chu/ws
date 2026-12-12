package xyz.amasuda.ws

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldDragTest {
    private val slop = 8f

    /** A long-press that picked an item up at y = 100. */
    private fun held(): HoldDrag = HoldDrag(slop).apply { start(100f) }

    @Test
    fun ifTheItemIsReleasedWithoutMovingItShouldOpenTheMenu() {
        val hold = held()
        assertFalse(hold.moved)
    }

    @Test
    fun ifThePointerJittersWithinTheSlopItShouldStillOpenTheMenu() {
        val hold = held().apply {
            move(104f)
            move(92f)
        }
        assertFalse(hold.moved)
    }

    @Test
    fun ifThePointerMovesPastTheSlopItShouldDragEvenWhenItComesBack() {
        val hold = held().apply {
            move(100f + slop + 1f)
            move(100f)
        }
        assertTrue(hold.moved)
    }

    @Test
    fun ifThePointerLeavesTheListItShouldCountAsMoved() {
        val hold = held().apply { leave() }
        assertTrue(hold.moved)
    }

    @Test
    fun ifANewLongPressStartsItShouldForgetThePreviousMove() {
        val hold = held().apply {
            move(200f)
            start(50f)
        }
        assertFalse(hold.moved)
    }
}
