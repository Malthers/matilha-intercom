// Matilha Intercom — intercomunicador de moto sem internet.
// © 2026 Malthers — Licensed under the MIT License.
//
// µ-law (G.711): cada amostra PCM16 de 20 ms a 16 kHz (320 amostras)
// vira 1 byte; o quadro de voz tem 320 bytes. Implementação idêntica à
// do MuLawCodec do aplicativo Android (bias 0x84, clip 32635, byte
// invertido), para o lobo iPhone falar exatamente a mesma língua do alfa.

import 'dart:typed_data';

class MuLawCodec {
  static const int _bias = 0x84;
  static const int _clip = 32635;

  static int encodeSample(int sampleIn) {
    var sample = sampleIn.clamp(-_clip, _clip);
    var sign = 0;
    if (sample < 0) {
      sample = -sample;
      sign = 0x80;
    }
    sample += _bias;
    var exponent = 7;
    var mask = 0x4000;
    while (exponent > 0 && (sample & mask) == 0) {
      exponent--;
      mask >>= 1;
    }
    final mantissa = (sample >> (exponent + 3)) & 0x0F;
    return (~(sign | (exponent << 4) | mantissa)) & 0xFF;
  }

  static int decodeSample(int byteIn) {
    final value = (~byteIn) & 0xFF;
    final sign = value & 0x80;
    final exponent = (value >> 4) & 0x07;
    final mantissa = value & 0x0F;
    var sample = ((mantissa << 3) + _bias) << exponent;
    sample -= _bias;
    return sign != 0 ? -sample : sample;
  }

  static Uint8List encode(Int16List pcm) {
    final out = Uint8List(pcm.length);
    for (var i = 0; i < pcm.length; i++) {
      out[i] = encodeSample(pcm[i]);
    }
    return out;
  }

  static Int16List decode(List<int> bytes) {
    final out = Int16List(bytes.length);
    for (var i = 0; i < bytes.length; i++) {
      out[i] = decodeSample(bytes[i]);
    }
    return out;
  }
}
