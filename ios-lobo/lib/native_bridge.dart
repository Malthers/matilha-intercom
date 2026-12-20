// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Ponte com o código nativo (Swift no iPhone, Kotlin no Android de teste):
// configurações salvas no aparelho, bateria, gateway do Wi-Fi, permissão
// de microfone e o áudio de conversa (captura/reprodução PCM16, 16 kHz,
// mono, quadros de 20 ms = 320 amostras = 640 bytes little-endian).

import 'dart:async';
import 'dart:math';

import 'package:flutter/services.dart';

class NativeBridge {
  static const MethodChannel _channel = MethodChannel('matilha/native');
  static const EventChannel _captureChannel = EventChannel('matilha/capture');

  static Stream<Uint8List>? _captureStream;

  /// Quadros PCM16 capturados do microfone (640 bytes, little-endian).
  static Stream<Uint8List> get captureStream {
    _captureStream ??= _captureChannel.receiveBroadcastStream().map(
      (event) => event as Uint8List,
    );
    return _captureStream!;
  }

  static Future<Map<String, String>> loadSettings() async {
    try {
      final raw = await _channel.invokeMapMethod<String, String>(
        'loadSettings',
      );
      return raw ?? {};
    } catch (_) {
      return {};
    }
  }

  static Future<void> saveSettings(Map<String, String> values) async {
    try {
      await _channel.invokeMethod('saveSettings', values);
    } catch (_) {}
  }

  /// Bateria 0..100, ou -1 se desconhecida.
  static Future<int> batteryPercent() async {
    try {
      return await _channel.invokeMethod<int>('batteryPercent') ?? -1;
    } catch (_) {
      return -1;
    }
  }

  /// Gateway do Wi-Fi atual (o alfa), ou null se não der para saber.
  static Future<String?> gatewayAddress() async {
    try {
      return await _channel.invokeMethod<String>('gatewayAddress');
    } catch (_) {
      return null;
    }
  }

  static Future<bool> requestMicrophone() async {
    try {
      return await _channel.invokeMethod<bool>('requestMicrophone') ?? false;
    } catch (_) {
      return false;
    }
  }

  /// Liga captura + reprodução na rota de conversa (capacete Bluetooth
  /// quando houver). [musicOption]: nothing | duck | pause.
  static Future<bool> startAudio(String musicOption) async {
    try {
      return await _channel.invokeMethod<bool>('startAudio', {
            'musicOption': musicOption,
          }) ??
          false;
    } catch (_) {
      return false;
    }
  }

  static Future<void> stopAudio() async {
    try {
      await _channel.invokeMethod('stopAudio');
    } catch (_) {}
  }

  /// Toca um quadro PCM16 já misturado (640 bytes, little-endian).
  static void playFrame(Uint8List pcmLe) {
    _channel.invokeMethod('playFrame', pcmLe).catchError((_) => null);
  }

  /// UUID permanente do aparelho (token de reconexão sem nova aprovação).
  static String newDeviceToken() {
    final random = Random.secure();
    final bytes = List<int>.generate(16, (_) => random.nextInt(256));
    bytes[6] = (bytes[6] & 0x0F) | 0x40;
    bytes[8] = (bytes[8] & 0x3F) | 0x80;
    String hex(int start, int end) => bytes
        .sublist(start, end)
        .map((b) => b.toRadixString(16).padLeft(2, '0'))
        .join();
    return '${hex(0, 4)}-${hex(4, 6)}-${hex(6, 8)}-${hex(8, 10)}-${hex(10, 16)}';
  }
}

enum TalkMode { open, pushToTalk, paused }

enum MusicOption { nothing, duck, pause }

class WolfSettings {
  String nickname = '';
  String deviceToken = '';
  String manualLeaderIp = '';
  TalkMode talkMode = TalkMode.open;
  MusicOption musicOption = MusicOption.duck;
  int sensitivity = 50; // 0..100, maior = microfone mais sensível
  int volume = 80; // 0..100, volume da voz do grupo

  /// Ganho individual por apelido: 0..200 (0 = silenciar só para mim).
  final Map<String, int> participantGainByNickname = {};

  static Future<WolfSettings> load() async {
    final map = await NativeBridge.loadSettings();
    final s = WolfSettings();
    s.nickname = map['nickname'] ?? '';
    s.deviceToken = map['deviceToken'] ?? '';
    if (s.deviceToken.isEmpty) {
      s.deviceToken = NativeBridge.newDeviceToken();
    }
    s.manualLeaderIp = map['manualLeaderIp'] ?? '';
    s.talkMode = TalkMode.values.firstWhere(
      (m) => m.name == map['talkMode'],
      orElse: () => TalkMode.open,
    );
    s.musicOption = MusicOption.values.firstWhere(
      (m) => m.name == map['musicOption'],
      orElse: () => MusicOption.duck,
    );
    s.sensitivity = (int.tryParse(map['sensitivity'] ?? '') ?? 50).clamp(
      0,
      100,
    );
    s.volume = (int.tryParse(map['volume'] ?? '') ?? 80).clamp(0, 100);
    for (final entry in map.entries) {
      if (entry.key.startsWith('gain:')) {
        final gain = int.tryParse(entry.value);
        if (gain != null) {
          s.participantGainByNickname[entry.key.substring(5)] = gain.clamp(
            0,
            200,
          );
        }
      }
    }
    await s.save();
    return s;
  }

  Future<void> save() async {
    final map = <String, String>{
      'nickname': nickname,
      'deviceToken': deviceToken,
      'manualLeaderIp': manualLeaderIp,
      'talkMode': talkMode.name,
      'musicOption': musicOption.name,
      'sensitivity': '$sensitivity',
      'volume': '$volume',
    };
    participantGainByNickname.forEach((nickname, gain) {
      map['gain:$nickname'] = '$gain';
    });
    await NativeBridge.saveSettings(map);
  }
}
