package xyz.amasuda.ws

import kotlin.math.abs

/**
 * Decides what a long-press in the tab list turns into: once the finger or mouse moves past the slop it drags
 * the tab or group, and released in place it opens the item's menu instead. Distances are in pixels.
 */
class HoldDrag(private val slopPx: Float) {
    private var startY = 0f

    /** True once the held item has moved, so releasing drops it instead of opening its menu. */
    var moved = false
        private set

    /** The long-press picked the item up at [y]. */
    fun start(y: Float) {
        startY = y
        moved = false
    }

    /** The pointer is at [y] while holding the item. */
    fun move(y: Float) {
        if (abs(y - startY) > slopPx) moved = true
    }

    /** The pointer left the list, which only a moving drag can do. */
    fun leave() {
        moved = true
    }
}
