<!--
Copyright (c) 2026 Malthers
Matilha Intercom — intercomunicador de moto sem internet.
Licensed under the MIT License. See the LICENSE file.
-->

# Matilha Intercom — intercomunicador de moto pelo celular, sem internet

**Ninguém fica pra trás.**

O **Matilha Intercom** é um aplicativo Android gratuito e open source de
**intercomunicador de voz em grupo para motociclistas**: **sem limite de pessoas**
conversam pelo capacete usando apenas o **hotspot Wi-Fi de um dos
celulares**, sem internet, sem chip, sem conta e sem servidor.

É uma alternativa gratuita e aberta para quem procura um
**intercomunicador de capacete**, um **rádio comunicador para moto**, um
**walkie-talkie para grupo de motociclistas** ou um jeito de conversar com
a garupa e com os amigos no rolê sem depender de sinal de celular.

> **English:** Matilha Intercom is a free, open-source Android motorcycle
> helmet intercom app for group voice chat over a phone Wi-Fi hotspot.
> No app-imposed rider limit, fully offline: no internet, no SIM card, no account and
> no server. A free offline group intercom / walkie-talkie for motorcycle
> riders using Bluetooth helmet headsets.

## Download

Baixe o APK na página de **Releases** deste repositório e instale no
Android 8.0 ou mais novo (é preciso permitir a instalação de aplicativos
de fora da Play Store). Versões atuais: **v3.0.3** (edição normal, limite de 6 pessoas) e
**v3.5.3** (edição sem limite).

## Novidades desta versão

- **Sem limite de participantes**: entra quantos o hotspot do líder aguentar.
- **Controle de microfones pelo líder**: bloquear o microfone de qualquer
  lobo (ele continua só escutando), "Só eu falo" e "Liberar todos".

## Como funciona o intercomunicador sem internet

Um celular é o **líder da matilha**: ele liga o hotspot Wi-Fi manualmente
e repassa a voz de todo mundo. Os outros são os **lobos**: entram nessa
rede Wi-Fi, pedem para participar e aguardam o líder aceitar pelo
apelido. Depois de aceito uma vez, quem sai do alcance e volta entra de
novo sozinho, sem nova aprovação.

```
        [LÍDER]  ← hotspot Wi-Fi do próprio celular
        ▲  ▲  ▲  ▲  ▲
        │  │  │  │  │     voz pela rede local, sem internet
      [lobo][lobo][lobo][lobo][lobo]
```

Quem fala nunca ouve a própria voz de volta. O áudio vai ao vivo, sem
gravação.

## Como usar

### Líder da matilha

1. Ligue o hotspot do celular: nome e senha fixos, banda de **2,4 GHz**
   (alcança mais longe que 5 GHz) e desligamento automático desativado.
2. Abra o aplicativo, escreva seu apelido e toque em
   **"Sou o líder da matilha"**.
3. Toque em **"Abrir a matilha"** e aceite os lobos que pedirem para entrar.

### Lobo

1. Entre no Wi-Fi do hotspot do líder. Se o Android avisar que a rede
   está sem internet, escolha manter conectado e desligue
   "alternar para dados móveis" / "Wi-Fi adaptável".
2. Abra o aplicativo, escreva seu apelido e toque em **"Sou um lobo"**.
3. Aguarde o líder aceitar você e comece a conversar.

## Recursos

- **Voz em grupo sem limite de pessoas**: entra quantos o hotspot do líder aguentar.
- **Funciona sem internet, sem chip e sem conta**: só o hotspot Wi-Fi de
  um celular Android.
- **Fone e intercomunicador Bluetooth de capacete**: a conversa passa
  para o fone automaticamente, microfone e alto-falante. Fone com fio
  também funciona.
- **Três modos de conversa**: Aberto (microfone abre ao falar, com
  detecção de voz), Apertar para falar e Pausado.
- **Volume de cada pessoa**: ajuste de 0% a 200% e "silenciar só para
  mim" por participante, só no seu celular e guardado pelo apelido.
- **Música junto**: o Spotify ou outro aplicativo de música pode reduzir
  o volume ou pausar quando alguém fala, e volta sozinho depois.
