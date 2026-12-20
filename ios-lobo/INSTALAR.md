# Matilha Intercom — Lobo iPhone: como instalar e testar

O **Lobo iPhone** é só lobo: ele entra na matilha de um **alfa Android**
(v3.0.3 limite de 6 ou v3.5.3 sem limite). Não tem alfa, não liga hotspot
e **não vai para a App Store**.

Em qualquer caminho, o uso é o mesmo:

1. O alfa liga o hotspot Wi-Fi (2,4 GHz) no Android e abre a matilha.
2. No iPhone, entre nesse Wi-Fi nos **Ajustes**.
3. Abra o Matilha Lobo, escreva seu apelido e toque em **"Sou um lobo"**.
4. Aceite as permissões de **microfone** e de **rede local**.
5. Aguarde o alfa aceitar você. Pronto: conversa aberta, apertar para
   falar ou pausado.

**Teste decisivo:** conversar com a **tela apagada** e o **capacete
Bluetooth** conectado, sair do alcance e voltar (ele deve reconectar
sozinho, sem nova aprovação).

---

## A) Teste rápido no Android (prova do protocolo)

Serve para confirmar que o lobo Flutter conversa com o alfa de verdade,
antes de envolver um iPhone.

1. Instale o `MatilhaLoboFlutter-teste-android.apk` num Android reserva
   (permita instalar de fora da Play Store).
2. Num outro Android, abra o Matilha Intercom oficial como **alfa** e
   ligue o hotspot.
3. Conecte o Android de teste nesse Wi-Fi, abra o Lobo, toque em
   **"Sou um lobo"** e aceite no alfa.
4. Fale dos dois lados, teste os modos e saia/volte do alcance.

## B) iPhone via Mac/Xcode (amigo desenvolvedor Flutter)

É o caminho mais direto para o primeiro teste num iPhone real.

1. No Mac, instale Flutter e Xcode; clone/copie a pasta `ios-lobo/`.
2. `cd ios-lobo && flutter pub get`
3. Abra `ios/Runner.xcworkspace` no Xcode, escolha o time de
   desenvolvimento (Apple ID gratuito serve) e o iPhone conectado
   por cabo, com o modo desenvolvedor ativado.
4. `flutter run --release` (ou o botão Run do Xcode).
5. Com Apple ID gratuito, o aplicativo vale por **7 dias** no aparelho;
   depois é só rodar de novo para renovar.

## C) IPA pelo GitHub Actions + SideStore/AltStore

Para instalar sem Mac, usando o workflow que já está no projeto
(`.github/workflows/ios-ipa.yml`). Nada disso publica na App Store.

1. Quando o código estiver no repositório, rode o workflow
   **"iOS IPA (não assinado)"** na aba Actions (ou ele roda sozinho em
   push na pasta `ios-lobo/`).
2. Baixe o artefato `matilha-lobo-ios-ipa` e descompacte o `.ipa`.
3. Instale o **SideStore** ou **AltStore** no iPhone seguindo o guia
   oficial deles (precisa de um computador na primeira instalação).
4. Dentro do SideStore/AltStore, instale o `.ipa` com seu **Apple ID
   gratuito**.
5. A assinatura gratuita dura **7 dias**; o SideStore renova sozinho
   quando estiver na mesma rede do computador com o AltServer, ou
   renove manualmente no aplicativo. Limite da conta gratuita:
   3 aplicativos instalados por vez.

## D) TestFlight (se um dia houver conta de desenvolvedor)

Com a conta paga da Apple (US$ 99/ano), dá para distribuir pelo
**TestFlight** para até 10.000 testadores, sem aparecer na App Store.
É o caminho mais confortável para o grupo, mas não é obrigatório.

---

## Se não encontrar o alfa

- Confira se o iPhone está mesmo no Wi-Fi do hotspot do alfa (o iOS
  pode voltar para outra rede conhecida).
- Aceite a permissão de **rede local** (Ajustes → Matilha Lobo →
  Rede Local). Sem ela, o iPhone não fala com o alfa.
- Em **Opções avançadas** na tela inicial, informe o IP do alfa
  (geralmente `192.168.43.1` no hotspot Android).
- "Matilha cheia" significa que o alfa é da edição com limite de 6 e
  já lotou; peça para usarem a edição sem limite (v3.5.3).

© 2026 Malthers — MIT
