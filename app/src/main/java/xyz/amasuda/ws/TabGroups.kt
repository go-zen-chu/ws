package xyz.amasuda.ws

import org.json.JSONObject
import java.util.UUID

/**
 * A named, collapsible group of adjacent tabs in the vertical tab list; stored with the session.
 * [color] is null only for groups saved before groups had colors, until [GroupColors.fillMissing] gives them one.
 */
data class TabGroup(val id: String, val name: String, val collapsed: Boolean = false, val color: GroupColor? = null) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).apply {
        if (collapsed) put("collapsed", true)
        if (color != null) put("color", color.key)
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        fun fromJson(o: JSONObject) = TabGroup(
            o.getString("id"),
            o.optString("name"),
            o.optBoolean("collapsed"),
            GroupColor.of(o.optString("color")),
        )
    }
}

/**
 * The colors a group can have, in the order they are handed out. They are Chrome's tab group colors for its
 * dark theme: light enough to stand out on the dark sidebar, and used for marks, never behind text.
 */
enum class GroupColor(val key: String, val argb: Int) {
    BLUE("blue", 0xFF8AB4F8.toInt()),
    RED("red", 0xFFF28B82.toInt()),
    YELLOW("yellow", 0xFFFDD663.toInt()),
    GREEN("green", 0xFF81C995.toInt()),
    PINK("pink", 0xFFFF8BCB.toInt()),
    PURPLE("purple", 0xFFD7AEFB.toInt()),
    CYAN("cyan", 0xFF78D9EC.toInt()),
    ORANGE("orange", 0xFFFCAD70.toInt()),
    GREY("grey", 0xFFDADCE0.toInt()),
    ;

    companion object {
        /** The color stored as [key], or null for a missing or unknown one. */
        fun of(key: String?): GroupColor? = entries.firstOrNull { it.key == key }
    }
}

/** Automatic group colors: each group gets a color no other group has, so groups next to each other differ. */
object GroupColors {
    /** The color for a new group: the first one no group in [used] has, or once all are taken the least used one. */
    fun next(used: List<GroupColor?>): GroupColor {
        val counts = used.filterNotNull().groupingBy { it }.eachCount()
        return GroupColor.entries.minBy { counts[it] ?: 0 }
    }

    /** Gives every group without a color the next automatic one, keeping the colors groups already have. */
    fun fillMissing(groups: List<TabGroup>): List<TabGroup> {
        val used = groups.mapNotNull { it.color }.toMutableList()
        return groups.map { group ->
            if (group.color != null) group else group.copy(color = next(used).also { used += it })
        }
    }

    /** The automatic color for the group [id], as if it were new among the other [groups]. */
    fun auto(groups: List<TabGroup>, id: String): GroupColor = next(groups.filter { it.id != id }.map { it.color })
}

/** One tab's place in the list: whether it is pinned and which group it belongs to. */
data class TabSlot(val pinned: Boolean, val group: String?)

/** A tab in a new arrangement: its index in the old list ([from]) and the group it ends up in. */
data class Placed(val from: Int, val group: String?)

/** A line of the vertical tab list: a group's header, or a tab by its index in the tab list. */
sealed interface TabRow {
    data class Header(val group: String, val firstIndex: Int, val size: Int) : TabRow
    data class Tab(val index: Int, val group: String?) : TabRow
}

/** Where a dragged tab lands in the vertical tab list. */
sealed interface TabDrop {
    data class Before(val index: Int) : TabDrop
    data class After(val index: Int) : TabDrop

    /** On top of a tab: joins its group, or makes a new group with it. */
    data class Onto(val index: Int) : TabDrop

    /** On a group's header: becomes the group's first tab. */
    data class IntoGroup(val group: String) : TabDrop
    data object End : TabDrop
}

/** What a drop does to the dragged tab's group, so the drag indicator can say it before the tab is released. */
sealed interface DropEffect {
    /** Reorders the tab; it stays in its group, or stays ungrouped. */
    data object Move : DropEffect

    /** Moves the tab into [group]. */
    data class Join(val group: String) : DropEffect

    /** Makes a new group of the tab and the one it is dropped onto. */
    data object NewGroup : DropEffect

    /** Takes the tab out of [group]. */
    data class Leave(val group: String) : DropEffect
}

/**
 * Tab group rules. The tabs of a group are always next to each other and pinned tabs are never grouped,
 * so a group is drawn as a header followed by its tabs.
 */
object TabGroups {
    // Group ids are UUIDs, so this never matches a real group.
    private const val PREVIEW_GROUP_ID = ""

