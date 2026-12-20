// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Voz ao vivo em quadros de 20 ms (16 kHz, mono, PCM16, µ-law):
// - Captura (nativa) -> filtro simples de grave -> VAD com pré-roll de
//   100 ms no modo Aberto; Apertar para falar transmite enquanto aperta;
//   Pausado não captura nem toca.
// - Reprodução: jitter buffer por remetente (~60 ms para começar,
//   máximo ~240 ms), mistura das vozes com ganho individual (0–200%,
//   só neste aparelho) e limitador suave, um quadro a cada 20 ms.

import 'dart:async';
import 'dart:typed_data';

import 'mulaw.dart';
import 'native_bridge.dart';
import 'protocol.dart';

class _SenderBuffer {
  final Map<int, Int16List> frames = {};
  int lastPlayedSeq = -1;
  bool started = false;
}

class AudioEngine {
  AudioEngine({
    required this.onEncodedFrame,
    required this.onSelfSpeaking,
    required this.onRemoteAudioActive,
  });

  final void Function(Uint8List encoded) onEncodedFrame;
  final void Function(bool speaking) onSelfSpeaking;

  /// (senderId, nível 0..3) para o anel de quem está falando.
  final void Function(int senderId, int level) onRemoteAudioActive;

  static const int frameSamples = 320; // 20 ms a 16 kHz
  static const int _preRollFrames = 5; // 100 ms
  static const int _jitterTargetFrames = 3; // ~60 ms
  static const int _maxBufferFrames = 12; // ~240 ms

  TalkMode talkMode = TalkMode.open;
  bool pushToTalkPressed = false;
  int volumePercent = 80;
  int sensitivity = 50;

  bool _running = false;
  StreamSubscription<Uint8List>? _captureSub;
  Timer? _playerTimer;
  final Map<int, _SenderBuffer> _buffers = {};
  final Map<int, int> _gainBySender = {};

  // VAD simples por energia, com limiar pela sensibilidade e histerese.
  double _noiseFloor = 300;
  int _hangoverFrames = 0;
  bool _speaking = false;
  final List<Uint8List> _preRoll = [];

  // Filtro passa-alta simples (corta grave de vento/motor).
  double _hpPrevIn = 0;
  double _hpPrevOut = 0;

  void setSenderGainPercent(int senderId, int percent) {
    _gainBySender[senderId] = percent.clamp(0, 200);
  }

  void clearSender(int senderId) {
    _buffers.remove(senderId);
    _gainBySender.remove(senderId);
  }

  Future<bool> start(String musicOption) async {
    if (_running) return true;
    final ok = await NativeBridge.startAudio(musicOption);
    if (!ok) return false;
    _running = true;
    _captureSub = NativeBridge.captureStream.listen(_onCaptureFrame);
    _playerTimer = Timer.periodic(
      const Duration(milliseconds: 20),
      (_) => _playTick(),
    );
    return true;
  }

  Future<void> stop() async {
    _running = false;
    _playerTimer?.cancel();
    await _captureSub?.cancel();
    _buffers.clear();
    _preRoll.clear();
    _setSpeaking(false);
    await NativeBridge.stopAudio();
  }

  /// Quadro de voz recebido da rede (µ-law). Descartado se pausado.
  void playRemoteFrame(int senderId, int sequence, Uint8List encoded) {
    if (!_running || talkMode == TalkMode.paused) return;
    final pcm = MuLawCodec.decode(encoded);
    final buffer = _buffers.putIfAbsent(senderId, _SenderBuffer.new);
    if (buffer.lastPlayedSeq >= 0 &&
        Protocol.serialDiff(sequence, buffer.lastPlayedSeq) <= 0) {
      return; // atrasado ou repetido
    }
    buffer.frames[sequence] = pcm;
    while (buffer.frames.length > _maxBufferFrames) {
      final oldest = buffer.frames.keys.reduce(
        (a, b) => Protocol.serialDiff(a, b) < 0 ? a : b,
      );
      buffer.frames.remove(oldest);
    }
    onRemoteAudioActive(senderId, _voiceLevel(pcm));
  }

  int _voiceLevel(Int16List pcm) {
    var peak = 0;
    for (final sample in pcm) {
      final magnitude = sample.abs();
      if (magnitude > peak) peak = magnitude;
    }
    if (peak >= 18000) return 3;
    if (peak >= 8000) return 2;
    if (peak >= 2000) return 1;
    return 0;
  }

