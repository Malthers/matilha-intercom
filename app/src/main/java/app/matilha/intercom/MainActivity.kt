// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import app.matilha.intercom.data.MusicOption
import app.matilha.intercom.data.Role
import app.matilha.intercom.data.Settings
import app.matilha.intercom.audio.ConversationRecorder
import app.matilha.intercom.data.TalkMode
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tela única do Matilha Intercom, com botões grandes para usar com luva
 * ou celular no suporte: escolher o papel, entrar, conversar e sair.
 */
class MainActivity : Activity() {

    private enum class Screen { HOME, LEADER_SETUP, WOLF_SETUP, SESSION, HELP, RECORDINGS }

    private lateinit var settings: Settings
    private var screen: Screen = Screen.HOME
    private var helpReturn: Screen = Screen.HOME
    private var recordingsReturn: Screen = Screen.LEADER_SETUP
    private var pendingStart: (() -> Unit)? = null
    private var awaitingSessionStart = false

    // Partes dinâmicas da tela de sessão.
    private var statusText: TextView? = null
    private var deviceText: TextView? = null
    private var selfSpeakingText: TextView? = null
    private var pendingContainer: LinearLayout? = null
    private var participantsContainer: LinearLayout? = null
    // Linhas de participantes reaproveitadas: reconstruir a cada atualização
    // impediria arrastar o controle de volume individual.
    private var participantRowsSignature: String = ""
    private val participantNameTexts = HashMap<Int, TextView>()
    private var modeButtons = HashMap<TalkMode, Button>()
    private var musicButtons = HashMap<MusicOption, Button>()
    private var pushToTalkButton: Button? = null
    private var recordingText: TextView? = null
    private var alertText: TextView? = null
    private var recordButton: Button? = null
    private var sessionTab: Int = 0
    private var conversaContainer: LinearLayout? = null
    private var ajustesContainer: LinearLayout? = null
    private var tabButtons = ArrayList<Button>()
    private val participantAvatars = HashMap<Int, TextView>()
    private val participantStatus = HashMap<Int, ParticipantStatusView>()
    private var sessionCountText: TextView? = null
    private var mediaPlayer: MediaPlayer? = null
    private var playingFile: File? = null
    private var playbackSeekBar: SeekBar? = null
    private var playbackTimeText: TextView? = null
    private var playbackButton: Button? = null
    private val playbackHandler = Handler(Looper.getMainLooper())
    private val playbackTick = object : Runnable {
        override fun run() {
            updatePlaybackUi()
            if (mediaPlayer != null) playbackHandler.postDelayed(this, 250)
        }
    }

    // Linhas de participantes reaproveitadas entre atualizações, para o
    // controle de volume não ser recriado no meio do deslize.
    private class ParticipantRow(
        val nickname: String,
        val nameText: TextView,
        val volumeLabel: TextView?,
        val volumeSlider: SeekBar?,
        val muteButton: Button?
    )

    private val participantRows = HashMap<Int, ParticipantRow>()

    private val sessionListener: (SessionSnapshot) -> Unit = { snapshot ->
        runOnUiThread { onSnapshot(snapshot) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        screen = if (SessionBus.snapshot.active) Screen.SESSION else Screen.HOME
        showScreen(screen)
        SessionBus.addListener(sessionListener)
    }

    override fun onDestroy() {
        SessionBus.removeListener(sessionListener)
        super.onDestroy()
    }

    private fun onSnapshot(snapshot: SessionSnapshot) {
        if (snapshot.active && awaitingSessionStart) {
            awaitingSessionStart = false
            showScreen(Screen.SESSION)
            return
        }
        if (!snapshot.active && screen == Screen.SESSION) {
            showScreen(Screen.HOME)
            return
        }
        if (screen == Screen.SESSION) updateSessionDynamic(snapshot)
    }

    // ------------------------------------------------------------------ telas

    private fun showScreen(newScreen: Screen) {
        screen = newScreen
        statusText = null
        deviceText = null
        selfSpeakingText = null
        pendingContainer = null
        participantsContainer = null
        modeButtons.clear()
        musicButtons.clear()
        pushToTalkButton = null
        participantRows.clear()
        participantAvatars.clear()
        participantStatus.clear()
        tabButtons.clear()
        conversaContainer = null
        ajustesContainer = null
        sessionCountText = null

        val content = when (newScreen) {
            Screen.HOME -> buildHome()
            Screen.LEADER_SETUP -> buildLeaderSetup()
            Screen.WOLF_SETUP -> buildWolfSetup()
            Screen.SESSION -> buildSession()
            Screen.HELP -> buildHelp()
            Screen.RECORDINGS -> buildRecordings()
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
            isFillViewport = true
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        setContentView(scroll)
        content.alpha = 0f
        content.translationY = dp(14).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(220).start()
        if (newScreen == Screen.SESSION) updateSessionDynamic(SessionBus.snapshot)
    }

    private fun buildHome(): LinearLayout {
        val root = column()
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(logoView(widthDp = 72))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(14) }
        }
        titles.addView(title("Matilha Intercom", 27f))
        titles.addView(TextView(this).apply {
            text = "Ninguém fica pra trás."
            textSize = 18f
            setTextColor(COLOR_LIME)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        })
        header.addView(titles)
        root.addView(header)
        root.addView(
            body(
                "Conversa com a turma pelo Wi-Fi de um celular só. " +
                    "Sem internet no meio do caminho."
            )
        )
        root.addView(label("Como a turma vai te chamar?"))
        val nicknameField = textField("Ex.: Pedro", settings.nickname)
        root.addView(nicknameField)
        root.addView(
            actionButton(
                "♛  Sou o alfa da matilha",
                "Ligo o hotspot e aceito quem entra.  ›",
                accent = true
            ) {
                if (saveNickname(nicknameField)) showScreen(Screen.LEADER_SETUP)
            }
        )
        root.addView(
            actionButton(
                "Sou um lobo",
                "Entro no Wi-Fi do alfa e aguardo ser aceito.  ›",
                accent = false
            ) {
                if (saveNickname(nicknameField)) showScreen(Screen.WOLF_SETUP)
            }
        )
        val footer = row().apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        footer.addView(footerButton("?  Ajuda", accent = false) {
            helpReturn = Screen.HOME
            showScreen(Screen.HELP)
        })
        footer.addView(footerButton("♥  Apoie", accent = true) { showSupport() })
        root.addView(footer)
        root.addView(
            small(
                "Gratuito e open source · " +
                    if (BuildConfig.MAX_PARTICIPANTS > 0) {
                        "edição limitada a ${BuildConfig.MAX_PARTICIPANTS} pessoas"
                    } else {
                        "edição sem limite de pessoas"
                    } + "\n© 2026 Malthers"
            ).apply { gravity = Gravity.CENTER }
        )
        return root
    }

