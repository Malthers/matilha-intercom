// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import kotlin.math.sqrt

/**
 * Qualidade de voz barata, sem biblioteca: três passos leves por quadro
 * de 20 ms, custo de CPU desprezível.
 *
 * 1. **Corta o grave do vento e do motor** (passa-alta de 120 Hz): é o
 *    ruído que mais atrapalha dentro do capacete e não carrega voz.
 * 2. **Nivelador lento**: aproxima o volume da voz de um alvo fixo, para
 *    quem fala baixo chegar audível e quem grita não estourar. O ganho
 *    muda devagar (sem "pumping") e fica entre 0,5x e 2,0x.
 * 3. **Limitador suave** no fim, para picos não cliparem no µ-law.
 */
class VoiceFilter {
    // Passa-alta de um polo: y = a * (yAnterior + x - xAnterior).
    private var previousInput: Double = 0.0
    private var previousOutput: Double = 0.0

    private var gain: Double = 1.0

    fun reset() {
        previousInput = 0.0
        previousOutput = 0.0
        gain = 1.0
    }

    /** Processa no lugar e devolve o mesmo quadro. */
    fun process(samples: ShortArray): ShortArray {
        if (samples.isEmpty()) return samples

        // 1) Passa-alta 120 Hz em 16 kHz.
        val alpha = 0.954
        var sumSquares = 0.0
        for (i in samples.indices) {
            val x = samples[i].toDouble()
            val y = alpha * (previousOutput + x - previousInput)
            previousInput = x
            previousOutput = y
            samples[i] = y.toInt().coerceIn(-32768, 32767).toShort()
            sumSquares += y * y
        }

        // 2) Nivelador: só ajusta quando há voz de verdade no quadro,
        // para não amplificar silêncio/ruído de fundo.
        val rms = sqrt(sumSquares / samples.size)
        if (rms > SPEECH_RMS_FLOOR) {
            val desired = (TARGET_RMS / rms).coerceIn(MIN_GAIN, MAX_GAIN)
            // Sobe devagar, desce um pouco mais rápido (protege de grito).
            val rate = if (desired > gain) 0.04 else 0.12
            gain += (desired - gain) * rate
        }

        // 3) Ganho + limitador suave.
        if (gain != 1.0) {
            for (i in samples.indices) {
                val v = samples[i] * gain
                samples[i] = softLimit(v).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
        return samples
    }

    private fun softLimit(v: Double): Double {
        val knee = 24000.0
        val abs = kotlin.math.abs(v)
        if (abs <= knee) return v
        val over = abs - knee
        val compressed = knee + over / (1.0 + over / 8000.0)
        return if (v < 0) -compressed else compressed
    }

    companion object {
        private const val TARGET_RMS = 4200.0
        private const val SPEECH_RMS_FLOOR = 350.0
        private const val MIN_GAIN = 0.5
        private const val MAX_GAIN = 2.0
    }
}
