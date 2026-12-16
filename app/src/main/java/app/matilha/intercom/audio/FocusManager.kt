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
import android.view.KeyEvent
import app.matilha.intercom.data.MusicOption

/**
 * Convívio com a música do usuário: quando chega voz, reduz o volume
 * (ducking) ou pausa, conforme a opção; quando a voz para por ~1 s,
 * devolve o foco e a música volta. A espera evita picotar a música
 * a cada palavra.
 *
 * Correção (teste em aparelho real): alguns apps de mídia pausam ao
 * perder o foco, mas não retomam sozinhos ao recebê-lo de volta. Por
 * isso, no modo Pausar, guardamos se havia música tocando antes da
 * voz e, ao devolver o foco, enviamos um comando de "play" se a
 * música continuar parada. Só retomamos o que nós pausamos.
 */
class FocusManager(context: Context) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var musicOption: MusicOption = MusicOption.DUCK

    private var focusRequest: AudioFocusRequest? = null
    private var holdingFocus = false
    private var musicWasPlayingBeforePause = false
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
        if (musicOption == MusicOption.PAUSE) {
            musicWasPlayingBeforePause = audioManager.isMusicActive
        }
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
        // Mesmo se o foco for negado/atrasado, o pedido pode ter pausado a
        // música; tratamos como segurando para sempre devolver e retomar.
        holdingFocus = true
    }

    private fun abandon() {
        if (!holdingFocus) return
        holdingFocus = false
        // A bandeira só é ligada no modo Pausar, na hora do pedido.
        val shouldResumeMusic = musicWasPlayingBeforePause
        musicWasPlayingBeforePause = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
        if (shouldResumeMusic) {
            // Dá um instante para o app de mídia retomar sozinho; se não
            // retomar, manda o play explicitamente.
            handler.postDelayed({
                if (!audioManager.isMusicActive) {
                    dispatchMediaPlay()
                }
            }, RESUME_CHECK_DELAY_MS)
        }
    }

    private fun dispatchMediaPlay() {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)
        val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY)
        runCatching { audioManager.dispatchMediaKeyEvent(down) }
        runCatching { audioManager.dispatchMediaKeyEvent(up) }
    }

    private companion object {
        const val SILENCE_BEFORE_RELEASE_MS = 1_000L
        const val RESUME_CHECK_DELAY_MS = 350L
    }
}
