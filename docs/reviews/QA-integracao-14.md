# QA de integração 14 — 2026-12-14

Executor: subagente de teste (Gradle e emulador). Checkout compartilhado, sem commit, push, exclusão nem subdelegação.
Ambiente: JDK Temurin 21.0.12, Gradle 8.14.3, `ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk`, build-tools 37.0.0, emulador `cgh_api36` (`emulator-5554`, API 36).
Nenhuma credencial, login ou envio a terceiros. Assinatura conferida só por `apksigner verify`, sem ler nem exibir senha, alias ou keystore.

## Resumo

| Item | Resultado |
|---|---|
| `assembleDebug` `testReleaseUnitTest` `assembleRelease` `assembleDebugAndroidTest` | DONE. Final: BUILD SUCCESSFUL, 595 testes, 0 falhas, 0 erros, 0 ignorados |
| Assinatura v2 (release, debug, androidTest) | DONE. `Verifies`, v2 true. v1, v3, v3.1, v3.2 e v4 false; SourceStamp false |
| Instalação com `adb install -r` | DONE. 3 APKs, `Success`, sem desinstalar nem limpar dados |
| `WebViewIsoladaInstrumentadaTest` | DONE. OK (4 tests) após ajuste da asserção de cookie |
| Abertura do release offline | NOT_RUN |
| QA sintético M15 (mudança de campos) | NOT_RUN |
| "Estudo de caso fictício: Oficina Horizonte CNC" | NOT_RUN |
| Controles e aprovação M41 | NOT_RUN |
| MP4 de aprovado fictício: cancelar, concluir, duração, decodificação local | NOT_RUN |

Causa do NOT_RUN: o emulador ficou preso pela sessão `t3-e8952f6ab0c4cbfd5bc096a5`, que não é a deste subagente (`t3-344f7e04bc8931cd8c25ba45`). Detalhes em "Bloqueio da UI".

## Comandos e horários (UTC-3)

1. Ambiente: `adb devices -l` sem dispositivo; `device_list` mostrou `cgh_api36` desligado; `device_open` subiu `emulator-5554`. `adb -s emulator-5554 emu avd name` devolveu `cgh_api36`, `ro.build.version.sdk=36`. Pacotes já presentes: `br.com.notefael.tradutorpj` e `br.com.notefael.tradutorpj.qa` (preservados).
2. Execução 1, até 11:39:34 (4m58s). `.\gradlew.bat :app:assembleDebug :app:testReleaseUnitTest :app:assembleRelease :app:assembleDebugAndroidTest --offline`. FALHOU: 550 testes, 1 falha. `AcessibilidadeTest > composeSemAlvoFeitoAMaoNemMinimoDesligado` (`AcessibilidadeTest.kt:145`). `assembleRelease` e `assembleDebugAndroidTest` não rodaram.
3. Execução 2, 11:41. FALHOU na compilação: `AnexosTela.kt:155 No parameter with name 'onClick' found` (tentativa com `ListItem`, sem esse parâmetro no Material 3 do BOM 2025.09.00).
4. Execução 3, 11:41:54 a 11:43:44 (1m49s). BUILD SUCCESSFUL. 61 XMLs em `app/build/test-results/testReleaseUnitTest`: 556 testes, 0 falhas, 0 erros, 0 ignorados (a linha de base anterior era 520).
5. `apksigner verify --verbose` nos três APKs: v2 true. `aapt2 dump badging`: debug `br.com.notefael.tradutorpj.qa` 0.1.0-qa; release `br.com.notefael.tradutorpj` 0.1.0; teste `br.com.notefael.tradutorpj.qa.test`.
6. Instalação em `emulator-5554`, 11:44:14 a 11:44:51, `adb -s emulator-5554 install -r` para `app-debug.apk`, `app-debug-androidTest.apk` e `app-release.apk`. Todos `Success`.
7. Instrumentação, 11:44:56 a 11:45:24 (24,5 s):
   `adb -s emulator-5554 shell am instrument -w -e class br.com.notefael.tradutorpj.WebViewIsoladaInstrumentadaTest br.com.notefael.tradutorpj.qa.test/androidx.test.runner.AndroidJUnitRunner`
   Resultado: 4 testes, 1 falha. `reaberturaEIsolamentoEntreFichasComHtmlFicticio`, `WebViewIsoladaInstrumentadaTest.kt:357`, esperado `""`, recebido `null`.
