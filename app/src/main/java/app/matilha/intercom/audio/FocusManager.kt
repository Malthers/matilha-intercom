// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.matilha.intercom.data.MusicOption

/**
 * Convívio com a música do usuário: quando chega voz, reduz o volume
 * (ducking) ou pausa, conforme a opção; quando a voz para por ~1 s,
 * devolve o foco e a música volta. A espera evita picotar a música
 * a cada palavra.
 */
class FocusManager(context: Context) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var musicOption: MusicOption = MusicOption.DUCK

    private var focusRequest: AudioFocusRequest? = null
    private var holdingFocus = false
    private val abandonRunnable = Runnable { abandon() }

    /** Chamado a cada quadro de voz recebido. */
    fun onRemoteVoice() {
        if (musicOption == MusicOption.NOTHING) return
        handler.removeCallbacks(abandonRunnable)
        if (!holdingFocus) request()
        handler.postDelayed(abandonRunnable, SILENCE_BEFORE_RELEASE_MS)
    }

    fun releaseNow() {
        handler.removeCallbacks(abandonRunnable)
        abandon()
    }

    private fun request() {
        val gain = when (musicOption) {
            MusicOption.DUCK -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            MusicOption.PAUSE -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            MusicOption.NOTHING -> return
        }
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(gain)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null, AudioManager.STREAM_VOICE_CALL, gain
            )
        }
        holdingFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandon() {
        if (!holdingFocus) return
        holdingFocus = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    private companion object {
        const val SILENCE_BEFORE_RELEASE_MS = 1_000L
    }
}
