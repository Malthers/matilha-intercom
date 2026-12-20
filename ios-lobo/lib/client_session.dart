// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Sessão do lobo: procura o alfa no Wi-Fi do hotspot, aguarda aprovação,
// conversa e, se cair do alcance, volta a procurar sozinho. Como o token
// do aparelho já foi aprovado uma vez, a volta é automática, sem nova
// aprovação do alfa. Um único socket UDP durante toda a sessão, para a
// porta de origem não mudar no meio da conversa.

import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'protocol.dart';

enum ClientPhase { searching, waiting, connected, rejected }

class ClientSession {
  ClientSession({
    required this.nickname,
    required this.deviceToken,
    required this.manualLeaderIp,
    required this.onPhaseChanged,
    required this.onRosterChanged,
    required this.onRemoteAudio,
    required this.onRecordingChanged,
    required this.statusProvider,
    required this.gatewayProvider,
  });

  final String nickname;
  final String deviceToken;
  final String? manualLeaderIp;
  final void Function(ClientPhase phase, String? message) onPhaseChanged;
  final void Function(List<RosterEntry> roster, int selfId) onRosterChanged;
  final void Function(int senderId, int sequence, Uint8List encoded)
  onRemoteAudio;
  final void Function(bool recording) onRecordingChanged;

  /// (bateria 0..100 ou -1, sinal dBm ou 0 desconhecido)
  final Future<(int, int)> Function() statusProvider;

  /// Gateway do Wi-Fi atual (o alfa), quando a plataforma consegue informar.
  final Future<String?> Function() gatewayProvider;

  ClientPhase phase = ClientPhase.searching;
  int selfId = -1;

  RawDatagramSocket? _socket;
  StreamSubscription<RawSocketEvent>? _sub;
  Timer? _helloTimer;
  InternetAddress? _leaderAddress;
  int _lastLeaderPacketMs = 0;
  int _audioSequence = 0;
  int _controlSequence = 0;
  bool _running = false;

  static const int _timeoutMs = 4000;

  Future<void> start() async {
    if (_running) return;
    _running = true;
    final socket = await RawDatagramSocket.bind(InternetAddress.anyIPv4, 0);
    socket.broadcastEnabled = true;
    _socket = socket;
    _sub = socket.listen(_onSocketEvent);
    _leaderAddress = await _resolveLeaderAddress();
    _helloTimer = Timer.periodic(const Duration(seconds: 1), (_) => _tick());
    _tick();
  }

  Future<void> stop() async {
    if (!_running) return;
    _running = false;
    final leader = _leaderAddress;
    if (leader != null) _send(Protocol.typeBye, const [], leader);
    _helloTimer?.cancel();
    await _sub?.cancel();
    _socket?.close();
    _socket = null;
  }

  /// Voz do lobo para o alfa, que repassa aos outros.
  void sendAudio(Uint8List encoded) {
    if (phase != ClientPhase.connected) return;
    final leader = _leaderAddress;
    if (leader == null) return;
    final packet = Protocol.build(
      Protocol.typeAudio,
      selfId < 0 ? 0 : selfId,
      _audioSequence++ & 0xFFFF,
      encoded,
    );
    _sendRaw(packet, leader);
  }

  Future<InternetAddress?> _resolveLeaderAddress() async {
    final manual = manualLeaderIp?.trim() ?? '';
    if (manual.isNotEmpty) {
      final parsed = InternetAddress.tryParse(manual);
      if (parsed != null) return parsed;
    }
    final gateway = await gatewayProvider();
    if (gateway != null && gateway.isNotEmpty) {
      return InternetAddress.tryParse(gateway);
    }
    return null;
  }

