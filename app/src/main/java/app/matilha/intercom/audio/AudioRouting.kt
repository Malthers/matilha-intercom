// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Roteamento de áudio da sessão: modo de comunicação e escolha do fone.
 *
 * Prioridade: fone/intercomunicador Bluetooth (com microfone) > fone com
 * fio/USB > fone só de escuta (Bluetooth A2DP ou com fio, microfone do
 * celular) > alto-falante do celular. Nunca o fone de chamada (earpiece):
 * quem está de moto não pode ficar com o celular no ouvido.
 *
 * A escolha não é feita uma vez só: o roteamento vigia aparelhos que
 * conectam/desconectam durante a sessão e troca sozinho, com novas
 * tentativas nos primeiros segundos (o perfil de ligação Bluetooth pode
 * demorar a aparecer depois que o modo de comunicação liga).
 *
 * Só UM microfone funciona por vez: o do dispositivo escolhido. Com dois
 * fones Bluetooth no mesmo celular (compartilhamento de áudio), os dois
 * podem escutar, mas só um fala pelo grupo.
 */
class AudioRouting(context: Context) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var active = false
    private var lastRouteKey: String = ""

    /** Chamado quando o aparelho de áudio muda (para atualizar tela/motor). */
    var onRouteChanged: (() -> Unit)? = null

    @Volatile
    var currentDeviceName: String = "Alto-falante do celular"
        private set

    @Volatile
    var preferredInputDevice: AudioDeviceInfo? = null
        private set

    @Volatile
    var preferredOutputDevice: AudioDeviceInfo? = null
        private set

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            handler.post { selectCommunicationDevice() }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            handler.post { selectCommunicationDevice() }
        }
    }

    private val retryRunnable = Runnable { selectCommunicationDevice() }

    // Guardado como Any: o tipo do listener só existe no Android 12+.
    private var communicationListener: Any? = null

    fun start() {
        if (active) return
        active = true
        previousMode = audioManager.mode
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        runCatching {
            audioManager.registerAudioDeviceCallback(deviceCallback, handler)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val listener = object : AudioManager.OnCommunicationDeviceChangedListener {
                    override fun onCommunicationDeviceChanged(device: AudioDeviceInfo?) {
                        handler.post { selectCommunicationDevice() }
                    }
                }
                communicationListener = listener
                audioManager.addOnCommunicationDeviceChangedListener(
                    { command -> handler.post(command) },
                    listener
                )
            }
        }
        selectCommunicationDevice()
        // O perfil de ligação (SCO) pode aparecer com atraso: tenta de novo.
        for (delay in RETRY_DELAYS_MS) {
            handler.postDelayed(retryRunnable, delay)
        }
    }

    fun stop() {
        if (!active) return
        active = false
        handler.removeCallbacks(retryRunnable)
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val listener = communicationListener
                    as? AudioManager.OnCommunicationDeviceChangedListener
                if (listener != null) {
                    audioManager.removeOnCommunicationDeviceChangedListener(listener)
                }
                communicationListener = null
            }
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
                audioManager.isSpeakerphoneOn = false
            }
        }
        preferredInputDevice = null
        preferredOutputDevice = null
        lastRouteKey = ""
        audioManager.mode = previousMode
    }

    /**
     * Reafirma a rota certa. Chamado periodicamente pelo serviço: se um fone
     * conectou e o Android voltou para o fone de chamada, corrige na hora.
     */
    fun ensureRoute() {
        if (active) selectCommunicationDevice()
    }

    private fun selectCommunicationDevice() {
        if (!active) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            selectModern()
        } else {
            selectLegacy()
        }
    }

    private fun selectModern() {
        val devices = runCatching { audioManager.availableCommunicationDevices }
            .getOrDefault(emptyList())
        val chosen = devices
            .filter { devicePriority(it.type) < Int.MAX_VALUE }
            .minByOrNull { devicePriority(it.type) }

        // Fone só de escuta (sem microfone de ligação): Bluetooth A2DP ou
        // fone com fio comum. Só entra se não houver fone com microfone.
        val listenOnly = if (chosen == null ||
            chosen.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        ) {
            outputDevices().firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
            }
        } else null

        if (listenOnly != null) {
            // Sem dispositivo de comunicação forçado: a voz sai pelo fone
            // de escuta (preferido na reprodução) e o microfone é o do
            // celular. Nada de fone de chamada.
            runCatching { audioManager.clearCommunicationDevice() }
            preferredOutputDevice = listenOnly
            preferredInputDevice = inputDevices().firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
            }
            updateRoute("listen:${listenOnly.id}", describe(listenOnly))
            return
        }

        if (chosen == null) {
            preferredInputDevice = null
            preferredOutputDevice = null
            updateRoute("none", "Alto-falante do celular")
            return
        }

        val current = runCatching { audioManager.communicationDevice }.getOrNull()
        if (current?.id != chosen.id) {
            runCatching { audioManager.setCommunicationDevice(chosen) }
        }
        preferredOutputDevice = outputDevices().firstOrNull { it.id == chosen.id }
            ?: outputDevices().firstOrNull { it.type == chosen.type }
            ?: chosen
        preferredInputDevice = inputDevices().firstOrNull { it.type == chosen.type }
            ?: inputDevices().firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val actual = runCatching { audioManager.communicationDevice }.getOrNull()
        updateRoute(
            "comm:${chosen.id}",
            describe(actual ?: chosen)
        )
    }

    private fun selectLegacy() {
        @Suppress("DEPRECATION")
        val bluetoothAvailable = runCatching {
            audioManager.isBluetoothScoAvailableOffCall
        }.getOrDefault(false)
        val bluetoothInput = inputDevices().firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        }
        val wired = outputDevices().firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        when {
            bluetoothAvailable && bluetoothInput != null -> {
                @Suppress("DEPRECATION")
                runCatching {
                    audioManager.startBluetoothSco()
                    audioManager.isBluetoothScoOn = true
                    audioManager.isSpeakerphoneOn = false
                }
                preferredInputDevice = bluetoothInput
                preferredOutputDevice = outputDevices().firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                }
                updateRoute("legacy-bt", "Fone Bluetooth")
            }
            wired != null -> {
                @Suppress("DEPRECATION")
                runCatching { audioManager.isSpeakerphoneOn = false }
                preferredOutputDevice = wired
                preferredInputDevice = inputDevices().firstOrNull {
                    it.type == wired.type
                } ?: inputDevices().firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
                }
                updateRoute("legacy-wired:${wired.id}", describe(wired))
            }
            else -> {
                // Sem fone: alto-falante, nunca o fone de chamada.
                @Suppress("DEPRECATION")
                runCatching { audioManager.isSpeakerphoneOn = true }
                preferredInputDevice = inputDevices().firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
                }
                preferredOutputDevice = outputDevices().firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                updateRoute("legacy-speaker", "Alto-falante do celular")
            }
        }
    }

    private fun updateRoute(key: String, name: String) {
        currentDeviceName = name
        if (key != lastRouteKey) {
            lastRouteKey = key
            onRouteChanged?.invoke()
        }
    }

    private fun inputDevices(): List<AudioDeviceInfo> =
        runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        }.getOrDefault(emptyList())

    private fun outputDevices(): List<AudioDeviceInfo> =
        runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())

    private fun describe(device: AudioDeviceInfo): String {
        val name = device.productName?.toString()?.trim().orEmpty()
        val kind = when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Fone Bluetooth"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES ->
                "Fone com fio"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "Fone USB"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Alto-falante do celular"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Fone de chamada do celular"
            else -> "Áudio do celular"
        }
        return if (name.isNotEmpty() && !name.equals(kind, ignoreCase = true) &&
            device.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        ) {
            "$kind: $name"
        } else kind
    }

    companion object {
        private val RETRY_DELAYS_MS = longArrayOf(500, 1_500, 3_000, 6_000)

        /**
         * Ordem de preferência do aparelho de comunicação (menor = melhor).
         * Fone de chamada (earpiece) nunca é escolhido.
         */
        fun devicePriority(type: Int): Int = when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 0
            AudioDeviceInfo.TYPE_BLE_HEADSET -> 1
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> 2
            AudioDeviceInfo.TYPE_USB_HEADSET -> 3
            AudioDeviceInfo.TYPE_HEARING_AID -> 4
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 5
            else -> Int.MAX_VALUE
        }
    }
}
