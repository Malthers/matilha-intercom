// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

/**
 * Codificador de um quadro de voz (20 ms, 16 kHz, mono).
 * A interface existe para um OpusCodec entrar no futuro sem mexer no resto.
 */
interface Codec {
    fun encode(pcm: ShortArray): ByteArray
    fun decode(bytes: ByteArray): ShortArray
}

/**
 * µ-law (G.711): cada amostra de 16 bits vira 1 byte. Metade do tamanho do
 * PCM puro, o que ajuda na borda do alcance do Wi-Fi, e simples o bastante
 * para funcionar em qualquer Android sem biblioteca externa.
 */
class MuLawCodec : Codec {

    override fun encode(pcm: ShortArray): ByteArray {
        val out = ByteArray(pcm.size)
        for (i in pcm.indices) out[i] = encodeSample(pcm[i].toInt())
        return out
    }

    override fun decode(bytes: ByteArray): ShortArray {
        val out = ShortArray(bytes.size)
        for (i in bytes.indices) out[i] = decodeSample(bytes[i]).toShort()
        return out
    }

    companion object {
        private const val BIAS = 0x84
        private const val CLIP = 32635

        fun encodeSample(sampleIn: Int): Byte {
            var sample = sampleIn.coerceIn(-CLIP, CLIP)
            val sign = if (sample < 0) {
                sample = -sample
                0x80
            } else 0
            sample += BIAS
            var exponent = 7
            var mask = 0x4000
            while (exponent > 0 && (sample and mask) == 0) {
                exponent--
                mask = mask shr 1
            }
            val mantissa = (sample shr (exponent + 3)) and 0x0F
            return (sign or (exponent shl 4) or mantissa).inv().toByte()
        }

        fun decodeSample(byteIn: Byte): Int {
            val value = byteIn.toInt().inv() and 0xFF
            val sign = value and 0x80
            val exponent = (value shr 4) and 0x07
            val mantissa = value and 0x0F
            var sample = ((mantissa shl 3) + BIAS) shl exponent
            sample -= BIAS
            return if (sign != 0) -sample else sample
        }
    }
}
