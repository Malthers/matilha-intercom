# Matilha Intercom — Lobo iPhone (Flutter)

Documento extraído do código público do repositório `Malthers/matilha-intercom`
(branch `main`, commit `e9964e6e9b77efbc7382ef793c8f52e0a6ef8e44`), em 2026-12-18.
Compatível com as edições Android **v3.0.3** (limite de 6) e **v3.5.3** (sem limite):
o limite é aplicado só pelo alfa, então **um único lobo iPhone serve para as duas**.

## Ideia

- Android em Kotlin continua como está: alfa ou lobo.
- Novo aplicativo em **Flutter, somente lobo**, para iPhone.
- Sem publicação na App Store. Código e documentação no mesmo repositório do GitHub.
- O iPhone entra manualmente no Wi-Fi do hotspot do alfa Android e conversa
  com ele pelo mesmo protocolo UDP abaixo. Nada muda no aplicativo Android.

## Protocolo UDP (extraído de `net/Protocol.kt`, `net/ClientSession.kt`, `net/HostRelay.kt`)

- Transporte: UDP, porta **45454**, rede local do hotspot, sem internet.
- O alfa escuta em todas as interfaces na porta 45454 e responde ao IP/porta
  de origem de cada lobo. O lobo usa **um único socket** durante toda a sessão
  (não recriar o socket, para a porta de origem não mudar no meio da conversa).
- Descoberta do alfa pelo lobo Android: endereço do **gateway** do Wi-Fi
  (o próprio alfa), com opção de IP manual. No iPhone: obter o gateway da
  rede Wi-Fi atual; manter também o campo de IP manual como reserva.
- Pacote máximo: 8192 bytes.

### Cabeçalho fixo de 8 bytes (big-endian)

| Byte | Campo |
|---|---|
| 0 | magic `0x49` ("I") |
| 1 | tipo |
| 2 | senderId (0 = alfa, 1..254 = lobos) |
| 3 | flags (reservado, enviar 0) |
| 4–5 | sequência uint16 big-endian |
| 6–7 | reservado (enviar 0) |
| 8.. | payload |

Payloads de texto: UTF-8, campos separados por `\n`; linhas da lista de
participantes separadas por `\t`.

### Tipos de pacote

| Tipo | Nome | Direção | Payload |
|---|---|---|---|
| 1 | HELLO | lobo → alfa | `token\napelido` |
| 2 | WAITING | alfa → lobo | vazio (aguardando aprovação) |
| 3 | WELCOME | alfa → lobo | `seuId\n` + lista de participantes |
| 4 | REJECT | alfa → lobo | motivo: `recusado` ou `grupo-cheio` |
| 5 | PING | alfa → lobo | vazio, a cada 1 s |
| 6 | PONG | lobo → alfa | `bateria\nsinalDbm` |
| 7 | AUDIO | os dois sentidos | 1 quadro µ-law de 320 bytes |
| 8 | ROSTER | alfa → lobos | lista de participantes atualizada |
| 9 | BYE | os dois sentidos | vazio |
| 10 | REMOVE | alfa → lobo | motivo `removido` |
| 11 | RECORDING | alfa → lobos | `1` gravando, `0` parou |

Observação: no código Android atual, o tipo 11 (RECORDING) é enviado pelo alfa,
mas não está na lista de tipos aceitos pelo parser do lobo Android — ou seja,
o aviso de gravação pode não chegar ao lobo Android. O lobo iPhone deve
implementar o tipo 11 mesmo assim (não quebra nada e já fica certo se o
Android for corrigido).

### Fluxo do lobo

1. Token do aparelho: UUID permanente, salvo no aparelho (8–64 caracteres,
   letras, dígitos e `-`). É ele que permite voltar sem nova aprovação.
2. Apelido: no máximo 24 caracteres, sem caracteres de controle nem tab;
   vazio vira "Lobo".
3. Estado SEARCHING/WAITING: enviar HELLO a cada **1 s** para o gateway:45454.
4. WAITING = aguardando o alfa aceitar (o alfa repete o WAITING a cada 2 s).
5. WELCOME: primeira linha é o id do lobo (1..254); o resto é a lista.
   Estado vira CONNECTED. Logo em seguida o alfa manda um RECORDING com o
   estado atual da gravação.
6. CONNECTED: responder cada PING (1 s) com PONG `bateria\nsinal`.
   - Bateria: 0..100, ou -1 se desconhecida (iPhone consegue informar).
   - Sinal Wi-Fi em dBm: o iOS não expõe isso em API pública; enviar `0`
     (desconhecido), que o protocolo já aceita.
