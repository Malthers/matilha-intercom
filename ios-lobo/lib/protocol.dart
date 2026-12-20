// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// Protocolo UDP da matilha, idêntico ao do aplicativo Android
// (v3.0.3 limite de 6 / v3.5.3 sem limite — o limite é do alfa).
//
// Cabeçalho fixo de 8 bytes (big-endian):
// byte 0: magic 0x49 ("I") | byte 1: tipo | byte 2: senderId (0 = alfa)
// byte 3: flags (0) | bytes 4-5: sequência uint16 | bytes 6-7: reservado
// bytes 8..: payload (texto UTF-8 com campos separados por '\n' e, nas
// linhas da lista de participantes, por '\t').

import 'dart:convert';
import 'dart:typed_data';

class Protocol {
  static const int port = 45454;
  static const int magic = 0x49;
  static const int headerSize = 8;
  static const int maxPacketSize = 8192;
  static const int audioFrameBytes = 320; // 20 ms a 16 kHz em µ-law
  static const int maxNicknameLength = 24;
  static const int maxParticipants = 255; // teto técnico do byte de id

  static const int typeHello = 1; // lobo -> alfa: "token\napelido"
  static const int typeWaiting = 2; // alfa -> lobo: aguardando aprovação
  static const int typeWelcome = 3; // alfa -> lobo: "seuId\n" + lista
  static const int typeReject = 4; // alfa -> lobo: motivo em texto
  static const int typePing = 5;
  static const int typePong = 6; // lobo -> alfa: "bateria\nsinalDbm"
  static const int typeAudio = 7; // 1 quadro µ-law de 20 ms
  static const int typeRoster = 8; // alfa -> lobos: lista atualizada
  static const int typeBye = 9;
  static const int typeRemove = 10; // alfa -> lobo: você foi removido
  static const int typeRecording = 11; // alfa -> lobos: "1" / "0"

  static const String reasonRejected = 'recusado';
  static const String reasonFull = 'grupo-cheio';
  static const String reasonRemoved = 'removido';

  static const Set<int> _knownTypes = {
    typeHello,
    typeWaiting,
    typeWelcome,
    typeReject,
    typePing,
    typePong,
    typeAudio,
    typeRoster,
    typeBye,
    typeRemove,
    typeRecording,
  };

  static Uint8List build(
    int type,
    int senderId,
    int sequence, [
    List<int> payload = const [],
  ]) {
    final out = Uint8List(headerSize + payload.length);
    out[0] = magic;
    out[1] = type & 0xFF;
    out[2] = senderId & 0xFF;
    out[3] = 0;
    out[4] = (sequence >> 8) & 0xFF;
    out[5] = sequence & 0xFF;
    out[6] = 0;
    out[7] = 0;
    out.setRange(headerSize, out.length, payload);
    return out;
  }

  static Uint8List buildText(
    int type,
    int senderId,
    int sequence,
    String text,
  ) => build(type, senderId, sequence, utf8.encode(text));

  /// Retorna null para qualquer pacote malformado. Nunca confia na rede.
  static Packet? parse(List<int> data, [int? length]) {
    final len = length ?? data.length;
    if (len < headerSize || len > maxPacketSize || len > data.length) {
      return null;
    }
    if (data[0] != magic) return null;
    final type = data[1];
    if (!_knownTypes.contains(type)) return null;
    final senderId = data[2] & 0xFF;
    if (senderId >= maxParticipants) return null;
    final sequence = ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
    final payload = Uint8List.fromList(data.sublist(headerSize, len));
    if (type == typeAudio && payload.length != audioFrameBytes) return null;
    return Packet(type, senderId, sequence, payload);
  }

  /// Apelido seguro: sem controles nem tab, no máximo 24 caracteres.
  static String sanitizeNickname(String raw) {
    final cleaned = raw
        .split('')
        .where((c) {
          final code = c.codeUnitAt(0);
          return code >= 0x20 && code != 0x7F && c != '\t';
        })
        .join()
        .trim();
    final cut = cleaned.length > maxNicknameLength
        ? cleaned.substring(0, maxNicknameLength).trim()
        : cleaned;
    return cut.isEmpty ? 'Lobo' : cut;
  }

  static String encodeRoster(List<RosterEntry> entries) => entries
      .map(
        (e) =>
            '${e.id}\t${sanitizeNickname(e.nickname)}\t${e.connected ? 1 : 0}\t'
            '${e.micMuted ? 1 : 0}\t${e.batteryPercent}\t${e.signalDbm}',
      )
      .join('\n');

  static List<RosterEntry> decodeRoster(String text) {
    final seen = <int>{};
    final out = <RosterEntry>[];
    for (final line in text.split('\n')) {
      if (line.trim().isEmpty) continue;
      final parts = line.split('\t');
      if (parts.length < 2) continue;
      final id = int.tryParse(parts[0]);
      if (id == null || id < 0 || id >= maxParticipants) continue;
      if (!seen.add(id)) continue;
      out.add(
        RosterEntry(
          id: id,
          nickname: sanitizeNickname(parts[1]),
          connected: parts.length < 3 || parts[2] != '0',
          micMuted: parts.length > 3 && parts[3] == '1',
          batteryPercent: (parts.length > 4 ? int.tryParse(parts[4]) ?? -1 : -1)
              .clamp(-1, 100),
          signalDbm: (parts.length > 5 ? int.tryParse(parts[5]) ?? 0 : 0).clamp(
            -120,
            0,
          ),
        ),
      );
      if (out.length >= maxParticipants) break;
    }
    return out;
  }

  /// Diferença de sequências uint16 com volta (wrap).
  static int serialDiff(int a, int b) {
    var diff = (a - b) & 0xFFFF;
    if (diff >= 0x8000) diff -= 0x10000;
    return diff;
  }
}

class Packet {
  final int type;
  final int senderId;
  final int sequence;
  final Uint8List payload;
  const Packet(this.type, this.senderId, this.sequence, this.payload);
  String payloadText() => utf8.decode(payload, allowMalformed: true);
}

class RosterEntry {
  final int id;
  final String nickname;
  final bool connected;
  final bool micMuted;

  /// Bateria do aparelho: 0..100, -1 desconhecida.
  final int batteryPercent;

  /// Sinal Wi-Fi em dBm (ex.: -55 forte, -85 fraco), 0 desconhecido.
  final int signalDbm;

  const RosterEntry({
    required this.id,
    required this.nickname,
    required this.connected,
    this.micMuted = false,
    this.batteryPercent = -1,
    this.signalDbm = 0,
  });
}
