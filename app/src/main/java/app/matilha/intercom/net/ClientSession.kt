// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.net

import android.content.Context
import android.net.Network
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

enum class ClientPhase { SEARCHING, WAITING, CONNECTED, REJECTED }

/**
 * Sessão do lobo: procura o alfa no Wi-Fi do hotspot, aguarda aprovação,
 * conversa e, se cair do alcance, volta a procurar sozinho. Como o token
 * do aparelho já foi aprovado uma vez, a volta é automática, sem nova
 * aprovação do alfa.
 */
class ClientSession(
    context: Context,
    private val nickname: String,
    private val deviceToken: String,
    private val manualLeaderIp: String?,
    private val onPhaseChanged: (ClientPhase, String?) -> Unit,
    private val onRosterChanged: (List<Protocol.RosterEntry>, Int) -> Unit,
    private val onRemoteAudio: (senderId: Int, sequence: Int, encoded: ByteArray) -> Unit,
    private val onRecordingChanged: (Boolean) -> Unit = {},
    private val statusProvider: () -> Pair<Int, Int> = { -1 to 0 }
) {
    @Volatile
    var phase: ClientPhase = ClientPhase.SEARCHING
        private set

    @Volatile
    var selfId: Int = -1
        private set

    private val running = AtomicBoolean(false)
    private val socketLock = Any()
    private var socket: DatagramSocket? = null
    private var socketGeneration = 0

    @Volatile
    private var leaderAddress: InetAddress? = null

    @Volatile
    private var lastLeaderPacketMs: Long = 0

    private val audioSequence = AtomicInteger(0)
    private val controlSequence = AtomicInteger(0)

    private val binder = NetworkBinder(context) { network -> onWifiChanged(network) }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        binder.start()
        recreateSocket(binder.wifiNetwork)
        thread(name = "matilha-wolf-hello", isDaemon = true) { helloLoop() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        leaderAddress?.let { send(Protocol.TYPE_BYE, ByteArray(0), it) }
        binder.stop()
        synchronized(socketLock) {
            runCatching { socket?.close() }
            socket = null
        }
    }

    /** Voz do lobo para o alfa, que repassa aos outros. */
    fun sendAudio(encoded: ByteArray) {
        if (phase != ClientPhase.CONNECTED) return
        val leader = leaderAddress ?: return
        val packet = Protocol.build(
            Protocol.TYPE_AUDIO,
            selfId.coerceAtLeast(0),
            audioSequence.getAndIncrement() and 0xFFFF,
            encoded
        )
        sendRaw(packet, leader)
    }

    // ------------------------------------------------------------------ rede

    private fun onWifiChanged(network: Network?) {
        if (!running.get()) return
        // Rede mudou (entrou/saiu do hotspot): recria o socket preso a ela
        // e volta a procurar o alfa.
        recreateSocket(network)
        if (phase == ClientPhase.CONNECTED || phase == ClientPhase.WAITING) {
            setPhase(ClientPhase.SEARCHING, null)
        }
        leaderAddress = resolveLeaderAddress()
    }

    private fun recreateSocket(network: Network?) {
        synchronized(socketLock) {
            runCatching { socket?.close() }
            val datagramSocket = try {
                DatagramSocket()
            } catch (e: Exception) {
                socket = null
                return
            }
            if (network != null) {
                runCatching { network.bindSocket(datagramSocket) }
            }
            socket = datagramSocket
            val generation = ++socketGeneration
            thread(name = "matilha-wolf-rx", isDaemon = true) {
                receiveLoop(datagramSocket, generation)
            }
        }
    }

    private fun resolveLeaderAddress(): InetAddress? {
        val manual = manualLeaderIp?.trim().orEmpty()
        if (manual.isNotEmpty()) {
            runCatching { InetAddress.getByName(manual) }.getOrNull()?.let { return it }
        }
        return binder.gatewayAddress()
    }

    // ----------------------------------------------------------------- loops

    private fun helloLoop() {
        while (running.get()) {
            try {
                Thread.sleep(1_000)
            } catch (e: InterruptedException) {
                break
            }
            if (!running.get()) break
            if (phase == ClientPhase.REJECTED) continue

            val now = System.currentTimeMillis()
            if ((phase == ClientPhase.CONNECTED || phase == ClientPhase.WAITING) &&
                lastLeaderPacketMs > 0 && now - lastLeaderPacketMs > TIMEOUT_MS
            ) {
                // Alfa sumiu (fora do alcance): volta a procurar sozinho.
                setPhase(ClientPhase.SEARCHING, null)
                leaderAddress = resolveLeaderAddress()
            }

            if (phase == ClientPhase.SEARCHING || phase == ClientPhase.WAITING) {
                val leader = leaderAddress ?: resolveLeaderAddress().also { leaderAddress = it }
                if (leader != null) {
                    val text = "$deviceToken\n${Protocol.sanitizeNickname(nickname)}"
                    send(
                        Protocol.TYPE_HELLO,
                        text.toByteArray(Charsets.UTF_8),
                        leader
                    )
                }
            }
        }
    }

    private fun receiveLoop(datagramSocket: DatagramSocket, generation: Int) {
        val buffer = ByteArray(Protocol.MAX_PACKET_SIZE)
        while (running.get() && generation == socketGeneration) {
            val datagram = DatagramPacket(buffer, buffer.size)
            try {
                datagramSocket.receive(datagram)
            } catch (e: Exception) {
                break
            }
            val packet = Protocol.parse(buffer, datagram.length) ?: continue
            val leader = leaderAddress
            if (leader != null && datagram.address != leader) continue
            if (leader == null) leaderAddress = datagram.address
            lastLeaderPacketMs = System.currentTimeMillis()

            when (packet.type) {
                Protocol.TYPE_WAITING -> {
                    if (phase != ClientPhase.CONNECTED) {
                        setPhase(ClientPhase.WAITING, null)
                    }
                }
                Protocol.TYPE_WELCOME -> {
                    val text = packet.payloadText()
                    val firstLine = text.lineSequence().firstOrNull().orEmpty()
                    val assignedId = firstLine.toIntOrNull()
                    if (assignedId != null && assignedId in 1 until Protocol.MAX_PARTICIPANTS) {
                        selfId = assignedId
                        val rosterText = text.substringAfter("\n", "")
                        onRosterChanged(Protocol.decodeRoster(rosterText), selfId)
                        setPhase(ClientPhase.CONNECTED, null)
                    }
                }
                Protocol.TYPE_ROSTER -> {
                    onRosterChanged(Protocol.decodeRoster(packet.payloadText()), selfId)
                }
                Protocol.TYPE_RECORDING -> {
                    onRecordingChanged(packet.payloadText().trim() == "1")
                }
                Protocol.TYPE_PING -> {
                    leaderAddress?.let {
                        val (battery, signal) = statusProvider()
                        send(
                            Protocol.TYPE_PONG,
                            "$battery\n$signal".toByteArray(Charsets.UTF_8), it
                        )
                    }
                }
                Protocol.TYPE_AUDIO -> {
                    if (phase == ClientPhase.CONNECTED && packet.senderId != selfId) {
                        onRemoteAudio(packet.senderId, packet.sequence, packet.payload)
                    }
                }
                Protocol.TYPE_REJECT, Protocol.TYPE_REMOVE -> {
                    val reason = packet.payloadText().trim()
                    val message = when (reason) {
                        Protocol.REASON_FULL ->
                            "Matilha cheia: limite de pessoas desta edição. Tente de novo mais tarde."
                        Protocol.REASON_REMOVED ->
                            "O alfa removeu você desta matilha."
                        else -> "O alfa não aceitou sua entrada desta vez."
                    }
                    setPhase(ClientPhase.REJECTED, message)
                }
                Protocol.TYPE_BYE -> {
                    if (phase == ClientPhase.CONNECTED || phase == ClientPhase.WAITING) {
                        setPhase(ClientPhase.SEARCHING, "O alfa fechou a matilha. Procurando de novo…")
                    }
                }
                else -> Unit
            }
        }
    }

    private fun setPhase(newPhase: ClientPhase, message: String?) {
        if (phase == newPhase && message == null) return
        phase = newPhase
        onPhaseChanged(newPhase, message)
    }

    // ----------------------------------------------------------------- envio

    private fun send(type: Byte, payload: ByteArray, to: InetAddress) {
        val packet = Protocol.build(
            type,
            selfId.coerceAtLeast(0),
            controlSequence.getAndIncrement() and 0xFFFF,
            payload
        )
        sendRaw(packet, to)
    }

    private fun sendRaw(packet: ByteArray, to: InetAddress) {
        val datagramSocket = synchronized(socketLock) { socket } ?: return
        try {
            datagramSocket.send(
                DatagramPacket(packet, packet.size, InetSocketAddress(to, Protocol.PORT))
            )
        } catch (e: Exception) {
            // Fora do alcance: o loop de HELLO tenta de novo.
        }
    }

    private companion object {
        const val TIMEOUT_MS = 4_000L
    }
}
