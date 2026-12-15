// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

package app.matilha.intercom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import app.matilha.intercom.data.MusicOption
import app.matilha.intercom.data.Role
import app.matilha.intercom.data.Settings
import app.matilha.intercom.data.TalkMode

/**
 * Tela única do Matilha Intercom, com botões grandes para usar com luva
 * ou celular no suporte: escolher o papel, entrar, conversar e sair.
 */
class MainActivity : Activity() {

    private enum class Screen { HOME, LEADER_SETUP, WOLF_SETUP, SESSION, HELP }

    private lateinit var settings: Settings
    private var screen: Screen = Screen.HOME
    private var helpReturn: Screen = Screen.HOME
    private var pendingStart: (() -> Unit)? = null
    private var awaitingSessionStart = false

    // Partes dinâmicas da tela de sessão.
    private var statusText: TextView? = null
    private var deviceText: TextView? = null
    private var selfSpeakingText: TextView? = null
    private var pendingContainer: LinearLayout? = null
    private var participantsContainer: LinearLayout? = null
    private var modeButtons = HashMap<TalkMode, Button>()
    private var musicButtons = HashMap<MusicOption, Button>()
    private var pushToTalkButton: Button? = null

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

        val content = when (newScreen) {
            Screen.HOME -> buildHome()
            Screen.LEADER_SETUP -> buildLeaderSetup()
            Screen.WOLF_SETUP -> buildWolfSetup()
            Screen.SESSION -> buildSession()
            Screen.HELP -> buildHelp()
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
        if (newScreen == Screen.SESSION) updateSessionDynamic(SessionBus.snapshot)
    }

    private fun buildHome(): LinearLayout {
        val root = column()
        root.addView(title("🐺 Matilha Intercom", 34f))
        root.addView(subtitle("Ninguém fica pra trás."))
        root.addView(
            body(
                "Intercomunicador de voz em grupo para até 6 pessoas, pelo Wi-Fi " +
                    "do hotspot de um celular. Sem internet, sem chip, sem conta."
            )
        )

        root.addView(label("Seu nome ou apelido"))
        val nicknameField = textField("Ex.: Albert", settings.nickname)
        root.addView(nicknameField)

        root.addView(bigButton("Sou o líder da matilha", accent = true) {
            if (saveNickname(nicknameField)) showScreen(Screen.LEADER_SETUP)
        })
        root.addView(
            body(
                "O líder liga o hotspot do celular dele e aceita quem entra. " +
                    "É o celular principal do grupo."
            )
        )
        root.addView(bigButton("Sou um lobo", accent = false) {
            if (saveNickname(nicknameField)) showScreen(Screen.WOLF_SETUP)
        })
        root.addView(
            body("O lobo entra no Wi-Fi do líder e aguarda ser aceito na matilha.")
        )
        root.addView(bigButton("Ajuda", accent = false) {
            helpReturn = Screen.HOME
            showScreen(Screen.HELP)
        })
        root.addView(
            small(
                "Projeto open source. Nada é gravado, nada sai do grupo: " +
                    "a voz anda só entre os celulares da matilha."
            )
        )
        return root
    }

