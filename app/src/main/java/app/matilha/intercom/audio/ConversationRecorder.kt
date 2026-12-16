// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom.audio

import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Gravação da conversa, só no celular do líder.
 *
 * Mistura, com ganho 1.0 (sem os volumes individuais do líder), a voz de
 * todos que realmente circulam no grupo e o microfone do próprio líder,
 * e escreve um WAV PCM 16 bits mono a 16 kHz em fluxo. O cabeçalho é
 * atualizado a cada ~5 s e ao parar, para um travamento não destruir o
 * arquivo. A escrita roda em thread própria com filas limitadas: se
 * encher, descarta e conta as perdas, nunca bloqueando a conversa.
 */
class ConversationRecorder(
    private val directory: File,
    private val freeSpaceBytes: () -> Long,
    private val onSpaceLow: () -> Unit,
    private val onSpaceCritical: () -> Unit
) {
    private val codec = MuLawCodec()
    private val running = AtomicBoolean(false)
    private val queues = HashMap<Int, ArrayDeque<ShortArray>>()
    private val queuesLock = Any()
    private var writerThread: Thread? = null
    private var warnedLowSpace = false

    @Volatile var currentFile: File? = null
        private set
    @Volatile var droppedFrames: Long = 0
        private set

    val isRecording: Boolean get() = running.get()

    /** Começa a gravar. Retorna null se deu certo, ou o motivo da recusa. */
    fun start(): String? {
        if (running.get()) return null
        if (freeSpaceBytes() < MIN_FREE_TO_START) {
            return "Espaço livre insuficiente para gravar (menos de 200 MB)."
        }
        directory.mkdirs()
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date())
        val file = File(directory, "matilha-$stamp.wav")
        currentFile = file
        droppedFrames = 0
        warnedLowSpace = false
        synchronized(queuesLock) { queues.clear() }
        running.set(true)
        writerThread = thread(name = "matilha-recorder", isDaemon = true) {
            writeLoop(file)
        }
        return null
    }

    /** Quadro de voz que circulou no grupo (µ-law), de qualquer remetente. */
    fun feed(senderId: Int, encoded: ByteArray) {
        if (!running.get()) return
        val pcm = codec.decode(encoded)
        synchronized(queuesLock) {
            val queue = queues.getOrPut(senderId) { ArrayDeque() }
            if (queue.size >= MAX_QUEUED_FRAMES) {
                queue.removeFirst()
                droppedFrames++
            }
            queue.addLast(pcm)
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        writerThread?.join(2_000)
        writerThread = null
    }

    private fun writeLoop(file: File) {
        var raf: RandomAccessFile? = null
        var dataBytes = 0L
        try {
            raf = RandomAccessFile(file, "rw")
            raf.setLength(0)
            raf.write(wavHeader(0))
            val accumulator = IntArray(FRAME_SAMPLES)
            val mix = ShortArray(FRAME_SAMPLES)
            val bytes = ByteArray(FRAME_SAMPLES * 2)
            var frames = 0L
            var nextTick = System.nanoTime()
            while (running.get()) {
                accumulator.fill(0)
                synchronized(queuesLock) {
                    for (queue in queues.values) {
                        val frame = queue.removeFirstOrNull() ?: continue
                        VoiceMixer.mixInto(accumulator, frame, 100)
                    }
                }
                VoiceMixer.finalize(accumulator, mix, 100)
                for (i in mix.indices) {
                    bytes[i * 2] = (mix[i].toInt() and 0xFF).toByte()
                    bytes[i * 2 + 1] = (mix[i].toInt() shr 8 and 0xFF).toByte()
                }
                raf.write(bytes)
                dataBytes += bytes.size
                frames++
                if (frames % HEADER_UPDATE_FRAMES == 0L) {
                    updateHeader(raf, dataBytes)
                    checkSpace()
                }
                nextTick += FRAME_NANOS
                val waitMs = (nextTick - System.nanoTime()) / 1_000_000
                if (waitMs > 0) {
                    try {
                        Thread.sleep(waitMs)
                    } catch (e: InterruptedException) {
                        break
                    }
                } else {
                    nextTick = System.nanoTime()
                }
            }
        } catch (e: Exception) {
            // Disco cheio ou erro de escrita: fecha o que deu para gravar.
        } finally {
            running.set(false)
            try {
                raf?.let {
                    updateHeader(it, dataBytes)
                    it.close()
                }
            } catch (e: Exception) {
                // Arquivo já fechado ou inacessível.
            }
        }
    }

    private fun checkSpace() {
        val free = freeSpaceBytes()
        if (free < MIN_FREE_CRITICAL) {
            onSpaceCritical()
        } else if (free < MIN_FREE_WARN && !warnedLowSpace) {
            warnedLowSpace = true
            onSpaceLow()
        }
    }

    private fun updateHeader(raf: RandomAccessFile, dataBytes: Long) {
        val pos = raf.filePointer
        raf.seek(0)
        raf.write(wavHeader(dataBytes))
        raf.seek(pos)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SAMPLES = 320
        private const val FRAME_NANOS = 20_000_000L
        private const val MAX_QUEUED_FRAMES = 25 // 500 ms por remetente
        private const val HEADER_UPDATE_FRAMES = 250L // ~5 s
        const val MIN_FREE_TO_START = 200L * 1024 * 1024
        const val MIN_FREE_WARN = 100L * 1024 * 1024
        const val MIN_FREE_CRITICAL = 50L * 1024 * 1024

        /** Cabeçalho WAV PCM 16 bits mono para [dataBytes] de áudio. */
        fun wavHeader(dataBytes: Long): ByteArray {
            val header = ByteArray(44)
            fun putString(offset: Int, value: String) {
                value.toByteArray(Charsets.US_ASCII).copyInto(header, offset)
            }
            fun putInt(offset: Int, value: Long) {
                for (i in 0..3) {
                    header[offset + i] = (value shr (8 * i) and 0xFF).toByte()
                }
            }
            fun putShort(offset: Int, value: Int) {
                header[offset] = (value and 0xFF).toByte()
                header[offset + 1] = (value shr 8 and 0xFF).toByte()
            }
            putString(0, "RIFF")
            putInt(4, 36 + dataBytes)
            putString(8, "WAVE")
            putString(12, "fmt ")
            putInt(16, 16) // tamanho do bloco fmt
            putShort(20, 1) // PCM
            putShort(22, 1) // mono
            putInt(24, SAMPLE_RATE.toLong())
            putInt(28, SAMPLE_RATE * 2L) // bytes por segundo
            putShort(32, 2) // bytes por quadro
            putShort(34, 16) // bits por amostra
            putString(36, "data")
            putInt(40, dataBytes)
            return header
        }

        /** Duração aproximada de um WAV nosso, pelo tamanho do arquivo. */
        fun durationSeconds(file: File): Long {
            val data = (file.length() - 44).coerceAtLeast(0)
            return data / (SAMPLE_RATE * 2L)
        }
    }
}
