# AGENTS.md — Tradutor PJ

Contrato curto para qualquer agente (Claude, Codex, Gemini). O que não serve à maioria das tarefas fica em `docs/` e é lido só quando precisar.

## Fontes de verdade
- [ROADMAP.md](ROADMAP.md) → link numérico da fatia ativa ou índice da versão (`docs/roadmap/V02.md` a `V10.md`) → **só a ficha Mnn necessária**. V1.md e T0–T6 são históricos.
- [Base e lacunas](docs/roadmap/BASE.md), [arquitetura proposta](docs/roadmap/ARQUITETURA.md) e [aceite](docs/roadmap/ACEITE.md) para consulta pontual. Atualize ficha, índice da versão e resumo na raiz ao fechar cada checkpoint.
- `PRODUCT.md` — o que o app é e o que não é. `DESIGN.md` — a cara do app; leia antes de criar ou mudar tela.
- `docs/questionario/2026-12-08-tradutor-pj.md` — decisões D1–D16 (o porquê). Cite pelo número.
- [H1–H12](docs/questionario/2026-12-12-reestruturacao.md) orientam o produto e a sequência. [R1–R7](docs/questionario/2026-12-12-release.md) tratam da assinatura, identidade, Gemini e autorização de testes. Aplicar decisões mais recentes quando revisarem D1–D16.
- `design/telas/` e `design/ux/` são referências. Em conflito, H5 define Início, R4 antecipa Gemini e H10 amplia formatos e orientações.

## Stack
- Android, Kotlin, Jetpack Compose, Material 3. Explicadores em HTML autocontido dentro de WebView.
- Room para biblioteca, versões e preferências; HTML em arquivos no armazenamento do app.
- IA atrás de uma interface (`Ia`). ChatGPT/Codex (D16) e Gemini antecipado por R4 em `docs/questionario/2026-12-12-release.md`.
- Dados oficiais: API SGS do Banco Central (Selic, CDI, IPCA, TR), enviados à IA com data e código da série.
- Distribuição: APK assinado, instalado direto (D15). Chave de assinatura fora do repositório.

## Comandos
- Com JDK 17+ e SDK Android 36, rode `.\gradlew.bat :app:assembleDebug :app:testReleaseUnitTest :app:assembleRelease`. Configure ANDROID_HOME para a raiz do SDK.
- Debug usa o pacote separado `br.com.notefael.tradutorpj.qa` com geração sintética de consórcio. As palavras cota, offline e divergente simulam falhas. Use apenas dados fictícios, sem login. Release usa os provedores reais.
- Assinatura local em `~/.android/tradutor-pj-release/signing.properties`, com storeFile relativo à pasta, storePassword, keyAlias e keyPassword. Não versionar credenciais.
- Instalar com `adb -s emulator-5554 install -r app/build/outputs/apk/release/app-release.apk` após conferir o serial.

## Regras
1. Leia só o necessário: índice do roadmap + arquivo da fase atual; trecho em vez do arquivo inteiro.
2. Separe fato verificado, hipótese e sugestão. Confira o código antes de afirmar que algo existe.
3. Menor mudança correta. Sem abstração para necessidade hipotética. Melhoria fora do pedido vira sugestão.
4. `DONE` só com o aceite cumprido e evidência de agora (teste, captura, medição). Não executado é `NOT_RUN`.
5. Aceite que diz "o autor" exige o autor; outra IA no papel dele não cumpre.
6. Exigem aprovação humana: exclusões, ações irreversíveis, gastos, segredos, dados pessoais, publicação e decisões de produto.
7. Commit só quando o autor pedir; mensagens em português, no imperativo.

## Regras deste projeto
- Token OAuth só em armazenamento seguro do Android (Keystore). Nunca em log, backup, captura ou repositório.
- Todo explicador nasce **rascunho**; só o aprovado aparece em apresentar/compartilhar (D7).
- Todo explicador tem memória de cálculo com fonte (órgão, série, data) e o aviso fixo do rodapé (D15).
- Explicador salvo é HTML autocontido (CSS, JS e fontes embutidos) e abre offline (D15).
- Sem marca, logo ou cores de banco. Dados de exemplo e de teste sempre fictícios.
- Prompt de geração e modelo HTML base são versionados; mudou o texto, suba a versão e grave-a em cada explicador.
- Priorize a geração inédita com dois provedores na V0.2 e o ciclo até o cliente na V0.3. R7 mantém logins reais suspensos até liberação do autor. Não confundir acesso ao provedor com autorização para auditoria por segunda IA (H2).
- Pesquisa pública sem identidade do cliente. Anexos só saem após revisão e autorização (H8). Preserve o isolamento entre atendimentos (H9).
