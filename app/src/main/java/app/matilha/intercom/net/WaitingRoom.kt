// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.net

/**
 * Sala de espera e vagas da matilha, do lado do líder.
 *
 * Lógica pura (sem Android, sem rede) para poder ser testada em unidade:
 * quem pediu para entrar, quem já foi aceito, quem caiu do alcance e pode
 * voltar sozinho. Sem limite prático de participantes: quem manda é a
 * capacidade do hotspot do líder.
 */
class WaitingRoom(
    private val maxClients: Int = Protocol.MAX_PARTICIPANTS - 1
) {
    data class Member(
        val token: String,
        var nickname: String,
        val id: Int,
        var connected: Boolean,
        var lastSeenMs: Long,
        /** Microfone bloqueado pelo líder: o lobo só escuta. */
        var micMuted: Boolean = false,
        var batteryPercent: Int = -1,
        var signalDbm: Int = 0
    )

    data class Pending(
        val token: String,
        var nickname: String,
        var lastSeenMs: Long
    )

    sealed class HelloResult {
        /** Já era da matilha: entra direto, sem nova aprovação. */
        data class Approved(val member: Member) : HelloResult()
        data class Waiting(val pending: Pending) : HelloResult()
        object Full : HelloResult()
        object Blocked : HelloResult()
    }

    private val members = LinkedHashMap<String, Member>()
    private val pending = LinkedHashMap<String, Pending>()

    /** Tokens removidos pelo líder nesta sessão: não voltam nem para a espera. */
    private val blockedTokens = HashSet<String>()

    fun onHello(token: String, nickname: String, nowMs: Long): HelloResult {
        val cleanNickname = Protocol.sanitizeNickname(nickname)
        if (token in blockedTokens) return HelloResult.Blocked

        members[token]?.let { member ->
            member.nickname = cleanNickname
            member.connected = true
            member.lastSeenMs = nowMs
            return HelloResult.Approved(member)
        }
        pending[token]?.let { waiting ->
            waiting.nickname = cleanNickname
            waiting.lastSeenMs = nowMs
            return HelloResult.Waiting(waiting)
        }
        if (members.size >= maxClients) return HelloResult.Full

        val waiting = Pending(token, cleanNickname, nowMs)
        pending[token] = waiting
        return HelloResult.Waiting(waiting)
    }

    /** Aceita um lobo da espera. Retorna o membro criado, ou null se não couber/não existir. */
    fun accept(token: String, nowMs: Long): Member? {
        val waiting = pending[token] ?: return null
        if (members.size >= maxClients) return null
        val usedIds = members.values.map { it.id }.toSet()
        val freeId = (1..maxClients).firstOrNull { it !in usedIds } ?: return null
        pending.remove(token)
        val member = Member(token, waiting.nickname, freeId, connected = true, lastSeenMs = nowMs)
        members[token] = member
        return member
    }

    fun rejectPending(token: String): Boolean = pending.remove(token) != null

    /** Remove um participante e bloqueia o token dele pelo resto da sessão. */
    fun removeMember(id: Int): Member? {
        val member = members.values.firstOrNull { it.id == id } ?: return null
        members.remove(member.token)
        blockedTokens.add(member.token)
        return member
    }

    fun memberByToken(token: String): Member? = members[token]

    /** Bloqueia ou libera o microfone de um lobo. Retorna true se mudou. */
    fun setMicMuted(id: Int, muted: Boolean): Boolean {
        val member = members.values.firstOrNull { it.id == id } ?: return false
        if (member.micMuted == muted) return false
        member.micMuted = muted
        return true
    }

    /** Bloqueia ou libera o microfone de todos os lobos de uma vez. */
    fun setAllMicMuted(muted: Boolean): Boolean {
        var changed = false
        for (member in members.values) {
            if (member.micMuted != muted) {
                member.micMuted = muted
                changed = true
            }
        }
        return changed
    }

    fun touchMember(token: String, nowMs: Long) {
        members[token]?.let {
            it.connected = true
            it.lastSeenMs = nowMs
        }
    }

    /**
     * Marca desconectado quem ficou [timeoutMs] sem dar sinal (a vaga e a
     * aprovação continuam guardadas para ele voltar sozinho) e expira quem
     * está na sala de espera sem sinal há [pendingTimeoutMs].
     * Retorna true se algo mudou.
     */
    fun sweepTimeouts(nowMs: Long, timeoutMs: Long = 4_000, pendingTimeoutMs: Long = 10_000): Boolean {
        var changed = false
        for (member in members.values) {
            if (member.connected && nowMs - member.lastSeenMs > timeoutMs) {
                member.connected = false
                changed = true
            }
        }
        val expired = pending.values.filter { nowMs - it.lastSeenMs > pendingTimeoutMs }
        for (waiting in expired) {
            pending.remove(waiting.token)
            changed = true
        }
        return changed
    }

    fun markDisconnected(token: String) {
        members[token]?.connected = false
    }

    fun members(): List<Member> = members.values.sortedBy { it.id }

    fun pendingList(): List<Pending> = pending.values.toList()

    fun isFull(): Boolean = members.size >= maxClients
}