  void _onCaptureFrame(Uint8List pcmLe) {
    if (!_running || talkMode == TalkMode.paused) return;
    if (pcmLe.length < frameSamples * 2) return;
    final pcm = Int16List(frameSamples);
    final data = ByteData.sublistView(pcmLe);
    for (var i = 0; i < frameSamples; i++) {
      pcm[i] = data.getInt16(i * 2, Endian.little);
    }
    _voiceFilter(pcm);
    final encoded = MuLawCodec.encode(pcm);

    final transmit = switch (talkMode) {
      TalkMode.open => _vadShouldTransmit(pcm),
      TalkMode.pushToTalk => pushToTalkPressed,
      TalkMode.paused => false,
    };

    if (transmit) {
      if (!_speaking) {
        // Manda o pré-roll primeiro: o começo da palavra vai junto.
        for (final queued in _preRoll) {
          onEncodedFrame(queued);
        }
        _preRoll.clear();
        _setSpeaking(true);
      }
      onEncodedFrame(encoded);
    } else {
      _preRoll.add(encoded);
      while (_preRoll.length > _preRollFrames) {
        _preRoll.removeAt(0);
      }
      if (_speaking) _setSpeaking(false);
    }
  }

  bool _vadShouldTransmit(Int16List pcm) {
    var sumSquares = 0.0;
    for (final sample in pcm) {
      sumSquares += sample * sample;
    }
    final rms = (sumSquares / pcm.length);
    final level = rms <= 0 ? 0.0 : _sqrt(rms);
    // Sensibilidade 0..100 -> limiar sobre o ruído de fundo.
    final factor = 4.5 - (sensitivity.clamp(0, 100) / 100) * 3.0;
    final threshold = (_noiseFloor * factor).clamp(350, 6000);
    if (level > threshold) {
      _hangoverFrames = 12; // ~240 ms de cauda para não cortar sílabas
      return true;
    }
    if (_hangoverFrames > 0) {
      _hangoverFrames--;
      return true;
    }
    // Atualiza o piso de ruído devagar, só no silêncio.
    _noiseFloor = _noiseFloor * 0.98 + level * 0.02;
    if (_noiseFloor < 80) _noiseFloor = 80;
    return false;
  }

  double _sqrt(double x) {
    // Newton, para não depender de dart:math só para isto.
    var guess = x / 2;
    for (var i = 0; i < 12; i++) {
      if (guess == 0) return 0;
      guess = (guess + x / guess) / 2;
    }
    return guess;
  }

  void _voiceFilter(Int16List pcm) {
    // Passa-alta de um polo (~120 Hz a 16 kHz) + limitador suave.
    const alpha = 0.955;
    for (var i = 0; i < pcm.length; i++) {
      final input = pcm[i].toDouble();
      final out = alpha * (_hpPrevOut + input - _hpPrevIn);
      _hpPrevIn = input;
      _hpPrevOut = out;
      var value = out;
      if (value > 28000) value = 28000 + (value - 28000) * 0.25;
      if (value < -28000) value = -28000 + (value + 28000) * 0.25;
      pcm[i] = value.clamp(-32768, 32767).round();
    }
  }

  void _playTick() {
    if (!_running || talkMode == TalkMode.paused) return;
    final accumulator = Int32List(frameSamples);
    var anyAudible = false;

    for (final entry in _buffers.entries) {
      final frame = _nextFrame(entry.value);
      if (frame == null) continue;
      final gain = _gainBySender[entry.key] ?? 100;
      if (gain == 0) continue;
      anyAudible = true;
      for (var i = 0; i < frameSamples; i++) {
        accumulator[i] += (frame[i] * gain) ~/ 100;
      }
    }
    if (!anyAudible) return;

    final out = Uint8List(frameSamples * 2);
    final data = ByteData.sublistView(out);
    final volume = volumePercent.clamp(0, 100) / 100;
    for (var i = 0; i < frameSamples; i++) {
      var value = accumulator[i] * volume;
      // Limitador suave: comprime acima de ~24000 em vez de estourar.
      if (value > 24000) value = 24000 + (value - 24000) * 0.3;
      if (value < -24000) value = -24000 + (value + 24000) * 0.3;
      data.setInt16(i * 2, value.clamp(-32768, 32767).round(), Endian.little);
    }
    NativeBridge.playFrame(out);
  }

  Int16List? _nextFrame(_SenderBuffer buffer) {
    if (buffer.frames.isEmpty) {
      buffer.started = false;
      return null;
    }
    if (!buffer.started) {
      if (buffer.frames.length < _jitterTargetFrames) return null;
      buffer.started = true;
    }
    final seq = buffer.frames.keys.reduce(
      (a, b) => Protocol.serialDiff(a, b) < 0 ? a : b,
    );
    final frame = buffer.frames.remove(seq);
    if (buffer.lastPlayedSeq >= 0 &&
        Protocol.serialDiff(seq, buffer.lastPlayedSeq) <= 0) {
      return _nextFrame(buffer);
    }
    buffer.lastPlayedSeq = seq;
    return frame;
  }

  void _setSpeaking(bool value) {
    if (_speaking == value) return;
    _speaking = value;
    onSelfSpeaking(value);
  }
}
