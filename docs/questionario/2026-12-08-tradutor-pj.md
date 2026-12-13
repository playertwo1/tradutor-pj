# Tradutor PJ — ideia do app Android e o que entregar
Status: concluído · Início: 2026-12-08 · Sessões: 2026-12-08
Objetivo: app Android que simplifica um produto ou um plano financeiro para o gerente apresentar ao cliente PJ.
Por quê: "a ideia dele é simplificar um produto ou um plano para apresentar ao cliente" (usuário).
Sucesso: em 1 mês, ≥2 conversas reais/semana com o app; explicador novo em ≤1 min e salvo em ≤5 s; cliente repete com as próprias palavras custo e risco.
Fora de escopo: CRM, comparador de bancos, recomendação automática de crédito, proposta oficial; entrevista com 3 gerentes (R0 da proposta) — adiada.
Combinado: sem limite de perguntas · ritmo normal · saída obrigatória: AGENTS.md, DESIGN.md, PRODUCT.md e roadmap · plataforma Android.

## Contexto
- Proposta original em `docs/proposta.md` (extraída do docx de 05.12.2026): biblioteca de fichas, 2 simuladores (capital de giro com parcelas fixas, antecipação), modo apresentação; Kotlin + Compose, JSON versionado, Room só para favoritos; sem servidor.
- A proposta restringe uso de marca, dados internos, taxas comerciais e compartilhamento com clientes sem autorização do banco — fonte: `docs/proposta.md` (seção Aceite e riscos).
- Usuário já tem projetos no mesmo domínio: `C:\Users\notefael\projetos\Radar PJ` (radar de oportunidades PJ em São Fidélis/RJ) e `C:\Users\notefael\projetos\orbit-pj` — fonte: `Radar PJ/README.md`.
- Google trata uso do OAuth do Gemini CLI/Antigravity em ferramenta de terceiros como violação de termos; há relatos de suspensão de contas pagas em 2026 (OpenClaw, OpenCode) — fonte: https://discuss.ai.google.dev/t/urgent-mass-403-tos-bans-on-gemini-api-antigravity-for-open-source-cli-users-paid-tier/124508 (relatos de usuários, não declaração oficial).
- OpenAI tem programa oficial "Sign in with ChatGPT" com uso do plano em apps de terceiros (anunciado no DevDay 29/09/2026), com registro de app e limite semanal por app — fonte: https://developers.openai.com/codex/auth, https://workos.com/blog/sign-in-with-chatgpt-plan-usage-scope. Não verificado: se um app pessoal não-parceiro consegue se registrar.

## Decisões
### D1 - Uso na frente do cliente
- Pergunta: o app é só preparo do gerente ou pode ser mostrado/usado com o cliente?
- Decisão: pode ser usado com o cliente ("Pode sim").
- Por quê: o objetivo é apresentar ao cliente.
- Descartado: ferramenta só de preparo interno.

### D2 - Propósito central
- Pergunta: por que o app e como é feito hoje (aberta).
- Decisão: simplificar um produto ou um plano para apresentar ao cliente.
- Por quê: palavras do usuário.
- Descartado: CRM, comparador de bancos, recomendação automática de crédito (já fora na proposta).

### D3 - Validação com outros gerentes
- Pergunta: manter o R0 (entrevistar 3 gerentes)?
- Decisão: fica para depois; por enquanto o app é só para o usuário.
- Por quê: "por enquanto só para mim".
- Descartado: entrevistar 3 gerentes antes de construir.

### D4 - Casos reais que motivam o app
- Pergunta: caso real recente de produto/plano difícil de explicar.
- Decisão: os casos difíceis são (a) consórcio — como funciona, taxa de administração, fundo de reserva, cálculo do lance; (b) financiamento imobiliário — diferença entre tabela SAC e tabela Price.
- Por quê: "é complexo explicar para o cliente".
- Descartado: limitar o app aos produtos da proposta original (capital de giro e antecipação) — consórcio e SAC×Price entram como casos centrais.

