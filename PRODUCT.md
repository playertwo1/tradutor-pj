# Product — Tradutor PJ

<!-- impeccable:product-schema 1 -->

## Platform

Android (celular, retrato). Kotlin + Jetpack Compose; explicadores em HTML dentro de WebView. APK assinado instalado direto, sem Play Store na v1.

## Users

Uso pessoal do autor, gerente de relacionamento PJ. O app é usado **na frente do cliente** (D1): o gerente pede, revisa e mostra. Outros gerentes ficam para depois (D3).

## Product Purpose

Simplificar um produto ou um plano financeiro para apresentar ao cliente PJ (D2). Os casos que motivam o app são consórcio (taxa de administração, fundo de reserva, lance) e financiamento imobiliário SAC × Price (D4), mais qualquer tema que surgir na conversa (D6).

## How it works

1. O gerente pede por voz ou texto ("explica consórcio de R$ 200 mil em 120 meses para a Padaria Silva") e confere o pedido transcrito antes de gerar (D14).
2. A IA gera um **explicador interativo** em HTML: controles que mudam números e gráficos ao vivo, com **memória de cálculo** e **fonte de cada dado** (D5, D7). Dados de juros e índices vêm da API SGS do Banco Central, com data e código da série (D15).
3. O explicador nasce como **rascunho**. O gerente revisa e toca em "Aprovar", que congela uma versão (D7, D15).
4. Aprovado, ele entra na **biblioteca offline**: abre em até 5 s, troca nome do cliente e valores, apresenta em tela limpa (D12).
5. "Compartilhar" envia PDF (padrão) ou HTML pelo WhatsApp, sempre com o aviso fixo (D10, D15).

## Capabilities and Constraints

- IA por login OAuth: **ChatGPT/Codex na v1** (D16); Gemini/Antigravity na fase seguinte, com risco de suspensão aceito pelo autor (D8).
- Nome do cliente ou da empresa pode ir para a IA. **CPF, CNPJ e dados bancários nunca**: o pedido é bloqueado antes de sair do aparelho (D9).
- Gerar exige internet. Abrir, apresentar e compartilhar um explicador salvo funcionam offline (D15).
- Sem servidor próprio. Room guarda biblioteca, versões e preferências; os HTML ficam em arquivos (D12, D15).
- Aviso fixo no rodapé de todo explicador, HTML e PDF: "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise." (D15)
- Cota esgotada: o app avisa e oferece o outro provedor quando houver; os salvos seguem funcionando (D15).

## Out of Scope

CRM, comparador de bancos, recomendação automática de crédito, proposta oficial, marca ou cores de banco, dados reais de clientes além do nome, Play Store.

## Success (1 mês de uso, D13)

- Pelo menos 2 conversas reais com cliente por semana usando o app.
- Explicador novo pronto para revisar em até 1 min; salvo aberto em até 5 s.
- Cliente repete com as próprias palavras quanto paga e qual o risco.

## Biggest Risk

Pré-mortem do autor: **não chegar a gerar os HTML/PDF**. Por isso a primeira entrega é a fatia pedido → HTML → apresentar → compartilhar, antes de biblioteca, polimento ou segundo provedor (ver `ROADMAP.md`).

## Brand Commitments

Nome: Tradutor PJ. Voz clara, amigável e séria; explica sem jargão e sem prometer ganho. Estilo "profissional lúdico" (D11), descrito em `DESIGN.md`.

## Evidence on Hand

- Proposta original: `docs/proposta.md`.
- Decisões D1–D16: `docs/questionario/2026-12-08-tradutor-pj.md`.
- Protótipo navegável aprovado: `design/telas/index.html` (11 telas, claro e escuro) e UX em `design/ux/`.
- Prompts de tela para o Stitch: `design/STITCH-PROMPTS.md` (21 telas).
- Todos os números das telas são ilustrativos.

## Product Principles

1. O gerente aprova antes de o cliente ver.
2. Todo número mostra de onde veio e como foi calculado.
3. Nada de CPF, CNPJ ou dado bancário na IA.
4. O que foi aprovado funciona sem internet.
5. Simulação, nunca proposta: o aviso aparece sempre.

## Accessibility & Inclusion

Alvos de toque ≥ 48 dp, fonte do sistema escalável, TalkBack com valores dos gráficos falados, contraste AA nos dois temas, uso com uma mão. Detalhes em `design/ux/acessibilidade.md`.
