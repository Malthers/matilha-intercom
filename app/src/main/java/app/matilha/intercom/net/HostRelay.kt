// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.net

import app.matilha.intercom.BuildConfig
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Relé do líder: escuta na porta da matilha, recebe a voz de cada lobo
 * aceito e repassa para todos os outros (nunca de volta para quem falou),
 * além de entregar no próprio aparelho. O líder também fala como
 * participante de id 0.
 *
 * O socket do líder NÃO é preso à rede Wi-Fi cliente: ele é o ponto de
 * acesso, então escuta em todas as interfaces e responde ao IP de cada lobo.
 */
class HostRelay(
    private val leaderNickname: String,
    private val onChanged: () -> Unit,
    private val onRemoteAudio: (senderId: Int, sequence: Int, encoded: ByteArray) -> Unit,
    private val leaderBatteryPercent: () -> Int = { -1 }
) {
    // Único ponto onde o limite da edição é aplicado: 6 na edição normal,
    // sem limite (teto técnico do protocolo) na edição sem limite.
    val room = WaitingRoom(
        maxClients = if (BuildConfig.MAX_PARTICIPANTS > 0) {
            BuildConfig.MAX_PARTICIPANTS - 1
        } else {
            Protocol.MAX_PARTICIPANTS - 1
        }
    )

    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private val endpoints = HashMap<String, InetSocketAddress>() // token -> endereço
    private val endpointsLock = Any()
    private val audioSequence = AtomicInteger(0)
    @Volatile var recordingState: Boolean = false
        private set
    private val controlSequence = AtomicInteger(0)

    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        return try {
            val datagramSocket = DatagramSocket(null)
            datagramSocket.reuseAddress = true
            datagramSocket.bind(InetSocketAddress(Protocol.PORT))
            socket = datagramSocket
            thread(name = "matilha-host-rx", isDaemon = true) { receiveLoop(datagramSocket) }
            thread(name = "matilha-host-tick", isDaemon = true) { tickLoop() }
            true
        } catch (e: Exception) {
            running.set(false)
            false
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        // Avisa os lobos que a matilha fechou.
        for (member in room.members()) {
            endpointOf(member.token)?.let { send(Protocol.TYPE_BYE, 0, ByteArray(0), it) }
        }
        runCatching { socket?.close() }
        socket = null
    }

    /** Voz do próprio líder para todos os lobos conectados. */
    fun sendOwnAudio(encoded: ByteArray) {
        val packet = Protocol.build(
            Protocol.TYPE_AUDIO, 0, audioSequence.getAndIncrement() and 0xFFFF, encoded
        )
        for (member in room.members()) {
            if (!member.connected) continue
            endpointOf(member.token)?.let { sendRaw(packet, it) }
        }
    }

    fun accept(token: String) {
        val member = room.accept(token, System.currentTimeMillis()) ?: run {
            // Sem vaga: avisa quem estava esperando.
            endpointOf(token)?.let {
                sendText(Protocol.TYPE_REJECT, Protocol.REASON_FULL, it)
            }
            onChanged()
            return
        }
        endpointOf(token)?.let { sendWelcome(member.id, it) }
        broadcastRoster()
        onChanged()
    }

    fun rejectPending(token: String) {
        if (room.rejectPending(token)) {
            endpointOf(token)?.let {
                sendText(Protocol.TYPE_REJECT, Protocol.REASON_REJECTED, it)
            }
            synchronized(endpointsLock) { endpoints.remove(token) }
            onChanged()
        }
    }

    /** Bloqueia/libera o microfone de um lobo (ele continua escutando). */
    fun setMicMuted(id: Int, muted: Boolean) {
        if (room.setMicMuted(id, muted)) {
            broadcastRoster()
            onChanged()
        }
    }

    /** Bloqueia/libera o microfone de todos os lobos de uma vez. */
    fun setAllMicMuted(muted: Boolean) {
        if (room.setAllMicMuted(muted)) {
            broadcastRoster()
            onChanged()
        }
    }

    fun removeMember(id: Int) {
        val member = room.removeMember(id) ?: return
        endpointOf(member.token)?.let {
            sendText(Protocol.TYPE_REMOVE, Protocol.REASON_REMOVED, it)
        }
        synchronized(endpointsLock) { endpoints.remove(member.token) }
        broadcastRoster()
        onChanged()
    }

    /** Avisa todos os lobos se a conversa está sendo gravada. */
    fun setRecordingState(recording: Boolean) {
        recordingState = recording
        val payload = if (recording) "1" else "0"
        for (member in room.members()) {
            endpointOf(member.token)?.let {
                sendText(Protocol.TYPE_RECORDING, payload, it)
            }
        }
    }

    fun rosterEntries(): List<Protocol.RosterEntry> {
        val entries = ArrayList<Protocol.RosterEntry>()
        entries.add(
            Protocol.RosterEntry(
                0, Protocol.sanitizeNickname(leaderNickname), connected = true,
                batteryPercent = leaderBatteryPercent()
            )
        )
        for (member in room.members()) {
            entries.add(
                Protocol.RosterEntry(
                    member.id, member.nickname, member.connected, member.micMuted,
                    member.batteryPercent, member.signalDbm
                )
            )
        }
        return entries
    }

    // -------------------------------------------------------------- recepção

    private fun receiveLoop(datagramSocket: DatagramSocket) {
        val buffer = ByteArray(Protocol.MAX_PACKET_SIZE)
        while (running.get()) {
            val datagram = DatagramPacket(buffer, buffer.size)
            try {
                datagramSocket.receive(datagram)
            } catch (e: Exception) {
                if (running.get()) continue else break
            }
            val packet = Protocol.parse(buffer, datagram.length) ?: continue
            val from = InetSocketAddress(datagram.address, datagram.port)
            when (packet.type) {
                Protocol.TYPE_HELLO -> handleHello(packet, from)
                Protocol.TYPE_PONG -> handlePong(packet, from)
                Protocol.TYPE_AUDIO -> handleAudio(packet, from)
                Protocol.TYPE_BYE -> handleBye(from)
                else -> Unit // tipos de líder não são aceitos vindos de lobos
            }
        }
    }

    private fun handleHello(packet: Protocol.Packet, from: InetSocketAddress) {
        val parts = packet.payloadText().split("\n", limit = 2)
        if (parts.size < 2) return
        val token = parts[0].trim()
        if (token.length !in 8..64 || !token.all { it.isLetterOrDigit() || it == '-' }) return
        val nickname = Protocol.sanitizeNickname(parts[1])
        synchronized(endpointsLock) { endpoints[token] = from }

        when (val result = room.onHello(token, nickname, System.currentTimeMillis())) {
            is WaitingRoom.HelloResult.Approved -> {
                sendWelcome(result.member.id, from)
                broadcastRoster()
                onChanged()
            }
            is WaitingRoom.HelloResult.Waiting -> {
                send(Protocol.TYPE_WAITING, 0, ByteArray(0), from)
                onChanged()
            }
            WaitingRoom.HelloResult.Full ->
                sendText(Protocol.TYPE_REJECT, Protocol.REASON_FULL, from)
            WaitingRoom.HelloResult.Blocked ->
                sendText(Protocol.TYPE_REMOVE, Protocol.REASON_REMOVED, from)
        }
    }

    private fun handlePong(packet: Protocol.Packet, from: InetSocketAddress) {
        val token = tokenAt(from) ?: return
        val member = room.memberByToken(token) ?: return
        val wasDisconnected = !member.connected
        room.touchMember(token, System.currentTimeMillis())
        // Bateria e sinal viajam no pong que já existia: custo zero de rede.
        val parts = packet.payloadText().split("\n")
        val battery = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(-1, 100) ?: -1
        val signal = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(-120, 0) ?: 0
        val changed = battery != member.batteryPercent ||
            kotlin.math.abs(signal - member.signalDbm) >= 5
        member.batteryPercent = battery
        member.signalDbm = signal
        if (wasDisconnected || changed) {
            broadcastRoster()
            onChanged()
        }
    }

    private fun handleAudio(packet: Protocol.Packet, from: InetSocketAddress) {
        // Só aceita voz de endpoint já aprovado pelo líder.
        val token = tokenAt(from) ?: return
        val member = room.memberByToken(token) ?: return
        if (member.id != packet.senderId) return
        room.touchMember(token, System.currentTimeMillis())
        // Microfone bloqueado pelo líder: a voz não é repassada nem tocada.
        if (member.micMuted) return

        // Repassa para todos os outros, nunca para quem falou.
        val raw = Protocol.build(Protocol.TYPE_AUDIO, member.id, packet.sequence, packet.payload)
        for (other in room.members()) {
            if (other.id == member.id || !other.connected) continue
            endpointOf(other.token)?.let { sendRaw(raw, it) }
        }
        onRemoteAudio(member.id, packet.sequence, packet.payload)
    }

    private fun handleBye(from: InetSocketAddress) {
        val token = tokenAt(from) ?: return
        room.markDisconnected(token)
        broadcastRoster()
        onChanged()
    }

    // ------------------------------------------------------------------ tick

    private fun tickLoop() {
        var tick = 0
        while (running.get()) {
            try {
                Thread.sleep(500)
            } catch (e: InterruptedException) {
                break
            }
            tick++
            if (room.sweepTimeouts(System.currentTimeMillis())) {
                broadcastRoster()
                onChanged()
            }
            if (tick % 2 == 0) { // a cada 1 s
                for (member in room.members()) {
                    endpointOf(member.token)?.let {
                        send(Protocol.TYPE_PING, 0, ByteArray(0), it)
                    }
                }
            }
            if (tick % 4 == 0) { // a cada 2 s, mantém a espera informada
                for (waiting in room.pendingList()) {
                    endpointOf(waiting.token)?.let {
                        send(Protocol.TYPE_WAITING, 0, ByteArray(0), it)
                    }
                }
            }
        }
    }

    // ----------------------------------------------------------------- envio

    private fun sendWelcome(memberId: Int, to: InetSocketAddress) {
        val text = "$memberId\n" + Protocol.encodeRoster(rosterEntries())
        sendText(Protocol.TYPE_WELCOME, text, to)
        // Quem entra ou reentra durante a gravação fica sabendo na hora.
        sendText(
            Protocol.TYPE_RECORDING,
            if (recordingState) "1" else "0",
            to
        )
    }

    private fun broadcastRoster() {
        val text = Protocol.encodeRoster(rosterEntries())
        for (member in room.members()) {
            endpointOf(member.token)?.let { sendText(Protocol.TYPE_ROSTER, text, it) }
        }
    }

    private fun sendText(type: Byte, text: String, to: InetSocketAddress) {
        send(type, 0, text.toByteArray(Charsets.UTF_8), to)
    }

    private fun send(type: Byte, senderId: Int, payload: ByteArray, to: InetSocketAddress) {
        val packet = Protocol.build(
            type, senderId, controlSequence.getAndIncrement() and 0xFFFF, payload
        )
        sendRaw(packet, to)
    }

    private fun sendRaw(packet: ByteArray, to: InetSocketAddress) {
        val datagramSocket = socket ?: return
        try {
            datagramSocket.send(DatagramPacket(packet, packet.size, to))
        } catch (e: Exception) {
            // Lobo fora do alcance: o timeout cuida disso.
        }
    }

    private fun endpointOf(token: String): InetSocketAddress? =
        synchronized(endpointsLock) { endpoints[token] }

    private fun tokenAt(from: InetSocketAddress): String? =
        synchronized(endpointsLock) {
            endpoints.entries.firstOrNull { it.value.address == from.address }?.key
        }
}
