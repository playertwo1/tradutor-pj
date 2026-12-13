# Product — Tradutor PJ

<!-- impeccable:product-schema 1 -->

## Platform

Android com referência em celular na vertical. H10 inclui paisagem, tablet, monitor, TV por espelhamento e HTML offline no computador. Kotlin + Jetpack Compose; explicadores em HTML dentro de WebView. APK assinado instalado direto (D15), sem Play Store.

## Users

Uso pessoal do autor, gerente de relacionamento PJ. O app é usado **na frente do cliente** (D1): o gerente pede, revisa e mostra. Outros gerentes ficam para depois (D3).

## Product Purpose

Simplificar um produto ou um plano financeiro para apresentar ao cliente PJ (D2). Os casos que motivam o app são consórcio (taxa de administração, fundo de reserva, lance) e financiamento imobiliário SAC × Price (D4), mais qualquer tema que surgir na conversa (D6). A meta H1 é gerar uma experiência inédita sem programar cada produto antes do atendimento.

## How it works

> Descreve o produto-alvo (H1–H12). O que a 0.1.0 já faz está em "Estado e versões".

1. O gerente pede por voz ou texto ("explica consórcio de R$ 200 mil em 120 meses para a Padaria Silva") e confere o pedido transcrito antes de gerar (D14). Após o login, o pedido pode começar na tela Início, com o modo escolhido automaticamente entre Rápido, Conversacional e Detalhado, que o gerente pode trocar (H4, H5).
2. A IA gera um **explicador interativo** em HTML: controles que mudam números e gráficos ao vivo, com **memória de cálculo** e **fonte de cada dado** (D5, D7). Dados de juros e índices vêm da API SGS do Banco Central, com data e código da série (D15).
3. O explicador nasce como **rascunho**, com o resultado da verificação dos cálculos: **Verificado**, **Revisão necessária** ou **Inconsistência** (H2). *Revisão necessária* exige conferência explícita antes da aprovação; *Inconsistência* bloqueia apresentação e compartilhamento até a correção. O gerente revisa e toca em "Aprovar", que congela uma versão (D7, D15). Verificado não dispensa essa aprovação.
4. Aprovado, ele entra na **biblioteca offline**: abre em até 5 s, explora valores autorizados e apresenta em tela limpa. Para adaptar a outro cliente, cria uma cópia limpa para revisão (D12). Rascunhos e aprovados ficam separados (H5).
5. "Compartilhar" envia PDF (padrão) ou HTML pelo WhatsApp, sempre com o aviso fixo (D10, D15). Na central de compartilhamento (alvo H11), o gerente escolhe cenários e versão, confere a prévia e envia pelo compartilhamento do Android. O app não presume que o cliente recebeu.

## Estado e versões

- **Hoje: versão 0.1.0** (R2, versionCode 1), base da reestruturação H12, que preserva dados e funções existentes. Já existem: tela de boas-vindas com ChatGPT e Gemini habilitado (R4), biblioteca de aprovados, pedido com bloqueio de CPF/CNPJ, rascunho com selo "Rascunho · Revisar", memória “Como calculei”, PDF e HTML, além de exportação e importação local em JSON. Ainda não existem: modos de H4, Início de H5, validação completa de H2, central de H11, favoritos, recentes, anexos e memória.
- **Nome em conflito:** no código da 0.1.0, a tela de boas-vindas e login se chama `Início` (`MainActivity.kt`). H5 usa o mesmo nome para a home após o login. Estes documentos dizem "boas-vindas" para a primeira e "Início" para a segunda; o roadmap prevê separá-las em M13.1 (`docs/roadmap/v03/M13.md`).
- **Alvo: H12, V0.2 a V1.0.** Decisões em `docs/questionario/2026-12-12-reestruturacao.md`; marcos e fatias em `ROADMAP.md`. Cada marco exige APK de release assinado, critérios objetivos, testes, emulador, conferência visual e registro de evidências.
- **Quatro estados por marco, separados:** implementado, validado localmente, integrado com login real, aceito pelo autor. Concluir cada marco com as evidências exigidas pelas suas fatias. Simulações não substituem integração real.
- **Login real** (ChatGPT e Gemini) aguarda autorização do autor (R7). Por ora, a validação usa dados sintéticos.
- **Plano original:** as fases T0–T6 (`docs/roadmap/V1.md`) são histórico; o marco final é a V1.0 de `ROADMAP.md`.

