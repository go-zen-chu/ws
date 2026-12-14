package xyz.amasuda.ws

import android.content.Context
import kotlin.math.roundToInt

object Palette {
    val BG = 0xFF1E1E1E.toInt()
    val PANEL = 0xFF252526.toInt()
    val PANEL_DARK = 0xFF181818.toInt()
    val INPUT = 0xFF3C3C3C.toInt()
    val SELECTED = 0xFF37373D.toInt()
    val ACCENT = 0xFF0E639C.toInt()

    /** A brighter accent for feedback that must stand out, such as the sidebar being resized. */
    val ACCENT_STRONG = 0xFF2F8FE0.toInt()
    val TEXT = 0xFFCCCCCC.toInt()

    /** The dimmest text that still has 4.5:1 contrast on every background above (INPUT is the lightest). */
    val MUTED = 0xFFB0B0B0.toInt()
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

/** Width of the resizable sidebar (the vertical tab list), in dp. */
object SidebarWidth {
    const val DEFAULT_DP = 184
    const val MIN_DP = 120
    const val MAX_DP = 560

    /** The fixed width of the icon-only tab list. */
    const val RAIL_DP = 48

    /** The width to show: the icon rail for [TabDisplay.ICON], otherwise the stored width fitted to the window. */
    fun of(display: TabDisplay, storedDp: Int, windowWidthDp: Int, compact: Boolean): Int =
        if (display == TabDisplay.ICON) RAIL_DP else clamp(storedDp, windowWidthDp, compact)

    /** Which bound, if any, a fitted width has reached. */
    enum class Limit { NONE, MIN, MAX }

    /** The bound [widthDp] (already fitted with [clamp]) sits on, so a drag can say it cannot go further. */
    fun limitOf(widthDp: Int, windowWidthDp: Int, compact: Boolean): Limit = when (widthDp) {
        MIN_DP -> Limit.MIN
        clamp(Int.MAX_VALUE, windowWidthDp, compact) -> Limit.MAX
        else -> Limit.NONE
    }

    /** Keeps the sidebar usable while leaving room for the page (a drawer may cover more of a phone). */
    fun clamp(widthDp: Int, windowWidthDp: Int, compact: Boolean): Int {
        val share = if (compact) 0.85 else 0.6
        val max = (windowWidthDp * share).toInt().coerceIn(MIN_DP, MAX_DP)
        return widthDp.coerceIn(MIN_DP, max)
    }
}

/**
 * The strip that grabs the sidebar's edge for resizing, in dp. It straddles the edge: fingers and pointers aimed at
 * the visible line land on either side of it, and a strip only inside the sidebar missed every press just past the line.
 */
object SidebarEdge {
    /** How far the strip reaches into the sidebar, over the end of its rows. */
    const val INSIDE_DP = 12

    /** How far it reaches past the edge: further on phones (coarse fingers, only the drawer's dim area there). */
    fun outsideDp(compact: Boolean): Int = if (compact) 24 else 8

    fun widthDp(compact: Boolean): Int = INSIDE_DP + outsideDp(compact)

    /** Where the strip starts, measured from the sidebar's start edge. */
    fun startDp(sidebarWidthDp: Int): Int = sidebarWidthDp - INSIDE_DP
}

/** How the mode display at the bottom right shows an [InputMode]: its name, how to switch, and its colors. */
data class ModeStyle(val name: Int, val help: Int, val dot: Int, val border: Int, val label: Int) {
    companion object {
        /** The link hints' own yellow, so the display matches the labels on the page. */
        const val HINT_YELLOW = 0xFFFFD76E.toInt()
        const val HINT_BORDER = 0xFFC38A22.toInt()
        const val INSERT_BLUE = 0xFF3794FF.toInt()

        fun of(mode: InputMode): ModeStyle = when (mode) {
            InputMode.VISUAL -> ModeStyle(R.string.mode_visual, R.string.mode_visual_help, Palette.MUTED, Palette.INPUT, Palette.TEXT)
            InputMode.INSERT -> ModeStyle(R.string.mode_insert, R.string.mode_insert_help, INSERT_BLUE, Palette.ACCENT, Palette.TEXT)
            InputMode.HINT -> ModeStyle(R.string.mode_hint, R.string.mode_hint_help, HINT_YELLOW, HINT_BORDER, HINT_YELLOW)
        }
    }
}
