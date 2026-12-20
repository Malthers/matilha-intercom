// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Lobo Flutter no Android (para testar o protocolo contra o alfa de
// verdade): mesma ponte nativa do iPhone — configurações, bateria,
// gateway do Wi-Fi e áudio de conversa PCM16 16 kHz mono, quadros de
// 20 ms, com roteamento para o capacete Bluetooth quando houver.

package app.matilha.lobo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.ActivityCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import java.net.Inet4Address
import kotlin.concurrent.thread

class MainActivity : FlutterActivity() {
    private var captureSink: EventChannel.EventSink? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var audioRunning = false
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var captureThread: Thread? = null
    private var focusRequest: AudioFocusRequest? = null
    private var musicOption = "duck"
    private var micResult: MethodChannel.Result? = null

    private val sampleRate = 16_000
    private val frameSamples = 320 // 20 ms
    private val frameBytes = frameSamples * 2

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val messenger = flutterEngine.dartExecutor.binaryMessenger

        MethodChannel(messenger, "matilha/native").setMethodCallHandler { call, result ->
            when (call.method) {
                "loadSettings" -> {
                    val prefs = getSharedPreferences("matilha_settings", Context.MODE_PRIVATE)
                    val map = HashMap<String, String>()
                    for ((key, value) in prefs.all) {
                        if (value is String) map[key] = value
                    }
                    result.success(map)
                }
                "saveSettings" -> {
                    val values = call.arguments as? Map<*, *>
                    val editor = getSharedPreferences("matilha_settings", Context.MODE_PRIVATE).edit()
                    values?.forEach { (key, value) ->
                        if (key is String && value is String) editor.putString(key, value)
                    }
                    editor.apply()
                    result.success(null)
                }
                "batteryPercent" -> {
                    val manager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                    val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                    result.success(if (level in 0..100) level else -1)
                }
                "gatewayAddress" -> result.success(gatewayAddress())
                "requestMicrophone" -> {
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        result.success(true)
                    } else {
                        micResult = result
                        ActivityCompat.requestPermissions(
                            this, arrayOf(Manifest.permission.RECORD_AUDIO), 41
                        )
                    }
                }
                "startAudio" -> {
                    musicOption = (call.argument<String>("musicOption")) ?: "duck"
                    result.success(startAudio())
                }
                "stopAudio" -> {
                    stopAudio()
                    result.success(null)
                }
                "playFrame" -> {
                    (call.arguments as? ByteArray)?.let { playFrame(it) }
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }

        EventChannel(messenger, "matilha/capture").setStreamHandler(
            object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    captureSink = events
                }

                override fun onCancel(arguments: Any?) {
                    captureSink = null
                }
            }
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            micResult?.success(granted)
            micResult = null
        }
    }

    /** Gateway do Wi-Fi atual = o alfa (dono do hotspot). */
    private fun gatewayAddress(): String? {
        val connectivity =
            getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        for (network in connectivity.allNetworks) {
            val capabilities = connectivity.getNetworkCapabilities(network) ?: continue
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            val properties = connectivity.getLinkProperties(network) ?: continue
            for (route in properties.routes) {
                val gateway = route.gateway
                if (gateway is Inet4Address && !gateway.isAnyLocalAddress) {
                    return gateway.hostAddress
                }
            }
        }
        return null
    }

    private fun startAudio(): Boolean {
        if (audioRunning) return true
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // Foco de áudio: reduz ou pausa a música conforme a opção.
        val gain = when (musicOption) {
            "pause" -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            "nothing" -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            else -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        }
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(gain)
            .setAudioAttributes(attributes)
            .build()
        focusRequest = request
        audioManager.requestAudioFocus(request)
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        // Capacete Bluetooth como aparelho de conversa, quando houver.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bluetooth = audioManager.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
            if (bluetooth != null) {
                audioManager.setCommunicationDevice(bluetooth)
            }
        } else {
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothScoAvailableOffCall) {
                @Suppress("DEPRECATION")
                audioManager.startBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
            }
        }

        val minRecord = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minRecord, frameBytes * 4)
            )
        } catch (e: Exception) {
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }

        val minTrack = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minTrack, frameBytes * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioRecord = record
        audioTrack = track
        audioRunning = true
        track.play()
        record.startRecording()

        captureThread = thread(name = "matilha-lobo-capture", isDaemon = true) {
            val buffer = ByteArray(frameBytes)
            while (audioRunning) {
                var filled = 0
                while (filled < frameBytes && audioRunning) {
                    val read = try {
                        record.read(buffer, filled, frameBytes - filled)
                    } catch (e: Exception) {
                        -1
                    }
                    if (read <= 0) break
                    filled += read
                }
                if (filled == frameBytes) {
                    val frame = buffer.copyOf()
                    mainHandler.post { captureSink?.success(frame) }
                }
            }
        }
        return true
    }

    private fun playFrame(pcmLe: ByteArray) {
        val track = audioTrack ?: return
        if (!audioRunning) return
        try {
            track.write(pcmLe, 0, minOf(pcmLe.size, frameBytes))
        } catch (e: Exception) {
            // Rota trocando (capacete): o próximo quadro tenta de novo.
        }
    }

    private fun stopAudio() {
        if (!audioRunning) return
        audioRunning = false
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        captureThread = null
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audioManager.stopBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = false
        }
        audioManager.mode = AudioManager.MODE_NORMAL
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    override fun onDestroy() {
        stopAudio()
        super.onDestroy()
    }
}
