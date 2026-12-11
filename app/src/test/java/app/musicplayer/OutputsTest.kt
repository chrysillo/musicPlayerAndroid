package app.musicplayer

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputsTest {
    private fun d(type: Int, name: String = "") = Outputs.Device(type, name)

    @Test fun bluetoothWins() {
        assertEquals("Car", Outputs.label(listOf(d(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), d(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Car"))))
        assertEquals("Bluetooth", Outputs.label(listOf(d(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))))
    }

    @Test fun wiredThenSpeaker() {
        assertEquals("Headphones", Outputs.label(listOf(d(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), d(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))))
        assertEquals("Phone speaker", Outputs.label(listOf(d(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))))
        assertEquals("Phone speaker", Outputs.label(emptyList()))
    }

    @Test fun bluetoothOnlyForBluetooth() {
        assertTrue(Outputs.bluetooth(listOf(d(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), d(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Car"))))
        assertTrue(Outputs.bluetooth(listOf(d(AudioDeviceInfo.TYPE_BLE_HEADSET))))
        assertFalse(Outputs.bluetooth(listOf(d(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))))
        assertFalse(Outputs.bluetooth(listOf(d(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))))
        assertFalse(Outputs.bluetooth(emptyList()))
    }
}
