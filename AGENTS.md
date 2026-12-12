# AGENTS.md — Tradutor PJ

Contrato curto para qualquer agente (Claude, Codex, Gemini). O que não serve à maioria das tarefas fica em `docs/` e é lido só quando precisar.

## Fontes de verdade
- `ROADMAP.md` → `docs/roadmap/V1.md` (índice) → **só o arquivo da fase atual** em `docs/roadmap/v1/`.
- `PRODUCT.md` — o que o app é e o que não é. `DESIGN.md` — a cara do app; leia antes de criar ou mudar tela.
- `docs/questionario/2026-12-08-tradutor-pj.md` — decisões D1–D16 (o porquê). Cite pelo número.
- `design/telas/` e `design/ux/` — protótipo aprovado e estados/microcopy definitivos.

## Stack
- Android, Kotlin, Jetpack Compose, Material 3. Explicadores em HTML autocontido dentro de WebView.
- Room para biblioteca, versões e preferências; HTML em arquivos no armazenamento do app.
- IA atrás de uma interface (`Ia`) para trocar provedor sem mexer no resto. v1: login OAuth do ChatGPT/Codex (D16).
- Dados oficiais: API SGS do Banco Central (Selic, CDI, IPCA, TR), enviados à IA com data e código da série.
- Distribuição: APK assinado, instalado direto (D15). Chave de assinatura fora do repositório.

## Comandos
- Ainda não há código. A fase T0 cria o projeto e registra aqui: build, testes e instalação no aparelho.

## Regras
1. Leia só o necessário: índice do roadmap + arquivo da fase atual; trecho em vez do arquivo inteiro.
2. Separe fato verificado, hipótese e sugestão. Confira o código antes de afirmar que algo existe.
3. Menor mudança correta. Sem abstração para necessidade hipotética. Melhoria fora do pedido vira sugestão.
4. `DONE` só com o aceite cumprido e evidência de agora (teste, captura, medição). Não executado é `NOT_RUN`.
5. Aceite que diz "o autor" exige o autor; outra IA no papel dele não cumpre.
6. Exigem aprovação humana: exclusões, ações irreversíveis, gastos, segredos, dados pessoais, publicação e decisões de produto.
7. Commit só quando o autor pedir; mensagens em português, no imperativo.

## Regras deste projeto
- **Nunca** envie CPF, CNPJ, número de conta ou dado bancário à IA. O bloqueio roda no aparelho, antes da chamada (D9). Nome de cliente/empresa pode.
- Token OAuth só em armazenamento seguro do Android (Keystore). Nunca em log, backup, captura ou repositório.
- Todo explicador nasce **rascunho**; só o aprovado aparece em apresentar/compartilhar (D7).
- Todo explicador tem memória de cálculo com fonte (órgão, série, data) e o aviso fixo do rodapé (D15).
- Explicador salvo é HTML autocontido (CSS, JS e fontes embutidos) e abre offline (D15).
- Sem marca, logo ou cores de banco. Dados de exemplo e de teste sempre fictícios.
- Prompt de geração e modelo HTML base são versionados; mudou o texto, suba a versão e grave-a em cada explicador.
- O pré-mortem manda: nada de polir telas, biblioteca ou segundo provedor antes de a fatia pedido → HTML → apresentar → compartilhar funcionar no celular.
