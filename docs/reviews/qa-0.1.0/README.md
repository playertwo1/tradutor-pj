# Tradutor PJ 0.1.0 · QA de 12/12/2026

Emulador golfinho_api36, serial emulator-5554. Somente dados fictícios. R7 mantém login real fora desta rodada. As verificações cobrem vários builds da versão 0.1.0. A assinatura e a instalação abaixo são do APK final.

## Artefato

- Pacote br.com.notefael.tradutorpj, código 1. APK em `app/build/outputs/apk/release/app-release.apk`.
- SHA-256 EE8620D093B5E415499468A5F84B22695B418248DD69113E7399E91AC09BF5B9. Confere com o APK instalado.
- `.\gradlew.bat :app:assembleDebug :app:testReleaseUnitTest :app:assembleRelease` retornou BUILD SUCCESSFUL in 1m 19s. Oito testes, nenhuma falha, erro ou teste ignorado.
- `apksigner verify --verbose app/build/outputs/apk/release/app-release.apk` confirmou v2, um signatário.
- `adb -s emulator-5554 install -r app/build/outputs/apk/release/app-release.apk` retornou Success.
- `adb -s emulator-5554 shell am start -W -n br.com.notefael.tradutorpj/.MainActivity` retornou Status ok, COLD, TotalTime 586 ms. Sem registro do pacote no buffer de crashes consultado.

## Evidências por tela

PASS local significa que a interação indicada foi observada. QA identifica o pacote separado com geração sintética. O texto da resposta de teste foi encontrado apenas no DEX de debug. O aceite visual do autor continua pendente.

| Stitch | Resultado | Observação |
|---|---|---|
| 01 | PASS local / login NOT_RUN | Boas-vindas, dois provedores, acesso offline. ChatGPT abriu a configuração inicial do Chrome. |
| 02 | PASS local | [Biblioteca clara](claro.png) e [escura](biblioteca.png). Dois aprovados após reiniciar. [Fonte 200%](fonte.png). |
| 03 | PASS local | Biblioteca vazia antes da importação. |
| 04 | PASS local | Pedido digitado e seleção de produto. |
| 05 | Parcial | [Permissão fechada](negado.png), digitação disponível. Ditado real NOT_RUN. |
| 06 | PASS QA | [Conferência](conf.png) com reserva editável. |
| 07 | PASS local | Documento fictício bloqueado e removido antes de gerar. |
| 08 | PASS QA | [Gerando](gerando.png), cancelamento disponível. |
| 09 | PASS local | Rascunho importado. [Consórcio aprovado](final.png) de R$ 200 mil, 120 meses, 16% e reserva de 2%, parcela R$ 1.966,67. |
| 10 | PASS local | Rascunho SAC × Price importado com primeira SAC R$ 6.233,33 e Price R$ 5.013,63. |
| 11 | PASS local | [Memória após ajuste](memoria.png), fórmula e valores atualizados. |
| 12 | PASS QA | [Ajuste](ajuste.png) para linguagem mais simples. |
| 13 | PASS QA | [Versão 2 aprovada](salvo.png). |
| 14 | PASS local | Detalhe, data, ações e [cinco aberturas em modo avião](offline.png). |
| 15 | PASS local | [Apresentação](apresentar.png) sem selo ou edição. |
| 16 | PASS local | [Envio](compartilhar.png), folha Android para PDF e HTML, [prévia do PDF](pdf.png) com aviso. Sem envio externo. |
| 17 | PASS local | Temas, formatos e importação do arquivo de testes. Exportação JSON com duas fichas, versões de prompt e modelo. |
| 18 | PASS local | Privacidade em tema escuro e lista de dados proibidos. |
| 19 | PASS QA | [Falha de rede simulada](semrede.png). |
| 20 | PASS QA | [Cota simulada](cota.png), troca para Gemini preservou o pedido. |
| 21 | PASS QA | [Conta divergente](conta.png) bloqueada antes de apresentar. |

## Tempos e pendências

No APK final, o intervalo entre iniciar o toque ADB no detalhe e obter a captura com gráfico visível foi 0,75 / 0,75 / 0,72 / 0,77 / 0,64 s. A medição inclui transporte e captura. Na rodada anterior, uma captura levou 11,44 s. O modo avião foi desativado, a escala de fonte voltou a 1,0 e o tema voltou a Sistema.

NOT_RUN para OAuth autenticado, geração real com SGS, renovação da sessão, 403 real do Gemini, ditados do autor, TalkBack falado, análise integral de contraste, envio pelo WhatsApp e leitura em outro celular. O fluxo usa JSON estruturado e um modelo HTML local versionado. Produtos adicionais usam cenários selecionáveis. O PDF tem texto e valores, sem gráficos interativos. As medições no telefone do autor e o mês de uso da T5 continuam pendentes.
