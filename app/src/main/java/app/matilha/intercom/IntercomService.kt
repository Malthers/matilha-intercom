// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.PowerManager
import android.os.StatFs
import androidx.core.app.NotificationCompat
import app.matilha.intercom.audio.AudioEngine
import app.matilha.intercom.audio.ConversationRecorder
import app.matilha.intercom.audio.AudioRouting
import app.matilha.intercom.audio.FocusManager
import app.matilha.intercom.data.Role
import app.matilha.intercom.data.Settings
import app.matilha.intercom.data.TalkMode
import app.matilha.intercom.net.ClientPhase
import app.matilha.intercom.net.ClientSession
import app.matilha.intercom.net.HostRelay
import app.matilha.intercom.net.Protocol
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Serviço em primeiro plano (tipo microfone): é o dono da sessão inteira —
 * sockets, captura, reprodução, fone Bluetooth, foco de música e travas de
 * Wi-Fi/CPU. A tela pode fechar que a conversa continua; só para no "Sair".
 */
class IntercomService : Service() {

    private lateinit var settings: Settings
    private lateinit var audioRouting: AudioRouting
    private lateinit var focusManager: FocusManager
    private var audioEngine: AudioEngine? = null
    private var hostRelay: HostRelay? = null
    private var clientSession: ClientSession? = null
    private var recorder: ConversationRecorder? = null
    @Volatile private var recording: Boolean = false
    @Volatile private var alertMessage: String? = null
    @Volatile private var alertUntilMs: Long = 0

    private var role: Role = Role.WOLF
    private var phase: SessionPhase = SessionPhase.IDLE
    private var statusMessage: String? = null
    private var wolfRoster: List<Protocol.RosterEntry> = emptyList()
    private var wolfSelfId: Int = -1
    private var selfSpeaking = false
    private var lastNonPausedMode: TalkMode = TalkMode.OPEN

    private val lastRemoteAudioAt = HashMap<Int, Long>()
    private val lastRemoteLevel = HashMap<Int, Int>()
    @Volatile private var lastParticipants: List<ParticipantUi> = emptyList()
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotificationKey: String = ""