    /** Janelinha do Apoie: GitHub e LivePix do projeto. */
    private fun showSupport() {
        val dialog = AlertDialog.Builder(this).create()
        val content = column().apply {
            setPadding(dp(24), dp(22), dp(24), dp(16))
            background = outlined(COLOR_CARD, dp(20))
            addView(TextView(this@MainActivity).apply {
                text = "♥"
                textSize = 30f
                gravity = Gravity.CENTER
                setTextColor(COLOR_ACCENT)
            })
            addView(title("Apoie o projeto", 24f).apply { gravity = Gravity.CENTER })
            addView(
                body(
                    "O Matilha Intercom é gratuito e open source, feito para " +
                        "a turma conversar no rolê sem depender de internet. " +
                        "Se ele ajudou você, apoie para ele continuar.\n\n© 2026 Malthers"
                ).apply { gravity = Gravity.CENTER }
            )
            addView(bigButton("♥  Apoiar pelo LivePix", accent = true) {
                openLink("https://livepix.gg/malthers")
            })
            addView(bigButton("Ver no GitHub", accent = false) {
                openLink("https://github.com/Malthers")
            })
            addView(footerButton("Fechar", accent = false) { dialog.dismiss() })
        }
        dialog.setView(content)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun openLink(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure {
                Toast.makeText(this, "Não consegui abrir o link.", Toast.LENGTH_SHORT)
                    .show()
            }
    }

    private fun buildLeaderSetup(): LinearLayout {
        val root = column()
        root.addView(screenHeader("Alfa da matilha") { showScreen(Screen.HOME) })
        root.addView(
            body("Antes de abrir a matilha, ligue o hotspot do seu celular:")
        )
        root.addView(
            stepsCard(
                listOf(
                    "Abra as configurações de roteador Wi-Fi / ponto de acesso.",
                    "Defina um nome e uma senha fixos para a rede.",
                    "Escolha a banda de 2,4 GHz (alcança mais longe que 5 GHz).",
                    "Desligue o desligamento automático do hotspot.",
                    "Ligue o hotspot e volte aqui."
                )
            )
        )
        root.addView(
            small(
                "Os lobos entram nessa rede Wi-Fi e pedem para participar. " +
                    "Você vê o apelido de cada um e aceita quem quiser."
            )
        )
        root.addView(listRow("≋", "Abrir configurações do hotspot") {
            openHotspotSettings()
        })
        root.addView(listRow("●", "Gravações", accentIcon = true) {
            recordingsReturn = Screen.LEADER_SETUP
            showScreen(Screen.RECORDINGS)
        })
        root.addView(bigButton("Abrir a matilha", accent = true) {
            withPermissions {
                awaitingSessionStart = true
                startServiceWith(
                    IntercomService.ACTION_START_LEADER,
                    nickname = settings.nickname,
                    manualIp = null
                )
            }
        })
        return root
    }

    private fun buildWolfSetup(): LinearLayout {
        val root = column()
        root.addView(screenHeader("Entrar como lobo") { showScreen(Screen.HOME) })
        root.addView(
            stepsCard(
                listOf(
                    "Entre no Wi-Fi do hotspot do alfa (peça o nome e a senha a ele).",
                    "Se o Android avisar que a rede está sem internet, escolha " +
                        "manter conectado.",
                    "Desligue \"alternar para dados móveis\" / \"Wi-Fi adaptável\" " +
                        "nas configurações de Wi-Fi, se o seu celular tiver isso.",
                    "Toque em \"Entrar na matilha\" e aguarde o alfa aceitar você."
                )
            )
        )
        root.addView(listRow("≋", "Abrir configurações de Wi-Fi") {
            runCatching { startActivity(Intent(AndroidSettings.ACTION_WIFI_SETTINGS)) }
        })
        val ipField = textField("Ex.: 192.168.43.1", settings.manualLeaderIp).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            visibility = View.GONE
        }
        val ipLabel = label("IP do alfa (só se a busca automática falhar)").apply {
            visibility = View.GONE
        }
        root.addView(listRow("⚙", "Avançado") {
            val show = ipField.visibility != View.VISIBLE
            ipField.visibility = if (show) View.VISIBLE else View.GONE
            ipLabel.visibility = if (show) View.VISIBLE else View.GONE
        })
        root.addView(ipLabel)
        root.addView(ipField)
        root.addView(bigButton("Entrar na matilha", accent = true) {
            settings.manualLeaderIp = ipField.text.toString().trim()
            withPermissions {
                awaitingSessionStart = true
                startServiceWith(
                    IntercomService.ACTION_START_WOLF,
                    nickname = settings.nickname,
                    manualIp = settings.manualLeaderIp.ifEmpty { null }
                )
            }
        })
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildSession(): LinearLayout {
        val snapshot = SessionBus.snapshot
        val root = column()
        // Cabeçalho compacto: logo, título e contador.
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(logoView(widthDp = 44))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(10) }
        }
        titles.addView(
            title(
                if (snapshot.role == Role.LEADER) "Matilha aberta" else "Na matilha",
                23f
            )
        )
        sessionCountText = small("").apply { setPadding(0, 0, 0, 0) }
        titles.addView(sessionCountText)
        header.addView(titles)
        root.addView(header)

        statusText = chip("")
        root.addView(statusText)
        deviceText = chip("")
        root.addView(deviceText)
        selfSpeakingText = chip("")
        root.addView(selfSpeakingText)
        recordingText = chip("● GRAVANDO", COLOR_DANGER).apply {
            setTextColor(COLOR_DANGER)
            visibility = View.GONE
        }
        root.addView(recordingText)
        alertText = chip("", COLOR_WARN).apply {
            setTextColor(COLOR_WARN)
            visibility = View.GONE
        }
        root.addView(alertText)

