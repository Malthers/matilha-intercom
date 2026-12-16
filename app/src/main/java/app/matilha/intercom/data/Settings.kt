// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

enum class Role { WOLF, LEADER }

enum class TalkMode { OPEN, PUSH_TO_TALK, PAUSED }

enum class MusicOption { NOTHING, DUCK, PAUSE }

/** Preferências do usuário, salvas só no aparelho. */
class Settings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("matilha_settings", Context.MODE_PRIVATE)

    var nickname: String
        get() = prefs.getString(KEY_NICKNAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_NICKNAME, value).apply()

    var role: Role
        get() = runCatching { Role.valueOf(prefs.getString(KEY_ROLE, Role.WOLF.name)!!) }
            .getOrDefault(Role.WOLF)
        set(value) = prefs.edit().putString(KEY_ROLE, value.name).apply()

    var talkMode: TalkMode
        get() = runCatching { TalkMode.valueOf(prefs.getString(KEY_MODE, TalkMode.OPEN.name)!!) }
            .getOrDefault(TalkMode.OPEN)
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    /** 0..100, maior = microfone mais sensível. */
    var sensitivity: Int
        get() = prefs.getInt(KEY_SENSITIVITY, 50)
        set(value) = prefs.edit().putInt(KEY_SENSITIVITY, value.coerceIn(0, 100)).apply()

    /** 0..100, volume da voz do grupo. */
    var volume: Int
        get() = prefs.getInt(KEY_VOLUME, 80)
        set(value) = prefs.edit().putInt(KEY_VOLUME, value.coerceIn(0, 100)).apply()

    var musicOption: MusicOption
        get() = runCatching {
            MusicOption.valueOf(prefs.getString(KEY_MUSIC, MusicOption.DUCK.name)!!)
        }.getOrDefault(MusicOption.DUCK)
        set(value) = prefs.edit().putString(KEY_MUSIC, value.name).apply()

    var manualLeaderIp: String
        get() = prefs.getString(KEY_MANUAL_IP, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MANUAL_IP, value).apply()

    /**
     * Volume individual de cada participante (0% a 200%) e "silenciar só
     * para mim", por apelido. Só vale neste aparelho: nada é enviado
     * aos outros nem muda o que eles ouvem.
     */
    val participantVolumes: ParticipantVolumes by lazy {
        ParticipantVolumes(object : ParticipantVolumes.Prefs {
            override fun getInt(key: String, default: Int): Int =
                prefs.getInt(key, default)

            override fun putInt(key: String, value: Int) {
                prefs.edit().putInt(key, value).apply()
            }

            override fun getBoolean(key: String, default: Boolean): Boolean =
                prefs.getBoolean(key, default)

            override fun putBoolean(key: String, value: Boolean) {
                prefs.edit().putBoolean(key, value).apply()
            }
        })
    }

    /**
     * Token aleatório e permanente deste aparelho. É ele que permite ao líder
     * reconhecer um lobo já aceito quando ele cai do alcance e volta, sem
     * pedir aprovação de novo. Não identifica a pessoa fora do grupo.
     */
    val deviceToken: String
        get() {
            var token = prefs.getString(KEY_TOKEN, null)
            if (token.isNullOrBlank()) {
                token = UUID.randomUUID().toString()
                prefs.edit().putString(KEY_TOKEN, token).apply()
            }
            return token
        }

    private companion object {
        const val KEY_NICKNAME = "nickname"
        const val KEY_ROLE = "role"
        const val KEY_MODE = "talk_mode"
        const val KEY_SENSITIVITY = "sensitivity"
        const val KEY_VOLUME = "volume"
        const val KEY_MUSIC = "music_option"
        const val KEY_MANUAL_IP = "manual_leader_ip"
        const val KEY_TOKEN = "device_token"
    }
}
