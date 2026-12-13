# Como verificar e fechar uma fatia

[Índice](../../ROADMAP.md) · [Base 0.1.0](BASE.md) · [Decisões](../questionario/2026-12-12-reestruturacao.md)

## Regras de execução

1. Abrir a ficha numerada. Conferir pré-requisitos, mudanças locais e divergências no código. O número indica a ordem recomendada. Trabalho independente pode avançar quando a dependência correspondente estiver satisfeita. Integração pendente continua pendente.
2. Trabalhar com dados fictícios em perfil ou instalação descartável. Não limpar dados, substituir chaves, gastar, acessar contas, publicar, enviar a terceiros ou criar commits sem autorização aplicável. R7 mantém login real suspenso. O autor deve realizar os aceites pessoais.
3. Executar cada verificação da ficha. Marcar uma caixa somente com evidência atual. Registrar PASS para comportamento observado, FAIL para divergência e NOT_RUN para não executado, com motivo. “Existe no código” e “passou em QA” não demonstram serviço real.
4. Registrar em `docs/reviews/Mnn.md` o caso, os comandos e a evidência. Remover identificadores, credenciais, conteúdo privado e parâmetros de autenticação das capturas. Não versionar arquivos gerados de clientes.
5. Fechar CP-Mnn quando o aceite inteiro estiver demonstrado. Atualizar estado na ficha, tabela da versão e posição no índice raiz. Usar Não iniciada, Em andamento ou Concluída com data. Em bloqueio, registrar o motivo e o que ainda pode avançar.
6. A última ficha de cada versão integra as anteriores. Não promover um APK de teste para substituir o release. O histórico de cada versão deve permitir distinguir regressão antiga, nova e corrigida.

## Registro mínimo por execução

| Campo | Preencher |
|---|---|
| Identificação | Fatia, data, responsável, versão, variante e revisão do código. Se houver mudanças sem commit, listar arquivos relevantes e hash do APK |
| Ambiente | Windows, JDK, SDK, Android/API, aparelho ou emulador, orientação, tema, escala, rede e provedor simulado ou autenticado |
| Passos | Entrada fictícia, ação exata, resultado esperado, observado e método de medição |
| Provas | Comandos, códigos de saída, totais de testes e caminhos de artefatos ou capturas sem dados sensíveis |
| Pendência | PASS, FAIL ou NOT_RUN por caso, causa conhecida ou hipótese, correção e repetição |
| Autor | Quando exigido, data e decisão do autor. Não registrar nome do cliente ou documentos pessoais na evidência compartilhada |

## Build e instalação no Windows

Executar na raiz. Ajustar o serial ao emulador autorizado e ao SDK instalado. Somente instalar sobre dados de teste compatíveis. Se a assinatura for diferente, parar e preservar o acervo.

~~~powershell
git status --short
java -version
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug :app:testReleaseUnitTest :app:assembleRelease
$apk = 'app/build/outputs/apk/release/app-release.apk'
Get-FileHash -Algorithm SHA256 -LiteralPath $apk
adb devices
~~~

Conferir os XMLs da execução em `app/build/test-results/testReleaseUnitTest/`. Localizar o apksigner da versão instalada em `ANDROID_HOME\build-tools`. Não imprimir propriedades de assinatura ou variáveis de ambiente completas.

~~~powershell
apksigner verify --verbose $apk
adb -s emulator-5554 install -r $apk
adb -s emulator-5554 shell am start -W -n br.com.notefael.tradutorpj/.MainActivity
adb -s emulator-5554 shell pm path br.com.notefael.tradutorpj
~~~

Calcular o SHA-256 do caminho retornado de base.apk no dispositivo e comparar com o arquivo do build. Registrar o tempo de início da Activity separado da abertura do explicador. Em atualização, comparar antes e depois as fichas, versões e preferências. Reinstalar sem manter os dados não comprova migração.

## Casos de controle

| Entrada sintética | Conferência independente | Falha que o ensaio deve revelar |
|---|---|---|
| Consórcio, R$ 200 mil, 120 meses, administração total 16%, fundo 2%, lance 20% | 200.000 × 1,18 ÷ 120 = R$ 1.966,67. Lance R$ 40 mil. Sem fundo dá R$ 1.933,33 | Ignorar a reserva ou embutir o lance na parcela sem premissa |
| Financiamento, R$ 200 mil, 60 meses, 1,45% ao mês | Primeira SAC R$ 6.233,33. Price R$ 5.013,63. Juros zero exigem ramo sem divisão por zero | Misturar períodos, confundir taxa e fração ou arredondar cedo |
| Máquina CNC de R$ 350 mil | Comparar três cenários com operação, financiamento e receita incremental separados. Explicitar qual fluxo mede o retorno e evitar dupla contagem | Mostrar prazo finito quando o acumulado não se recupera, usar conteúdo estático ou modelo preparado para a demonstração |
| Tema surpresa após congelar o APK | Autor escolhe assunto sem componente específico. Alterar dois parâmetros e conferir dois efeitos em valores, gráfico e memória | Troca de título em simulador preexistente |
| Atendimento A e B | Marcadores fictícios diferentes. Gerar, ajustar, auditar e exportar B sem incluir os dados de A | Compartilhar notas, anexos, dados proibidos ou contexto sem autorização |

## Metas e limites

- Geração medida da confirmação ao rascunho utilizável, abertura da seleção até o primeiro controle funcional. Registrar o que foi incluído, número de tentativas, falhas e mediana. Captura ADB é observação auxiliar. Não equivale à latência interna.
- M19 exige cinco aberturas no telefone do autor. M22 é o primeiro atendimento e aciona a revisão em duas semanas. M59 mede quatro semanas consecutivas, com ao menos duas conversas por semana, medianas de geração até 60 s e abertura até 5 s e compreensão de custo e risco em ao menos metade.
- Quando o gerador, o revisor ou uma origem oficial não estiver disponível, reproduzir o erro com dados sintéticos e registrar a integração correspondente como NOT_RUN. Nunca inferir consentimento a partir da passagem do tempo.
