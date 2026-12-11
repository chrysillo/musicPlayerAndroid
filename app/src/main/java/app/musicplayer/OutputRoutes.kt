package app.musicplayer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Watches audio outputs come and go, only to show where music is playing. It never starts, stops
 * or seeks playback; the player's own becoming-noisy handling pauses on a disconnect.
 */
class OutputRoutes(context: Context, private val onChange: (String) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
    }

    fun start() {
        audio.registerAudioDeviceCallback(callback, handler)
        refresh()
    }

    fun stop() {
        audio.unregisterAudioDeviceCallback(callback)
        handler.removeCallbacksAndMessages(null)
    }

    // A route change can land a moment after the device list changes, so look again shortly after.
    fun refresh() {
        onChange(current())
        handler.postDelayed({ onChange(current()) }, 1500)
    }

    private fun current(): String {
        val devices = if (Build.VERSION.SDK_INT >= 33) {
            try {
                audio.getAudioDevicesForAttributes(music)
            } catch (e: SecurityException) {
                audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            }
        } else {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        return Outputs.label(devices.map { Outputs.Device(it.type, it.productName?.toString() ?: "") })
    }
}
