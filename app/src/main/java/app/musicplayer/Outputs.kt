package app.musicplayer

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo

/** Picks what to call the device audio is playing on, for the "Playing on" chip. */
// Newer device types are plain numbers that older Android versions simply never report.
@SuppressLint("InlinedApi")
object Outputs {
    private val BLUETOOTH = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID
    )
    private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET)
    private val USB = setOf(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_DOCK)

    data class Device(val type: Int, val name: String)

    /**
     * [devices] is either the route for music (Android 13+, usually one device) or every output; in the
     * latter case Bluetooth wins over wired, then USB, then the speaker, as Android routes music.
     */
    fun label(devices: List<Device>): String {
        devices.firstOrNull { it.type in BLUETOOTH }?.let { return it.name.ifBlank { "Bluetooth" } }
        if (devices.any { it.type in WIRED }) return "Headphones"
        devices.firstOrNull { it.type in USB }?.let { return it.name.ifBlank { "USB audio" } }
        return "Phone speaker"
    }

    /** Whether music goes to a Bluetooth device, the only time Now playing names the output. */
    fun bluetooth(devices: List<Device>): Boolean = devices.any { it.type in BLUETOOTH }
}
