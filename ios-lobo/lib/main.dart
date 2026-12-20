// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Lobo iPhone (Flutter): somente lobo, sem alfa e sem hotspot.
// Compatível com o alfa Android v3.0.3 (limite de 6) e v3.5.3
// (sem limite). Visual no mesmo padrão do aplicativo Android v3:
// fundo escuro, lobo geométrico, laranja só para ação e verde-lima
// para quem está falando.

import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'audio_engine.dart';
import 'client_session.dart';
import 'native_bridge.dart';
import 'protocol.dart';

const _bg = Color(0xFF0C100D);
const _surface = Color(0xFF161C17);
const _surface2 = Color(0xFF1E2620);
const _text = Color(0xFFF2F4F0);
const _muted = Color(0xFFA7B3A8);
const _orange = Color(0xFFFF7A1A);
const _lime = Color(0xFFB6F09C);
const _limeStrong = Color(0xFF8FE388);
const _danger = Color(0xFFFF5A4E);

void main() => runApp(const MatilhaLoboApp());

class MatilhaLoboApp extends StatelessWidget {
  const MatilhaLoboApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Matilha Intercom — Lobo',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        brightness: Brightness.dark,
        scaffoldBackgroundColor: _bg,
        colorScheme: const ColorScheme.dark(
          primary: _orange,
          secondary: _limeStrong,
          surface: _surface,
        ),
        fontFamily: 'Roboto',
        useMaterial3: true,
      ),
      home: const WolfHome(),
    );
  }
}

/// Logo do lobo geométrico desenhada em código (sem imagem, sem emoji).
class WolfLogo extends StatelessWidget {
  const WolfLogo({super.key, this.size = 120});
  final double size;

  @override
  Widget build(BuildContext context) {
    return CustomPaint(size: Size(size, size), painter: _WolfPainter());
  }
}

class _WolfPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width;
    final h = size.height;
    Offset p(double x, double y) => Offset(x * w, y * h);

    void poly(List<Offset> points, Color color) {
      final path = Path()..moveTo(points.first.dx, points.first.dy);
      for (final point in points.skip(1)) {
        path.lineTo(point.dx, point.dy);
      }
      path.close();
      canvas.drawPath(path, Paint()..color = color);
    }

    const dark = Color(0xFF2A332B);
    const mid = Color(0xFF46524A);
    const light = Color(0xFFD8DED4);

    // Orelhas
    poly([p(0.18, 0.38), p(0.24, 0.06), p(0.42, 0.28)], dark);
    poly([p(0.82, 0.38), p(0.76, 0.06), p(0.58, 0.28)], dark);
    poly([p(0.25, 0.32), p(0.28, 0.16), p(0.38, 0.28)], _orange);
    poly([p(0.75, 0.32), p(0.72, 0.16), p(0.62, 0.28)], _orange);
    // Cabeça
    poly([
      p(0.16, 0.36),
      p(0.50, 0.20),
      p(0.84, 0.36),
      p(0.74, 0.66),
      p(0.50, 0.96),
      p(0.26, 0.66),
    ], mid);
    // Laterais claras do focinho
    poly([p(0.26, 0.66), p(0.50, 0.52), p(0.50, 0.96)], light);
    poly([
      p(0.74, 0.66),
      p(0.50, 0.52),
      p(0.50, 0.96),
    ], const Color(0xFFB9C2B6));
    // Testa
    poly([p(0.34, 0.34), p(0.50, 0.26), p(0.66, 0.34), p(0.50, 0.52)], dark);
    // Olhos verde-lima
    poly([
      p(0.30, 0.46),
      p(0.42, 0.43),
      p(0.40, 0.50),
      p(0.32, 0.51),
    ], _limeStrong);
    poly([
      p(0.70, 0.46),
      p(0.58, 0.43),
      p(0.60, 0.50),
      p(0.68, 0.51),
    ], _limeStrong);
    // Nariz
    poly([
      p(0.43, 0.78),
      p(0.57, 0.78),
      p(0.50, 0.90),
    ], const Color(0xFF141814));
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

/// Pilha de bateria desenhada (sem emoji), verde/âmbar/vermelha.
class BatteryIcon extends StatelessWidget {
  const BatteryIcon({super.key, required this.percent});
  final int percent;