    /** The rows to draw. A collapsed group hides all its tabs, the active one included, and shows only its header. */
    fun rows(slots: List<TabSlot>, groups: List<TabGroup>): List<TabRow> {
        val collapsed = groups.filter { it.collapsed }.map { it.id }.toSet()
        val rows = mutableListOf<TabRow>()
        slots.forEachIndexed { i, slot ->
            val group = slot.group
            if (group != null && slots.getOrNull(i - 1)?.group != group) {
                rows += TabRow.Header(group, i, slots.drop(i).takeWhile { it.group == group }.size)
            }
            if (group == null || group !in collapsed) rows += TabRow.Tab(i, group)
        }
        return rows
    }

    /** The row that shows the tab at [index]: its own row, or its group's header while the group is collapsed. */
    fun rowShowing(rows: List<TabRow>, index: Int): Int {
        val own = rows.indexOfFirst { it is TabRow.Tab && it.index == index }
        if (own >= 0) return own
        return rows.indexOfFirst { it is TabRow.Header && index in it.firstIndex until it.firstIndex + it.size }
    }

    /**
     * The drop target at [y], given the rows drawn and the vertical extent ([IntRange] of top until bottom) of each.
     * The middle half of a tab means "onto" it; the upper half of a header means "before the group".
     */
    fun dropAt(rows: List<TabRow>, spans: List<IntRange>, y: Int): TabDrop {
        rows.forEachIndexed { i, row ->
            val span = spans[i]
            if (y > span.last) return@forEachIndexed
            val offset = (y - span.first).coerceAtLeast(0)
            val height = (span.last - span.first).coerceAtLeast(1)
            return when (row) {
                is TabRow.Header -> if (offset < height / 2) TabDrop.Before(row.firstIndex) else TabDrop.IntoGroup(row.group)
                is TabRow.Tab -> when {
                    offset < height / 4 -> TabDrop.Before(row.index)
                    offset > height * 3 / 4 -> TabDrop.After(row.index)
                    else -> TabDrop.Onto(row.index)
                }
            }
        }
        return TabDrop.End
    }

    /**
     * The arrangement after dropping the tab at [from] on [target], or null when nothing changes.
     * A tab dropped between two tabs of the same group joins it; anywhere else it leaves its group.
     * Dropping onto an ungrouped tab groups both under [newGroupId].
     */
    fun drop(slots: List<TabSlot>, from: Int, target: TabDrop, newGroupId: String): List<Placed>? {
        val moving = slots[from]
        val rest = slots.indices.filter { it != from }
        var joined: String? = null
        var newGroupWith = -1
        val desired = when (target) {
            is TabDrop.Before -> rest.indexOf(target.index)
            is TabDrop.After -> rest.indexOf(target.index).let { if (it < 0) -1 else it + 1 }
            is TabDrop.Onto -> {
                val other = slots.getOrNull(target.index) ?: return null
                if (!moving.pinned && !other.pinned) {
                    joined = other.group ?: newGroupId.also { newGroupWith = target.index }
                }
                rest.indexOf(target.index).let { if (it < 0) -1 else it + 1 }
            }
            is TabDrop.IntoGroup -> rest.indexOfFirst { slots[it].group == target.group }.also { joined = target.group }
            TabDrop.End -> rest.size
        }
        if (desired < 0) return null
        val pinnedCount = rest.count { slots[it].pinned }
        val position = if (moving.pinned) desired.coerceIn(0, pinnedCount) else desired.coerceAtLeast(pinnedCount)
        val group = when {
            moving.pinned -> null
            joined != null -> joined
            else -> gapGroup(slots, rest, position)
        }
        val order = rest.toMutableList().apply { add(position, from) }
        val placed = order.map { i ->
            Placed(i, if (i == from) group else if (i == newGroupWith) newGroupId else slots[i].group)
        }
        val unchanged = placed.withIndex().all { (i, p) -> p.from == i && p.group == slots[i].group }
        return if (unchanged) null else placed
    }

    /** What dropping the tab at [from] on [target] does to its group, or null when the drop changes nothing. */
    fun effect(slots: List<TabSlot>, from: Int, target: TabDrop): DropEffect? {
        val placed = drop(slots, from, target, PREVIEW_GROUP_ID) ?: return null
        val before = slots[from].group
        val after = placed.first { it.from == from }.group
        return when {
            after == before -> DropEffect.Move
            after == PREVIEW_GROUP_ID -> DropEffect.NewGroup
            after != null -> DropEffect.Join(after)
            else -> DropEffect.Leave(requireNotNull(before))
        }
    }