    private var tickCount = 0
    private val speakingTick = object : Runnable {
        override fun run() {
            // A cada ~2 s reafirma o fone certo (Bluetooth/com fio), para a
            // conversa nunca ficar presa no fone de chamada do celular.
            if (++tickCount % 7 == 0) audioRouting.ensureRoute()
            publishSnapshot()
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = Settings(this)
        audioRouting = AudioRouting(this)
        audioRouting.onRouteChanged = {
            audioEngine?.setPreferredDevices(
                audioRouting.preferredInputDevice,
                audioRouting.preferredOutputDevice
            )
            publishSnapshot()
        }
        focusManager = FocusManager(this)
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_LEADER -> startSession(
                Role.LEADER,
                intent.getStringExtra(EXTRA_NICKNAME).orEmpty(),
                null
            )
            ACTION_START_WOLF -> startSession(
                Role.WOLF,
                intent.getStringExtra(EXTRA_NICKNAME).orEmpty(),
                intent.getStringExtra(EXTRA_MANUAL_IP)
            )
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_ACCEPT -> intent.getStringExtra(EXTRA_TOKEN)?.let { hostRelay?.accept(it) }
            ACTION_REJECT_PENDING ->
                intent.getStringExtra(EXTRA_TOKEN)?.let { hostRelay?.rejectPending(it) }
            ACTION_REMOVE -> hostRelay?.removeMember(intent.getIntExtra(EXTRA_ID, -1))
            ACTION_STOP -> stopSession()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        cleanup()
        if (instance == this) instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ comandos UI

    fun setTalkMode(mode: TalkMode) {
        settings.talkMode = mode
        if (mode != TalkMode.PAUSED) lastNonPausedMode = mode
        audioEngine?.talkMode = mode
        if (mode == TalkMode.PAUSED) focusManager.releaseNow()
        publishSnapshot(forceNotification = true)
    }

    fun togglePause() {
        val current = audioEngine?.talkMode ?: settings.talkMode
        setTalkMode(if (current == TalkMode.PAUSED) lastNonPausedMode else TalkMode.PAUSED)
    }

    fun setPushToTalkPressed(pressed: Boolean) {
        audioEngine?.pushToTalkPressed = pressed
    }

    fun setSensitivity(value: Int) {
        settings.sensitivity = value
        audioEngine?.sensitivity = value
    }

    fun setVolume(value: Int) {
        settings.volume = value
        audioEngine?.volumePercent = value
    }

    fun setMusicOption(option: app.matilha.intercom.data.MusicOption) {
        settings.musicOption = option
        focusManager.musicOption = option
        if (option == app.matilha.intercom.data.MusicOption.NOTHING) {
            focusManager.releaseNow()
        }
    }

    /**
     * Volume individual (0% a 200%) e "silenciar só para mim", por
     * apelido. É só neste aparelho: persiste para quando a pessoa
     * voltar, e não muda o repasse do alfa nem o que os outros ouvem.
     */
    fun setParticipantVolumePercent(nickname: String, percent: Int) {
        settings.participantVolumes.setPercent(nickname, percent)
        syncSenderGains(lastParticipants)
    }

    fun setParticipantMutedForMe(nickname: String, muted: Boolean) {
        settings.participantVolumes.setMutedForMe(nickname, muted)
        syncSenderGains(lastParticipants)
    }

    /** Aplica no motor de áudio o ganho guardado de cada participante. */
    private fun syncSenderGains(participants: List<ParticipantUi>) {
        val engine = audioEngine ?: return
        for (participant in participants) {
            if (participant.isSelf) continue
            engine.setSenderGainPercent(
                participant.id,
                settings.participantVolumes.effectivePercentFor(participant.nickname)
            )
        }
    }

    fun acceptWolf(token: String) = hostRelay?.accept(token)
    fun rejectWolf(token: String) = hostRelay?.rejectPending(token)
    fun removeParticipant(id: Int) = hostRelay?.removeMember(id)
    fun setParticipantMicMuted(id: Int, muted: Boolean) =
        hostRelay?.setMicMuted(id, muted)
    fun setAllWolvesMicMuted(muted: Boolean) = hostRelay?.setAllMicMuted(muted)

    /** Pasta das gravações, só no celular do alfa. */
    fun recordingsDirectory(): File {
        val base = getExternalFilesDir(null) ?: filesDir
        return File(base, "gravacoes")
    }

    /** Liga/desliga a gravação. Só o alfa grava; todos são avisados. */
    fun toggleRecording() {
        if (role != Role.LEADER) return
        if (recording) stopRecording(null) else startRecording()
    }

    private fun startRecording() {
        val dir = recordingsDirectory()
        val newRecorder = ConversationRecorder(
            directory = dir,
            freeSpaceBytes = {
                runCatching { StatFs(dir.path).availableBytes }
                    .getOrDefault(Long.MAX_VALUE)
            },
            onSpaceLow = {
                handler.post {
                    statusMessage =
                        "Gravando: espaço livre abaixo de 100 MB."
                    publishSnapshot(forceNotification = true)
                }
            },
            onSpaceCritical = {
                handler.post {
                    stopRecording(
                        "Gravação parada: espaço livre abaixo de 50 MB."
                    )
                }
            }
        )
        val refusal = newRecorder.start()
        if (refusal != null) {
            statusMessage = refusal
            publishSnapshot(forceNotification = true)
            return
        }
        recorder = newRecorder
        recording = true
        statusMessage = null
        hostRelay?.setRecordingState(true)
        playBeep(start = true)
        publishSnapshot(forceNotification = true)
    }

    private fun stopRecording(message: String?) {
        if (!recording && recorder == null) return
        recording = false
        recorder?.stop()
        recorder = null
        hostRelay?.setRecordingState(false)
        playBeep(start = false)
        if (message != null) statusMessage = message
        publishSnapshot(forceNotification = true)
    }

    /** Bipe curto no mesmo destino da conversa, ao ligar/desligar a gravação. */
    private fun playBeep(start: Boolean) {
        thread(name = "matilha-beep", isDaemon = true) {
            runCatching {
                val sampleRate = 16_000
                val durationMs = 180
                val count = sampleRate * durationMs / 1000
                val frequency = if (start) 880.0 else 587.0
                val samples = ShortArray(count) { i ->
                    val envelope = 1.0 - i.toDouble() / count
                    (sin(2 * PI * frequency * i / sampleRate) * 9000 * envelope)
                        .toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(count * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, count)
                track.play()
                Thread.sleep(durationMs + 60L)
                track.stop()
                track.release()
            }
        }
    }

    /** Dois bipes: graves descendo = saiu do alcance; agudos subindo = voltou. */
    private fun playRangeAlert(left: Boolean) {
        thread(name = "matilha-range-alert", isDaemon = true) {
            val frequencies = if (left) listOf(660.0, 440.0) else listOf(660.0, 990.0)
            for (frequency in frequencies) {
                runCatching {
                    val sampleRate = 16_000
                    val durationMs = 160
                    val count = sampleRate * durationMs / 1000
                    val samples = ShortArray(count) { i ->
                        val envelope = 1.0 - i.toDouble() / count
                        (sin(2 * PI * frequency * i / sampleRate) * 9000 * envelope)
                            .toInt().toShort()
                    }
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(sampleRate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(count * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()
                    track.write(samples, 0, count)
                    track.play()
                    Thread.sleep(durationMs + 80L)
                    track.stop()
                    track.release()
                }
            }
        }
    }

    // ---------------------------------------------------------------- sessão

    private fun startSession(newRole: Role, nickname: String, manualIp: String?) {
        cleanupSessionOnly()
        role = newRole
        settings.role = newRole
        val cleanNickname = Protocol.sanitizeNickname(nickname)
        settings.nickname = cleanNickname
        statusMessage = null
        wolfRoster = emptyList()
        wolfSelfId = -1
        lastRemoteAudioAt.clear()
        lastRemoteLevel.clear()
        lastParticipants = emptyList()

        val mode = settings.talkMode
        if (mode != TalkMode.PAUSED) lastNonPausedMode = mode

        audioRouting.start()
        focusManager.musicOption = settings.musicOption
        acquireLocks()

        val engine = AudioEngine(
            onEncodedFrame = { encoded ->
                when (role) {
                    Role.LEADER -> {
                        recorder?.feed(0, encoded)
                        hostRelay?.sendOwnAudio(encoded)
                    }
                    Role.WOLF -> clientSession?.sendAudio(encoded)
                }
            },
            onSelfSpeaking = { speaking ->
                selfSpeaking = speaking
                publishSnapshot()
            },
            onRemoteAudioActive = { senderId, voiceLevel ->
                lastRemoteLevel[senderId] = voiceLevel
                // Quem está silenciado só para mim (ou em 0%) não abaixa
                // nem pausa a música deste aparelho.
                val nickname = lastParticipants
                    .firstOrNull { it.id == senderId && !it.isSelf }?.nickname
                val audible = nickname == null ||
                    settings.participantVolumes.effectivePercentFor(nickname) > 0
                if (audible) focusManager.onRemoteVoice()
            }
        )
        engine.talkMode = mode
        engine.sensitivity = settings.sensitivity
        engine.volumePercent = settings.volume
        engine.setPreferredDevices(
            audioRouting.preferredInputDevice,
            audioRouting.preferredOutputDevice
        )
        audioEngine = engine

        phase = if (newRole == Role.LEADER) SessionPhase.LEADER_OPEN else SessionPhase.SEARCHING
        startForegroundWithNotification()
        engine.start()

        if (newRole == Role.LEADER) {
            val relay = HostRelay(
                leaderNickname = cleanNickname,
                onChanged = { publishSnapshot() },
                onRemoteAudio = { senderId, sequence, encoded ->
                    lastRemoteAudioAt[senderId] = System.currentTimeMillis()
                    // Grava mesmo se o alfa estiver pausado: o grupo
                    // continua conversando. Microfone bloqueado não
                    // chega aqui, então não entra na gravação.
                    recorder?.feed(senderId, encoded)
                    engine.playRemoteFrame(senderId, sequence, encoded)
                },
                leaderBatteryPercent = { batteryPercent() }
            )
            hostRelay = relay
            if (!relay.start()) {
                statusMessage =
                    "Não consegui abrir a porta da matilha. Outro aplicativo pode estar usando a rede. Feche e tente de novo."
                publishSnapshot(forceNotification = true)
            }
        } else {
            val session = ClientSession(
                context = this,
                nickname = cleanNickname,
                deviceToken = settings.deviceToken,
                manualLeaderIp = manualIp,
                onPhaseChanged = { clientPhase, message ->
                    phase = when (clientPhase) {
                        ClientPhase.SEARCHING -> SessionPhase.SEARCHING
                        ClientPhase.WAITING -> SessionPhase.WAITING
                        ClientPhase.CONNECTED -> SessionPhase.CONNECTED
                        ClientPhase.REJECTED -> SessionPhase.REJECTED
                    }
                    statusMessage = message
                    publishSnapshot(forceNotification = true)
                },
                onRosterChanged = { roster, selfId ->
                    wolfRoster = roster
                    wolfSelfId = selfId
                    publishSnapshot()
                },
                onRemoteAudio = { senderId, sequence, encoded ->
                    lastRemoteAudioAt[senderId] = System.currentTimeMillis()
                    engine.playRemoteFrame(senderId, sequence, encoded)
                },
                onRecordingChanged = { nowRecording ->
                    if (recording != nowRecording) {
                        recording = nowRecording
                        playBeep(start = nowRecording)
                        publishSnapshot(forceNotification = true)
                    }
                },
                statusProvider = { batteryPercent() to wifiSignalDbm() }
            )
            clientSession = session
            session.start()
        }

        handler.removeCallbacks(speakingTick)
        handler.post(speakingTick)
        publishSnapshot(forceNotification = true)
    }

    private fun stopSession() {
        cleanup()
        SessionBus.update(SessionSnapshot())
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanup() {
        handler.removeCallbacks(speakingTick)
        cleanupSessionOnly()
        phase = SessionPhase.IDLE
    }

    private fun cleanupSessionOnly() {
        if (recording || recorder != null) {
            recording = false
            recorder?.stop()
            recorder = null
            hostRelay?.setRecordingState(false)
        }
        audioEngine?.stop()
        audioEngine = null
        hostRelay?.stop()
        hostRelay = null
        clientSession?.stop()
        clientSession = null
        focusManager.releaseNow()
        audioRouting.stop()
        releaseLocks()
        selfSpeaking = false
    }

    // -------------------------------------------------------------- snapshot

    private fun publishSnapshot(forceNotification: Boolean = false) {
        if (phase == SessionPhase.IDLE) return
        val now = System.currentTimeMillis()
        fun isSpeaking(id: Int): Boolean =
            now - (lastRemoteAudioAt[id] ?: 0L) < SPEAKING_WINDOW_MS

        val participants: List<ParticipantUi>
        val pending: List<PendingUi>
        if (role == Role.LEADER) {
            val relay = hostRelay
            participants = relay?.rosterEntries()?.map { entry ->
                ParticipantUi(
                    id = entry.id,
                    nickname = entry.nickname,
                    connected = entry.connected,
                    speaking = if (entry.id == 0) selfSpeaking else isSpeaking(entry.id),
                    isSelf = entry.id == 0,
                    isLeader = entry.id == 0,
                    micMuted = entry.micMuted,
                    volumePercent = settings.participantVolumes.percentFor(entry.nickname),
                    mutedForMe = settings.participantVolumes.isMutedForMe(entry.nickname),
                    voiceLevel = if (isSpeaking(entry.id)) {
                        lastRemoteLevel[entry.id] ?: 0
                    } else 0,
                    batteryPercent = entry.batteryPercent,
                    signalDbm = entry.signalDbm
                )
            } ?: emptyList()
            pending = relay?.room?.pendingList()?.map { PendingUi(it.token, it.nickname) }
                ?: emptyList()
        } else {
            participants = wolfRoster.map { entry ->
                ParticipantUi(
                    id = entry.id,
                    nickname = entry.nickname,
                    connected = entry.connected,
                    speaking = if (entry.id == wolfSelfId) selfSpeaking else isSpeaking(entry.id),
                    isSelf = entry.id == wolfSelfId,
                    isLeader = entry.id == 0,
                    micMuted = entry.micMuted,
                    volumePercent = settings.participantVolumes.percentFor(entry.nickname),
                    mutedForMe = settings.participantVolumes.isMutedForMe(entry.nickname),
                    voiceLevel = if (isSpeaking(entry.id)) {
                        lastRemoteLevel[entry.id] ?: 0
                    } else 0,
                    batteryPercent = entry.batteryPercent,
                    signalDbm = entry.signalDbm
                )
            }
            pending = emptyList()
        }

        // Aviso de alcance: quem some ou volta gera bipe e aviso na tela.
        val previous = lastParticipants.associateBy { it.id }
        for (participant in participants) {
            val before = previous[participant.id] ?: continue
            if (before.connected && !participant.connected && !participant.isSelf) {
                alertMessage = "${participant.nickname} saiu do alcance"
                alertUntilMs = now + 8_000
                playRangeAlert(left = true)
            } else if (!before.connected && participant.connected && !participant.isSelf) {
                alertMessage = "${participant.nickname} voltou para a matilha"
                alertUntilMs = now + 8_000
                playRangeAlert(left = false)
            }
        }
        // Quem (re)entra já recebe o volume guardado pelo apelido.
        lastParticipants = participants
        syncSenderGains(participants)

        val snapshot = SessionSnapshot(
            active = true,
            role = role,
            phase = phase,
            statusMessage = statusMessage,
            participants = participants,
            pending = pending,
            selfSpeaking = selfSpeaking,
            audioDeviceName = audioRouting.currentDeviceName,
            talkMode = audioEngine?.talkMode ?: settings.talkMode,
            recording = recording,
            alertMessage = if (now < alertUntilMs) alertMessage else null
        )
        SessionBus.update(snapshot)
        updateNotification(snapshot, forceNotification)
    }

    /** Bateria deste aparelho, 0..100. Leitura barata, sem permissão. */
    private fun batteryPercent(): Int {
        val intent = registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ) ?: return -1
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return -1
        return (level * 100 / scale).coerceIn(0, 100)
    }

    /** Sinal do Wi-Fi do hotspot em dBm, 0 se não der para ler. */
    private fun wifiSignalDbm(): Int {
        return runCatching {
            val wifi = applicationContext
                .getSystemService(WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val rssi = wifi.connectionInfo?.rssi ?: 0
            if (rssi in -120..-1) rssi else 0
        }.getOrDefault(0)
    }

    // ------------------------------------------------------------ notificação

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Matilha Intercom",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Sessão de voz da matilha em andamento"
        }
        manager.createNotificationChannel(channel)
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification(SessionBus.snapshot)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(snapshot: SessionSnapshot, force: Boolean) {
        val key = "${snapshot.phase}|${snapshot.participants.size}|${snapshot.talkMode}|" +
            "${snapshot.pending.size}|${snapshot.recording}"
        if (!force && key == lastNotificationKey) return
        lastNotificationKey = key
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(snapshot)) }
    }

    private fun buildNotification(snapshot: SessionSnapshot): Notification {
        val recordingPrefix = if (snapshot.recording) "● Gravando • " else ""
        val status = recordingPrefix + when {
            snapshot.talkMode == TalkMode.PAUSED -> "Pausado"
            snapshot.phase == SessionPhase.LEADER_OPEN ->
                "Matilha aberta • ${snapshot.participants.size} na conversa"
            snapshot.phase == SessionPhase.CONNECTED ->
                "Conectado • ${snapshot.participants.size} na conversa"
            snapshot.phase == SessionPhase.WAITING -> "Aguardando o alfa aceitar você…"
            snapshot.phase == SessionPhase.SEARCHING -> "Procurando o alfa…"
            snapshot.phase == SessionPhase.REJECTED -> "Fora da matilha"
            else -> "Matilha Intercom"
        }
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, IntercomService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, IntercomService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Matilha Intercom")
            .setContentText(status)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                0,
                if (snapshot.talkMode == TalkMode.PAUSED) "Retomar" else "Pausar",
                pauseIntent
            )
            .addAction(0, "Sair", stopIntent)
            .build()
    }

    // ----------------------------------------------------------------- travas

    private fun acquireLocks() {
        runCatching {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "MatilhaIntercom:session"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        runCatching {
            val wifiManager =
                applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lockType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL
            }
            wifiLock = wifiManager.createWifiLock(lockType, "MatilhaIntercom:session").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    companion object {
        const val ACTION_START_LEADER = "app.matilha.intercom.START_LEADER"
        const val ACTION_START_WOLF = "app.matilha.intercom.START_WOLF"
        const val ACTION_TOGGLE_PAUSE = "app.matilha.intercom.TOGGLE_PAUSE"
        const val ACTION_ACCEPT = "app.matilha.intercom.ACCEPT"
        const val ACTION_REJECT_PENDING = "app.matilha.intercom.REJECT_PENDING"
        const val ACTION_REMOVE = "app.matilha.intercom.REMOVE"
        const val ACTION_STOP = "app.matilha.intercom.STOP"
        const val EXTRA_NICKNAME = "nickname"
        const val EXTRA_MANUAL_IP = "manual_ip"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_ID = "id"

        private const val CHANNEL_ID = "matilha_session"
        private const val NOTIFICATION_ID = 45454
        private const val SPEAKING_WINDOW_MS = 350L

        @Volatile
        var instance: IntercomService? = null
            private set
    }
}
