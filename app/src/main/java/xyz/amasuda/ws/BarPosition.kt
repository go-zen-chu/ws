package xyz.amasuda.ws

/** Where the browser bar (address bar and toolbar buttons) sits in the window. */
enum class BarPosition(val labelRes: Int, val iconRes: Int) {
    TOP(R.string.bar_position_top, R.drawable.ic_bar_top),
    BOTTOM(R.string.bar_position_bottom, R.drawable.ic_bar_bottom),
    ;

    /** The window's rows from top to bottom; the progress bar always sits between the bar and the page. */
    fun <T> stack(bar: T, progress: T, page: T): List<T> = when (this) {
        TOP -> listOf(bar, progress, page)
        BOTTOM -> listOf(page, progress, bar)
    }

    /**
     * Where the address bar's suggestion list opens: below the address bar at the top, above it at the bottom.
     * [anchorTop] / [anchorBottom] are the address bar's edges and [areaTop] / [areaBottom] the room the list may use,
     * all in the same coordinates; [contentHeight] is how tall the list wants to be.
     */
    fun suggestionPlacement(anchorTop: Int, anchorBottom: Int, areaTop: Int, areaBottom: Int, contentHeight: Int): DropdownPlacement =
        when (this) {
            TOP -> DropdownPlacement(0, contentHeight.coerceAtMost((areaBottom - anchorBottom).coerceAtLeast(0)))
            BOTTOM -> {
                val height = contentHeight.coerceAtMost((anchorTop - areaTop).coerceAtLeast(0))
                DropdownPlacement(-(anchorBottom - anchorTop) - height, height)
            }
        }

    companion object {
        val DEFAULT = BOTTOM

        fun decode(name: String?): BarPosition = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** A dropdown's offset from its anchor's bottom edge (as `PopupWindow.showAsDropDown` takes it) and its height. */
data class DropdownPlacement(val yOffset: Int, val height: Int)
