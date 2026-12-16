// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import app.matilha.intercom.data.TalkMode
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Captura e reprodução de voz ao vivo, em quadros de 20 ms.
 *
 * - Captura: AudioRecord VOICE_COMMUNICATION, 16 kHz mono PCM16, µ-law.
 *   Modos Aberto (VAD com pré-roll), Apertar para falar e Pausado
 *   (pausado não captura nada).
 * - Reprodução: um AudioTrack só, jitter buffer por remetente
 *   (~60-100 ms) e mistura das vozes com ganho individual por
 *   remetente (0% a 200%, só neste aparelho) e limitador suave.
 *   Quem falou nunca recebe a própria voz de volta: isso é garantido
 *   na rede, e aqui só chegam quadros dos outros.
 */
class AudioEngine(
    private val onEncodedFrame: (ByteArray) -> Unit,
    private val onSelfSpeaking: (Boolean) -> Unit,
    private val onRemoteAudioActive: (Int, Int) -> Unit
) {
    private val codec: Codec = MuLawCodec()
    private val vad = Vad()
    private val voiceFilter = VoiceFilter()

    @Volatile var talkMode: TalkMode = TalkMode.OPEN
    @Volatile var pushToTalkPressed: Boolean = false
    @Volatile var volumePercent: Int = 80

    var sensitivity: Int
        get() = vad.sensitivity
        set(value) {
            vad.sensitivity = value
        }

    @Volatile private var preferredInputDevice: AudioDeviceInfo? = null
    @Volatile private var preferredOutputDevice: AudioDeviceInfo? = null

    /**
     * Aparelhos preferidos de microfone/alto-falante (fone Bluetooth ou com
     * fio escolhido pelo roteamento). Aplicado na hora, mesmo com a sessão
     * rodando, para a troca de fone valer sem reiniciar a conversa.
     */
    fun setPreferredDevices(input: AudioDeviceInfo?, output: AudioDeviceInfo?) {
        preferredInputDevice = input
        preferredOutputDevice = output
        runCatching { audioRecord?.setPreferredDevice(input) }
        runCatching { audioTrack?.setPreferredDevice(output) }
    }

    private val running = AtomicBoolean(false)
    private var captureThread: Thread? = null
    private var playerThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null

    // Jitter buffers por remetente: sequência -> quadro decodificado.
    private class SenderBuffer {
        val frames = TreeMap<Int, ShortArray>()
        var lastPlayedSeq: Int = -1
        var started: Boolean = false
    }

    private val senderBuffers = HashMap<Int, SenderBuffer>()
    private val bufferLock = Any()

    // Ganho individual de reprodução por remetente (0 a 200; 0 também é
    // o "silenciar só para mim"). Só afeta o que este aparelho ouve:
    // não muda o repasse do líder nem o que os outros escutam.
    private val senderGainPercent = ConcurrentHashMap<Int, Int>()

    fun setSenderGainPercent(senderId: Int, percent: Int) {
        senderGainPercent[senderId] = percent.coerceIn(0, 200)
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        startPlayer()
        startCapture()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        captureThread?.interrupt()
        playerThread?.interrupt()
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        synchronized(bufferLock) { senderBuffers.clear() }
        senderGainPercent.clear()
        onSelfSpeaking(false)
    }

    /** Quadro de voz recebido da rede (µ-law). Descartado se pausado. */
    fun playRemoteFrame(senderId: Int, sequence: Int, encoded: ByteArray) {
        if (!running.get() || talkMode == TalkMode.PAUSED) return
        val pcm = codec.decode(encoded)
        synchronized(bufferLock) {
            val buffer = senderBuffers.getOrPut(senderId) { SenderBuffer() }
            if (buffer.lastPlayedSeq >= 0 && serialDiff(sequence, buffer.lastPlayedSeq) <= 0) {
                return // atrasado ou repetido
            }
            buffer.frames[sequence] = pcm
            // Não deixa o buffer crescer sem limite em rede ruim.
            while (buffer.frames.size > MAX_BUFFER_FRAMES) {
                buffer.frames.pollFirstEntry()
            }
        }
        onRemoteAudioActive(senderId, voiceLevelOf(pcm))
    }

    /** Nível da voz do quadro: 0 parado, 1 baixo, 2 médio, 3 alto. */
    private fun voiceLevelOf(pcm: ShortArray): Int {
        var peak = 0
        for (sample in pcm) {
            val magnitude = if (sample < 0) -sample.toInt() else sample.toInt()
            if (magnitude > peak) peak = magnitude
        }
        return when {
            peak >= 18_000 -> 3
            peak >= 8_000 -> 2
            peak >= 2_000 -> 1
            else -> 0
        }
    }

    fun clearSender(senderId: Int) {
        synchronized(bufferLock) { senderBuffers.remove(senderId) }
        senderGainPercent.remove(senderId)
    }

    // ---------------------------------------------------------------- captura

    @SuppressLint("MissingPermission") // permissão pedida na Activity antes de iniciar
    private fun startCapture() {
        captureThread = thread(name = "matilha-capture", priority = Thread.MAX_PRIORITY) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, FRAME_SAMPLES * 2 * 4)
                )
            } catch (e: Exception) {
                return@thread
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return@thread
            }
            audioRecord = record
            runCatching { record.setPreferredDevice(preferredInputDevice) }

            val frame = ShortArray(FRAME_SAMPLES)
            // Pré-roll: guarda os últimos quadros para não cortar o começo da fala.
            val preRoll = ArrayDeque<ByteArray>()
            var speaking = false
            var recording = false

            while (running.get()) {
                if (talkMode == TalkMode.PAUSED) {
                    if (recording) {
                        runCatching { record.stop() }
                        recording = false
                        preRoll.clear()
                        vad.reset()
                        if (speaking) {
                            speaking = false
                            onSelfSpeaking(false)
                        }
                    }
                    sleepQuietly(80)
                    continue
                }
                if (!recording) {
                    try {
                        record.startRecording()
                        recording = true
                    } catch (e: Exception) {
                        sleepQuietly(200)
                        continue
                    }
                }

                val read = try {
                    record.read(frame, 0, FRAME_SAMPLES)
                } catch (e: Exception) {
                    -1
                }
                if (read <= 0) {
                    sleepQuietly(10)
                    continue
                }
                val pcm = if (read == FRAME_SAMPLES) frame.copyOf() else frame.copyOf(read)
                // Qualidade de voz: corta grave de vento/motor e nivela.
                voiceFilter.process(pcm)
                val encoded = codec.encode(pcm)

                val transmit = when (talkMode) {
                    TalkMode.OPEN -> vad.shouldTransmit(pcm)
                    TalkMode.PUSH_TO_TALK -> pushToTalkPressed
                    TalkMode.PAUSED -> false
                }

                if (transmit) {
                    if (!speaking) {
                        // Manda o pré-roll primeiro: o começo da palavra vai junto.
                        for (queued in preRoll) onEncodedFrame(queued)
                        preRoll.clear()
                        speaking = true
                        onSelfSpeaking(true)
                    }
                    onEncodedFrame(encoded)
                } else {
                    preRoll.addLast(encoded)
                    while (preRoll.size > PRE_ROLL_FRAMES) preRoll.removeFirst()
                    if (speaking) {
                        speaking = false
                        onSelfSpeaking(false)
                    }
                }
            }
            runCatching { record.stop() }
            runCatching { record.release() }
        }
    }

    // ------------------------------------------------------------- reprodução

    private fun startPlayer() {
        playerThread = thread(name = "matilha-player", priority = Thread.MAX_PRIORITY) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val minBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuffer, FRAME_SAMPLES * 2 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (e: Exception) {
                return@thread
            }
            audioTrack = track
            runCatching { track.setPreferredDevice(preferredOutputDevice) }
            runCatching { track.play() }

            // Buffers reaproveitados: nada é alocado por quadro aqui.
            val accumulator = IntArray(FRAME_SAMPLES)
            val mix = ShortArray(FRAME_SAMPLES)
            var nextTick = System.nanoTime()
            while (running.get()) {
                // Mistura um quadro de cada remetente ativo, cada um com
                // seu ganho individual (padrão 100%; 0 = silenciado para
                // mim). A soma é em inteiros largos e o fechamento
                // aplica o volume do grupo e o limitador suave.
                accumulator.fill(0)
                var anyAudibleFrame = false
                synchronized(bufferLock) {
                    for ((senderId, buffer) in senderBuffers) {
                        val frame = nextFrame(buffer) ?: continue
                        val gain = senderGainPercent[senderId] ?: 100
                        if (gain == 0) continue
                        anyAudibleFrame = true
                        VoiceMixer.mixInto(accumulator, frame, gain)
                    }
                }
                if (anyAudibleFrame && talkMode != TalkMode.PAUSED) {
                    VoiceMixer.finalize(accumulator, mix, volumePercent)
                    runCatching { track.write(mix, 0, mix.size) }
                } else {
                    // Silêncio: mantém o ritmo de 20 ms sem ocupar a CPU.
                    sleepQuietly(15)
                }
                nextTick += FRAME_NANOS
                val waitMs = (nextTick - System.nanoTime()) / 1_000_000
                if (waitMs > 0) sleepQuietly(waitMs) else nextTick = System.nanoTime()
            }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    /**
     * Próximo quadro de um remetente, respeitando o jitter buffer:
     * só começa a tocar com alguns quadros guardados, descarta atrasados
     * e preenche perda com silêncio (retornando null naquele ciclo).
     */
    private fun nextFrame(buffer: SenderBuffer): ShortArray? {
        if (buffer.frames.isEmpty()) {
            buffer.started = false
            return null
        }
        if (!buffer.started) {
            if (buffer.frames.size < JITTER_TARGET_FRAMES) return null
            buffer.started = true
        }
        val entry = buffer.frames.pollFirstEntry() ?: return null
        if (buffer.lastPlayedSeq >= 0 && serialDiff(entry.key, buffer.lastPlayedSeq) <= 0) {
            return nextFrame(buffer)
        }
        buffer.lastPlayedSeq = entry.key
        return entry.value
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            // encerrando
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 320 // 20 ms
        private const val FRAME_NANOS = 20_000_000L
        private const val PRE_ROLL_FRAMES = 5 // 100 ms
        private const val JITTER_TARGET_FRAMES = 3 // ~60 ms
        private const val MAX_BUFFER_FRAMES = 12 // ~240 ms

        /** Diferença de sequências uint16 com volta (wrap). */
        fun serialDiff(a: Int, b: Int): Int {
            var diff = (a - b) and 0xFFFF
            if (diff >= 0x8000) diff -= 0x10000
            return diff
        }
    }
}
