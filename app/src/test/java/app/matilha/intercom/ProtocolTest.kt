// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.net.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun `pacote de texto ida e volta`() {
        val bytes = Protocol.buildText(Protocol.TYPE_HELLO, 0, 513, "token-123\nPedro")
        val packet = Protocol.parse(bytes, bytes.size)!!
        assertEquals(Protocol.TYPE_HELLO, packet.type)
        assertEquals(0, packet.senderId)
        assertEquals(513, packet.sequence)
        assertEquals("token-123\nPedro", packet.payloadText())
    }

    @Test
    fun `sequencia usa os 16 bits`() {
        val bytes = Protocol.build(Protocol.TYPE_PING, 3, 0x1FFFF)
        val packet = Protocol.parse(bytes, bytes.size)!!
        assertEquals(0xFFFF, packet.sequence)
        assertEquals(3, packet.senderId)
    }

    @Test
    fun `pacotes malformados sao recusados`() {
        assertNull(Protocol.parse(ByteArray(4), 4)) // curto demais
        val wrongMagic = Protocol.build(Protocol.TYPE_PING, 0, 1)
        wrongMagic[0] = 0x00
        assertNull(Protocol.parse(wrongMagic, wrongMagic.size))
        val unknownType = Protocol.build(99, 0, 1)
        assertNull(Protocol.parse(unknownType, unknownType.size))
        val highSender = Protocol.build(Protocol.TYPE_PING, 200, 1)
        assertEquals(200, Protocol.parse(highSender, highSender.size)!!.senderId)
        val oversized = ByteArray(Protocol.MAX_PACKET_SIZE + 1)
        assertNull(Protocol.parse(oversized, oversized.size))
    }

    @Test
    fun `audio precisa ter exatamente um quadro`() {
        val good = Protocol.build(Protocol.TYPE_AUDIO, 1, 7, ByteArray(320))
        assertTrue(Protocol.parse(good, good.size) != null)
        val short = Protocol.build(Protocol.TYPE_AUDIO, 1, 7, ByteArray(100))
        assertNull(Protocol.parse(short, short.size))
    }

    @Test
    fun `apelido e limpo e limitado`() {
        assertEquals("Pedro", Protocol.sanitizeNickname("  Pedro  "))
        assertEquals("Lobo", Protocol.sanitizeNickname(""))
        assertEquals("Lobo", Protocol.sanitizeNickname("\n\t "))
        assertEquals("AnaMaria", Protocol.sanitizeNickname("Ana\nMaria"))
        assertEquals(24, Protocol.sanitizeNickname("a".repeat(40)).length)
    }

    @Test
    fun `lista de participantes ida e volta`() {
        val entries = listOf(
            Protocol.RosterEntry(0, "Líder", connected = true),
            Protocol.RosterEntry(1, "Ana", connected = true),
            Protocol.RosterEntry(2, "Beto", connected = false, micMuted = true)
        )
        val decoded = Protocol.decodeRoster(Protocol.encodeRoster(entries))
        assertEquals(entries, decoded)
    }

    @Test
    fun `lista malformada nao quebra`() {
        val decoded = Protocol.decodeRoster("lixo\n999\tFora\t1\n1\tAna\t1\n1\tRepetida\t1")
        assertEquals(1, decoded.size)
        assertEquals("Ana", decoded[0].nickname)
    }
}
