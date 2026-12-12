package xyz.amasuda.ws

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice

/** What [HardwareKeyboard] needs to know about one input device. */
data class KeyboardDevice(val isVirtual: Boolean, val alphabetic: Boolean, val keyboardSource: Boolean)

/** Decides whether a physical keyboard for typing is attached, from the input devices Android lists. */
object HardwareKeyboard {

    /**
     * True when a real (non-virtual) device with letter keys is attached. The virtual keyboard Android always
     * lists is virtual, and volume / power / pen buttons are not alphabetic, so none of them counts.
     */
    fun isConnected(devices: List<KeyboardDevice>): Boolean =
        devices.any { !it.isVirtual && it.alphabetic && it.keyboardSource }

    /** Reads what [isConnected] needs from an Android input device. */
    fun describe(device: InputDevice): KeyboardDevice = KeyboardDevice(
        isVirtual = device.isVirtual,
        alphabetic = device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC,
        keyboardSource = device.supportsSource(InputDevice.SOURCE_KEYBOARD),
    )
}

/** Tells [onChange] whether a hardware keyboard is attached, now and whenever one is plugged in or out. */
class KeyboardWatcher(context: Context, private val onChange: (Boolean) -> Unit) : InputManager.InputDeviceListener {
    private val inputManager = context.getSystemService(InputManager::class.java)

    var connected: Boolean = read()
        private set

    /** Starts following devices being added and removed. */
    fun start() {
        inputManager.registerInputDeviceListener(this, Handler(Looper.getMainLooper()))
        refresh()
    }

    /** Stops following devices; call before the activity goes away. */
    fun stop() {
        inputManager.unregisterInputDeviceListener(this)
    }

    /** Checks the devices again; also called on configuration changes in case a listener call was missed. */
    fun refresh() {
        val now = read()
        if (now == connected) return
        connected = now
        onChange(now)
    }

    override fun onInputDeviceAdded(deviceId: Int) = refresh()

    override fun onInputDeviceRemoved(deviceId: Int) = refresh()

    override fun onInputDeviceChanged(deviceId: Int) = refresh()

    private fun read(): Boolean =
        HardwareKeyboard.isConnected(
            inputManager.inputDeviceIds.toList().mapNotNull { inputManager.getInputDevice(it) }.map(HardwareKeyboard::describe),
        )
}
