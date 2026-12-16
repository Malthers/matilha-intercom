// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

/**
 * Mistura das vozes na reprodução, sem alocar nada por quadro: quem chama
 * reaproveita o acumulador [IntArray] e a saída [ShortArray].
 *
 * Cada remetente entra com seu ganho individual (0% a 200%; silenciado
 * para mim é 0%), a soma é feita em inteiros largos (sem estouro de
 * 16 bits) e o resultado passa pelo volume geral do grupo e por um
 * limitador suave, para dois lobos a 200% falando juntos não
 * distorcerem por saturação dura.
 */
object VoiceMixer {

    // Acima disto o limitador comprime de forma suave até o teto de
    // 16 bits, em vez de cortar a onda de uma vez.
    private const val LIMIT_THRESHOLD = 26_000
    private const val LIMIT_CEILING = 32_767

    /**
     * Soma [frame] no acumulador com o ganho individual do remetente.
     * Ganho 0% (ou silenciado) não soma nada.
     */
    fun mixInto(accumulator: IntArray, frame: ShortArray, gainPercent: Int) {
        val gain = gainPercent.coerceIn(0, 200)
        if (gain == 0) return
        val count = minOf(accumulator.size, frame.size)
        if (gain == 100) {
            for (i in 0 until count) accumulator[i] += frame[i].toInt()
        } else {
            for (i in 0 until count) {
                accumulator[i] += frame[i].toInt() * gain / 100
            }
        }
    }

    /**
     * Fecha a mistura: aplica o volume geral do grupo (0% a 100%) e o
     * limitador suave, escrevendo PCM de 16 bits em [out].
     */
    fun finalize(accumulator: IntArray, out: ShortArray, groupVolumePercent: Int) {
        val groupGain = groupVolumePercent.coerceIn(0, 100)
        val count = minOf(accumulator.size, out.size)
        for (i in 0 until count) {
            val scaled = if (groupGain == 100) {
                accumulator[i]
            } else {
                // Long para a multiplicação não estourar com muitos remetentes.
                (accumulator[i].toLong() * groupGain / 100).toInt()
            }
            out[i] = softLimit(scaled)
        }
    }

    /** Limitador suave: reto até o limiar, comprimindo acima dele. */
    fun softLimit(sample: Int): Short {
        val magnitude = if (sample < 0) -sample.toLong() else sample.toLong()
        if (magnitude <= LIMIT_THRESHOLD) return sample.toShort()
        val excess = magnitude - LIMIT_THRESHOLD
        val headroom = (LIMIT_CEILING - LIMIT_THRESHOLD).toLong()
        // Curva assintótica: aproxima do teto sem nunca passar dele.
        val limited = LIMIT_THRESHOLD + excess * headroom / (excess + headroom)
        val clamped = limited.coerceAtMost(LIMIT_CEILING.toLong())
        return (if (sample < 0) -clamped else clamped).toShort()
    }
}