    private fun buildLeaderSetup(): LinearLayout {
        val root = column()
        root.addView(title("Líder da matilha", 28f))
        root.addView(
            body(
                "Antes de abrir a matilha, ligue o hotspot do seu celular:\n\n" +
                    "1. Abra as configurações de roteador Wi-Fi / ponto de acesso.\n" +
                    "2. Defina um nome e uma senha fixos para a rede.\n" +
                    "3. Escolha a banda de 2,4 GHz (alcança mais longe que 5 GHz).\n" +
                    "4. Desligue o desligamento automático do hotspot.\n" +
                    "5. Ligue o hotspot e volte aqui.\n\n" +
                    "Os lobos entram nessa rede Wi-Fi e pedem para participar. " +
                    "Você vê o apelido de cada um e aceita quem quiser."
            )
        )
        root.addView(bigButton("Abrir configurações do hotspot", accent = false) {
            openHotspotSettings()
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
        root.addView(bigButton("Voltar", accent = false) { showScreen(Screen.HOME) })
        return root
    }

    private fun buildWolfSetup(): LinearLayout {
        val root = column()
        root.addView(title("Entrar como lobo", 28f))
        root.addView(
            body(
                "1. Entre no Wi-Fi do hotspot do líder (peça o nome e a senha a ele).\n" +
                    "2. Se o Android avisar que a rede está sem internet, escolha " +
                    "manter conectado.\n" +
                    "3. Desligue \"alternar para dados móveis\" / \"Wi-Fi adaptável\" " +
                    "nas configurações de Wi-Fi, se o seu celular tiver isso.\n" +
                    "4. Toque em \"Entrar na matilha\" e aguarde o líder aceitar você."
            )
        )
        root.addView(bigButton("Abrir configurações de Wi-Fi", accent = false) {
            runCatching { startActivity(Intent(AndroidSettings.ACTION_WIFI_SETTINGS)) }
        })
        root.addView(label("IP do líder (só se a busca automática falhar)"))
        val ipField = textField("Ex.: 192.168.43.1", settings.manualLeaderIp).apply {
            inputType = InputType.TYPE_CLASS_TEXT
        }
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
        root.addView(bigButton("Voltar", accent = false) { showScreen(Screen.HOME) })
        return root
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildSession(): LinearLayout {
        val snapshot = SessionBus.snapshot
        val root = column()
        root.addView(
            title(
                if (snapshot.role == Role.LEADER) "🐺 Matilha aberta" else "🐺 Na matilha",
                28f
            )
        )
        statusText = subtitle("")
        root.addView(statusText)
        deviceText = small("")
        root.addView(deviceText)
        selfSpeakingText = subtitle("")
        root.addView(selfSpeakingText)

        if (snapshot.role == Role.LEADER) {
            root.addView(label("Lobos aguardando sua aprovação"))
            pendingContainer = column(compact = true)
            root.addView(pendingContainer)
        }

        root.addView(label("Quem está na matilha"))
        participantsContainer = column(compact = true)
        root.addView(participantsContainer)

        root.addView(label("Modo de conversa"))
        val modeRow = row()
        modeRow.addView(modeButton("Aberto", TalkMode.OPEN))
        modeRow.addView(modeButton("Apertar p/ falar", TalkMode.PUSH_TO_TALK))
        modeRow.addView(modeButton("Pausado", TalkMode.PAUSED))
        root.addView(modeRow)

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
        root.addView(ptt)

        root.addView(label("Sensibilidade do microfone (modo Aberto)"))
        root.addView(slider(settings.sensitivity) { value ->
            settings.sensitivity = value
            IntercomService.instance?.setSensitivity(value)
        })
        root.addView(label("Volume da voz do grupo"))
        root.addView(slider(settings.volume) { value ->
            settings.volume = value
            IntercomService.instance?.setVolume(value)
        })

        root.addView(label("Quando alguém falar, a música deve…"))
        val musicRow = row()
        musicRow.addView(musicButton("Nada", MusicOption.NOTHING))
        musicRow.addView(musicButton("Reduzir", MusicOption.DUCK))
        musicRow.addView(musicButton("Pausar", MusicOption.PAUSE))
        root.addView(musicRow)

        if (!isIgnoringBatteryOptimizations()) {
            root.addView(
                body(
                    "Para a conversa não cair com a tela apagada, permita que o " +
                        "Matilha Intercom ignore a otimização de bateria."
                )
            )
            root.addView(bigButton("Permitir (bateria)", accent = false) {
                requestIgnoreBatteryOptimizations()
            })
        }

        root.addView(bigButton("Ajuda", accent = false) {
            helpReturn = Screen.SESSION
            showScreen(Screen.HELP)
        })
        root.addView(bigButton("Sair da matilha", accent = false) {
            IntercomService.instance?.let {
                startService(
                    Intent(this, IntercomService::class.java)
                        .setAction(IntercomService.ACTION_STOP)
                )
            } ?: showScreen(Screen.HOME)
        })
        return root
    }

    private fun buildHelp(): LinearLayout {
        val root = column()
        root.addView(title("Ajuda", 28f))
        root.addView(body(HELP_TEXT))
        root.addView(bigButton("Voltar", accent = true) { showScreen(helpReturn) })
        return root
    }

    // ------------------------------------------------------- sessão dinâmica

    private fun updateSessionDynamic(snapshot: SessionSnapshot) {
        if (!snapshot.active) return
        statusText?.text = snapshot.statusMessage ?: when (snapshot.phase) {
            SessionPhase.LEADER_OPEN ->
                "Matilha aberta. Aceite os lobos que pedirem para entrar."
            SessionPhase.SEARCHING ->
                "Procurando o líder… confira se você está no Wi-Fi do hotspot dele."
            SessionPhase.WAITING -> "Aguardando o líder aceitar você…"
            SessionPhase.CONNECTED -> "Conectado. Pode conversar!"
            SessionPhase.REJECTED -> "Você está fora da matilha."
            SessionPhase.IDLE -> ""
        }
        deviceText?.text = "Áudio: ${snapshot.audioDeviceName}"
        selfSpeakingText?.text = when {
            snapshot.talkMode == TalkMode.PAUSED -> "⏸ Pausado: você não fala nem escuta."
            snapshot.selfSpeaking -> "🎙 Você está falando"
            else -> ""
        }
        selfSpeakingText?.setTextColor(
            if (snapshot.selfSpeaking) COLOR_LIME else COLOR_MUTED
        )

        pendingContainer?.let { container ->
            container.removeAllViews()
            if (snapshot.pending.isEmpty()) {
                container.addView(small("Ninguém aguardando agora."))
            }
            for (pending in snapshot.pending) {
                container.addView(card {
                    addView(body("🐺 ${pending.nickname} quer entrar"))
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
            container.removeAllViews()
            if (snapshot.participants.isEmpty()) {
                container.addView(small("Ainda ninguém por aqui."))
            }
            for (participant in snapshot.participants) {
                container.addView(card {
                    val tags = buildString {
                        if (participant.isLeader) append(" 👑 líder")
                        if (participant.isSelf) append(" (você)")
                        if (!participant.connected) append(" — fora do alcance")
                    }
                    val speakingMark = if (participant.speaking) "🎙 " else ""
                    addView(body("$speakingMark${participant.nickname}$tags"))
                    if (snapshot.role == Role.LEADER && !participant.isSelf) {
                        addView(smallButton("Remover", accent = false) {
                            IntercomService.instance?.removeParticipant(participant.id)
                        })
                    }
                })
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
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(COLOR_CARD, dp(14))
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
        background = rounded(COLOR_CARD, dp(12))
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
            background = rounded(if (accent) COLOR_ACCENT else COLOR_CARD, dp(16))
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
            background = rounded(if (accent) COLOR_ACCENT else COLOR_BG, dp(12))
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
        button.background = rounded(if (selected) COLOR_ACCENT else COLOR_CARD, dp(12))
        button.setTextColor(if (selected) Color.BLACK else COLOR_TEXT)
    }

    private fun slider(initial: Int, onChange: (Int) -> Unit): SeekBar =
        SeekBar(this).apply {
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
        val COLOR_BG: Int = Color.parseColor("#0B0F0C")
        val COLOR_CARD: Int = Color.parseColor("#1A261E")
        val COLOR_TEXT: Int = Color.parseColor("#F2F5F0")
        val COLOR_MUTED: Int = Color.parseColor("#A9B8AC")
        val COLOR_ACCENT: Int = Color.parseColor("#FF8A00")
        val COLOR_LIME: Int = Color.parseColor("#B6F09C")

        val HELP_TEXT = """
            COMO FUNCIONA

            Um celular é o líder da matilha: ele liga o hotspot Wi-Fi e os
            outros (os lobos) entram nessa rede. A voz anda só entre os
            celulares, sem internet, sem chip e sem conta. Até 6 pessoas,
            contando o líder. Quem fala nunca ouve a própria voz de volta.

            LÍDER: LIGANDO O HOTSPOT

            1. Configurações → Conexões → Roteador Wi-Fi (Samsung) ou
               Ponto de acesso móvel (outras marcas).
            2. Defina nome e senha fixos para a rede.
            3. Banda de 2,4 GHz: alcança mais longe que 5 GHz.
            4. Desligue o desligamento automático do hotspot.
            5. Ligue o hotspot. Se o aparelho pedir dados móveis ligados,
               ligue: o aplicativo não usa internet.
            6. Abra o Matilha Intercom, toque em "Sou o líder da matilha"
               e depois em "Abrir a matilha". Aceite os lobos pelo apelido.

            LOBO: ENTRANDO

            1. Entre no Wi-Fi do hotspot do líder uma vez; o Android lembra
               a rede e reconecta sozinho depois.
            2. Se aparecer "sem internet", escolha manter conectado.
            3. Desligue "alternar para dados móveis" / "Wi-Fi adaptável".
            4. Toque em "Sou um lobo" e aguarde o líder aceitar você.
               Depois de aceito uma vez, se você cair do alcance e voltar,
               entra de novo sozinho, sem nova aprovação.

            ALCANCE E BATERIA

            O alcance é o do Wi-Fi de um celular: algumas dezenas de metros,
            menos com obstáculos, corpo e celular no bolso. Quem ficar longe
            desconecta e volta sozinho quando se aproximar. O líder anda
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

            PRIVACIDADE

            Nada é gravado, não há conta nem servidor. A senha do hotspot e
            a aprovação do líder são a barreira de entrada. A conversa não é
            criptografada nesta versão: quem estiver na rede do hotspot e
            for aceito pelo líder participa.
        """.trimIndent()
    }
}
