package xyz.amasuda.ws

/**
 * What keys on a page do, as the page's Vim keys script reports it through `WS.setMode`: they are its
 * commands ([VISUAL]: F for link hints, I for insert mode), go to the page for typing ([INSERT]: a text field
 * has the focus, or I was pressed; Esc goes back), or pick a link hint ([HINT]: labels are shown; Esc cancels).
 */
enum class InputMode {
    VISUAL,
    INSERT,
    HINT;

    companion object {
        /** The mode a script reports; anything unknown counts as visual. */
        fun of(name: String?): InputMode = entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: VISUAL
    }
}
