// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * Roteamento de áudio da sessão: modo de comunicação e escolha do fone.
 *
 * Só UM microfone funciona por vez: o do dispositivo de comunicação
 * escolhido. Com dois fones Bluetooth no mesmo celular (compartilhamento
 * de áudio), os dois podem escutar, mas só um fala pelo grupo.
 */
class AudioRouting(context: Context) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var active = false

    @Volatile
    var currentDeviceName: String = "Alto-falante do celular"
        private set

    fun start() {
        if (active) return
        active = true
        previousMode = audioManager.mode
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        selectCommunicationDevice()
    }

    fun stop() {
        if (!active) return
        active = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            }
        }
        audioManager.mode = previousMode
    }

    private fun selectCommunicationDevice() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = runCatching { audioManager.availableCommunicationDevices }
                .getOrDefault(emptyList())
            val chosen = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
                ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
                ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            if (chosen != null) {
                val ok = runCatching { audioManager.setCommunicationDevice(chosen) }
                    .getOrDefault(false)
                currentDeviceName = describe(chosen) + if (ok) "" else " (não confirmado)"
                return
            }
            currentDeviceName = "Alto-falante do celular"
        } else {
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothScoAvailableOffCall) {
                runCatching {
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                }
                currentDeviceName = "Fone Bluetooth (se conectado)"
            } else {
                currentDeviceName = "Alto-falante do celular"
            }
        }
    }

    private fun describe(device: AudioDeviceInfo): String {
        val name = device.productName?.toString()?.trim().orEmpty()
        val kind = when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET ->
                "Fone Bluetooth"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES ->
                "Fone com fio"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "Fone USB"
            else -> "Áudio do celular"
        }
        return if (name.isNotEmpty() && !name.equals(kind, ignoreCase = true)) {
            "$kind: $name"
        } else kind
    }
}
