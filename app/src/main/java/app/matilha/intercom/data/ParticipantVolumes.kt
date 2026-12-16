// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.data

/**
 * Volume individual de cada participante, só neste aparelho: 0% a 200%
 * (padrão 100%) e "silenciar só para mim", guardados por apelido para o
 * ajuste voltar quando a pessoa reconectar ou o app reabrir.
 *
 * Apelidos duplicados compartilham o mesmo ajuste (opção mais simples:
 * quem usa o mesmo apelido é tratado como a mesma pessoa).
 *
 * Nada disto trafega na rede: é só o ganho aplicado na reprodução local.
 */
class ParticipantVolumes(private val prefs: Prefs) {

    /** Armazenamento mínimo, para testar sem Android. */
    interface Prefs {
        fun getInt(key: String, default: Int): Int
        fun putInt(key: String, value: Int)
        fun getBoolean(key: String, default: Boolean): Boolean
        fun putBoolean(key: String, value: Boolean)
    }

    fun percentFor(nickname: String): Int =
        prefs.getInt(volumeKey(nickname), DEFAULT_PERCENT)
            .coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun setPercent(nickname: String, percent: Int) {
        prefs.putInt(volumeKey(nickname), percent.coerceIn(MIN_PERCENT, MAX_PERCENT))
    }

    fun isMutedForMe(nickname: String): Boolean =
        prefs.getBoolean(muteKey(nickname), false)

    fun setMutedForMe(nickname: String, muted: Boolean) {
        prefs.putBoolean(muteKey(nickname), muted)
    }

    /** Ganho que vale na reprodução: silenciado vira 0%, sem apagar o volume. */
    fun effectivePercentFor(nickname: String): Int =
        if (isMutedForMe(nickname)) 0 else percentFor(nickname)

    companion object {
        const val MIN_PERCENT = 0
        const val MAX_PERCENT = 200
        const val DEFAULT_PERCENT = 100

        // Apelido normalizado: espaços nas pontas e maiúsculas não criam
        // um ajuste separado para a mesma pessoa.
        private fun normalize(nickname: String): String =
            nickname.trim().lowercase()

        fun volumeKey(nickname: String): String =
            "participant_volume_${normalize(nickname)}"

        fun muteKey(nickname: String): String =
            "participant_muted_for_me_${normalize(nickname)}"
    }
}