## Capabilities and Constraints

- IA por login OAuth: **ChatGPT/Codex** (D16) e **Gemini/Antigravity** (R4), com risco de suspensão aceito pelo autor (D8). O login do Gemini usa conta Google diferente das contas Antigravity do autor (T6.1). Erro 403 de termos desliga o provedor e avisa, sem perder rascunhos (T6.3).
- Nome do cliente ou da empresa pode ir para a IA. **CPF, CNPJ e dados bancários nunca**: o pedido é bloqueado antes de sair do aparelho (D9). Anexos (alvo H8) passam pelo mesmo filtro: o gerente vê o conteúdo que vai sair e autoriza; se a remoção não puder ser garantida, o envio é bloqueado. Em buscas públicas, a consulta é genérica, sem nome do cliente (H7, H8).
- Gerar exige internet. Abrir, apresentar e compartilhar um explicador salvo funcionam offline (D15).
- Sem servidor próprio. Room guarda biblioteca, versões e preferências; os HTML ficam em arquivos (D12, D15).
- Aviso fixo no rodapé de todo explicador, HTML e PDF: "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise." (D15)
- Cota esgotada: o app avisa e oferece o outro provedor quando houver; os salvos seguem funcionando (D15).
- Cada dado mostra sua origem (oficial, informado, calculado, projeção, hipotético ou não confirmado) e a data de referência (H7). Se a fonte falhar, não se apresenta dado antigo como vigente: oferece-se o último valor datado, um pedido ao gerente ou um controle editável (H7).

## Out of Scope

CRM, comparador de bancos, recomendação automática de crédito, proposta oficial, marca ou cores de banco, dados reais de clientes além do nome, Play Store.

## Success (1 mês de uso, D13)

- Pelo menos 2 conversas reais com cliente por semana usando o app.
- Explicador novo pronto para revisar em até 1 min; salvo aberto em até 5 s.
- Cliente repete com as próprias palavras quanto paga e qual o risco.

## Biggest Risk

O risco principal é entregar telas sem provar que o gerente consegue criar e usar um explicador inédito. A V0.2 exige demonstração com os dois provedores. A V0.3 exige atendimento e material que abra em outro aparelho. Se nenhum cliente vir o resultado nas duas semanas após a disponibilização desse fluxo, rever o formato com o autor antes de ampliar o escopo (M22).

## Brand Commitments

Nome: Tradutor PJ. Voz clara, amigável e séria; explica sem jargão e sem prometer ganho. Estilo "profissional lúdico" (D11), descrito em `DESIGN.md`.

## Evidence on Hand

- Proposta original: `docs/proposta.md`.
- Decisões D1–D16: `docs/questionario/2026-12-08-tradutor-pj.md`.
- Reestruturação H1–H12 (V0.2 a V1.0): `docs/questionario/2026-12-12-reestruturacao.md`. Release R1–R7 (0.1.0, Gemini, validação): `docs/questionario/2026-12-12-release.md`. H5 e R4 alteram pontos das decisões anteriores e valem onde mudam.
- Protótipo navegável aprovado: `design/telas/index.html` (11 telas, claro e escuro) e UX em `design/ux/`. O protótipo é anterior a H5 e R4: onde diverge (tela após o login, Gemini "Em breve"), valem essas decisões e `design/ux/`.
- Prompts de tela para o Stitch: `design/STITCH-PROMPTS.md` (21 telas).
- Todos os números das telas são ilustrativos.

## Product Principles

1. O gerente aprova antes de o cliente ver. Verificação automática não substitui essa aprovação (D7, H2).
2. Todo número mostra de onde veio e como foi calculado.
3. Nada de CPF, CNPJ ou dado bancário na IA.
4. O que foi aprovado funciona sem internet.
5. Simulação, nunca proposta: o aviso aparece sempre.

## Accessibility & Inclusion

Alvos de toque ≥ 48 dp, fonte do sistema escalável, TalkBack com valores dos gráficos falados, contraste AA nos dois temas, uso com uma mão. Detalhes em `design/ux/acessibilidade.md`.
