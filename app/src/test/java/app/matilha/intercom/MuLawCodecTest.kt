// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.audio.MuLawCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MuLawCodecTest {

    private val codec = MuLawCodec()

    @Test
    fun `silencio continua silencio`() {
        val decoded = codec.decode(codec.encode(ShortArray(320)))
        assertTrue(decoded.all { abs(it.toInt()) <= 16 })
    }

    @Test
    fun `ida e volta preserva o sinal e a ordem de grandeza`() {
        val samples = shortArrayOf(0, 100, 500, 2000, 8000, 20000, 32767, -100, -500, -2000, -8000, -20000, -32768)
        val decoded = codec.decode(codec.encode(samples))
        for (i in samples.indices) {
            val original = samples[i].toInt()
            val roundTrip = decoded[i].toInt()
            assertEquals(
                "sinal de $original",
                Integer.signum(original),
                Integer.signum(roundTrip)
            )
            // µ-law é logarítmico: erro relativo pequeno, maior nos extremos.
            val tolerance = maxOf(64, abs(original) / 6)
            assertTrue(
                "original=$original volta=$roundTrip",
                abs(original - roundTrip) <= tolerance
            )
        }
    }

    @Test
    fun `quadro de 20 ms vira 320 bytes`() {
        assertEquals(320, codec.encode(ShortArray(320)).size)
        assertEquals(320, codec.decode(ByteArray(320)).size)
    }
}