  Future<void> _tick() async {
    if (!_running) return;
    if (phase == ClientPhase.rejected) return;
    final now = DateTime.now().millisecondsSinceEpoch;
    if ((phase == ClientPhase.connected || phase == ClientPhase.waiting) &&
        _lastLeaderPacketMs > 0 &&
        now - _lastLeaderPacketMs > _timeoutMs) {
      // Alfa sumiu (fora do alcance): volta a procurar sozinho.
      _setPhase(
        ClientPhase.searching,
        'Fora do alcance do alfa. Procurando de novo…',
      );
      _leaderAddress = await _resolveLeaderAddress();
    }
    if (phase == ClientPhase.searching || phase == ClientPhase.waiting) {
      _leaderAddress ??= await _resolveLeaderAddress();
      final leader = _leaderAddress;
      if (leader != null) {
        final text = '$deviceToken\n${Protocol.sanitizeNickname(nickname)}';
        _send(Protocol.typeHello, utf8.encode(text), leader);
      }
    }
  }

  void _onSocketEvent(RawSocketEvent event) {
    if (event != RawSocketEvent.read) return;
    final datagram = _socket?.receive();
    if (datagram == null) return;
    final packet = Protocol.parse(datagram.data);
    if (packet == null) return;
    final leader = _leaderAddress;
    if (leader != null && datagram.address.address != leader.address) {
      return;
    }
    _leaderAddress ??= datagram.address;
    _lastLeaderPacketMs = DateTime.now().millisecondsSinceEpoch;

    switch (packet.type) {
      case Protocol.typeWaiting:
        if (phase != ClientPhase.connected) {
          _setPhase(ClientPhase.waiting, null);
        }
        break;
      case Protocol.typeWelcome:
        final text = packet.payloadText();
        final firstLine = text.split('\n').first;
        final assignedId = int.tryParse(firstLine);
        if (assignedId != null &&
            assignedId >= 1 &&
            assignedId < Protocol.maxParticipants) {
          selfId = assignedId;
          final rosterText = text.contains('\n')
              ? text.substring(text.indexOf('\n') + 1)
              : '';
          onRosterChanged(Protocol.decodeRoster(rosterText), selfId);
          _setPhase(ClientPhase.connected, null);
        }
        break;
      case Protocol.typeRoster:
        onRosterChanged(Protocol.decodeRoster(packet.payloadText()), selfId);
        break;
      case Protocol.typeRecording:
        onRecordingChanged(packet.payloadText().trim() == '1');
        break;
      case Protocol.typePing:
        (() async {
          final (battery, signal) = await statusProvider();
          final leaderNow = _leaderAddress;
          if (leaderNow != null) {
            _send(
              Protocol.typePong,
              utf8.encode('$battery\n$signal'),
              leaderNow,
            );
          }
        })();
        break;
      case Protocol.typeAudio:
        if (phase == ClientPhase.connected && packet.senderId != selfId) {
          onRemoteAudio(packet.senderId, packet.sequence, packet.payload);
        }
        break;
      case Protocol.typeReject:
      case Protocol.typeRemove:
        final reason = packet.payloadText().trim();
        final message = switch (reason) {
          Protocol.reasonFull =>
            'Matilha cheia: limite de pessoas desta edição. '
                'Tente de novo mais tarde.',
          Protocol.reasonRemoved => 'O alfa removeu você desta matilha.',
          _ => 'O alfa não aceitou sua entrada desta vez.',
        };
        _setPhase(ClientPhase.rejected, message);
        break;
      case Protocol.typeBye:
        if (phase == ClientPhase.connected || phase == ClientPhase.waiting) {
          _setPhase(
            ClientPhase.searching,
            'O alfa fechou a matilha. Procurando de novo…',
          );
        }
        break;
    }
  }

  void _setPhase(ClientPhase newPhase, String? message) {
    if (phase == newPhase && message == null) return;
    phase = newPhase;
    onPhaseChanged(newPhase, message);
  }

  void _send(int type, List<int> payload, InternetAddress to) {
    final packet = Protocol.build(
      type,
      selfId < 0 ? 0 : selfId,
      _controlSequence++ & 0xFFFF,
      payload,
    );
    _sendRaw(packet, to);
  }

  void _sendRaw(Uint8List packet, InternetAddress to) {
    try {
      _socket?.send(packet, to, Protocol.port);
    } catch (_) {
      // Fora do alcance: o loop de HELLO tenta de novo.
    }
  }
}