### D5 - Formato central
- Pergunta: explicador interativo, biblioteca + simulador separado, ou roteiro em slides?
- Decisão: explicador interativo — cada produto é uma tela viva onde o gerente mexe nos valores e gráfico/números mudam na frente do cliente, com modo tela limpa para apresentar.
- Por quê: SAC×Price e lance se entendem vendo a curva mudar.
- Descartado: biblioteca de fichas em texto + simulador à parte (alterna ler/calcular); roteiro em slides (trava os números durante a conversa).
- Mão única: define a arquitetura de telas e componentes do app.
- Revisar se: no uso real o usuário sentir falta de material para enviar ao cliente depois da conversa.

### D6 - Conteúdo da v1: fixos + gerados por IA na hora
- Pergunta: quais explicadores entram na v1 (consórcio, SAC×Price, capital de giro, antecipação)?
- Decisão: os listados "e outros mais que vou criar na hora junto com a IA": o usuário diz o que precisa explicar e a IA monta um HTML interativo bonito, com aparência profissional, lúdico, com dados retirados de fontes oficiais.
- Por quê: flexibilidade para explicar qualquer produto/plano que aparecer na conversa.
- Descartado: catálogo fechado só com explicadores pré-construídos.
- Fato novo vs. proposta: a proposta dizia "IA opcional, sem servidor no MVP, motor determinístico calcula". Agora IA é central e exige internet e um provedor de IA.

### D7 - Como garantir os números
- Pergunta: motor de cálculo do app + revisão, IA livre mostrando direto, ou gerar antes no PC?
- Decisão: revisão do usuário sim, mas sem ficar preso a um motor de cálculo no app: a IA faz as contas e **mostra o cálculo que fez e de onde saiu cada dado** (memória de cálculo + fonte). O explicador gerado é rascunho até o usuário aprovar.
- Por quê: "hoje as IAs já conseguem, se eu perguntar, informar o cálculo que fez e de onde saiu".
- Descartado: motor determinístico obrigatório no app (proposta original); IA mostrando direto ao cliente sem revisão; geração só no PC.
- Ressalva: escolha do usuário apesar do risco de a IA errar uma conta; mitigação = memória de cálculo visível + aprovação antes de apresentar.

### D8 - Acesso à IA (pedido inicial, em confirmação)
- Pergunta: qual IA o app usa (Gemini API, Claude API, escolher no app)?
- Decisão: usuário pediu login OAuth com as contas Gemini/Antigravity e ChatGPT/Codex, para usar as assinaturas em vez de chave paga.
- Por quê: usar as assinaturas que já tem.
- Descartado: Claude API paga; chave de API como caminho principal.
- Confirmação: após ver o risco de suspensão, o usuário manteve "OAuth dos dois mesmo assim".
- Ressalva: escolha do usuário apesar do risco de suspensão da conta Google usada (relatos em 2026) e de o OAuth do Codex fora do programa oficial ser zona cinzenta.
- Mão única: se a conta for suspensa, perde-se o acesso ao Antigravity daquela conta.
- Revisar se: aparecer erro 403 "violation of Terms of Service" ou a OpenAI/Google mudar as regras de OAuth para terceiros.

### D9 - O que pode ir para a IA
- Pergunta: só dados genéricos, nome do cliente/empresa ok, ou sem restrição?
- Decisão: nome do cliente/empresa pode ir para a IA (explicador personalizado, ex.: "Plano da Padaria Silva"); CPF, CNPJ e dados bancários/de conta nunca.
- Por quê: personalização da apresentação.
- Descartado: só dados genéricos (perde o toque pessoal); sem restrição (risco de vazar dado sigiloso).
- Decidido por: regra de bloqueio de CPF/CNPJ no campo de pedido — Claude, padrão (vete se errado).
- Mão única: dado enviado a terceiro não volta.
- Revisar se: o banco publicar regra sobre uso de IA externa com dados de clientes.
- Nota: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

