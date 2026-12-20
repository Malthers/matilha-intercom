# Matilha Intercom — Lobo iPhone (Flutter)

Intercomunicador de moto **sem internet**: o iPhone entra como **lobo**
na matilha de um **alfa Android** pelo hotspot Wi-Fi dele, com fone
Bluetooth de capacete. Sem chip, sem conta e sem servidor.

- **Somente lobo**: sem alfa e sem hotspot no iPhone.
- Compatível com o alfa Android **v3.0.3** (limite de 6 pessoas) e
  **v3.5.3** (sem limite) — o limite é controlado pelo alfa, então um
  único lobo serve para as duas edições.
- Mesmo protocolo UDP do aplicativo Android (porta 45454, voz µ-law
  16 kHz em quadros de 20 ms). Especificação completa em
  [`../PROTOCOLO-E-PLANO.md`](../PROTOCOLO-E-PLANO.md) — ao entrar no
  repositório principal, esse documento vai junto como
  `docs/PROTOCOLO.md`.
- Sem publicação na App Store. Instalação e testes:
  [`../INSTALAR.md`](../INSTALAR.md) (Mac/Xcode, IPA via GitHub Actions
  + SideStore/AltStore, ou TestFlight se houver conta de desenvolvedor).

## Como usar

1. O alfa liga o hotspot Wi-Fi (2,4 GHz) no Android e abre a matilha.
2. No iPhone, entre nesse Wi-Fi nos Ajustes.
3. Abra o aplicativo, escreva seu apelido e toque em **"Sou um lobo"**.
4. Aceite microfone e rede local, aguarde o alfa aceitar e converse:
   modo Aberto, Apertar para falar ou Pausado.

## Estrutura

- `lib/protocol.dart` — protocolo UDP idêntico ao Android (tipos 1–11).
- `lib/mulaw.dart` — codec µ-law G.711 idêntico ao Android.
- `lib/client_session.dart` — sessão do lobo (socket único, HELLO,
  sala de espera, reconexão automática pelo token).
- `lib/audio_engine.dart` — VAD com pré-roll, jitter buffer e mistura
  com ganho individual (0–200%, só neste aparelho).
- `lib/native_bridge.dart` — ponte com o código nativo e configurações.
- `lib/main.dart` — telas no visual do Matilha v3.
- `ios/Runner/AppDelegate.swift` — áudio de conversa iOS
  (playAndRecord/voiceChat, Bluetooth HFP, fundo com tela apagada).
- `android/.../MainActivity.kt` — o mesmo no Android, para testar o
  protocolo contra o alfa de verdade.
- `test/protocol_test.dart` — vetores µ-law e do protocolo.
- `.github/workflows/ios-ipa.yml` — gera IPA não assinado em runner
  macOS como artefato (uso futuro no repositório).

## Compilar

```bash
flutter pub get
flutter test
flutter build apk --debug          # prova no Android
flutter build ios --release --no-codesign   # só em Mac
```

© 2026 Malthers — MIT, como o restante do projeto.
