// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import app.matilha.intercom.data.Role
import app.matilha.intercom.data.TalkMode

enum class SessionPhase {
    IDLE,        // nenhuma sessão
    LEADER_OPEN, // líder com a matilha aberta, aguardando lobos
    SEARCHING,   // lobo procurando o líder
    WAITING,     // lobo aguardando o líder aceitar
    CONNECTED,   // lobo dentro da matilha
    REJECTED     // lobo recusado / removido / matilha cheia
}

data class ParticipantUi(
    val id: Int,
    val nickname: String,
    val connected: Boolean,
    val speaking: Boolean,
    val isSelf: Boolean,
    val isLeader: Boolean,
    val micMuted: Boolean = false,
    /** Volume desta pessoa só neste aparelho: 0..200%. */
    val volumePercent: Int = 100,
    /** Silenciada só para mim, neste aparelho. */
    val mutedForMe: Boolean = false,
    /** Nível da voz agora: 0 parado, 1 baixo, 2 médio, 3 alto. */
    val voiceLevel: Int = 0,
    val batteryPercent: Int = -1,
    val signalDbm: Int = 0
)

data class PendingUi(val token: String, val nickname: String)

data class SessionSnapshot(
    val active: Boolean = false,
    val role: Role = Role.WOLF,
    val phase: SessionPhase = SessionPhase.IDLE,
    val statusMessage: String? = null,
    val participants: List<ParticipantUi> = emptyList(),
    val pending: List<PendingUi> = emptyList(),
    val selfSpeaking: Boolean = false,
    val audioDeviceName: String = "",
    val talkMode: TalkMode = TalkMode.OPEN,
    /** O líder está gravando a conversa (todos veem). */
    val recording: Boolean = false,
    /** Aviso temporário, ex.: alguém saiu/voltou do alcance. */
    val alertMessage: String? = null
)

/** Estado da sessão compartilhado entre o serviço e a tela. */
object SessionBus {
    @Volatile
    var snapshot: SessionSnapshot = SessionSnapshot()
        private set

    private val listeners = HashSet<(SessionSnapshot) -> Unit>()

    fun addListener(listener: (SessionSnapshot) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
        listener(snapshot)
    }

    fun removeListener(listener: (SessionSnapshot) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun update(newSnapshot: SessionSnapshot) {
        snapshot = newSnapshot
        val current = synchronized(listeners) { listeners.toList() }
        for (listener in current) runCatching { listener(newSnapshot) }
    }
}
