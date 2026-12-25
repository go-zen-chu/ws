package xyz.amasuda.ws

/** A window's edges in screen pixels, like android.graphics.Rect but usable in JVM tests. */
data class WindowBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Where Termux opens relative to ws; the choice only takes effect when ws is a freeform (DeX) window. */
enum class TermuxPlacement(val labelRes: Int) {
    RIGHT(R.string.termux_placement_right),
    BOTTOM(R.string.termux_placement_bottom),
    ;

    /**
     * The bounds Termux opens with when ws is a freeform window at [window], or null to keep the launch-adjacent
     * placement ws has always used (Right, or a window too small to split).
     */
    fun launchBounds(window: WindowBounds): WindowBounds? = when (this) {
        RIGHT -> null
        BOTTOM -> if (window.width <= 0 || window.height < 2) null else window.copy(top = window.top + window.height / 2)
    }

    companion object {
        val DEFAULT = RIGHT

        fun decode(name: String?): TermuxPlacement = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
