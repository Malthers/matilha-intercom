<!--
Copyright (c) 2026 Malthers
Matilha Intercom — intercomunicador de moto sem internet.
Licensed under the MIT License. See the LICENSE file.
-->

# Mudanças

## 3.0.3 e 3.5.3 — 16/12/2026

- **Qualidade de voz**: corta o grave do vento e do motor (passa-alta
  de 120 Hz), nivela quem fala baixo ou alto e limita picos para a voz
  não estourar. Sem biblioteca nova, custo de bateria desprezível.

## 3.0.2 e 3.5.2 — 16/12/2026

- **Aviso de alcance**: quando alguém sai do alcance, dois bipes graves
  e aviso na tela com o nome; quando volta, dois bipes agudos e aviso
  de retorno. Vale para o alfa e para os lobos.
- Logo dentro do aplicativo **sem fundo**, recortada com transparência
  de verdade.

## 3.0.1 e 3.5.1 — 16/12/2026

- Bateria e sinal dos participantes com **indicadores desenhados no
  visual do aplicativo** (pilha com nível colorido e barrinhas de
  sinal), sem emoji.

## 3.0.0 e 3.5.0 — 16/12/2026

- **Visual novo**: identidade própria (lobo geométrico de perfil, textura
  de mapa, laranja só para ação e verde-lima para "falando"), abas
  **Conversa** e **Ajustes** dentro da matilha, avatar com anel em quem
  fala, passos numerados como trilha, ajuda em seções que expandem,
  gravações com ondinhas de voz e transições suaves entre telas e abas.
- **Bateria e sinal de cada participante** na lista: a bateria de todos
  e a força do sinal Wi-Fi de cada lobo (forte, médio ou fraco),
  viajando no sinal de presença que já existia, sem custo de rede.
- Botão **Sair da matilha** na aba Conversa.
- Texto de privacidade da Ajuda corrigido: a conversa só é gravada se
  o alfa iniciar a gravação, com todos avisados.

## 2.0.3 e 2.5.3 — 16/12/2026

- O botão **Gravações** saiu do painel da conversa e foi para a tela
  do alfa, junto das configurações do hotspot e de "Abrir a matilha".
- **Líder virou alfa** em toda a interface: "Sou o alfa da matilha",
  "Alfa da matilha", mensagens e ajuda.
- Tocar uma gravação agora mostra **barra de progresso e o tempo**
  (atual/total), com pausar/continuar e arrastar para pular.

## 2.0.2 e 2.5.2 — 16/12/2026

- **Gravação da conversa, só o líder**: botão de gravar apenas na tela
  do líder; todos veem "● GRAVANDO" e ouvem um bipe ao começar e ao
  parar, inclusive quem entra durante a gravação. Arquivo WAV só no
  celular do líder, com tela de gravações para tocar, compartilhar e
  apagar. Não grava com menos de 200 MB livres, avisa abaixo de
  100 MB e para sozinho abaixo de 50 MB.

## 2.0.1 e 2.5.1 — 16/12/2026 (em teste, ainda não publicado)

- **Volume individual por participante**: na lista de quem está na
  matilha, cada pessoa tem um controle de volume de **0% a 200%**
  (padrão 100%, toque longo volta para 100%) e um botão
  **"Silenciar só para mim"**. Vale só no seu celular — não muda o
  que os outros ouvem nem o repasse do líder — e o ajuste fica
  guardado pelo apelido, voltando quando a pessoa reconectar.
- A mistura de vozes ganhou um limitador suave: dois lobos a 200%
  falando juntos não estouram a soma.
- 2.0.1 é a edição normal (limite de 6 pessoas) e 2.5.1 a sem limite.

## 2.0.0 e 2.5.0 — 16/12/2026

- **Duas edições do mesmo código**: edição normal **2.0.0**, limitada a
  **6 pessoas** (o líder conta como 1), e edição **2.5.0 sem limite**,
  para quantos o hotspot do líder aguentar. A tela inicial mostra qual
  edição é, e um lobo de uma edição entra na matilha de líder da outra.
- Na edição sem limite, com mais de 10 celulares conectados o líder vê
  um aviso de que o hotspot pode não aguentar, sem bloquear ninguém.
- Inclui a correção da música das versões 1.0.1/1.5.1.

## 1.0.1 e 1.5.1 — 16/12/2026

- **Correção da música**: no modo "Pausar quando alguém fala", alguns
  aplicativos de mídia pausavam e não retomavam sozinhos depois da
  conversa. Agora o Matilha lembra se a música estava tocando e manda
  o play de volta quando a voz para. Só retoma o que ele mesmo pausou.
- 1.0.1 é a edição normal (limite de 6 pessoas) e 1.5.1 a sem limite.

## 1.5.0 — 15/12/2026

- **Sem limite de participantes**: saiu o teto de 6 pessoas. Entra
  quantos o hotspot do líder aguentar.
- **Controle de microfones pelo líder**: bloquear o microfone de
  qualquer lobo (a pessoa continua só escutando), deixar só algumas
  pessoas falando, "Só eu falo" para bloquear todos e "Liberar todos".
- O lobo bloqueado vê na tela que o microfone foi bloqueado pelo líder.

## 1.0.0 — 15/12/2026

Primeira versão pronta para uso, com a identidade visual definitiva:

- Logo oficial: lobo geométrico laranja de frente com ondas de som
  verde-limão, fundo transparente e sem moldura, no ícone do aplicativo
  e no topo das telas.
- Tela inicial refeita: linguagem natural, botões de líder/lobo com a
  explicação dentro, exemplo de apelido genérico ("Ex.: Pedro").
- Botão **Apoie** na tela inicial, abrindo o GitHub do projeto
  (github.com/Malthers) e o LivePix (livepix.gg/malthers).
- Telas de líder, lobo, conversa e ajuda com o mesmo visual.
- Nenhuma mudança no funcionamento aprovado nos testes (voz, distância,
  música, reconexão e fone Bluetooth).

## 0.1.1 — 15/12/2026

Correção do fone Bluetooth, a partir do primeiro teste em celulares reais
(distância, música e reconexão aprovados na 0.1.0; backup daquela versão
guardado antes desta mudança):

- Ao conectar intercomunicador/fone Bluetooth ou fone com fio, a conversa
  passa para ele sozinha — microfone e alto-falante — mesmo com a matilha
  já aberta. Antes, a escolha era feita uma única vez na abertura e o
  áudio podia ficar preso no fone de chamada do celular.
- O roteamento vigia aparelhos que conectam/desconectam, tenta de novo nos
  primeiros segundos (o perfil de ligação Bluetooth pode demorar a
  aparecer) e reafirma a rota periodicamente durante a sessão.
- Sem fone conectado, a conversa sai pelo alto-falante do celular, nunca
  pelo fone de chamada.
- Fone só de escuta (Bluetooth sem microfone de ligação ou com fio comum)
  recebe a conversa; o microfone usado é o do celular.
- Permissões Bluetooth legadas declaradas para Android anterior ao 12.
- Ajuda do aplicativo explica conferir a opção de chamadas do
  intercomunicador nas configurações de Bluetooth.

## 0.1.0 — 15/12/2026

Primeira versão: lobo/líder da matilha, sala de espera com aprovação,
voz em grupo pelo hotspot Wi-Fi do líder (até 6 pessoas), reconexão
automática, modos Aberto/Apertar para falar/Pausado e música de fundo
com reduzir/pausar/não afetar.
