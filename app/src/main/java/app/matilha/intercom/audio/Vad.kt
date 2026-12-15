// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import kotlin.math.sqrt

/**
 * Detecção de voz simples por energia (RMS), com limiar que se adapta ao
 * ruído de fundo (vento, motor) e "hangover": depois que a fala para, o
 * microfone continua aberto por ~400 ms para não cortar o fim das palavras.
 */
class Vad {

    /** 0..100; maior = abre o microfone com voz mais baixa. */
    @Volatile
    var sensitivity: Int = 50

    private var noiseFloorRms = 120.0
    private var hangoverFramesLeft = 0

    /** true se este quadro deve ser transmitido. */
    fun shouldTransmit(pcm: ShortArray): Boolean {
        val rms = rmsOf(pcm)
        val threshold = thresholdRms()
        if (rms > threshold) {
            hangoverFramesLeft = HANGOVER_FRAMES
            return true
        }
        // Adapta o piso de ruído devagar, só quando não há fala.
        noiseFloorRms = (noiseFloorRms * 0.97 + rms * 0.03).coerceIn(40.0, 4000.0)
        if (hangoverFramesLeft > 0) {
            hangoverFramesLeft--
            return true
        }
        return false
    }

    fun reset() {
        hangoverFramesLeft = 0
    }

    private fun thresholdRms(): Double {
        // Sensibilidade 0 -> limiar alto (só voz bem alta);
        // sensibilidade 100 -> limiar baixo (voz baixa já abre).
        val base = 900.0 - sensitivity.coerceIn(0, 100) * 7.0 // 900 .. 200
        return maxOf(base, noiseFloorRms * 2.2)
    }

    companion object {
        const val HANGOVER_FRAMES = 20 // 20 quadros de 20 ms = 400 ms

        fun rmsOf(pcm: ShortArray): Double {
            if (pcm.isEmpty()) return 0.0
            var sum = 0.0
            for (sample in pcm) sum += sample.toDouble() * sample.toDouble()
            return sqrt(sum / pcm.size)
        }
    }
}