  @override
  Widget build(BuildContext context) {
    if (percent < 0) {
      return const Text('—', style: TextStyle(color: _muted, fontSize: 12));
    }
    final color = percent > 40
        ? _limeStrong
        : (percent > 15 ? const Color(0xFFFFC24B) : _danger);
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        CustomPaint(
          size: const Size(22, 11),
          painter: _BatteryPainter(percent / 100, color),
        ),
        const SizedBox(width: 4),
        Text('$percent%', style: const TextStyle(color: _muted, fontSize: 12)),
      ],
    );
  }
}

class _BatteryPainter extends CustomPainter {
  _BatteryPainter(this.level, this.color);
  final double level;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final border = Paint()
      ..color = _muted
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.2;
    final body = RRect.fromRectAndRadius(
      Rect.fromLTWH(0.5, 0.5, size.width - 4, size.height - 1),
      const Radius.circular(2.5),
    );
    canvas.drawRRect(body, border);
    canvas.drawRect(
      Rect.fromLTWH(size.width - 2.5, size.height * 0.3, 2, size.height * 0.4),
      Paint()..color = _muted,
    );
    final fillWidth = (size.width - 7) * level.clamp(0, 1);
    if (fillWidth > 0) {
      canvas.drawRRect(
        RRect.fromRectAndRadius(
          Rect.fromLTWH(2, 2, fillWidth, size.height - 4),
          const Radius.circular(1.5),
        ),
        Paint()..color = color,
      );
    }
  }

  @override
  bool shouldRepaint(covariant _BatteryPainter old) =>
      old.level != level || old.color != color;
}

/// Barrinhas de sinal desenhadas a partir do dBm (0 = desconhecido).
class SignalIcon extends StatelessWidget {
  const SignalIcon({super.key, required this.dbm});
  final int dbm;

  @override
  Widget build(BuildContext context) {
    final bars = dbm == 0
        ? 0
        : dbm >= -55
        ? 4
        : dbm >= -65
        ? 3
        : dbm >= -75
        ? 2
        : 1;
    return CustomPaint(size: const Size(18, 12), painter: _SignalPainter(bars));
  }
}

class _SignalPainter extends CustomPainter {
  _SignalPainter(this.bars);
  final int bars;

  @override
  void paint(Canvas canvas, Size size) {
    for (var i = 0; i < 4; i++) {
      final height = size.height * (0.3 + i * 0.23);
      final rect = Rect.fromLTWH(
        i * (size.width / 4),
        size.height - height,
        size.width / 4 - 2,
        height,
      );
      canvas.drawRRect(
        RRect.fromRectAndRadius(rect, const Radius.circular(1)),
        Paint()..color = i < bars ? _limeStrong : const Color(0xFF39423B),
      );
    }
  }

  @override
  bool shouldRepaint(covariant _SignalPainter old) => old.bars != bars;
}

class WolfHome extends StatefulWidget {
  const WolfHome({super.key});

  @override
  State<WolfHome> createState() => _WolfHomeState();
}

class _WolfHomeState extends State<WolfHome> {
  WolfSettings? _settings;
  final _nicknameController = TextEditingController();
  final _manualIpController = TextEditingController();
  bool _showAdvanced = false;
  String? _homeMessage;

  // Sessão
  ClientSession? _session;
  AudioEngine? _audio;
  ClientPhase? _phase;
  String? _phaseMessage;
  List<RosterEntry> _roster = const [];
  int _selfId = -1;
  bool _recording = false;
  bool _selfSpeaking = false;
  final Map<int, int> _speakingLevel = {};
  final Map<int, Timer> _speakingTimers = {};
  int _tab = 0;
  bool _entering = false;

  @override
  void initState() {
    super.initState();
    WolfSettings.load().then((settings) {
      if (!mounted) return;
      setState(() {
        _settings = settings;
        _nicknameController.text = settings.nickname;
        _manualIpController.text = settings.manualLeaderIp;
      });
    });
  }

  @override
  void dispose() {
    _session?.stop();
    _audio?.stop();
    for (final timer in _speakingTimers.values) {
      timer.cancel();
    }
    _nicknameController.dispose();
    _manualIpController.dispose();
    super.dispose();
  }

  bool get _inSession => _session != null;

  RosterEntry? get _selfEntry {
    for (final entry in _roster) {
      if (entry.id == _selfId) return entry;
    }
    return null;
  }