        // Aba Conversa: o que se usa durante o passeio.
        val conversa = column(compact = true)
        conversaContainer = conversa
        if (snapshot.role == Role.LEADER) {
            pendingContainer = column(compact = true)
            conversa.addView(pendingContainer)
        }
        conversa.addView(label("Quem está na matilha"))
        participantsContainer = column(compact = true)
        participantRowsSignature = ""
        conversa.addView(participantsContainer)
        if (snapshot.role == Role.LEADER) {
            val actions = row()
            val recButton = smallButton("● Gravar", accent = false) {
                IntercomService.instance?.toggleRecording()
            }
            recordButton = recButton
            actions.addView(recButton)
            actions.addView(smallButton("Só eu falo", accent = false) {
                IntercomService.instance?.setAllWolvesMicMuted(true)
            })
            actions.addView(smallButton("Liberar todos", accent = false) {
                IntercomService.instance?.setAllWolvesMicMuted(false)
            })
            conversa.addView(actions)
            conversa.addView(
                small(
                    "Ao gravar, todos veem o aviso e ouvem um bipe. A gravação " +
                        "fica só neste celular. Combine com o grupo antes. " +
                        "Você decide quem fala: bloqueie o microfone de quem " +
                        "quiser e a pessoa continua só escutando."
                )
            )
        }
        conversa.addView(
            small(
                "Toque numa pessoa para ajustar o volume dela só no seu " +
                    "celular. Toque longo no controle volta para 100%."
            )
        )
        conversa.addView(label("Modo de conversa"))
        val modeRow = row().apply {
            background = outlined(COLOR_CARD, dp(14))
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        modeRow.addView(modeButton("Aberto", TalkMode.OPEN))
        modeRow.addView(modeButton("Apertar p/ falar", TalkMode.PUSH_TO_TALK))
        modeRow.addView(modeButton("Pausado", TalkMode.PAUSED))
        conversa.addView(modeRow)
        val ptt = bigButton("SEGURE PARA FALAR", accent = true) { }
        ptt.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    IntercomService.instance?.setPushToTalkPressed(true)
                    ptt.text = "FALANDO… solte para parar"
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    IntercomService.instance?.setPushToTalkPressed(false)
                    ptt.text = "SEGURE PARA FALAR"
                    true
                }
                else -> false
            }
        }
        pushToTalkButton = ptt
        conversa.addView(ptt)
        conversa.addView(label("Volume da voz do grupo"))
        conversa.addView(slider(settings.volume) { value ->
            settings.volume = value
            IntercomService.instance?.setVolume(value)
        })
        conversa.addView(bigButton("Sair da matilha", accent = false) { }.apply {
            setTextColor(COLOR_DANGER)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#241312"))
                setStroke(dp(1), COLOR_DANGER)
            }
            setOnClickListener {
                IntercomService.instance?.let {
                    startService(
                        Intent(this@MainActivity, IntercomService::class.java)
                            .setAction(IntercomService.ACTION_STOP)
                    )
                } ?: showScreen(Screen.HOME)
            }
        })
        root.addView(conversa)

        // Aba Ajustes: configura uma vez e esquece.
        val ajustes = column(compact = true)
        ajustesContainer = ajustes
        ajustes.addView(label("Microfone"))
        ajustes.addView(small("Sensibilidade do microfone (modo Aberto)"))
        ajustes.addView(slider(settings.sensitivity) { value ->
            settings.sensitivity = value
            IntercomService.instance?.setSensitivity(value)
        })
        ajustes.addView(label("Música"))
        ajustes.addView(small("Quando alguém falar, a música deve…"))
        val musicRow = row().apply {
            background = outlined(COLOR_CARD, dp(14))
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        musicRow.addView(musicButton("Nada", MusicOption.NOTHING))
        musicRow.addView(musicButton("Reduzir", MusicOption.DUCK))
        musicRow.addView(musicButton("Pausar", MusicOption.PAUSE))
        ajustes.addView(musicRow)
        if (!isIgnoringBatteryOptimizations()) {
            ajustes.addView(label("Bateria"))
            ajustes.addView(
                body(
                    "Para a conversa não cair com a tela apagada, permita que o " +
                        "Matilha Intercom ignore a otimização de bateria."
                )
            )
            ajustes.addView(bigButton("Permitir (bateria)", accent = false) {
                requestIgnoreBatteryOptimizations()
            })
        }
        ajustes.addView(listRow("?", "Ajuda") {
            helpReturn = Screen.SESSION
            showScreen(Screen.HELP)
        })
        ajustes.addView(listRow("♥", "Apoie", accentIcon = true) { showSupport() })
        ajustes.addView(
            listRow(
                "i",
                "Sobre · v${BuildConfig.VERSION_NAME} · " +
                    if (BuildConfig.MAX_PARTICIPANTS > 0) {
                        "limite de ${BuildConfig.MAX_PARTICIPANTS}"
                    } else {
                        "sem limite"
                    }
            ) { }
        )
        root.addView(ajustes)

        // Barra de abas.
        val tabBar = row().apply {
            background = outlined(COLOR_CARD, dp(16))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }
        listOf("◉  Conversa", "⚙  Ajustes").forEachIndexed { index, text ->
            val button = smallButton(text, accent = false) { selectSessionTab(index) }
            tabButtons.add(button)
            tabBar.addView(button)
        }
        root.addView(tabBar)
        selectSessionTab(sessionTab)
        return root
    }

    private fun selectSessionTab(index: Int) {
        val changed = sessionTab != index
        sessionTab = index
        conversaContainer?.visibility = if (index == 0) View.VISIBLE else View.GONE
        ajustesContainer?.visibility = if (index == 1) View.VISIBLE else View.GONE
        if (changed) {
            val shown = if (index == 0) conversaContainer else ajustesContainer
            shown?.alpha = 0f
            shown?.translationY = dp(10).toFloat()
            shown?.animate()?.alpha(1f)?.translationY(0f)?.setDuration(200)?.start()
        }
        tabButtons.forEachIndexed { i, button -> styleToggle(button, i == index) }
    }

    /** Gravações salvas neste celular. Só aparece para o alfa. */
    private fun buildRecordings(): LinearLayout {
        val root = column()
        root.addView(screenHeader("Gravações") {
            stopPlayback()
            showScreen(recordingsReturn)
        })
        root.addView(
            small(
                "As gravações ficam só neste celular. Desinstalar o aplicativo " +
                    "apaga as gravações."
            )
        )
        val dir = IntercomService.instance?.recordingsDirectory()
            ?: File(getExternalFilesDir(null) ?: filesDir, "gravacoes")
        val files = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".wav")
        }?.sortedByDescending { it.lastModified() } ?: emptyList()
        if (files.isEmpty()) {
            root.addView(body("Nenhuma gravação ainda."))
        }
        val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))
        for (file in files) {
            root.addView(card {
                val seconds = ConversationRecorder.durationSeconds(file)
                val duration = "%d:%02d".format(seconds / 60, seconds % 60)
                val sizeMb = file.length() / (1024.0 * 1024.0)
                addView(title(dateFormat.format(Date(file.lastModified())), 18f))
                addView(small("$duration · ${"%.1f".format(sizeMb)} MB"))
                addView(WaveformView(this@MainActivity, file))
                val totalSeconds = seconds.coerceAtLeast(1)
                val timeText = small("0:00 / $duration")
                addView(timeText)
                val progress = SeekBar(this@MainActivity).apply {
                    styleSeekBar(this)
                    max = totalSeconds.toInt()
                    this.progress = 0
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(
                            seekBar: SeekBar?, value: Int, fromUser: Boolean
                        ) {
                            if (fromUser && playingFile == file) {
                                runCatching { mediaPlayer?.seekTo(value * 1000) }
                                timeText.text =
                                    "${formatClock(value.toLong())} / $duration"
                            }
                        }
                        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                    })
                }
                addView(progress)
                val buttons = row()
                val playButton = smallButton("▶ Tocar", accent = true) {}
                playButton.setOnClickListener {
                    togglePlayback(file, progress, timeText, playButton, duration)
                }
                buttons.addView(playButton)
                buttons.addView(smallButton("⇪ Compartilhar", accent = false) {
                    shareRecording(file)
                })
                buttons.addView(smallButton("🗑 Apagar", accent = false) {
                    stopPlayback()
                    file.delete()
                    showScreen(Screen.RECORDINGS)
                })
                addView(buttons)
            })
        }
        return root
    }

    /** Ondinhas da gravação, lidas do próprio arquivo WAV. */
    private class WaveformView(context: android.content.Context, file: File) :
        View(context) {
        private val peaks: FloatArray = computePeaks(file)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF7A1A")
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }
        private val dimPaint = Paint(paint).apply {
            color = Color.parseColor("#3A3F3C")
        }

        init {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (36 * resources.displayMetrics.density).toInt()
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (peaks.isEmpty()) return
            val step = width.toFloat() / peaks.size
            val mid = height / 2f
            peaks.forEachIndexed { index, peak ->
                val x = step * index + step / 2
                val half = (peak.coerceIn(0.06f, 1f) * mid * 0.92f)
                canvas.drawLine(x, mid - half, x, mid + half, paint)
            }
        }

        private fun computePeaks(file: File): FloatArray {
            return runCatching {
                val bytes = file.readBytes()
                val header = 44
                if (bytes.size <= header) return FloatArray(0)
                val buckets = 48
                val samples = (bytes.size - header) / 2
                val perBucket = (samples / buckets).coerceAtLeast(1)
                FloatArray(buckets) { bucket ->
                    var max = 0
                    val start = header + bucket * perBucket * 2
                    val end = minOf(bytes.size - 1, start + perBucket * 2)
                    var i = start
                    while (i < end) {
                        val sample = (bytes[i].toInt() and 0xFF) or
                            (bytes[i + 1].toInt() shl 8)
                        val abs = kotlin.math.abs(sample.toShort().toInt())
                        if (abs > max) max = abs
                        i += 64
                    }
                    max / 32768f
                }
            }.getOrDefault(FloatArray(0))
        }
    }

    private fun formatClock(totalSeconds: Long): String =
        "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)

    private fun togglePlayback(
        file: File,
        progress: SeekBar,
        timeText: TextView,
        playButton: Button,
        duration: String
    ) {
        val player = mediaPlayer
        if (player != null && playingFile == file) {
            if (player.isPlaying) {
                player.pause()
                playButton.text = "▶ Continuar"
            } else {
                player.start()
                playButton.text = "⏸ Pausar"
            }
            updatePlaybackUi()
            return
        }
        stopPlayback()
        runCatching {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopPlayback()
                    progress.progress = 0
                    timeText.text = "0:00 / $duration"
                    playButton.text = "▶ Tocar"
                }
                prepare()
                start()
            }
            playingFile = file
            playbackSeekBar = progress
            playbackTimeText = timeText
            playbackButton = playButton
            playButton.text = "⏸ Pausar"
            playbackHandler.removeCallbacks(playbackTick)
            playbackHandler.post(playbackTick)
        }.onFailure {
            Toast.makeText(this, "Não consegui tocar esta gravação.", Toast.LENGTH_SHORT)
                .show()
        }
    }

    private fun updatePlaybackUi() {
        val player = mediaPlayer ?: return
        val seekBar = playbackSeekBar ?: return
        val timeText = playbackTimeText ?: return
        runCatching {
            val currentSeconds = player.currentPosition / 1000L
            val totalSeconds = (player.duration / 1000L).coerceAtLeast(1)
            seekBar.max = totalSeconds.toInt()
            seekBar.progress = currentSeconds.toInt()
            timeText.text =
                "${formatClock(currentSeconds)} / ${formatClock(totalSeconds)}" +
                    if (player.isPlaying) "  ● tocando" else "  ⏸ pausado"
        }
    }

    private fun stopPlayback() {
        playbackHandler.removeCallbacks(playbackTick)
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        playingFile = null
        playbackButton?.text = "▶ Tocar"
        playbackSeekBar = null
        playbackTimeText = null
        playbackButton = null
    }

    private fun shareRecording(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                this, "$packageName.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Compartilhar gravação"))
        }.onFailure {
            Toast.makeText(this, "Não consegui compartilhar.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildHelp(): LinearLayout {
        val root = column()
        root.addView(screenHeader("Ajuda") { showScreen(helpReturn) })
        val sections = ArrayList<Pair<String, String>>()
        var currentTitle: String? = null
        val currentBody = StringBuilder()
        for (line in HELP_TEXT.lines()) {
            val trimmed = line.trim()
            val isTitle = trimmed.length > 3 && trimmed == trimmed.uppercase() &&
                trimmed.any { it.isLetter() }
            if (isTitle) {
                currentTitle?.let { sections.add(it to currentBody.toString().trim()) }
                currentTitle = trimmed.lowercase()
                    .replaceFirstChar { it.uppercase() }
                currentBody.clear()
            } else if (currentTitle != null) {
                currentBody.append(line.trim()).append(" ")
            }
        }
        currentTitle?.let { sections.add(it to currentBody.toString().trim()) }
        sections.forEachIndexed { index, (sectionTitle, sectionBody) ->
            val bodyView = body(sectionBody).apply {
                visibility = if (index == 0) View.VISIBLE else View.GONE
            }
            val chevron = TextView(this).apply {
                text = if (index == 0) "⌃" else "›"
                textSize = 22f
                setTextColor(COLOR_ACCENT)
            }
            root.addView(card {
                val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
                head.addView(title(sectionTitle, 17f).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                })
                head.addView(chevron)
                head.isClickable = true
                head.setOnClickListener {
                    val show = bodyView.visibility != View.VISIBLE
                    bodyView.visibility = if (show) View.VISIBLE else View.GONE
                    chevron.text = if (show) "⌃" else "›"
                }
                addView(head)
                addView(bodyView)
            })
        }
        return root
    }

    // ------------------------------------------------------- sessão dinâmica

    private fun updateSessionDynamic(snapshot: SessionSnapshot) {
        if (!snapshot.active) return
        statusText?.text = snapshot.statusMessage ?: when (snapshot.phase) {
            SessionPhase.LEADER_OPEN ->
                "Matilha aberta. Aceite os lobos que pedirem para entrar."
            SessionPhase.SEARCHING ->
                "Procurando o alfa… confira se você está no Wi-Fi do hotspot dele."
            SessionPhase.WAITING -> "Aguardando o alfa aceitar você…"
            SessionPhase.CONNECTED -> "Conectado. Pode conversar!"
            SessionPhase.REJECTED -> "Você está fora da matilha."
            SessionPhase.IDLE -> ""
        }
        sessionCountText?.text = "● ${snapshot.participants.size} na matilha"
        deviceText?.text = "●  Áudio: ${snapshot.audioDeviceName}" +
            if (snapshot.role == Role.LEADER && snapshot.participants.size > 10) {
                "\nMuitos celulares conectados: o hotspot pode não aguentar."
            } else ""
        val selfMuted = snapshot.participants.firstOrNull { it.isSelf }?.micMuted == true
        selfSpeakingText?.text = when {
            selfMuted ->
                "Seu microfone foi bloqueado pelo alfa. Você só escuta."
            snapshot.talkMode == TalkMode.PAUSED -> "Pausado: você não fala nem escuta."
            snapshot.selfSpeaking -> "● Você está falando"
            else -> ""
        }
        selfSpeakingText?.setTextColor(
            if (snapshot.selfSpeaking) COLOR_LIME else COLOR_MUTED
        )
        selfSpeakingText?.visibility =
            if (selfSpeakingText?.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        statusText?.visibility =
            if (statusText?.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        recordingText?.visibility =
            if (snapshot.recording) View.VISIBLE else View.GONE
        alertText?.text = snapshot.alertMessage?.let { "●  $it" } ?: ""
        alertText?.visibility =
            if (snapshot.alertMessage.isNullOrEmpty()) View.GONE else View.VISIBLE
        recordButton?.text = if (snapshot.recording) "■ Parar" else "● Gravar"
        recordButton?.setTextColor(
            if (snapshot.recording) COLOR_DANGER else COLOR_TEXT
        )

        pendingContainer?.let { container ->
            container.removeAllViews()
            container.visibility =
                if (snapshot.pending.isEmpty()) View.GONE else View.VISIBLE
            for (pending in snapshot.pending) {
                container.addView(card {
                    addView(small("Pedido de entrada"))
                    addView(body("${pending.nickname} quer entrar na matilha"))
                    val buttons = row()
                    buttons.addView(smallButton("Aceitar", accent = true) {
                        IntercomService.instance?.acceptWolf(pending.token)
                    })
                    buttons.addView(smallButton("Recusar", accent = false) {
                        IntercomService.instance?.rejectWolf(pending.token)
                    })
                    addView(buttons)
                })
            }
        }

        participantsContainer?.let { container ->
            // Só reconstrói as linhas quando a lista muda de verdade;
            // falando/nível de voz atualizam só o texto do nome.
            val signature = snapshot.role.name + "|" + snapshot.participants.joinToString(",") {
                "${it.id}:${it.nickname}:${it.isSelf}:${it.isLeader}:${it.micMuted}:${it.connected}"
            }
            if (signature != participantRowsSignature) {
                participantRowsSignature = signature
                participantNameTexts.clear()
                participantRows.clear()
                container.removeAllViews()
                if (snapshot.participants.isEmpty()) {
                    container.addView(small("Ainda ninguém por aqui."))
                }
                for (participant in snapshot.participants) {
                    container.addView(participantCard(snapshot, participant))
                }
            }
            for (participant in snapshot.participants) {
                participantNameTexts[participant.id]?.text =
                    participantTitle(participant)
                participantAvatars[participant.id]?.background =
                    avatarBackground(participant.nickname, participant.speaking)
                participantStatus[participant.id]?.update(
                    participant.batteryPercent, participant.signalDbm
                )
            }
        }

        for ((mode, button) in modeButtons) {
            styleToggle(button, selected = mode == snapshot.talkMode)
        }
        for ((option, button) in musicButtons) {
            styleToggle(button, selected = option == settings.musicOption)
        }
        pushToTalkButton?.visibility =
            if (snapshot.talkMode == TalkMode.PUSH_TO_TALK) View.VISIBLE else View.GONE
    }

    private fun participantTitle(participant: ParticipantUi): String {
        val tags = buildString {
            if (participant.isLeader) append("  [ALFA]")
            if (participant.isSelf) append(" (você)")
            if (participant.micMuted) append(" · microfone bloqueado")
            if (!participant.connected) append(" — fora do alcance")
        }
        val level = when (participant.voiceLevel) {
            1 -> " ▂"
            2 -> " ▂▄"
            3 -> " ▂▄▆"
            else -> ""
        }
        val speakingMark = if (participant.speaking) "● " else ""
        return "$speakingMark${participant.nickname}$tags$level"
    }

    private fun avatarBackground(nickname: String, speaking: Boolean): GradientDrawable {
        val palette = intArrayOf(
            Color.parseColor("#FF7A1A"), Color.parseColor("#4CAF7D"),
            Color.parseColor("#5B8DEF"), Color.parseColor("#9B7EDE"),
            Color.parseColor("#E0B34C"), Color.parseColor("#4CC3C7")
        )
        val color = palette[Math.abs(nickname.lowercase().hashCode()) % palette.size]
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (speaking) setStroke(dp(3), COLOR_LIME)
        }
    }

    /**
     * Linha de um participante: apelido, quem está falando e, para os
     * outros (você não ouve a própria voz), volume individual de 0% a
     * 200% e "silenciar só para mim". Tudo só neste aparelho, guardado
     * pelo apelido.
     */
    private fun participantCard(
        snapshot: SessionSnapshot,
        participant: ParticipantUi
    ): LinearLayout {
        val nameText = body(participantTitle(participant))
        participantNameTexts[participant.id] = nameText
        var volumeLabel: TextView? = null
        var volumeSlider: SeekBar? = null
        var muteButton: Button? = null

        val controls = column(compact = true).apply { visibility = View.GONE }
        val cardView = card {
            val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
            val avatar = TextView(this@MainActivity).apply {
                text = participant.nickname.take(2).uppercase()
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#101312"))
                background = avatarBackground(participant.nickname, participant.speaking)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            }
            participantAvatars[participant.id] = avatar
            head.addView(avatar)
            head.addView(nameText.apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(12) }
            })
            head.addView(TextView(this@MainActivity).apply {
                text = "›"
                textSize = 24f
                setTextColor(COLOR_MUTED)
            })
            head.isClickable = true
            head.setOnClickListener {
                val show = controls.visibility != View.VISIBLE
                controls.visibility = if (show) View.VISIBLE else View.GONE
                if (show) {
                    controls.alpha = 0f
                    controls.animate().alpha(1f).setDuration(180).start()
                }
            }
            addView(head)
            val statusView = ParticipantStatusView(this@MainActivity)
            statusView.update(participant.batteryPercent, participant.signalDbm)
            participantStatus[participant.id] = statusView
            addView(statusView)
            addView(controls)
            if (!participant.isSelf) {
                val volumes = settings.participantVolumes
                val label = small(
                    volumeLabelText(volumes.percentFor(participant.nickname))
                )
                volumeLabel = label
                controls.addView(label)
                val slider = SeekBar(this@MainActivity).apply {
                    styleSeekBar(this)
                    max = 200
                    progress = volumes.percentFor(participant.nickname)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(4) }
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(
                            seekBar: SeekBar?,
                            progress: Int,
                            fromUser: Boolean
                        ) {
                            if (fromUser) {
                                applyParticipantVolume(participant.nickname, progress)
                            }
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                    })
                    setOnLongClickListener {
                        applyParticipantVolume(participant.nickname, 100)
                        Toast.makeText(
                            this@MainActivity,
                            "Volume de ${participant.nickname} voltou para 100%.",
                            Toast.LENGTH_SHORT
                        ).show()
                        true
                    }
                }
                volumeSlider = slider
                controls.addView(slider)
                val mute = smallButton("", accent = false) {
                    val nowMuted = !settings.participantVolumes
                        .isMutedForMe(participant.nickname)
                    applyParticipantMutedForMe(participant.nickname, nowMuted)
                }
                muteButton = mute
                val muteRow = row()
                muteRow.addView(mute)
                controls.addView(muteRow)
                styleMuteButton(mute, volumes.isMutedForMe(participant.nickname))
            }
            if (snapshot.role == Role.LEADER && !participant.isSelf) {
                val buttons = row()
                buttons.addView(
                    smallButton(
                        if (participant.micMuted) "Liberar microfone"
                        else "Bloquear microfone",
                        accent = participant.micMuted
                    ) {
                        IntercomService.instance?.setParticipantMicMuted(
                            participant.id, !participant.micMuted
                        )
                    }
                )
                buttons.addView(smallButton("Remover", accent = false) {
                    IntercomService.instance?.removeParticipant(participant.id)
                })
                controls.addView(buttons)
            }
        }
        participantRows[participant.id] =
            ParticipantRow(participant.nickname, nameText, volumeLabel, volumeSlider, muteButton)
        return cardView
    }

    /**
     * Bateria e sinal desenhados à mão, no visual do aplicativo:
     * pilha com nível colorido e barrinhas de sinal. Nada de emoji.
     */
    private class ParticipantStatusView(context: android.content.Context) :
        View(context) {
        private var batteryPercent: Int = -1
        private var signalDbm: Int = 0
        private val density = resources.displayMetrics.density
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
            color = Color.parseColor("#8A938E")
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A7B0AA")
            textSize = 13f * density
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (30 * density).toInt()
            ).apply { marginStart = (60 * density).toInt() }
        }

        fun update(battery: Int, signal: Int) {
            if (battery == batteryPercent && signal == signalDbm) return
            batteryPercent = battery
            signalDbm = signal
            visibility = if (battery < 0 && signal == 0) GONE else VISIBLE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            var x = 0f
            val midY = height / 2f
            if (batteryPercent >= 0) {
                val w = 30f * density
                val h = 15f * density
                val top = midY - h / 2
                val radius = 4f * density
                canvas.drawRoundRect(x, top, x + w, top + h, radius, radius, outlinePaint)
                // Polo da pilha.
                fillPaint.color = Color.parseColor("#8A938E")
                canvas.drawRoundRect(
                    x + w + 1.5f * density, midY - 4f * density,
                    x + w + 4.5f * density, midY + 4f * density,
                    2f * density, 2f * density, fillPaint
                )
                // Nível, com a cor do estado.
                fillPaint.color = when {
                    batteryPercent > 50 -> Color.parseColor("#A3E635")
                    batteryPercent > 20 -> Color.parseColor("#F5B041")
                    else -> Color.parseColor("#F0524F")
                }
                val innerW = (w - 5f * density) * batteryPercent / 100f
                if (innerW > 0) {
                    canvas.drawRoundRect(
                        x + 2.5f * density, top + 2.5f * density,
                        x + 2.5f * density + innerW, top + h - 2.5f * density,
                        2.5f * density, 2.5f * density, fillPaint
                    )
                }
                x += w + 10f * density
                val label = "$batteryPercent%"
                canvas.drawText(label, x, midY + 4.5f * density, textPaint)
                x += textPaint.measureText(label) + 18f * density
            }
            if (signalDbm != 0) {
                val filled = when {
                    signalDbm >= -55 -> 4
                    signalDbm >= -65 -> 3
                    signalDbm >= -75 -> 2
                    else -> 1
                }
                val barW = 4f * density
                val gap = 3f * density
                val base = midY + 8f * density
                for (i in 0 until 4) {
                    val barH = (5 + i * 4) * density
                    barPaint.color = if (i < filled) {
                        Color.parseColor("#A3E635")
                    } else {
                        Color.parseColor("#3A3F3C")
                    }
                    val left = x + i * (barW + gap)
                    canvas.drawRoundRect(
                        left, base - barH, left + barW, base,
                        2f * density, 2f * density, barPaint
                    )
                }
                x += 4 * (barW + gap) + 8f * density
                val label = when (filled) {
                    4, 3 -> "sinal forte"
                    2 -> "sinal médio"
                    else -> "sinal fraco"
                }
                canvas.drawText(label, x, midY + 4.5f * density, textPaint)
            }
        }
    }

    private fun volumeLabelText(percent: Int): String =
        "Volume só para mim: $percent%"

    private fun styleMuteButton(button: Button, muted: Boolean) {
        button.text = if (muted) {
            "🔇 Silenciado só para mim — toque para ouvir"
        } else {
            "Silenciar só para mim"
        }
        button.background = rounded(if (muted) COLOR_ACCENT else COLOR_BG, dp(12))
        button.setTextColor(if (muted) Color.BLACK else COLOR_TEXT)
    }

    private fun applyParticipantVolume(nickname: String, percent: Int) {
        val service = IntercomService.instance
        if (service != null) {
            service.setParticipantVolumePercent(nickname, percent)
        } else {
            settings.participantVolumes.setPercent(nickname, percent)
        }
        // Apelidos iguais compartilham o ajuste: reflete nas outras linhas.
        for (row in participantRows.values) {
            if (row.nickname.equals(nickname, ignoreCase = true)) {
                row.volumeSlider?.progress = percent
                row.volumeLabel?.text = volumeLabelText(percent)
            }
        }
    }

    private fun applyParticipantMutedForMe(nickname: String, muted: Boolean) {
        val service = IntercomService.instance
        if (service != null) {
            service.setParticipantMutedForMe(nickname, muted)
        } else {
            settings.participantVolumes.setMutedForMe(nickname, muted)
        }
        for (row in participantRows.values) {
            if (row.nickname.equals(nickname, ignoreCase = true)) {
                row.muteButton?.let { styleMuteButton(it, muted) }
            }
        }
    }

    // -------------------------------------------------------------- permissões

    private fun withPermissions(action: () -> Unit) {
        val needed = ArrayList<String>()
        needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingStart = action
            requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSIONS) return
        val micGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val action = pendingStart
        pendingStart = null
        if (micGranted) {
            action?.invoke()
        } else {
            Toast.makeText(
                this,
                "Sem permissão de microfone a matilha não consegue conversar.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun startServiceWith(action: String, nickname: String, manualIp: String?) {
        val intent = Intent(this, IntercomService::class.java)
            .setAction(action)
            .putExtra(IntercomService.EXTRA_NICKNAME, nickname)
            .putExtra(IntercomService.EXTRA_MANUAL_IP, manualIp)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun saveNickname(field: EditText): Boolean {
        val nickname = field.text.toString().trim()
        if (nickname.isEmpty()) {
            Toast.makeText(this, "Escreva seu nome ou apelido primeiro.", Toast.LENGTH_SHORT)
                .show()
            return false
        }
        settings.nickname = nickname.take(24)
        return true
    }

    private fun openHotspotSettings() {
        val intents = listOf(
            Intent("android.settings.TETHER_SETTINGS"),
            Intent(AndroidSettings.ACTION_WIRELESS_SETTINGS),
            Intent(AndroidSettings.ACTION_SETTINGS)
        )
        for (intent in intents) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBatteryOptimizations() {
        val intent = Intent(
            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        if (runCatching { startActivity(intent) }.isFailure) {
            runCatching {
                startActivity(
                    Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                )
            }
        }
    }

    // ------------------------------------------------------------ componentes

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun column(compact: Boolean = false): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (!compact) setPadding(dp(20), dp(24), dp(20), dp(32))
        }


    /** Logo oficial, fundo transparente, sem moldura. */
    private fun logoView(widthDp: Int): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.logo_matilha)
        adjustViewBounds = true
        contentDescription = "Logo do Matilha Intercom"
        layoutParams = LinearLayout.LayoutParams(
            dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun screenHeader(
        text: String,
        onBack: (() -> Unit)? = null
    ): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        if (onBack != null) {
            addView(Button(this@MainActivity).apply {
                this.text = "‹"
                textSize = 30f
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                setTextColor(COLOR_TEXT)
                background = null
                minWidth = dp(48)
                minHeight = dp(52)
                contentDescription = "Voltar"
                setOnClickListener { onBack() }
            })
        } else {
            addView(logoView(widthDp = 44))
        }
        addView(title(text, 24f).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(10) }
        })
    }

    /** Cartão de passos numerados, ligados como uma trilha. */
    private fun stepsCard(steps: List<String>): LinearLayout = card {
        steps.forEachIndexed { index, step ->
            val line = row().apply { gravity = Gravity.CENTER_VERTICAL }
            line.addView(TextView(this@MainActivity).apply {
                text = "${index + 1}"
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#1A1002"))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(COLOR_ACCENT)
                }
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            })
            line.addView(body(step).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(14) }
            })
            addView(line)
            if (index < steps.lastIndex) {
                addView(View(this@MainActivity).apply {
                    setBackgroundColor(COLOR_OUTLINE)
                    layoutParams = LinearLayout.LayoutParams(dp(2), dp(14)).apply {
                        marginStart = dp(16)
                    }
                })
            }
        }
    }

    /** Item de lista com ícone e seta, no padrão das maquetes. */
    private fun listRow(
        icon: String,
        text: String,
        accentIcon: Boolean = false,
        onClick: () -> Unit
    ): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = outlined(COLOR_CARD, dp(16))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6); bottomMargin = dp(6) }
        addView(TextView(this@MainActivity).apply {
            this.text = icon
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(if (accentIcon) COLOR_ACCENT else COLOR_TEXT)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_SURFACE_HIGH)
                setStroke(dp(1), COLOR_OUTLINE)
            }
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        })
        addView(TextView(this@MainActivity).apply {
            this.text = text
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(14) }
        })
        addView(TextView(this@MainActivity).apply {
            this.text = "›"
            textSize = 26f
            setTextColor(COLOR_MUTED)
        })
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    /** Etiqueta de estado (chip) com ponto colorido. */
    private fun chip(text: String, dotColor: Int = COLOR_LIME): TextView =
        TextView(this).apply {
            this.text = "●  $text"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = outlined(COLOR_SURFACE_HIGH, dp(20))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4); bottomMargin = dp(4); marginEnd = dp(8) }
            tag = dotColor
        }

    private fun outlined(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(color)
            setStroke(dp(1), COLOR_OUTLINE)
        }

    /** Botão grande com título e explicação dentro, alinhado à esquerda. */
    private fun actionButton(
        title: String,
        subtitle: String,
        accent: Boolean,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        val full = "$title\n$subtitle"
        text = SpannableString(full).apply {
            setSpan(
                RelativeSizeSpan(0.68f), title.length + 1, full.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            setSpan(
                ForegroundColorSpan(
                    if (accent) Color.parseColor("#5A3403") else COLOR_MUTED
                ),
                title.length + 1, full.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        textSize = 21f
        typeface = Typeface.DEFAULT_BOLD
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(16))
        setLineSpacing(0f, 1.15f)
        setTextColor(if (accent) Color.parseColor("#1A1002") else COLOR_TEXT)
        background = if (accent) {
            rounded(COLOR_ACCENT, dp(18))
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(COLOR_CARD)
                setStroke(dp(1), COLOR_LIME)
            }
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        }
        setOnClickListener { onClick() }
    }

    private fun footerButton(text: String, accent: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minHeight = dp(52)
            setTextColor(if (accent) COLOR_ACCENT else COLOR_TEXT)
            background = null
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
            setOnClickListener { onClick() }
        }

    private fun row(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun card(build: LinearLayout.() -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = outlined(COLOR_CARD, dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            build()
        }

    private fun title(text: String, size: Float): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(COLOR_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(6), 0, dp(4))
    }

    private fun subtitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 18f
        setTextColor(COLOR_LIME)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(2), 0, dp(8))
    }

    private fun label(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(COLOR_TEXT)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(16), 0, dp(6))
    }

    private fun body(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(COLOR_TEXT)
        setLineSpacing(0f, 1.25f)
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun small(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(COLOR_MUTED)
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun textField(hint: String, initial: String): EditText = EditText(this).apply {
        this.hint = hint
        setText(initial)
        textSize = 18f
        setTextColor(COLOR_TEXT)
        setHintTextColor(COLOR_MUTED)
        background = outlined(COLOR_SURFACE_HIGH, dp(14))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    private fun bigButton(text: String, accent: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            gravity = Gravity.CENTER
            minHeight = dp(64)
            setTextColor(if (accent) Color.BLACK else COLOR_TEXT)
            background = if (accent) rounded(COLOR_ACCENT, dp(14)) else outlined(COLOR_CARD, dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            }
            setOnClickListener { onClick() }
        }

    private fun smallButton(text: String, accent: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            minHeight = dp(52)
            setTextColor(if (accent) Color.BLACK else COLOR_TEXT)
            background = if (accent) rounded(COLOR_ACCENT, dp(12)) else outlined(COLOR_CARD, dp(12))
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginEnd = dp(8) }
            setOnClickListener { onClick() }
        }

    private fun modeButton(text: String, mode: TalkMode): Button {
        val button = smallButton(text, accent = false) {
            settings.talkMode = mode
            IntercomService.instance?.setTalkMode(mode)
            updateSessionDynamic(SessionBus.snapshot)
        }
        modeButtons[mode] = button
        return button
    }

    private fun musicButton(text: String, option: MusicOption): Button {
        val button = smallButton(text, accent = false) {
            settings.musicOption = option
            IntercomService.instance?.setMusicOption(option)
            updateSessionDynamic(SessionBus.snapshot)
        }
        musicButtons[option] = button
        return button
    }

    private fun styleToggle(button: Button, selected: Boolean) {
        button.background = if (selected) rounded(COLOR_ACCENT, dp(12))
            else outlined(COLOR_SURFACE_HIGH, dp(12))
        button.setTextColor(if (selected) Color.BLACK else COLOR_TEXT)
    }

    private fun styleSeekBar(seekBar: SeekBar) {
        seekBar.progressTintList = ColorStateList.valueOf(COLOR_ACCENT)
        seekBar.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        seekBar.progressBackgroundTintList =
            ColorStateList.valueOf(COLOR_OUTLINE)
    }

    private fun slider(initial: Int, onChange: (Int) -> Unit): SeekBar =
        SeekBar(this).apply {
            styleSeekBar(this)
            max = 100
            progress = initial
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChange(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(color)
        }

    private companion object {
        const val REQUEST_PERMISSIONS = 1001
        val COLOR_BG: Int = Color.parseColor("#0A0B0B")
        val COLOR_CARD: Int = Color.parseColor("#151716")
        val COLOR_TEXT: Int = Color.parseColor("#F2F4F3")
        val COLOR_MUTED: Int = Color.parseColor("#A7B0AA")
        val COLOR_ACCENT: Int = Color.parseColor("#FF7A1A")
        val COLOR_LIME: Int = Color.parseColor("#A3E635")
        val COLOR_SURFACE_HIGH: Int = Color.parseColor("#1E2120")
        val COLOR_OUTLINE: Int = Color.parseColor("#2A2E2C")
        val COLOR_DANGER: Int = Color.parseColor("#F0524F")
        val COLOR_WARN: Int = Color.parseColor("#F5B041")

        val HELP_TEXT = """
            COMO FUNCIONA

            Um celular é o alfa da matilha: ele liga o hotspot Wi-Fi e os
            outros (os lobos) entram nessa rede. A voz anda só entre os
            celulares, sem internet, sem chip e sem conta. Sem limite de
            pessoas no aplicativo: entra quantos o hotspot do alfa
            aguentar. Quem fala nunca ouve a própria voz de volta.

            QUEM FALA É O LÍDER QUEM DECIDE

            Na tela da conversa, o alfa pode bloquear o microfone de
            qualquer lobo: a pessoa continua na matilha só escutando.
            Dá para deixar só algumas pessoas falando, bloquear todo
            mundo com "Só eu falo" ou liberar todos de uma vez.

            LÍDER: LIGANDO O HOTSPOT

            1. Configurações → Conexões → Roteador Wi-Fi (Samsung) ou
               Ponto de acesso móvel (outras marcas).
            2. Defina nome e senha fixos para a rede.
            3. Banda de 2,4 GHz: alcança mais longe que 5 GHz.
            4. Desligue o desligamento automático do hotspot.
            5. Ligue o hotspot. Se o aparelho pedir dados móveis ligados,
               ligue: o aplicativo não usa internet.
            6. Abra o Matilha Intercom, toque em "Sou o alfa da matilha"
               e depois em "Abrir a matilha". Aceite os lobos pelo apelido.

            LOBO: ENTRANDO

            1. Entre no Wi-Fi do hotspot do alfa uma vez; o Android lembra
               a rede e reconecta sozinho depois.
            2. Se aparecer "sem internet", escolha manter conectado.
            3. Desligue "alternar para dados móveis" / "Wi-Fi adaptável".
            4. Toque em "Sou um lobo" e aguarde o alfa aceitar você.
               Depois de aceito uma vez, se você cair do alcance e voltar,
               entra de novo sozinho, sem nova aprovação.

            ALCANCE E BATERIA

            O alcance é o do Wi-Fi de um celular: algumas dezenas de metros,
            menos com obstáculos, corpo e celular no bolso. Quem ficar longe
            desconecta e volta sozinho quando se aproximar. O alfa anda
            melhor no meio do grupo, e o celular dele é o que mais gasta
            bateria: saia com ela cheia.

            FONE BLUETOOTH E MÚSICA

            Funciona com intercomunicador/fone Bluetooth do capacete e com
            fone com fio. Ao conectar o fone, a conversa passa para ele
            sozinha (microfone e alto-falante), mesmo com a matilha já
            aberta. Na tela da conversa, a linha "Áudio:" mostra o fone em
            uso. Se o fone não entrar, abra as configurações de Bluetooth
            do celular, toque no intercomunicador e confirme que a opção
            de chamadas está ligada, não só a de mídia/áudio.

            Com o microfone do fone em uso, o Bluetooth entra em modo de
            ligação (HFP) e a música cai para qualidade de telefone, mono.
            Isso é limitação do Bluetooth, não defeito do aplicativo.

            Com dois fones conectados no mesmo celular, os dois podem
            escutar (compartilhamento de áudio), mas só UM microfone fala
            pelo grupo: o do fone escolhido pelo Android. Para a garupa
            falar também, ela entra com o celular dela na matilha.

            GRAVAÇÃO (SÓ O LÍDER)

            Só o alfa pode gravar a conversa, pelo botão na tela dele.
            Ao gravar, todos veem "GRAVANDO" e ouvem um bipe; quem entrar
            durante a gravação também fica sabendo. A gravação fica só no
            celular do alfa, nada vai para servidor. Combine com o grupo
            antes de gravar e confira a legislação local. Desinstalar o
            aplicativo apaga as gravações.

            VOLUME DE CADA PESSOA

            Na lista de quem está na matilha, cada pessoa tem um controle
            de volume só seu, de 0% a 200%, e um botão "Silenciar só para
            mim". Isso vale só no seu celular: não muda o que os outros
            ouvem, e o ajuste fica guardado pelo apelido, então volta
            quando a pessoa reconectar. Toque longo no controle volta
            para 100%.

            Dois avisos honestos: aumentar o volume de um microfone muito
            baixo também aumenta o ruído dele; e microfone estourado
            (distorcido na origem) não se corrige baixando o volume — o
            som fica menor, mas a distorção continua.

            PRIVACIDADE

            Não há conta nem servidor. A conversa só é gravada se o alfa
            iniciar a gravação, e todos são avisados; a gravação fica só no
            celular do alfa. A senha do hotspot e
            a aprovação do alfa são a barreira de entrada. A conversa não é
            criptografada nesta versão: quem estiver na rede do hotspot e
            for aceito pelo alfa participa.
        """.trimIndent()
    }
}
