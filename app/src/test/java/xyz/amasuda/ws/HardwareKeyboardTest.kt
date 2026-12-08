package xyz.amasuda.ws

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKeyboardTest {
    private fun keyboard(isVirtual: Boolean = false, alphabetic: Boolean = true, keyboardSource: Boolean = true) =
        KeyboardDevice(isVirtual, alphabetic, keyboardSource)

    private val volumeKeys = keyboard(alphabetic = false)
    private val androidVirtualKeyboard = keyboard(isVirtual = true)

    @Test
    fun ifOnlyTheVirtualKeyboardAndButtonsAreListedItShouldReportNoKeyboard() {
        assertFalse(HardwareKeyboard.isConnected(listOf(androidVirtualKeyboard, volumeKeys)))
        assertFalse(HardwareKeyboard.isConnected(emptyList()))
    }

    @Test
    fun ifARealAlphabeticKeyboardIsListedItShouldReportAKeyboard() {
        assertTrue(HardwareKeyboard.isConnected(listOf(androidVirtualKeyboard, volumeKeys, keyboard())))
    }

    @Test
    fun ifAnAlphabeticDeviceIsNotAKeyboardSourceItShouldNotCount() {
        assertFalse(HardwareKeyboard.isConnected(listOf(keyboard(keyboardSource = false))))
    }

    @Test
    fun ifEachModeIsGivenItShouldHaveItsOwnNameAndColors() {
        val styles = InputMode.entries.map { ModeStyle.of(it) }
        assertEquals(styles.size, styles.map { it.name }.toSet().size)
        assertEquals(styles.size, styles.map { it.dot }.toSet().size)
        assertNotEquals(ModeStyle.of(InputMode.VISUAL).border, ModeStyle.of(InputMode.HINT).border)
        assertEquals(ModeStyle.HINT_YELLOW, ModeStyle.of(InputMode.HINT).label)
    }
}
