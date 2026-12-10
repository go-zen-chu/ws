package xyz.amasuda.ws

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class GroupColorsTest {
    private fun group(id: String, color: GroupColor? = null) = TabGroup(id, id.uppercase(), color = color)

    @Test
    fun aNewGroupGetsTheFirstColorNoGroupHas() {
        assertEquals(GroupColor.BLUE, GroupColors.next(emptyList()))
        assertEquals(GroupColor.YELLOW, GroupColors.next(listOf(GroupColor.BLUE, GroupColor.RED)))
        // A gap left by a closed group is filled first.
        assertEquals(GroupColor.RED, GroupColors.next(listOf(GroupColor.BLUE, GroupColor.YELLOW)))
    }

    @Test
    fun onceEveryColorIsTakenItGoesRoundAgain() {
        val all = GroupColor.entries.toList()
        assertEquals(GroupColor.BLUE, GroupColors.next(all))
        assertEquals(GroupColor.RED, GroupColors.next(all + GroupColor.BLUE))
    }

    @Test
    fun groupsSavedWithoutAColorGetOneOnLoadThatDiffersFromTheOthers() {
        val loaded = GroupColors.fillMissing(listOf(group("a"), group("b", GroupColor.BLUE), group("c")))
        assertEquals(listOf(GroupColor.RED, GroupColor.BLUE, GroupColor.YELLOW), loaded.map { it.color })
    }

    @Test
    fun autoPicksAColorTheOtherGroupsDoNotHave() {
        val groups = listOf(group("a", GroupColor.BLUE), group("b", GroupColor.BLUE), group("c", GroupColor.RED))
        assertEquals(GroupColor.YELLOW, GroupColors.auto(groups, "b"))
        assertEquals(GroupColor.BLUE, GroupColors.auto(listOf(group("a", GroupColor.PINK)), "a"))
    }

    @Test
    fun theColorIsSavedWithTheGroupAndUnknownColorsAreDropped() {
        val blue = group("a", GroupColor.CYAN)
        assertEquals(blue, TabGroup.fromJson(blue.toJson()))
        assertEquals("cyan", blue.toJson().getString("color"))
        assertFalse(group("a").toJson().has("color"))
        assertNull(TabGroup.fromJson(JSONObject("""{"id":"a","name":"A","color":"magenta"}""")).color)
    }
}