### D10 - Cliente leva o explicador
- Pergunta: enviar HTML/PDF, só na tela, ou decidir depois?
- Decisão: botão "Compartilhar" envia (ex.: WhatsApp) o explicador **aprovado** como HTML interativo ou PDF, sempre com aviso "simulação, não é proposta oficial".
- Por quê: reforço depois da conversa.
- Descartado: só na tela; adiar.

### D11 - Estilo visual dos explicadores
- Pergunta: profissional lúdico, corporativo sóbrio, ou cores do banco?
- Decisão: profissional lúdico — fundo claro, azul profundo como cor principal, ilustrações simples, ícones e gráficos animados tipo infográfico; a IA segue esse estilo em todos (uma família visual).
- Por quê: junta o "profissional" e o "lúdico" pedidos; legível em ambiente iluminado.
- Descartado: corporativo sóbrio (sem lúdico); cores do banco (confunde com material oficial).

### D12 - Reuso e base técnica
- Pergunta: não feita.
- Decisão: explicador aprovado vira item da biblioteca local e é reutilizável: abre, troca nome do cliente e valores nos controles, apresenta. A IA só é chamada para tema novo ou ajuste. App Android Kotlin + Compose, HTML renderizado em WebView, armazenamento local (Room + arquivos), sem servidor próprio. Fontes oficiais preferidas: BCB (SGS: Selic, CDI, IPCA, TR), Lei 11.795/2008 e normas do BCB para consórcio.
- Por quê: decorre de D5 (interativo), D7 (aprovação) e da proposta (sem servidor); reduz custo e espera na frente do cliente.
- Descartado: gerar do zero a cada conversa.
- Decidido por: Claude, padrão (vete se errado).

### D13 - Sucesso em 1 mês
- Pergunta: o que precisa ter acontecido em um mês de uso para o app ter valido?
- Decisão: (1) usado em conversas reais — pelo menos 2 conversas com cliente por semana; (2) gera rápido — explicador novo pronto para revisar em até 1 min, salvo aberto em até 5 s; (3) cliente entendeu — repete com as próprias palavras quanto paga e qual o risco.
- Por quê: escolha do usuário.
- Descartado: "fechei mais negócio" como meta (efeito difícil de isolar).

### D14 - Como pedir um explicador novo
- Pergunta: voz ou texto, formulário guiado, ou só texto livre?
- Decisão: campo de texto com botão de microfone (ditado do Android); o app mostra o pedido transcrito para conferir números antes de gerar.
- Por quê: rapidez falando, discrição digitando.
- Descartado: formulário guiado (pouco flexível); só texto (lento).

### D15 - Ajustes após revisão independente
- Pergunta: não feita (lacunas levantadas por revisão de subagente).
- Decisão:
  - **Offline:** explicador salvo é HTML autocontido (CSS/JS/fontes embutidos) e abre sem internet; só gerar novo exige rede.
  - **Distribuição:** APK direto, assinado, para uso pessoal (D3); sem Play Store na v1.
  - **Dados oficiais:** o app consulta a API SGS do BCB (Selic, CDI, IPCA, TR) e envia os valores com data e código da série à IA; a IA pode buscar outras fontes, sempre citando URL e data na memória de cálculo.
  - **Recálculo na tela:** o que o usuário aprova são as fórmulas e textos; ao mexer nos controles, a memória de cálculo do HTML se atualiza com os novos valores e continua visível.
  - **Aprovação:** um toque em "Aprovar" congela uma versão; editar gera nova versão (rascunho).
  - **Formato padrão de envio:** PDF por padrão (abre em qualquer celular); HTML como opção.
  - **Aviso fixo** no rodapé de todo explicador, HTML e PDF: "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."
  - **Cota esgotada:** o app avisa e oferece gerar com o outro provedor; explicadores salvos seguem funcionando.
  - **Room:** guarda biblioteca, versões e preferências (amplia a proposta, que previa Room só para favoritos), porque D12 criou a biblioteca de explicadores.
  - **Roadmap:** sai no formato roadmap-fases (índice + um arquivo por fase).
  - **Compartilhar com cliente:** D1 ("pode sim") é a autorização do usuário para o uso com cliente, que a proposta condicionava ao banco.