- **Reconexão automática**: quem fica para trás e volta ao alcance entra
  de novo sem pedir aprovação.
- **Leve**: cerca de 2 MB, funciona em praticamente qualquer Android 8+.
- **Gravação opcional, só o líder**: o líder pode gravar a conversa;
  todos veem o aviso "GRAVANDO" e ouvem um bipe. A gravação fica só no
  celular do líder.
- **Privado**: não há servidor nem login; nada sai da rede do hotspot.

## Perguntas frequentes

### Dá para usar como intercomunicador de capacete sem comprar aparelho?

Sim. Cada pessoa usa o próprio celular Android com um fone ou
intercomunicador Bluetooth de capacete. Um celular vira o centro do
grupo pelo hotspot Wi-Fi e os outros se conectam nele.

### Precisa de internet, chip ou plano de dados?

Não. A conversa anda só pela rede Wi-Fi local do hotspot. Funciona em
estrada sem sinal, trilha, fazenda ou qualquer lugar sem cobertura.

### Qual é o alcance?

É o alcance do Wi-Fi de um celular: algumas dezenas de metros, menos com
obstáculos, corpo e celular no bolso. O líder andando no meio do grupo
ajuda bastante. Para distâncias muito maiores, um intercomunicador de
hardware dedicado ainda alcança mais.

### Funciona no iPhone?

Como **lobo**, sim: existe o **Matilha Lobo para iPhone** (Flutter, pasta
`ios-lobo/`), que entra no hotspot de um alfa Android v3.0.3 ou v3.5.3 e
conversa com a matilha. Ele não é alfa e não liga hotspot. Não está na
App Store: o IPA não assinado fica nas Releases e a instalação é via
SideStore/AltStore com Apple ID gratuito (renovar a cada 7 dias) — veja
`ios-lobo/INSTALAR.md`. O alfa continua sendo um Android.

### Quantas pessoas podem conversar ao mesmo tempo?

Não há limite no aplicativo: entra quantos o hotspot do celular do
líder aguentar conectar. E o líder decide quem fala: pode bloquear o
microfone de qualquer participante, que continua só escutando, deixar
só algumas pessoas falando ou liberar todos.

### A conversa é gravada ou enviada para algum servidor?

Não há conta nem servidor: a voz anda só entre os celulares do grupo,
na rede do hotspot. A gravação é opcional e só o líder pode iniciar;
quando ele grava, todos veem "GRAVANDO" na tela e ouvem um bipe, e o
arquivo fica só no celular do líder.

## Limitações honestas

- **Líder fixo**: se o celular do líder desligar ou ele sair do rolê, o
  grupo para até alguém abrir uma nova matilha.
- **Bateria do líder**: é o celular que mais gasta. Saia com ela cheia.
- **Música com fone Bluetooth**: com o microfone do fone em uso, o
  Bluetooth entra em modo de ligação e a música cai para qualidade de
  telefone, mono. Limitação do Bluetooth, não do aplicativo.
- **Dois fones no mesmo celular**: só um microfone fala pelo grupo, o do
  fone escolhido pelo Android.
- **Sem criptografia** por enquanto: a senha do hotspot e a aprovação do
  líder são a barreira de entrada.

## Como compilar

Pré-requisitos: JDK 17 e Android SDK (plataforma 34).

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Tecnologia

Kotlin, Views programáticas e quase nenhuma biblioteca de terceiros.
`minSdk 26` (Android 8), `targetSdk 34`, voz por UDP na rede local com
quadros de 20 ms, sala de espera com aprovação do líder e reconexão
automática.

## Contribuindo

Veja [CONTRIBUTING.md](CONTRIBUTING.md). Ideias bem-vindas: eleição de
novo líder, codec Opus, criptografia da conversa e modo garupa.

## Apoie o projeto

O Matilha Intercom é gratuito e open source. Se ele ajudou no seu rolê,
apoie pelo LivePix: https://livepix.gg/malthers

GitHub: https://github.com/Malthers

## Licença

[MIT](LICENSE) — use, modifique e compartilhe.
