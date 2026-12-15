// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import android.media.AudioDeviceInfo
import app.matilha.intercom.audio.AudioRouting
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRoutingPriorityTest {

    @Test
    fun bluetoothHeadsetWinsOverEverything() {
        val bluetooth = AudioRouting.devicePriority(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        assertTrue(bluetooth < AudioRouting.devicePriority(AudioDeviceInfo.TYPE_WIRED_HEADSET))
        assertTrue(bluetooth < AudioRouting.devicePriority(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertTrue(bluetooth < AudioRouting.devicePriority(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    }

    @Test
    fun wiredHeadsetWinsOverSpeaker() {
        assertTrue(
            AudioRouting.devicePriority(AudioDeviceInfo.TYPE_WIRED_HEADSET) <
                AudioRouting.devicePriority(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        )
    }

    @Test
    fun earpieceIsNeverChosen() {
        assertTrue(
            AudioRouting.devicePriority(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) ==
                Int.MAX_VALUE
        )
    }
}
