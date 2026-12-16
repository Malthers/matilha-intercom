// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.audio.VoiceMixer
import app.matilha.intercom.data.ParticipantVolumes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParticipantVolumeTest {

    private class FakePrefs : ParticipantVolumes.Prefs {
        val ints = HashMap<String, Int>()
        val booleans = HashMap<String, Boolean>()
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun putInt(key: String, value: Int) {
            ints[key] = value
        }
        override fun getBoolean(key: String, default: Boolean): Boolean =
            booleans[key] ?: default
        override fun putBoolean(key: String, value: Boolean) {
            booleans[key] = value
        }
    }

    private fun mix(framesWithGain: List<Pair<ShortArray, Int>>, group: Int = 100): ShortArray {
        val size = framesWithGain.maxOfOrNull { it.first.size } ?: 0
        val accumulator = IntArray(size)
        for ((frame, gain) in framesWithGain) VoiceMixer.mixInto(accumulator, frame, gain)
        val out = ShortArray(size)
        VoiceMixer.finalize(accumulator, out, group)
        return out
    }

    @Test
    fun `apelido novo comeca em 100 por cento e sem silencio`() {
        val volumes = ParticipantVolumes(FakePrefs())
        assertEquals(100, volumes.percentFor("Pedro"))
        assertFalse(volumes.isMutedForMe("Pedro"))
        assertEquals(100, volumes.effectivePercentFor("Pedro"))
    }

    @Test
    fun `ajuste persiste por apelido e nao vaza para outro`() {
        val prefs = FakePrefs()
        ParticipantVolumes(prefs).apply {
            setPercent("Pedro", 150)
            setMutedForMe("Ana", true)
        }
        // Nova instância sobre o mesmo armazenamento: como reabrir o app.
        val reopened = ParticipantVolumes(prefs)
        assertEquals(150, reopened.percentFor("Pedro"))
        assertTrue(reopened.isMutedForMe("Ana"))
        assertEquals(100, reopened.percentFor("Ana"))
        assertFalse(reopened.isMutedForMe("Pedro"))
    }

    @Test
    fun `apelido duplicado e variacao de caixa compartilham o ajuste`() {
        val volumes = ParticipantVolumes(FakePrefs())
        volumes.setPercent("Pedro", 60)
        assertEquals(60, volumes.percentFor(" pedro "))
        assertEquals(60, volumes.percentFor("PEDRO"))
    }

    @Test
    fun `percentual e limitado a faixa de 0 a 200`() {
        val volumes = ParticipantVolumes(FakePrefs())
        volumes.setPercent("Pedro", 500)
        assertEquals(200, volumes.percentFor("Pedro"))
        volumes.setPercent("Pedro", -10)
        assertEquals(0, volumes.percentFor("Pedro"))
    }

    @Test
    fun `silenciar so para mim zera o ganho sem apagar o volume`() {
        val volumes = ParticipantVolumes(FakePrefs())
        volumes.setPercent("Pedro", 180)
        volumes.setMutedForMe("Pedro", true)
        assertEquals(0, volumes.effectivePercentFor("Pedro"))
        assertEquals(180, volumes.percentFor("Pedro"))
        volumes.setMutedForMe("Pedro", false)
        assertEquals(180, volumes.effectivePercentFor("Pedro"))
    }

    @Test
    fun `ganho 0 nao soma, 100 mantem e 200 dobra`() {
        val frame = shortArrayOf(1000, -2000, 500)
        assertEquals(listOf<Short>(0, 0, 0), mix(listOf(frame to 0)).toList())
        assertEquals(listOf<Short>(1000, -2000, 500), mix(listOf(frame to 100)).toList())
        assertEquals(listOf<Short>(2000, -4000, 1000), mix(listOf(frame to 200)).toList())
        assertEquals(listOf<Short>(500, -1000, 250), mix(listOf(frame to 50)).toList())
    }

    @Test
    fun `mudar um participante nao afeta o outro`() {
        val a = shortArrayOf(1000)
        val b = shortArrayOf(1000)
        assertEquals(2000, mix(listOf(a to 100, b to 100))[0].toInt())
        assertEquals(1000, mix(listOf(a to 0, b to 100))[0].toInt())
        assertEquals(3000, mix(listOf(a to 200, b to 100))[0].toInt())
    }

    @Test
    fun `dois em 200 por cento no pico nao estouram nem invertem o sinal`() {
        val loud = ShortArray(320) { 30_000 }
        val loudNegative = ShortArray(320) { -30_000 }
        val out = mix(listOf(loud to 200, loud to 200))
        assertTrue(out.all { it in 26_000..32_767 })
        val outNegative = mix(listOf(loudNegative to 200, loudNegative to 200))
        assertTrue(outNegative.all { it in -32_767..-26_000 })
    }

    @Test
    fun `muitos falando juntos continuam dentro de 16 bits`() {
        val loud = ShortArray(320) { Short.MAX_VALUE }
        val out = mix(List(20) { loud to 200 })
        assertTrue(out.all { it in 0..32_767 })
    }

    @Test
    fun `volume geral do grupo continua valendo depois do individual`() {
        val frame = shortArrayOf(10_000)
        assertEquals(10_000, mix(listOf(frame to 200), group = 50)[0].toInt())
        assertEquals(0, mix(listOf(frame to 200), group = 0)[0].toInt())
    }

    @Test
    fun `limitador e reto abaixo do limiar e suave acima`() {
        assertEquals(20_000, VoiceMixer.softLimit(20_000).toInt())
        assertEquals(-20_000, VoiceMixer.softLimit(-20_000).toInt())
        val justAbove = VoiceMixer.softLimit(27_000).toInt()
        assertTrue(justAbove in 26_000..27_000)
        assertTrue(VoiceMixer.softLimit(1_000_000).toInt() <= 32_767)
        assertTrue(VoiceMixer.softLimit(-1_000_000).toInt() >= -32_767)
    }
}
