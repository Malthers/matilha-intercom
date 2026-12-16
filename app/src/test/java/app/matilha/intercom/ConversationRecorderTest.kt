// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.audio.ConversationRecorder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ConversationRecorderTest {

    @Test
    fun `cabecalho WAV tem formato e tamanhos certos`() {
        val header = ConversationRecorder.wavHeader(32000)
        assertEquals(44, header.size)
        assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(header, 36, 4, Charsets.US_ASCII))
        fun intAt(offset: Int): Long =
            (0..3).sumOf { (header[offset + it].toLong() and 0xFF) shl (8 * it) }
        assertEquals(36 + 32000, intAt(4))
        assertEquals(16000, intAt(24))
        assertEquals(32000, intAt(40))
    }

    @Test
    fun `duracao sai do tamanho do arquivo`() {
        val file = File.createTempFile("matilha", ".wav")
        try {
            file.writeBytes(ByteArray(44 + 32000 * 3))
            assertEquals(3, ConversationRecorder.durationSeconds(file))
        } finally {
            file.delete()
        }
    }
}
