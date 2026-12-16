// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.net

/**
 * Protocolo UDP da matilha.
 *
 * Cabeçalho fixo de 8 bytes (big-endian):
 *  byte 0: magic 0x49 ("I")
 *  byte 1: tipo
 *  byte 2: senderId (0 = líder, 1..254 = lobos)
 *  byte 3: flags (reservado)
 *  bytes 4-5: número de sequência (uint16)
 *  bytes 6-7: reservado
 *  bytes 8..: payload
 *
 * Payloads de texto são UTF-8 com campos separados por '\n' e, dentro de
 * cada linha da lista de participantes, por '\t'.
 */
object Protocol {

    const val PORT = 45454
    const val MAGIC: Byte = 0x49
    const val HEADER_SIZE = 8
    const val MAX_PACKET_SIZE = 8192 // lista de participantes grande cabe num pacote
    const val AUDIO_FRAME_BYTES = 320 // 20 ms a 16 kHz em µ-law
    const val MAX_NICKNAME_LENGTH = 24
    // Sem limite prático de participantes: quem manda é a capacidade do
    // hotspot do líder. 255 é só o teto técnico do byte de identificação.
    const val MAX_PARTICIPANTS = 255 // contando o líder

    const val TYPE_HELLO: Byte = 1      // lobo -> líder: "token\napelido"
    const val TYPE_WAITING: Byte = 2    // líder -> lobo: aguardando aprovação
    const val TYPE_WELCOME: Byte = 3    // líder -> lobo: "seuId\n" + lista
    const val TYPE_REJECT: Byte = 4     // líder -> lobo: motivo em texto
    const val TYPE_PING: Byte = 5
    const val TYPE_PONG: Byte = 6
    const val TYPE_AUDIO: Byte = 7      // 1 quadro µ-law de 20 ms
    const val TYPE_ROSTER: Byte = 8     // líder -> lobos: lista atualizada
    const val TYPE_BYE: Byte = 9
    const val TYPE_REMOVE: Byte = 10    // líder -> lobo: você foi removido
    const val TYPE_RECORDING: Byte = 11 // líder -> lobos: "1" gravando, "0" parou

    const val REASON_REJECTED = "recusado"
    const val REASON_FULL = "grupo-cheio"
    const val REASON_REMOVED = "removido"

    private val KNOWN_TYPES = setOf(
        TYPE_HELLO, TYPE_WAITING, TYPE_WELCOME, TYPE_REJECT, TYPE_PING,
        TYPE_PONG, TYPE_AUDIO, TYPE_ROSTER, TYPE_BYE, TYPE_REMOVE
    )

    data class Packet(
        val type: Byte,
        val senderId: Int,
        val sequence: Int,
        val payload: ByteArray
    ) {
        fun payloadText(): String = String(payload, Charsets.UTF_8)
    }

    data class RosterEntry(
        val id: Int,
        val nickname: String,
        val connected: Boolean,
        val micMuted: Boolean = false,
        /** Bateria do aparelho: 0..100, -1 desconhecida. */
        val batteryPercent: Int = -1,
        /** Sinal Wi-Fi em dBm (ex.: -55 forte, -85 fraco), 0 desconhecido. */
        val signalDbm: Int = 0
    )

    fun build(type: Byte, senderId: Int, sequence: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(HEADER_SIZE + payload.size)
        out[0] = MAGIC
        out[1] = type
        out[2] = senderId.toByte()
        out[3] = 0
        out[4] = ((sequence shr 8) and 0xFF).toByte()
        out[5] = (sequence and 0xFF).toByte()
        out[6] = 0
        out[7] = 0
        payload.copyInto(out, HEADER_SIZE)
        return out
    }

    fun buildText(type: Byte, senderId: Int, sequence: Int, text: String): ByteArray =
        build(type, senderId, sequence, text.toByteArray(Charsets.UTF_8))

    /** Retorna null para qualquer pacote malformado. Nunca confia na rede. */
    fun parse(data: ByteArray, length: Int): Packet? {
        if (length < HEADER_SIZE || length > MAX_PACKET_SIZE || length > data.size) return null
        if (data[0] != MAGIC) return null
        val type = data[1]
        if (type !in KNOWN_TYPES) return null
        val senderId = data[2].toInt() and 0xFF
        if (senderId >= MAX_PARTICIPANTS) return null
        val sequence = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        val payload = data.copyOfRange(HEADER_SIZE, length)
        if (type == TYPE_AUDIO && payload.size != AUDIO_FRAME_BYTES) return null
        return Packet(type, senderId, sequence, payload)
    }

    /** Apelido seguro para exibir e transmitir: sem controles, no máx. 24 caracteres. */
    fun sanitizeNickname(raw: String): String {
        val cleaned = raw
            .filter { !it.isISOControl() && it != '\t' }
            .trim()
            .take(MAX_NICKNAME_LENGTH)
            .trim()
        return cleaned.ifEmpty { "Lobo" }
    }

    fun encodeRoster(entries: List<RosterEntry>): String =
        entries.joinToString("\n") { entry ->
            "${entry.id}\t${sanitizeNickname(entry.nickname)}\t${if (entry.connected) 1 else 0}\t${if (entry.micMuted) 1 else 0}\t${entry.batteryPercent}\t${entry.signalDbm}"
        }

    fun decodeRoster(text: String): List<RosterEntry> =
        text.lines().mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = line.split("\t")
            if (parts.size < 2) return@mapNotNull null
            val id = parts[0].toIntOrNull() ?: return@mapNotNull null
            if (id < 0 || id >= MAX_PARTICIPANTS) return@mapNotNull null
            RosterEntry(
                id = id,
                nickname = sanitizeNickname(parts[1]),
                connected = parts.getOrNull(2) != "0",
                micMuted = parts.getOrNull(3) == "1",
                batteryPercent = parts.getOrNull(4)?.toIntOrNull()
                    ?.coerceIn(-1, 100) ?: -1,
                signalDbm = parts.getOrNull(5)?.toIntOrNull()
                    ?.coerceIn(-120, 0) ?: 0
            )
        }.distinctBy { it.id }.take(MAX_PARTICIPANTS)
}
