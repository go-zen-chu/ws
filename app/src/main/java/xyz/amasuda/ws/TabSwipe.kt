package xyz.amasuda.ws

import kotlin.math.abs

/**
 * Tracks one drag on a tab row and decides whether it swipes the tab away to the left.
 * A drag that first moves mostly left becomes a swipe; any other first move (scrolling the list, dragging the tab
 * after a long-press) is left alone. Distances are in pixels.
 */
class TabSwipe(private val slopPx: Float, private val revealPx: Float) {
    private enum class State { IDLE, WAITING, SWIPING, IGNORED }

    private var state = State.IDLE
    private var startX = 0f
    private var startY = 0f
    private var widthPx = 0f

    /** How far the row has slid: 0 at rest, down to minus the row's width. */
    var offset = 0f
        private set

    val swiping: Boolean get() = state == State.SWIPING

    /** True once the trash is fully shown and releasing closes the tab. */
    val armed: Boolean get() = swiping && offset < 0f && -offset >= closeDistance()

    /** A finger or the mouse pressed on a row [rowWidthPx] wide. */
    fun down(x: Float, y: Float, rowWidthPx: Float) {
        state = State.WAITING
        startX = x
        startY = y
        widthPx = rowWidthPx
        offset = 0f
    }

    fun move(x: Float, y: Float) {
        val dx = x - startX
        val dy = y - startY
        when (state) {
            State.WAITING -> {
                if (abs(dx) < slopPx && abs(dy) < slopPx) return
                if (-dx <= abs(dy)) {
                    ignore()
                    return
                }
                state = State.SWIPING
                // Start sliding from the slop so the row does not jump under the finger.
                startX -= slopPx
                offset = slide(x)
            }
            State.SWIPING -> offset = slide(x)
            else -> Unit
        }
    }

    /** The gesture lifted: true when the tab should close. */
    fun up(): Boolean {
        val close = armed
        ignore()
        state = State.IDLE
        return close
    }

    /** A cancelled touch, or another gesture took over: the row springs back. */
    fun cancel() = ignore()

    /** The slide needed to close: [CLOSE_FRACTION] of the row, but at least enough to show the whole trash. */
    private fun closeDistance(): Float = maxOf(widthPx * CLOSE_FRACTION, revealPx).coerceAtMost(widthPx)

    private fun slide(x: Float): Float = (x - startX).coerceIn(-widthPx, 0f)

    private fun ignore() {
        if (state != State.IDLE) state = State.IGNORED
        offset = 0f
    }

    private companion object {
        const val CLOSE_FRACTION = 0.4f
    }
}
