// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.audio.VoiceFilter
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class VoiceFilterTest {
    private fun sine(freq: Double, amplitude: Double, frames: Int): List<ShortArray> {
        var phase = 0.0
        return List(frames) {
            ShortArray(320) {
                val v = sin(phase) * amplitude
                phase += 2 * PI * freq / 16000.0
                v.toInt().toShort()
            }
        }
    }

    private fun rms(samples: ShortArray): Double =
        sqrt(samples.sumOf { it.toDouble() * it } / samples.size)

    @Test
    fun `grave de vento e motor e cortado`() {
        val filter = VoiceFilter()
        var last = ShortArray(0)
        for (frame in sine(50.0, 12000.0, 50)) last = filter.process(frame.copyOf())
        assertTrue("50 Hz deveria cair muito, rms=${rms(last)}", rms(last) < 2500)
    }

    @Test
    fun `voz baixa e levantada pelo nivelador`() {
        val filter = VoiceFilter()
        var last = ShortArray(0)
        for (frame in sine(400.0, 1500.0, 200)) last = filter.process(frame.copyOf())
        assertTrue("voz baixa deveria subir, rms=${rms(last)}", rms(last) > 1600)
    }

    @Test
    fun `grito nao estoura`() {
        val filter = VoiceFilter()
        var peak = 0
        for (frame in sine(400.0, 32000.0, 100)) {
            val out = filter.process(frame.copyOf())
            peak = maxOf(peak, out.maxOf { abs(it.toInt()) })
        }
        assertTrue("pico deveria ficar abaixo do clip, pico=$peak", peak < 32767)
    }
}