  Future<void> _enter() async {
    final settings = _settings;
    if (settings == null || _entering) return;
    setState(() {
      _entering = true;
      _homeMessage = null;
    });
    settings.nickname = Protocol.sanitizeNickname(_nicknameController.text);
    _nicknameController.text = settings.nickname;
    settings.manualLeaderIp = _manualIpController.text.trim();
    await settings.save();

    final micOk = await NativeBridge.requestMicrophone();
    if (!micOk && mounted) {
      setState(
        () => _homeMessage =
            'Sem permissão de microfone você só escuta. '
            'Libere o microfone nos Ajustes do aparelho para falar.',
      );
    }

    final audio = AudioEngine(
      onEncodedFrame: (encoded) => _session?.sendAudio(encoded),
      onSelfSpeaking: (speaking) {
        if (mounted) setState(() => _selfSpeaking = speaking);
      },
      onRemoteAudioActive: _markSpeaking,
    );
    audio.talkMode = settings.talkMode;
    audio.volumePercent = settings.volume;
    audio.sensitivity = settings.sensitivity;
    _audio = audio;
    await audio.start(settings.musicOption.name);

    final session = ClientSession(
      nickname: settings.nickname,
      deviceToken: settings.deviceToken,
      manualLeaderIp: settings.manualLeaderIp,
      onPhaseChanged: (phase, message) {
        if (!mounted) return;
        setState(() {
          _phase = phase;
          _phaseMessage = message;
          if (phase == ClientPhase.searching) {
            _roster = const [];
            _selfId = -1;
            _recording = false;
          }
        });
      },
      onRosterChanged: (roster, selfId) {
        if (!mounted) return;
        setState(() {
          _roster = roster;
          _selfId = selfId;
        });
        _applyGains();
      },
      onRemoteAudio: (senderId, sequence, encoded) =>
          _audio?.playRemoteFrame(senderId, sequence, encoded),
      onRecordingChanged: (recording) {
        if (mounted) setState(() => _recording = recording);
      },
      statusProvider: () async {
        final battery = await NativeBridge.batteryPercent();
        return (battery, 0); // iOS não expõe o sinal Wi-Fi em dBm
      },
      gatewayProvider: NativeBridge.gatewayAddress,
    );
    _session = session;
    setState(() {
      _phase = ClientPhase.searching;
      _phaseMessage = null;
      _tab = 0;
      _entering = false;
    });
    await session.start();
  }

  void _markSpeaking(int senderId, int level) {
    if (!mounted) return;
    setState(() => _speakingLevel[senderId] = level);
    _speakingTimers[senderId]?.cancel();
    _speakingTimers[senderId] = Timer(const Duration(milliseconds: 350), () {
      if (mounted) setState(() => _speakingLevel.remove(senderId));
    });
  }

  void _applyGains() {
    final settings = _settings;
    final audio = _audio;
    if (settings == null || audio == null) return;
    for (final entry in _roster) {
      final gain = settings.participantGainByNickname[entry.nickname] ?? 100;
      audio.setSenderGainPercent(entry.id, gain);
    }
  }

  Future<void> _leave() async {
    await _session?.stop();
    await _audio?.stop();
    if (!mounted) return;
    setState(() {
      _session = null;
      _audio = null;
      _phase = null;
      _phaseMessage = null;
      _roster = const [];
      _selfId = -1;
      _recording = false;
      _selfSpeaking = false;
      _speakingLevel.clear();
    });
  }

  Future<void> _retry() async {
    await _leave();
    await _enter();
  }

  @override
  Widget build(BuildContext context) {
    if (_settings == null) {
      return const Scaffold(
        body: Center(child: CircularProgressIndicator(color: _orange)),
      );
    }
    return _inSession ? _buildSession() : _buildHome();
  }

