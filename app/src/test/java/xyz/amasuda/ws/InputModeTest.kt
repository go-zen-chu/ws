package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Test

class InputModeTest {
    @Test
    fun ifAScriptReportsAModeItShouldBeParsedAndAnythingElseShouldCountAsVisual() {
        assertEquals(InputMode.INSERT, InputMode.of("insert"))
        assertEquals(InputMode.VISUAL, InputMode.of("visual"))
        assertEquals(InputMode.HINT, InputMode.of("hint"))
        assertEquals(InputMode.VISUAL, InputMode.of("hacked"))
        assertEquals(InputMode.VISUAL, InputMode.of(null))
    }
}
