# Matilha Lobo — como instalar no iPhone

O Matilha Lobo para iPhone **não está na App Store**. O arquivo de instalação
é o `matilha-lobo-ios.ipa` da release **v3.5.3-ios.1** no GitHub:
https://github.com/Malthers/matilha-intercom/releases

O IPA sai **não assinado**. Quem assina é o seu próprio Apple ID gratuito,
através do **SideStore**. Não precisa da conta paga de desenvolvedor
(US$ 99/ano). Em troca, a assinatura vale **7 dias** e precisa ser renovada
— o SideStore renova pelo próprio iPhone, sem computador, depois da primeira
configuração.

> O lobo de iPhone só entra como **lobo**: quem liga o hotspot e abre a
> matilha continua sendo um Android (alfa v3.0.3 ou v3.5.3).

## O que você precisa

- Um iPhone
- Um computador (Windows ou Mac) **só na primeira vez**, com cabo USB
- Um Apple ID gratuito (pode ser um reserva, só para isso)
- Wi-Fi ligado no iPhone durante a instalação e as renovações

## Parte 1 — Instalar o SideStore (uma vez só)

1. No iPhone, instale o **LocalDevVPN** pela App Store, abra e toque em
   **Connect**. Ele precisa estar conectado sempre que o SideStore instalar
   ou renovar algum app.
2. No computador, baixe o **iloader** (ferramenta oficial do SideStore):
   https://github.com/nab138/iloader/releases
   - No Windows, instale antes o iTunes do site da Apple (não o da
     Microsoft Store), para os drivers do iPhone.
3. Conecte o iPhone no computador pelo cabo, desbloqueie e toque em
   **Confiar** neste computador.
4. Abra o iloader, entre com seu Apple ID (o e-mail é sensível a maiúsculas),
   selecione o iPhone e escolha **Install SideStore (Stable)**.
5. No iPhone: **Ajustes → Geral → VPN e Gerenciamento de Dispositivo**,
   toque no seu Apple ID e em **Confiar**.
6. Ative o **Modo de Desenvolvedor**: **Ajustes → Privacidade e Segurança →
   Modo de Desenvolvedor → Ativar**. O iPhone reinicia; confirme ao ligar.
7. Com o LocalDevVPN conectado, abra o **SideStore**, entre com o mesmo
   Apple ID, vá em **My Apps** e toque no contador **7 DAYS** ao lado do
   SideStore para concluir a configuração. Se ele perguntar sobre
   certificado, toque em **Yes / Refresh Now**.

Guia oficial do SideStore: https://docs.sidestore.io

## Parte 2 — Instalar o Matilha Lobo

1. No iPhone, baixe o `matilha-lobo-ios.ipa` da release v3.5.3-ios.1:
   https://github.com/Malthers/matilha-intercom/releases
2. Abra o **LocalDevVPN** e toque em **Connect**.
3. Abra o **SideStore → My Apps → +** e selecione o arquivo
   `matilha-lobo-ios.ipa` baixado.
4. Aguarde a instalação. O ícone do **Matilha Lobo** aparece na tela inicial.

Com Apple ID gratuito dá para ter até 3 apps assinados ao mesmo tempo
(SideStore + Matilha Lobo = 2, sobra um).

## Parte 3 — Renovar a cada 7 dias

- Antes de vencer, abra o **LocalDevVPN (Connect)** e depois o
  **SideStore → My Apps → Refresh All**. Pronto: mais 7 dias, sem computador.
- Se passar dos 7 dias, o app não abre mais, mas **não perde nada**:
  é só renovar pelo SideStore que ele volta.
- Dica: crie uma automação diária no app **Atalhos** para executar o
  **Refresh All Apps** do SideStore sozinho, num horário em que o iPhone
  esteja no Wi-Fi.

## Parte 4 — Usar com a matilha

1. No Android do alfa: ligue o hotspot em **2,4 GHz** e abra a matilha
   (v3.0.3 ou v3.5.3).
2. No iPhone: **Ajustes → Wi-Fi** e entre na rede do hotspot do alfa
   (o iPhone vai avisar que não há internet — é normal, toque em
   **Continuar sem internet** se aparecer).
3. Abra o **Matilha Lobo**, escreva seu apelido e toque em **Sou um lobo**.
4. Aceite as permissões de **microfone** e **rede local**.
5. Aguarde o alfa aceitar. Depois disso, reconecta sozinho ao voltar
   para o alcance do hotspot.
6. Conecte o capacete Bluetooth antes de sair; a conversa continua com a
   tela apagada.

## Problemas comuns

- **O app não abre / "desenvolvedor não confiável"**: repita o passo 5 da
  Parte 1 (Confiar no Apple ID) e confira o Modo de Desenvolvedor ligado.
- **SideStore não instala nem renova**: LocalDevVPN conectado? Wi-Fi ligado?
  Desligue VPNs de verdade e bloqueadores durante a renovação.
- **Erro de pairing file**: acontece depois de atualizar ou restaurar o
  iPhone. Conecte no computador e refaça a Parte 1 com o iloader.
- **Não acha a matilha**: confira se o iPhone está mesmo no Wi-Fi do alfa
  (e não em outra rede), hotspot em 2,4 GHz e permissão de rede local
  aceita. Se precisar, informe o IP do alfa manualmente no app.
- **Scarlet e similares**: instalam sem computador, mas usam certificados
  de terceiros que a Apple pode revogar a qualquer momento — aí o app para
  de abrir. Por isso o caminho recomendado é o SideStore, com seu próprio
  Apple ID.

---
© 2026 Malthers — Matilha Intercom, licença MIT.
