// Matilha Intercom — Lobo iPhone.
// © 2026 Malthers — MIT.
//
// Testes do protocolo e do codec µ-law contra os vetores do Android.

import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:matilha_lobo/mulaw.dart';
import 'package:matilha_lobo/protocol.dart';

void main() {
  group('µ-law (vetores idênticos ao MuLawCodec do Android)', () {
    final vectors = <int, int>{
      0: 0xFF,
      1: 0xFF,
      -1: 0x7F,
      100: 0xF2,
      -100: 0x72,
      1000: 0xCE,
      -1000: 0x4E,
      8000: 0xA0,
      -8000: 0x20,
      16000: 0x90,
      -16000: 0x10,
      32635: 0x80,
      -32635: 0x00,
      32767: 0x80, // clip
      -32768: 0x00, // clip
    };

    test('encode bate com o Android', () {
      vectors.forEach((sample, byte) {
        expect(
          MuLawCodec.encodeSample(sample),
          byte,
          reason: 'amostra $sample',
        );
      });
    });

    test('decode dos mesmos vetores', () {
      expect(MuLawCodec.decodeSample(0xFF), 0);
      expect(MuLawCodec.decodeSample(0x7F), 0);
      expect(MuLawCodec.decodeSample(0xF2), 104);
      expect(MuLawCodec.decodeSample(0x72), -104);
      expect(MuLawCodec.decodeSample(0xCE), 988);
      expect(MuLawCodec.decodeSample(0x4E), -988);
      expect(MuLawCodec.decodeSample(0xA0), 7932);
      expect(MuLawCodec.decodeSample(0x20), -7932);
      expect(MuLawCodec.decodeSample(0x90), 15996);
      expect(MuLawCodec.decodeSample(0x10), -15996);
      expect(MuLawCodec.decodeSample(0x80), 32124);
      expect(MuLawCodec.decodeSample(0x00), -32124);
    });

    test('quadro de 320 amostras vira 320 bytes e volta perto', () {
      final pcm = Int16List(320);
      for (var i = 0; i < pcm.length; i++) {
        pcm[i] = (i - 160) * 60;
      }
      final encoded = MuLawCodec.encode(pcm);
      expect(encoded.length, Protocol.audioFrameBytes);
      final decoded = MuLawCodec.decode(encoded);
      for (var i = 0; i < pcm.length; i++) {
        expect((decoded[i] - pcm[i]).abs(), lessThan(400));
      }
    });
  });

  group('pacotes', () {
    test('build/parse de HELLO com token e apelido', () {
      const token = '123e4567-e89b-42d3-a456-426614174000';
      final packet = Protocol.buildText(
        Protocol.typeHello,
        0,
        7,
        '$token\nPedro',
      );
      expect(packet[0], 0x49);
      expect(packet[1], Protocol.typeHello);
      expect(packet[4], 0);
      expect(packet[5], 7);
      final parsed = Protocol.parse(packet);
      expect(parsed, isNotNull);
      expect(parsed!.type, Protocol.typeHello);
      expect(parsed.senderId, 0);
      expect(parsed.sequence, 7);
      expect(parsed.payloadText(), '$token\nPedro');
    });

    test('sequência uint16 big-endian com volta', () {
      final packet = Protocol.build(Protocol.typePing, 0, 0xBEEF);
      expect(packet[4], 0xBE);
      expect(packet[5], 0xEF);
      expect(Protocol.parse(packet)!.sequence, 0xBEEF);
    });

    test('AUDIO só aceita quadro de 320 bytes', () {
      final ok = Protocol.build(Protocol.typeAudio, 3, 1, Uint8List(320));
      expect(Protocol.parse(ok), isNotNull);
      final short = Protocol.build(Protocol.typeAudio, 3, 1, Uint8List(319));
      expect(Protocol.parse(short), isNull);
    });

    test('RECORDING (11) é aceito', () {
      final packet = Protocol.buildText(Protocol.typeRecording, 0, 1, '1');
      final parsed = Protocol.parse(packet);
      expect(parsed, isNotNull);
      expect(parsed!.payloadText(), '1');
    });

    test('pacote malformado é descartado', () {
      expect(Protocol.parse([0x49, 1, 0]), isNull); // curto demais
      final badMagic = Protocol.build(Protocol.typePing, 0, 0);
      badMagic[0] = 0x00;
      expect(Protocol.parse(badMagic), isNull);
      final badType = Protocol.build(99, 0, 0);
      expect(Protocol.parse(badType), isNull);
      final badSender = Protocol.build(Protocol.typePing, 255, 0);
      expect(Protocol.parse(badSender), isNull);
    });

    test('PONG bateria e sinal', () {
      final packet = Protocol.buildText(Protocol.typePong, 5, 2, '87\n0');
      expect(Protocol.parse(packet)!.payloadText(), '87\n0');
    });
  });

  group('lista de participantes', () {
    test('encode/decode com alfa, lobo bloqueado e bateria', () {
      final entries = [
        const RosterEntry(
          id: 0,
          nickname: 'Alfa',
          connected: true,
          batteryPercent: 90,
        ),
        const RosterEntry(
          id: 1,
          nickname: 'Pedro',
          connected: true,
          micMuted: true,
          batteryPercent: 55,
          signalDbm: -62,
        ),
        const RosterEntry(id: 2, nickname: 'Ana', connected: false),
      ];
      final text = Protocol.encodeRoster(entries);
      final decoded = Protocol.decodeRoster(text);
      expect(decoded.length, 3);
      expect(decoded[0].id, 0);
      expect(decoded[0].batteryPercent, 90);
      expect(decoded[1].micMuted, isTrue);
      expect(decoded[1].signalDbm, -62);
      expect(decoded[2].connected, isFalse);
      expect(decoded[2].batteryPercent, -1);
    });

    test('WELCOME: primeira linha é o id, resto é a lista', () {
      const roster = '0\tAlfa\t1\t0\t90\t0\n4\tPedro\t1\t0\t55\t0';
      final text = '4\n$roster';
      final lines = text.split('\n');
      expect(int.parse(lines.first), 4);
      final decoded = Protocol.decodeRoster(
        text.substring(text.indexOf('\n') + 1),
      );
      expect(decoded.map((e) => e.id), [0, 4]);
    });

    test('linhas inválidas e duplicadas são ignoradas', () {
      final decoded = Protocol.decodeRoster(
        'lixo\n1\tPedro\t1\t0\t50\t0\n1\tOutro\t1\t0\t50\t0\n999\tX\t1',
      );
      expect(decoded.length, 1);
      expect(decoded.first.nickname, 'Pedro');
    });
  });

  group('apelido e sequência', () {
    test('sanitizeNickname corta, limpa e nunca fica vazio', () {
      expect(Protocol.sanitizeNickname('  Pedro  '), 'Pedro');
      expect(Protocol.sanitizeNickname(''), 'Lobo');
      expect(Protocol.sanitizeNickname('a\tb\nc'), 'abc');
      expect(Protocol.sanitizeNickname('x' * 40).length, 24);
    });

    test('serialDiff atravessa a volta do uint16', () {
      expect(Protocol.serialDiff(1, 0), 1);
      expect(Protocol.serialDiff(0, 1), -1);
      expect(Protocol.serialDiff(0, 65535), 1);
      expect(Protocol.serialDiff(65535, 0), -1);
      expect(Protocol.serialDiff(5, 5), 0);
    });

    test('texto UTF-8 com acento sobrevive', () {
      final packet = Protocol.buildText(
        Protocol.typeHello,
        0,
        0,
        'token123\nJoão',
      );
      expect(Protocol.parse(packet)!.payloadText(), 'token123\nJoão');
      expect(utf8.encode('João').length, greaterThan(4));
    });
  });
}
