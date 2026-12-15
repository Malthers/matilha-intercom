// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.net.WaitingRoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitingRoomTest {

    @Test
    fun `lobo novo aguarda e entra depois de aceito`() {
        val room = WaitingRoom()
        val hello = room.onHello("token-a", "Ana", nowMs = 0)
        assertTrue(hello is WaitingRoom.HelloResult.Waiting)
        assertEquals(1, room.pendingList().size)
        assertTrue(room.members().isEmpty())

        val member = room.accept("token-a", nowMs = 100)!!
        assertEquals(1, member.id)
        assertEquals("Ana", member.nickname)
        assertTrue(room.pendingList().isEmpty())
        assertEquals(1, room.members().size)
    }

    @Test
    fun `quem ja foi aceito volta sozinho com o mesmo id`() {
        val room = WaitingRoom()
        room.onHello("token-a", "Ana", nowMs = 0)
        room.accept("token-a", nowMs = 0)

        // Caiu do alcance: some por um tempo e volta.
        room.sweepTimeouts(nowMs = 10_000)
        assertEquals(false, room.members()[0].connected)

        val back = room.onHello("token-a", "Ana", nowMs = 20_000)
        assertTrue(back is WaitingRoom.HelloResult.Approved)
        assertEquals(1, (back as WaitingRoom.HelloResult.Approved).member.id)
        assertTrue(room.members()[0].connected)
        assertTrue(room.pendingList().isEmpty()) // sem nova aprovação
    }

    @Test
    fun `recusado sai da espera e pode pedir de novo`() {
        val room = WaitingRoom()
        room.onHello("token-a", "Ana", nowMs = 0)
        assertTrue(room.rejectPending("token-a"))
        assertTrue(room.pendingList().isEmpty())
        val again = room.onHello("token-a", "Ana", nowMs = 1_000)
        assertTrue(again is WaitingRoom.HelloResult.Waiting)
    }

    @Test
    fun `removido nao volta nem para a espera`() {
        val room = WaitingRoom()
        room.onHello("token-a", "Ana", nowMs = 0)
        room.accept("token-a", nowMs = 0)
        room.removeMember(1)
        assertTrue(room.members().isEmpty())
        val back = room.onHello("token-a", "Ana", nowMs = 1_000)
        assertTrue(back is WaitingRoom.HelloResult.Blocked)
    }

    @Test
    fun `sem limite de participantes`() {
        val room = WaitingRoom()
        for (i in 1..40) {
            room.onHello("token-$i", "Lobo $i", nowMs = 0)
            assertTrue(room.accept("token-$i", nowMs = 0) != null)
        }
        assertEquals(40, room.members().size)
        assertTrue(!room.isFull())
    }

    @Test
    fun `lider bloqueia e libera microfone`() {
        val room = WaitingRoom()
        room.onHello("token-a", "Ana", nowMs = 0)
        room.onHello("token-b", "Beto", nowMs = 0)
        room.accept("token-a", nowMs = 0)
        room.accept("token-b", nowMs = 0)
        assertTrue(room.setMicMuted(1, muted = true))
        assertTrue(room.members().first { it.id == 1 }.micMuted)
        assertTrue(!room.members().first { it.id == 2 }.micMuted)
        assertTrue(room.setAllMicMuted(muted = true))
        assertTrue(room.members().all { it.micMuted })
        assertTrue(room.setAllMicMuted(muted = false))
        assertTrue(room.members().none { it.micMuted })
    }

    @Test
    fun `vaga liberada e reutilizada`() {
        val room = WaitingRoom()
        room.onHello("token-a", "Ana", nowMs = 0)
        room.onHello("token-b", "Beto", nowMs = 0)
        room.accept("token-a", nowMs = 0)
        room.accept("token-b", nowMs = 0)
        room.removeMember(1)
        room.onHello("token-c", "Caio", nowMs = 0)
        assertEquals(1, room.accept("token-c", nowMs = 0)!!.id)
    }

    @Test
    fun `espera sem sinal expira`() {
        val room = WaitingRoom()
        room.onHello("token-a", "Ana", nowMs = 0)
        room.sweepTimeouts(nowMs = 20_000)
        assertTrue(room.pendingList().isEmpty())
        assertNull(room.accept("token-a", nowMs = 20_000))
    }
}