7. Sem nenhum pacote do alfa por mais de **4 s**: voltar a SEARCHING e
   reenviar HELLO (reconexão automática, sem nova aprovação, pelo token).
8. REJECT/REMOVE: parar de enviar HELLO e mostrar o motivo
   (`grupo-cheio` = limite da edição do alfa; `removido` = alfa removeu e
   bloqueou o token naquela sessão).
9. BYE do alfa: alfa fechou a matilha; voltar a procurar.
10. Ao sair: enviar BYE.
11. Áudio recebido: ignorar se o senderId for o próprio id. O alfa nunca
    devolve a voz de quem falou.
12. Lista de participantes (ROSTER/WELCOME), uma linha por pessoa:
    `id\tapelido\tconectado(0/1)\tmicBloqueado(0/1)\tbateria\tsinalDbm`.
    O alfa é sempre o id 0. `micBloqueado=1` significa que o alfa bloqueou
    o microfone daquele lobo: ele só escuta (o alfa descarta a voz dele).

### Áudio (extraído de `audio/Codec.kt` e `audio/AudioEngine.kt`)

- **16 kHz, mono, PCM16**, quadros de **20 ms = 320 amostras**.
- Codec **µ-law (G.711)**: cada amostra de 16 bits vira 1 byte;
  quadro de áudio = **320 bytes** exatos (pacote AUDIO com outro tamanho
  é descartado pelo alfa).
- µ-law padrão: bias `0x84`, clip `32635`, byte invertido (complemento),
  como no `MuLawCodec` do Android. Implementar igualzinho em Dart e testar
  com vetores conhecidos antes de qualquer tela.
- Sequência de áudio: uint16 com volta (wrap); o receptor descarta quadros
  atrasados/repetidos comparando com diferença serial.
- Jitter buffer por remetente: começar a tocar com ~3 quadros (~60 ms),
  guardar no máximo 12 quadros (~240 ms), misturar as vozes com ganho
  individual (0–200%, só neste aparelho) e limitador suave.
- Modos de conversa: Aberto (detecção de voz com pré-roll de 5 quadros =
  100 ms, para não cortar o começo da palavra), Apertar para falar e
  Pausado (não captura nem toca).
- Filtro de voz da v3.0.3/v3.5.3 (corta grave de vento/motor, nivela e
  limita picos) é aplicado antes de codificar, no aparelho de quem fala.
  No lobo iPhone é opcional na primeira versão; o protocolo não depende dele.

## Pontos específicos do iPhone

- Entrar no hotspot é manual, nos Ajustes do iOS. O aplicativo não liga
  hotspot e não precisa: ele é só lobo.
- Permissões: microfone e **rede local** (o iOS pergunta na primeira vez).
- Áudio em segundo plano com a tela apagada e capacete Bluetooth é o teste
  decisivo: sessão de áudio de conversa (playAndRecord, Bluetooth HFP),
  modo de fundo de áudio. Precisa ser provado num iPhone real antes de
  investir no resto.
- Música junto (reduzir/pausar) depende da sessão de áudio do iOS;
  tratar como recurso secundário, depois da voz funcionar.
- Distribuição sem App Store: o código fica no GitHub, mas instalar num
  iPhone normal exige assinatura — TestFlight com conta de desenvolvedor
  (sem aparecer na loja), sideload com reassinatura periódica, ou compilar
  no Xcode. Um arquivo no GitHub, sozinho, não instala como um APK.

## Organização proposta no mesmo repositório

- Pasta nova `ios-lobo/` com o projeto Flutter (só lobo) e este documento
  como `docs/PROTOCOLO.md` (ou dentro da própria pasta).
- **Uma** versão iPhone só, porque ela funciona com as duas edições Android.
  Sugestão de nome: release **`v3.5.3-ios.1`** — "lobo iPhone compatível com
  o alfa Android v3.0.3 e v3.5.3". Não duplicar os APKs Android nessa
  release; só apontar para as releases v3.0.3/v3.5.3 que já existem.
- Nada é enviado ao GitHub sem autorização e sem o teste num iPhone real.

## Ordem de construção sugerida

1. Codec µ-law em Dart + testes com vetores do Android.
2. Cliente UDP do protocolo (HELLO/WAITING/WELCOME/PING/PONG/ROSTER/BYE)
   testável contra um alfa Android de verdade.
3. Áudio: captura 16 kHz mono, quadros de 20 ms, jitter buffer e mistura.
4. Teste decisivo no iPhone: tela apagada + capacete Bluetooth + sair e
   voltar do alcance (reconexão pelo token).
5. Telas no visual do Matilha (apelido, espera, conversa, modos) e
   documentação final para o repositório.

© 2026 Malthers — MIT, como o restante do projeto.
