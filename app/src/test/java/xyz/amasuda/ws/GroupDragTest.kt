package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupDragTest {
    // 0: pinned, 1-2: group "a", 3: ungrouped, 4-6: group "b", 7: ungrouped.
    private val slots = listOf(
        TabSlot(true, null),
        TabSlot(false, "a"),
        TabSlot(false, "a"),
        TabSlot(false, null),
        TabSlot(false, "b"),
        TabSlot(false, "b"),
        TabSlot(false, "b"),
        TabSlot(false, null),
    )

    private fun order(placed: List<Placed>?) = placed!!.map { it.from }

    /** Spans of [count] rows, each 40px tall, stacked from the top. */
    private fun spans(count: Int) = List(count) { (it * 40) until (it * 40 + 40) }

    @Test
    fun ifAGroupIsDroppedAfterAnUngroupedTabItShouldMoveAllItsTabsThereInOrder() {
        val placed = TabGroups.moveGroup(slots, "a", 4)
        assertEquals(listOf(0, 3, 1, 2, 4, 5, 6, 7), order(placed))
        assertEquals(listOf(null, null, "a", "a", "b", "b", "b", null), placed!!.map { it.group })
    }

    @Test
    fun ifAGroupIsDroppedAtTheEndItShouldMoveBelowEverything() {
        assertEquals(listOf(0, 3, 4, 5, 6, 7, 1, 2), order(TabGroups.moveGroup(slots, "a", slots.size)))
    }

    @Test
    fun ifAGroupIsDroppedAboveThePinnedTabsItShouldLandRightAfterThem() {
        assertEquals(listOf(0, 4, 5, 6, 1, 2, 3, 7), order(TabGroups.moveGroup(slots, "b", 0)))
    }

    @Test
    fun ifAGroupIsDroppedInsideAnotherGroupItShouldSnapToTheNearerEdge() {
        assertEquals(4, TabGroups.groupGap(slots, "a", 5))
        assertEquals(7, TabGroups.groupGap(slots, "a", 6))
        assertEquals(listOf(0, 3, 4, 5, 6, 1, 2, 7), order(TabGroups.moveGroup(slots, "a", 6)))
    }

    @Test
    fun ifAGroupIsDroppedNextToItselfItShouldChangeNothing() {
        assertNull(TabGroups.moveGroup(slots, "a", 1))
        assertNull(TabGroups.moveGroup(slots, "a", 2))
        assertNull(TabGroups.moveGroup(slots, "a", 3))
    }

    @Test
    fun ifTheGroupIsUnknownItShouldChangeNothing() {
        assertNull(TabGroups.moveGroup(slots, "missing", 4))
    }

    @Test
    fun ifThePointerIsOverATabItsUpperHalfShouldMeanBeforeAndItsLowerHalfAfter() {
        val rows = listOf(TabRow.Tab(0, null), TabRow.Tab(1, null))
        assertEquals(0, TabGroups.gapAt(rows, spans(2), 10, 2))
        assertEquals(1, TabGroups.gapAt(rows, spans(2), 30, 2))
        assertEquals(2, TabGroups.gapAt(rows, spans(2), 70, 2))
        assertEquals(2, TabGroups.gapAt(rows, spans(2), 500, 2))
    }

    @Test
    fun ifThePointerIsOverAnExpandedGroupsHeaderItShouldMeanBeforeTheGroup() {
        val rows = listOf(TabRow.Header("a", 0, 2), TabRow.Tab(0, "a"), TabRow.Tab(1, "a"))
        assertEquals(0, TabGroups.gapAt(rows, spans(3), 5, 2))
        assertEquals(0, TabGroups.gapAt(rows, spans(3), 35, 2))
    }

    @Test
    fun ifThePointerIsOverTheLowerHalfOfACollapsedGroupsHeaderItShouldMeanAfterTheGroup() {
        val rows = listOf(TabRow.Header("a", 0, 2), TabRow.Tab(2, null))
        assertEquals(0, TabGroups.gapAt(rows, spans(2), 5, 3))
        assertEquals(2, TabGroups.gapAt(rows, spans(2), 35, 3))
    }
}