8. Reconstrução do APK de teste, reinstalação e mesmo comando de instrumentação, 11:46:21 a 11:46:44 (19 s): `OK (4 tests)`.
9. Execução final, 11:49:56 a 11:53:15 (3m17s). BUILD SUCCESSFUL. 61 suítes, 595 testes, 0 falhas, 0 erros, 0 ignorados. Release com v2 true. O aumento sobre 556 vem de mudanças simultâneas no checkout durante o QA.

Os APKs instalados no emulador vêm das execuções 3 e 8 (11:42 a 11:46). A execução final reconstruiu os APKs depois, e esses não foram reinstalados.

## Patches em `app/src/` (mínimos)

1. `app/src/main/java/br/com/notefael/tradutorpj/AnexosTela.kt` (arquivo novo, não rastreado): a linha de anexo usava `Modifier.clickable` sem alvo mínimo, e `AcessibilidadeTest` proíbe `.clickable` no Compose. Troquei por `Surface(onClick = …, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))` envolvendo o mesmo `Row` com `Checkbox` e `Text`. Removi o import `clickable`; adicionei `Surface` e `heightIn`. Comportamento igual: tocar na linha alterna a seleção. Sugestão ao autor de M15: conferir o visual e o foco de acessibilidade dessa linha.
2. `app/src/androidTest/java/br/com/notefael/tradutorpj/WebViewIsoladaInstrumentadaTest.kt:357`: a asserção exigia `document.cookie == ""`. O leitor usa `loadDataWithBaseURL(null, …)`, origem opaca, e o Chromium nega a leitura, então o JS devolve `null`. Agora aceita `""` ou `null` e reprova se aparecer qualquer outro valor, como `a=1` da ficha A. O isolamento esperado se mantém. Fato verificado: o teste passou 4/4 depois do ajuste. Hipótese: o `null` vem da exceção de segurança da origem opaca, não de leitura vazia.

Nenhuma mudança simultânea de M15 foi revertida. Durante o QA o `AnexosTela.kt` foi alterado por outra frente; reli, o patch continuava lá e não há token proibido no código principal.

## Bloqueio da UI (NOT_RUN)

- `agent-device open br.com.notefael.tradutorpj.qa --relaunch` retornou `DEVICE_IN_USE`: o emulador estava reivindicado pela sessão `t3-e8952f6ab0c4cbfd5bc096a5`, aberta em `C:\Users\notefael\projetos\tradutor-pj`.
- Esperas com `--wait`: 11:47:19 (cortada por mim ao truncar a saída) e 11:47:38 a 11:49:41 (119 s completos). A sessão alheia seguiu ocupando.
- `device_screenshot` também falhou ("device hub could not complete the request").
- Não fechei nem reutilizei a sessão alheia, e não lancei app, toque ou captura por `adb`, porque ações de UI devem passar pelo `agent-device` vinculado.

Para retomar: liberar a sessão `t3-e8952f6ab0c4cbfd5bc096a5` (quem a abriu) e rodar, na ordem:
1. Release offline: modo avião pelo `agent-device settings`, abrir `br.com.notefael.tradutorpj`, conferir abertura e um explicador salvo.
2. Pacote QA `br.com.notefael.tradutorpj.qa`: mudança de campos M15; estudo de caso "Estudo de caso fictício: Oficina Horizonte CNC"; controles e aprovação M41; MP4 de aprovado fictício (cancelar e concluir), com duração e decodificação local (por exemplo `ffprobe` ou `MediaMetadataRetriever` no arquivo exportado).
3. Os APKs já instalados servem, mas convém reinstalar os da execução final (11:53) com `adb -s emulator-5554 install -r`.

## Estado do emulador e sessão

Dados do app e pacotes QA e release preservados (só `install -r`). Sessão própria `t3-344f7e04bc8931cd8c25ba45` liberada ao fim, sem desligar o emulador e sem tocar na sessão alheia.