    /**
     * The gap (the index a tab inserted there would get) at [y] for a dragged group, given the rows drawn and the
     * vertical extent of each: the upper half of a tab means before it, the lower half after it. A header means
     * before its group, except the lower half of a header with no tab drawn under it, which means after the group.
     */
    fun gapAt(rows: List<TabRow>, spans: List<IntRange>, y: Int, count: Int): Int {
        rows.forEachIndexed { i, row ->
            val span = spans[i]
            if (y > span.last) return@forEachIndexed
            val lowerHalf = (y - span.first).coerceAtLeast(0) >= (span.last - span.first).coerceAtLeast(1) / 2
            return when (row) {
                is TabRow.Header -> {
                    val tabUnder = rows.getOrNull(i + 1) == TabRow.Tab(row.firstIndex, row.group)
                    if (lowerHalf && !tabUnder) row.firstIndex + row.size else row.firstIndex
                }
                is TabRow.Tab -> if (lowerHalf) row.index + 1 else row.index
            }
        }
        return count
    }

    /**
     * Where [group] dropped at [gap] lands: never among the pinned tabs, and never inside another group, so a gap
     * there moves to that group's nearer edge.
     */
    fun groupGap(slots: List<TabSlot>, group: String, gap: Int): Int {
        val at = gap.coerceIn(slots.count { it.pinned }, slots.size)
        val other = slots.getOrNull(at)?.group?.takeIf { it != group && it == slots.getOrNull(at - 1)?.group } ?: return at
        val start = slots.indexOfFirst { it.group == other }
        val end = slots.indexOfLast { it.group == other } + 1
        return if (at - start <= end - at) start else end
    }

    /** The arrangement after moving all the tabs of [group] to [gap] (see [groupGap]), or null when nothing changes. */
    fun moveGroup(slots: List<TabSlot>, group: String, gap: Int): List<Placed>? {
        val block = slots.indices.filter { slots[it].group == group }
        if (block.isEmpty()) return null
        val target = groupGap(slots, group, gap)
        val rest = slots.indices.filter { slots[it].group != group }
        val order = rest.toMutableList().apply { addAll(rest.count { it < target }, block) }
        if (order == slots.indices.toList()) return null
        return order.map { Placed(it, slots[it].group) }
    }

    /** Takes the tab at [index] out of its group, moving it after the group so the group stays together. */
    fun removeFromGroup(slots: List<TabSlot>, index: Int): List<Placed> {
        val group = slots[index].group ?: return slots.mapIndexed { i, s -> Placed(i, s.group) }
        val last = slots.indexOfLast { it.group == group }
        if (last == index) return slots.mapIndexed { i, s -> Placed(i, if (i == index) null else s.group) }
        return requireNotNull(drop(slots, index, TabDrop.After(last), ""))
    }

    /**
     * The group for a tab inserted between tabs in groups [previous] and [next]. Inside a group it must join;
     * otherwise it keeps [wanted] (its opener's group) only when it ends up next to that group.
     */
    fun groupForInsert(previous: String?, next: String?, wanted: String?): String? = when {
        previous != null && previous == next -> previous
        wanted != null && (wanted == previous || wanted == next) -> wanted
        else -> null
    }

    /** Where a new tab opened from [group]'s menu goes: right after the group's last tab, or null if it has none. */
    fun newTabIndex(slots: List<TabSlot>, group: String): Int? =
        slots.indexOfLast { it.group == group }.takeIf { it >= 0 }?.plus(1)

    /**
     * Repairs stored tabs: unknown groups and groups on pinned tabs are dropped, and the tabs of each group are
     * gathered where the group first appears.
     */
    fun normalize(slots: List<TabSlot>, groups: List<TabGroup>): List<Placed> {
        val known = groups.map { it.id }.toSet()
        val groupOf = slots.map { s -> s.group?.takeIf { !s.pinned && it in known } }
        val placed = mutableListOf<Placed>()
        val done = mutableSetOf<String>()
        groupOf.forEachIndexed { i, group ->
            when {
                group == null -> placed += Placed(i, null)
                done.add(group) -> groupOf.indices.filter { groupOf[it] == group }.forEach { placed += Placed(it, group) }
            }
        }
        return placed
    }

    /** The groups that still have tabs, in their stored order. */
    fun prune(groups: List<TabGroup>, slots: List<TabSlot>): List<TabGroup> {
        val used = slots.mapNotNull { it.group }.toSet()
        return groups.filter { it.id in used }
    }

    private fun gapGroup(slots: List<TabSlot>, rest: List<Int>, position: Int): String? {
        val previous = rest.getOrNull(position - 1)?.let { slots[it].group }
        val next = rest.getOrNull(position)?.let { slots[it].group }
        return if (previous != null && previous == next) previous else null
    }
}