- Por quê: decorrem de D3, D7, D10, D12 e D13 e do pré-mortem.
- Descartado: depender de rede para abrir explicador salvo.
- Decidido por: Claude, padrão (vete se errado).

### D16 - IA na primeira versão
- Pergunta: uma IA só ou as duas na v1?
- Decisão: v1 só com login do ChatGPT/Codex; Gemini/Antigravity entra na fase seguinte.
- Por quê: chegar logo ao primeiro HTML gerado (pré-mortem) e não pôr as contas agy em risco desde o início.
- Descartado: Gemini primeiro (risco de suspensão desde o dia 1); os dois juntos (dois fluxos OAuth antes do primeiro HTML).
- Plano B: se o app pessoal não conseguir registro no "Sign in with ChatGPT" oficial, usar o OAuth do Codex fora do programa, já aceito em D8 como zona cinzenta.

## Em aberto
- Verificar se app pessoal consegue registro no "Sign in with ChatGPT" (plan usage) · bloqueia: não (plano B em D16) · decidir quando: fase de login · depende de: docs da OpenAI.
- Número do regulamento vigente do BCB para consórcio (além da Lei 11.795/2008) · bloqueia: não · decidir quando: ao gerar o primeiro explicador de consórcio.
- Data de início da medição de 1 mês (D13) · bloqueia: não · decidir quando: primeiro APK instalado.

## Riscos
- **Pré-mortem do usuário:** o projeto não chegar ao ponto de criar os HTML/PDF para explicar aos clientes — sinal de alerta: semanas de trabalho em telas, login e biblioteca sem nenhum explicador gerado e mostrado. Consequência para o roadmap: a 1ª entrega é a fatia "pedido → HTML gerado → apresentar → compartilhar", antes de biblioteca, polimento ou segundo provedor.
- (Claude) OAuth não-oficial quebrar ou mudar sem aviso — sinal de alerta: login falhando após atualização do provedor. Mitigação: isolar o acesso à IA atrás de uma interface para trocar o provedor sem mexer no resto.
- (Claude) Geração demorar demais com o cliente na frente — sinal de alerta: mais de 1 min (meta D13). Mitigação: reuso de explicadores salvos (D12).
- (Claude) Visual inconsistente entre explicadores gerados — sinal de alerta: explicadores que não parecem da mesma família (D11). Mitigação: modelo HTML base + guia de estilo fixo enviado em todo pedido.
- Suspensão da conta Google ao usar OAuth do Gemini/Antigravity no app — sinal de alerta: 403 de ToS. Mitigação sugerida por Claude: logar no app com uma conta Google que **não** seja agy-fael/agy-shiny/agy-tayne, para não derrubar os subagentes.
- IA errar conta ou regra na frente do cliente (D7) — sinal de alerta: memória de cálculo que não fecha com a calculadora.

## Suposições (confirmar)
- "Plano" = plano de consórcio / plano de financiamento (a mecânica de um produto ao longo do tempo), não plano de negócio do cliente — se estiver errado: entra um módulo de montar plano com vários produtos.
- Financiamento imobiliário entra mesmo sendo muitas vezes PF; o nome "Tradutor PJ" pode ficar — se estiver errado: rever nome/escopo.

## Próximos passos
- Telas de UI/UX (protótipo HTML navegável) feitas por subagente Antigravity em `design/telas/`, para aprovação do usuário — pedido no fechamento (2026-12-08).
- Feito (2026-12-08): AGENTS.md, DESIGN.md, PRODUCT.md, ROADMAP.md e `docs/roadmap/V1.md` (T0–T6). Próximo: skill `plano` para a T0.
- Questionário do Contraprova (`C:\Users\notefael\projetos\contraprova`).
