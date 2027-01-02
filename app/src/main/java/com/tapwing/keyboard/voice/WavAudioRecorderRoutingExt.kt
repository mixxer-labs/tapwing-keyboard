// SPDX-License-Identifier: MIT

package com.tapwing.keyboard.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.delay

internal class AudioSessionHandle(
    val audioManager: AudioManager?,
    val focusRequest: AudioFocusRequest?,
    val usedCommunicationDevice: Boolean,
    val usedBluetoothSco: Boolean,
    val deviceCallback: AudioDeviceCallback? = null,
    val focusDenied: Boolean = false
)

@SuppressLint("MissingPermission")
internal suspend fun acquireAudioRoutingAndFocus(
    appContext: Context?,
    capture: WavAudioRecorder.Capture,
    onAutoStop: ((WavStopReason) -> Unit)?
): AudioSessionHandle {
    val am = runCatching {
        appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }.getOrNull() ?: return AudioSessionHandle(null, null, false, false)

    val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (WavAudioRecorder.shouldStopForFocusChange(change) && !capture.stop) {
            capture.stopReason = WavStopReason.AUDIO_FOCUS_LOST
            capture.stop = true
            onAutoStop?.invoke(WavStopReason.AUDIO_FOCUS_LOST)
        }
    }
    // The request result must be honored (Issue #354): a denied or
    // failed exclusive-focus request is a visible failure, not a
    // silent recording without focus. setAcceptsDelayedFocusGain(false)
    // keeps the outcome synchronous, so no delayed-gain limbo either.
    var focusDenied = false
    val focusReq: AudioFocusRequest? = try {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()
        if (WavAudioRecorder.isFocusGranted(am.requestAudioFocus(req))) req else {
            focusDenied = true
            null
        }
    } catch (ignored: Exception) {
        focusDenied = true
        null
    }

    var usedCommDevice = false
    var usedSco = false
    var activeBtDeviceId: Int? = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try {
            val btDevice = am.availableCommunicationDevices.firstOrNull { dev ->
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            if (btDevice != null) {
                usedCommDevice = am.setCommunicationDevice(btDevice)
                if (usedCommDevice) {
                    activeBtDeviceId = btDevice.id
                    repeat(10) {
                        val current = runCatching { am.communicationDevice }.getOrNull()
                        if (current?.id == btDevice.id) return@repeat
                        delay(40L)
                    }
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    } else {
        try {
            @Suppress("DEPRECATION")
            val hasBtInput = am.isBluetoothScoAvailableOffCall &&
                am.getDevices(AudioManager.GET_DEVICES_INPUTS).any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
            if (hasBtInput) {
                @Suppress("DEPRECATION")
                am.startBluetoothSco()
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = true
                usedSco = true
                repeat(10) {
                    @Suppress("DEPRECATION")
                    if (am.isBluetoothScoOn) return@repeat
                    delay(40L)
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    val devCallback = if (usedCommDevice || usedSco) {
        object : AudioDeviceCallback() {
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                val lostBt = WavAudioRecorder.shouldStopForDeviceRemoval(
                    removedIds = removedDevices.map { it.id }.toSet(),
                    removedTypes = removedDevices.map { it.type }.toSet(),
                    activeBtDeviceId = activeBtDeviceId
                )
                if (lostBt && !capture.stop) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        try { am.clearCommunicationDevice() } catch (_: Throwable) {}
                    }
                    capture.stopReason = WavStopReason.DEVICE_DISCONNECTED
                    capture.stop = true
                    onAutoStop?.invoke(WavStopReason.DEVICE_DISCONNECTED)
                }
            }
        }.also { cb -> try { am.registerAudioDeviceCallback(cb, null) } catch (_: Throwable) {} }
    } else null

    return AudioSessionHandle(am, focusReq, usedCommDevice, usedSco, devCallback, focusDenied)
}

internal fun releaseAudioRoutingAndFocus(handle: AudioSessionHandle) {
    val am = handle.audioManager ?: return
    handle.deviceCallback?.let { cb ->
        try { am.unregisterAudioDeviceCallback(cb) } catch (_: Throwable) {}
    }
    if (handle.usedCommunicationDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try { am.clearCommunicationDevice() } catch (_: Throwable) {}
    }
    if (handle.usedBluetoothSco) {
        try {
            @Suppress("DEPRECATION")
            am.isBluetoothScoOn = false
            @Suppress("DEPRECATION")
            am.stopBluetoothSco()
        } catch (_: Throwable) {
        }
    }
    handle.focusRequest?.let { req ->
        try { am.abandonAudioFocusRequest(req) } catch (_: Throwable) {}
    }
}