  // ------------------------------------------------------------ tela inicial
  Widget _buildHome() {
    return Scaffold(
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(24, 32, 24, 24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const Center(child: WolfLogo(size: 132)),
              const SizedBox(height: 16),
              const Text(
                'Matilha Intercom',
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 30,
                  fontWeight: FontWeight.w800,
                  color: _text,
                ),
              ),
              const SizedBox(height: 4),
              const Text(
                'Lobo iPhone — ninguém fica pra trás.',
                textAlign: TextAlign.center,
                style: TextStyle(color: _muted, fontSize: 15),
              ),
              const SizedBox(height: 28),
              _stepCard(),
              const SizedBox(height: 20),
              const Text(
                'Seu apelido na matilha',
                style: TextStyle(color: _muted, fontSize: 13),
              ),
              const SizedBox(height: 6),
              TextField(
                controller: _nicknameController,
                maxLength: Protocol.maxNicknameLength,
                textInputAction: TextInputAction.done,
                decoration: _inputDecoration('Ex.: Pedro'),
              ),
              if (_homeMessage != null) ...[
                const SizedBox(height: 8),
                Text(
                  _homeMessage!,
                  style: const TextStyle(color: Color(0xFFFFC24B)),
                ),
              ],
              const SizedBox(height: 16),
              FilledButton(
                onPressed: _entering ? null : _enter,
                style: FilledButton.styleFrom(
                  backgroundColor: _orange,
                  foregroundColor: const Color(0xFF1A1005),
                  padding: const EdgeInsets.symmetric(vertical: 16),
                  textStyle: const TextStyle(
                    fontSize: 17,
                    fontWeight: FontWeight.w700,
                  ),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(14),
                  ),
                ),
                child: Text(_entering ? 'Entrando…' : 'Sou um lobo'),
              ),
              const SizedBox(height: 8),
              TextButton(
                onPressed: () => setState(() => _showAdvanced = !_showAdvanced),
                child: Text(
                  _showAdvanced
                      ? 'Esconder opções avançadas'
                      : 'Opções avançadas',
                ),
              ),
              if (_showAdvanced) ...[
                const Text(
                  'IP do alfa (só se não encontrar sozinho)',
                  style: TextStyle(color: _muted, fontSize: 13),
                ),
                const SizedBox(height: 6),
                TextField(
                  controller: _manualIpController,
                  keyboardType: TextInputType.number,
                  decoration: _inputDecoration('Ex.: 192.168.43.1'),
                ),
              ],
              const SizedBox(height: 24),
              const Text(
                'Versão lobo para iPhone, compatível com o alfa Android '
                'v3.0.3 e v3.5.3. Sem internet, sem conta e sem servidor: '
                'a voz anda só na rede do hotspot.\n© 2026 Malthers — MIT',
                textAlign: TextAlign.center,
                style: TextStyle(color: _muted, fontSize: 12, height: 1.5),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _stepCard() {
    Widget step(int n, String text) => Padding(
      padding: const EdgeInsets.symmetric(vertical: 5),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          CircleAvatar(
            radius: 12,
            backgroundColor: _surface2,
            child: Text(
              '$n',
              style: const TextStyle(color: _lime, fontSize: 12),
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Text(
              text,
              style: const TextStyle(color: _text, height: 1.35),
            ),
          ),
        ],
      ),
    );
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: _surface,
        borderRadius: BorderRadius.circular(16),
      ),
      child: Column(
        children: [
          step(1, 'O alfa liga o hotspot Wi-Fi (2,4 GHz) no Android dele.'),
          step(2, 'Entre nesse Wi-Fi nos Ajustes do iPhone.'),
          step(
            3,
            'Volte aqui, toque em "Sou um lobo" e aguarde o alfa aceitar.',
          ),
        ],
      ),
    );
  }

  InputDecoration _inputDecoration(String hint) => InputDecoration(
    hintText: hint,
    hintStyle: const TextStyle(color: Color(0xFF6E7A6F)),
    filled: true,
    fillColor: _surface,
    counterText: '',
    border: OutlineInputBorder(
      borderRadius: BorderRadius.circular(12),
      borderSide: BorderSide.none,
    ),
  );

  // ----------------------------------------------------------------- sessão
  Widget _buildSession() {
    return Scaffold(
      appBar: AppBar(
        backgroundColor: _bg,
        elevation: 0,
        title: Row(
          children: [
            const WolfLogo(size: 34),
            const SizedBox(width: 10),
            const Text(
              'Matilha Intercom',
              style: TextStyle(fontWeight: FontWeight.w700),
            ),
            const Spacer(),
            if (_recording)
              Container(
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 4,
                ),
                decoration: BoxDecoration(
                  color: const Color(0xFF3A1712),
                  borderRadius: BorderRadius.circular(20),
                ),
                child: const Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(Icons.circle, size: 9, color: _danger),
                    SizedBox(width: 6),
                    Text(
                      'GRAVANDO',
                      style: TextStyle(
                        color: _danger,
                        fontWeight: FontWeight.w700,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
          ],
        ),
      ),
      body: SafeArea(
        child: Column(
          children: [
            _statusBanner(),
            Expanded(
              child: _tab == 0 ? _buildConversation() : _buildSettings(),
            ),
          ],
        ),
      ),
      bottomNavigationBar: NavigationBar(
        backgroundColor: _surface,
        indicatorColor: _surface2,
        selectedIndex: _tab,
        onDestinationSelected: (index) => setState(() => _tab = index),
        destinations: const [
          NavigationDestination(
            icon: Icon(Icons.forum_outlined),
            selectedIcon: Icon(Icons.forum, color: _lime),
            label: 'Conversa',
          ),
          NavigationDestination(
            icon: Icon(Icons.tune_outlined),
            selectedIcon: Icon(Icons.tune, color: _lime),
            label: 'Ajustes',
          ),
        ],
      ),
    );
  }

  Widget _statusBanner() {
    final (text, color) = switch (_phase) {
      ClientPhase.searching => (
        _phaseMessage ??
            'Procurando o alfa… confira se o iPhone está no Wi-Fi do hotspot.',
        const Color(0xFFFFC24B),
      ),
      ClientPhase.waiting => (
        'Aguardando o alfa aceitar você na matilha…',
        const Color(0xFFFFC24B),
      ),
      ClientPhase.connected => ('Na matilha. Boa conversa!', _limeStrong),
      ClientPhase.rejected => (_phaseMessage ?? 'Entrada não aceita.', _danger),
      null => ('', _muted),
    };
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.fromLTRB(16, 8, 16, 4),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: _surface,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Row(
        children: [
          Icon(Icons.circle, size: 10, color: color),
          const SizedBox(width: 10),
          Expanded(child: Text(text, style: const TextStyle(height: 1.3))),
          if (_phase == ClientPhase.rejected)
            TextButton(onPressed: _retry, child: const Text('Tentar de novo')),
        ],
      ),
    );
  }

  Widget _buildConversation() {
    final settings = _settings!;
    final selfMutedByAlfa = _selfEntry?.micMuted ?? false;
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
      children: [
        if (selfMutedByAlfa)
          _noticeCard(
            Icons.mic_off,
            'O alfa bloqueou seu microfone. Você continua escutando a matilha.',
          ),
        if (_phase == ClientPhase.connected && _roster.isEmpty)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 24),
            child: Text(
              'Carregando participantes…',
              textAlign: TextAlign.center,
              style: TextStyle(color: _muted),
            ),
          ),
        for (final entry in _roster) _participantTile(entry),
        const SizedBox(height: 20),
        const Text(
          'Modo de conversa',
          style: TextStyle(color: _muted, fontSize: 13),
        ),
        const SizedBox(height: 8),
        SegmentedButton<TalkMode>(
          segments: const [
            ButtonSegment(
              value: TalkMode.open,
              icon: Icon(Icons.record_voice_over_outlined),
              label: Text('Aberto'),
            ),
            ButtonSegment(
              value: TalkMode.pushToTalk,
              icon: Icon(Icons.touch_app_outlined),
              label: Text('Apertar'),
            ),
            ButtonSegment(
              value: TalkMode.paused,
              icon: Icon(Icons.pause_circle_outline),
              label: Text('Pausado'),
            ),
          ],
          selected: {settings.talkMode},
          onSelectionChanged: (selection) {
            setState(() => settings.talkMode = selection.first);
            _audio?.talkMode = settings.talkMode;
            settings.save();
          },
          style: SegmentedButton.styleFrom(
            backgroundColor: _surface,
            selectedBackgroundColor: _surface2,
            selectedForegroundColor: _lime,
          ),
        ),
        if (settings.talkMode == TalkMode.pushToTalk) ...[
          const SizedBox(height: 16),
          Listener(
            onPointerDown: (_) =>
                setState(() => _audio?.pushToTalkPressed = true),
            onPointerUp: (_) =>
                setState(() => _audio?.pushToTalkPressed = false),
            onPointerCancel: (_) =>
                setState(() => _audio?.pushToTalkPressed = false),
            child: Container(
              height: 96,
              decoration: BoxDecoration(
                color: (_audio?.pushToTalkPressed ?? false)
                    ? _orange
                    : _surface2,
                borderRadius: BorderRadius.circular(18),
              ),
              alignment: Alignment.center,
              child: Text(
                (_audio?.pushToTalkPressed ?? false)
                    ? 'Falando… solte para parar'
                    : 'Segure para falar',
                style: TextStyle(
                  fontSize: 17,
                  fontWeight: FontWeight.w700,
                  color: (_audio?.pushToTalkPressed ?? false)
                      ? const Color(0xFF1A1005)
                      : _text,
                ),
              ),
            ),
          ),
        ],
        if (settings.talkMode == TalkMode.paused)
          const Padding(
            padding: EdgeInsets.only(top: 12),
            child: Text(
              'Pausado: você não fala nem escuta até voltar para Aberto.',
              style: TextStyle(color: _muted),
            ),
          ),
        const SizedBox(height: 24),
        OutlinedButton.icon(
          onPressed: _leave,
          icon: const Icon(Icons.logout, color: _danger),
          label: const Text(
            'Sair da matilha',
            style: TextStyle(color: _danger),
          ),
          style: OutlinedButton.styleFrom(
            padding: const EdgeInsets.symmetric(vertical: 14),
            side: const BorderSide(color: Color(0xFF4A2A26)),
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(14),
            ),
          ),
        ),
      ],
    );
  }

  Widget _noticeCard(IconData icon, String text) {
    return Container(
      margin: const EdgeInsets.only(bottom: 12),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: const Color(0xFF2A2113),
        borderRadius: BorderRadius.circular(12),
      ),
      child: Row(
        children: [
          Icon(icon, color: const Color(0xFFFFC24B)),
          const SizedBox(width: 10),
          Expanded(child: Text(text, style: const TextStyle(height: 1.35))),
        ],
      ),
    );
  }

  Widget _participantTile(RosterEntry entry) {
    final isSelf = entry.id == _selfId;
    final speaking = isSelf
        ? _selfSpeaking
        : (_speakingLevel[entry.id] ?? 0) > 0;
    final initial = entry.nickname.isEmpty
        ? 'L'
        : entry.nickname.characters.first.toUpperCase();
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
      decoration: BoxDecoration(
        color: _surface,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: speaking ? _limeStrong : Colors.transparent,
          width: 1.6,
        ),
      ),
      child: Row(
        children: [
          Container(
            width: 46,
            height: 46,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: _surface2,
              border: Border.all(
                color: speaking ? _limeStrong : const Color(0xFF39423B),
                width: speaking ? 3 : 1.4,
              ),
            ),
            alignment: Alignment.center,
            child: Text(
              initial,
              style: const TextStyle(fontSize: 19, fontWeight: FontWeight.w700),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Flexible(
                      child: Text(
                        isSelf ? '${entry.nickname} (você)' : entry.nickname,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                    if (entry.id == 0) ...[
                      const SizedBox(width: 8),
                      Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 7,
                          vertical: 2,
                        ),
                        decoration: BoxDecoration(
                          color: _orange,
                          borderRadius: BorderRadius.circular(6),
                        ),
                        child: const Text(
                          'ALFA',
                          style: TextStyle(
                            color: Color(0xFF1A1005),
                            fontSize: 11,
                            fontWeight: FontWeight.w800,
                          ),
                        ),
                      ),
                    ],
                    if (entry.micMuted) ...[
                      const SizedBox(width: 8),
                      const Icon(Icons.mic_off, size: 17, color: _muted),
                    ],
                  ],
                ),
                const SizedBox(height: 3),
                Text(
                  !entry.connected
                      ? 'Fora de alcance — volta sozinho ao reaparecer'
                      : speaking
                      ? 'Falando…'
                      : 'Na matilha',
                  style: TextStyle(
                    color: speaking ? _lime : _muted,
                    fontSize: 13,
                  ),
                ),
              ],
            ),
          ),
          Column(
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              BatteryIcon(percent: entry.batteryPercent),
              const SizedBox(height: 5),
              SignalIcon(dbm: entry.signalDbm),
            ],
          ),
        ],
      ),
    );
  }

  // ---------------------------------------------------------------- ajustes
  Widget _buildSettings() {
    final settings = _settings!;
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
      children: [
        _settingsTitle('Áudio'),
        _sliderRow(
          label: 'Volume da voz do grupo',
          value: settings.volume,
          onChanged: (value) {
            setState(() => settings.volume = value);
            _audio?.volumePercent = value;
            settings.save();
          },
        ),
        _sliderRow(
          label: 'Sensibilidade do microfone (modo Aberto)',
          value: settings.sensitivity,
          onChanged: (value) {
            setState(() => settings.sensitivity = value);
            _audio?.sensitivity = value;
            settings.save();
          },
        ),
        const SizedBox(height: 8),
        const Text(
          'Música junto, quando alguém fala',
          style: TextStyle(color: _muted, fontSize: 13),
        ),
        const SizedBox(height: 8),
        SegmentedButton<MusicOption>(
          segments: const [
            ButtonSegment(value: MusicOption.duck, label: Text('Reduzir')),
            ButtonSegment(value: MusicOption.pause, label: Text('Pausar')),
            ButtonSegment(value: MusicOption.nothing, label: Text('Nada')),
          ],
          selected: {settings.musicOption},
          onSelectionChanged: (selection) async {
            setState(() => settings.musicOption = selection.first);
            await settings.save();
            // A opção vale na próxima entrada, para não cortar a conversa.
          },
          style: SegmentedButton.styleFrom(
            backgroundColor: _surface,
            selectedBackgroundColor: _surface2,
            selectedForegroundColor: _lime,
          ),
        ),
        const Padding(
          padding: EdgeInsets.only(top: 6),
          child: Text(
            'Vale a partir da próxima vez que entrar na matilha.',
            style: TextStyle(color: _muted, fontSize: 12),
          ),
        ),
        const SizedBox(height: 24),
        _settingsTitle('Volume de cada pessoa (só para você)'),
        if (_roster.where((e) => e.id != _selfId).isEmpty)
          const Text(
            'Ninguém mais na matilha ainda.',
            style: TextStyle(color: _muted),
          ),
        for (final entry in _roster.where((e) => e.id != _selfId))
          _participantGainRow(entry),
        const SizedBox(height: 24),
        _settingsTitle('Sobre'),
        const Text(
          'Matilha Intercom — Lobo iPhone\n'
          'Compatível com o alfa Android v3.0.3 (limite de 6) e '
          'v3.5.3 (sem limite).\n'
          'Sem internet, sem conta e sem servidor.\n'
          '© 2026 Malthers — MIT',
          style: TextStyle(color: _muted, height: 1.5),
        ),
        const SizedBox(height: 20),
        OutlinedButton.icon(
          onPressed: _leave,
          icon: const Icon(Icons.logout, color: _danger),
          label: const Text(
            'Sair da matilha',
            style: TextStyle(color: _danger),
          ),
          style: OutlinedButton.styleFrom(
            padding: const EdgeInsets.symmetric(vertical: 14),
            side: const BorderSide(color: Color(0xFF4A2A26)),
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(14),
            ),
          ),
        ),
      ],
    );
  }

  Widget _settingsTitle(String text) => Padding(
    padding: const EdgeInsets.only(bottom: 10),
    child: Text(
      text,
      style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
    ),
  );

  Widget _sliderRow({
    required String label,
    required int value,
    required void Function(int value) onChanged,
  }) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Expanded(
              child: Text(label, style: const TextStyle(color: _muted)),
            ),
            Text('$value%', style: const TextStyle(color: _lime)),
          ],
        ),
        Slider(
          value: value.toDouble(),
          min: 0,
          max: 100,
          activeColor: _orange,
          onChanged: (v) => onChanged(v.round()),
        ),
      ],
    );
  }

  Widget _participantGainRow(RosterEntry entry) {
    final settings = _settings!;
    final gain = settings.participantGainByNickname[entry.nickname] ?? 100;
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.fromLTRB(14, 10, 14, 4),
      decoration: BoxDecoration(
        color: _surface,
        borderRadius: BorderRadius.circular(14),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  entry.nickname,
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
              ),
              Text(
                gain == 0 ? 'Silenciado para você' : '$gain%',
                style: TextStyle(color: gain == 0 ? _danger : _lime),
              ),
            ],
          ),
          Slider(
            value: gain.toDouble(),
            min: 0,
            max: 200,
            divisions: 40,
            activeColor: _orange,
            onChanged: (v) {
              setState(
                () => settings.participantGainByNickname[entry.nickname] = v
                    .round(),
              );
              _applyGains();
              settings.save();
            },
          ),
        ],
      ),
    );
  }
}
