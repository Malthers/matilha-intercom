<!--
Copyright (c) 2026 Malthers
Matilha Intercom — intercomunicador de moto sem internet.
Licensed under the MIT License. See the LICENSE file.
-->

# Contribuindo com o Matilha Intercom

Obrigado por querer ajudar a matilha! 🐺

## Antes de começar

- O projeto é Kotlin puro, sem bibliotecas de terceiros (só AndroidX
  core-ktx). Prefira soluções simples e que funcionem em Android antigo
  (`minSdk 26`): o objetivo é rodar em praticamente qualquer celular.
- A interface é em português do Brasil; os identificadores de código, em
  inglês.
- Nada de internet, conta, servidor ou API externa na experiência
  principal: a conversa acontece só entre os celulares do grupo.

## Rodando os testes

```bash
./gradlew testDebugUnitTest assembleDebug
```

Inclua testes unitários para lógica pura nova (protocolo, codec, regras da
sala de espera). Hotspot, microfone, Bluetooth e alcance só se validam em
aparelho real — conte no seu relato o que foi testado em celular de
verdade e o que não foi.

## Relatando problemas

Informe: modelo do celular, versão do Android, quem era o líder, o que
aconteceu e o que você esperava. Se envolver alcance, diga a distância
aproximada e onde o celular estava (bolso, suporte, mochila).
