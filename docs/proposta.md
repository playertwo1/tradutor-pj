# Tradutor PJ — proposta original

> Extraído de Tres_projetos_Tradutor_PJ_Atrito_Ultimo_Elevador.docx (05.12.2026). Prazos, métricas e tecnologia são hipóteses.

01 / TRADUTOR PJ
# Clareza que vende
Uma ferramenta educativa para transformar linguagem financeira em decisões compreensíveis durante uma conversa com o empresário.
## Problema e público
O gerente conhece produtos e condições, mas precisa adaptar a explicação rapidamente ao contexto de cada PME. Jargões, comparações incompletas e números sem contexto dificultam a compreensão. O empresário precisa saber para que serve, quanto custa, quais riscos assume e quando não faz sentido.
## Visão e proposta de valor
Uma biblioteca interativa de conceitos e produtos, com explicações em português simples, analogias por segmento, cenários transparentes e modo apresentação. O objetivo é melhorar a qualidade da conversa, não recomendar crédito automaticamente nem substituir uma proposta oficial.
## Jornada principal
1. Selecionar — Produto ou problema: falta de caixa, estoque, recebíveis, investimento.
2. Contextualizar — Segmento genérico, prazo, objetivo e valores hipotéticos.
3. Explicar — Resumo em 30 segundos, exemplo visual e perguntas para diagnóstico.
4. Simular — Comparar cenários, custo total e impactos no fluxo de caixa; premissas sempre visíveis.
5. Apresentar — Tela limpa, sem anotações internas; compartilhar somente conteúdo aprovado.
## Diferencial
Motor determinístico calcula; conteúdo revisado explica; IA opcional adapta a linguagem; gestor valida. Não é CRM, comparador de bancos ou sistema de concessão.

01 / TRADUTOR PJ
# MVP e evolução
Primeiro provar que o material melhora a conversa; integração e personalização avançada só depois.
## MVP / escopo fechado
Biblioteca — Capital de giro, antecipação, financiamento de investimento, consórcio e fluxo de caixa. Cada ficha: finalidade, funcionamento, riscos, quando evitar, perguntas e exemplo.
Simuladores — Capital de giro com parcelas fixas e antecipação com taxa e prazo informados. Exibir principal, encargos, total e hipóteses. Validar entradas e arredondamento; não chamar de CET oficial.
Apresentação — Modo tela cheia e compartilhamento local de material educativo, com aviso de simulação e revisão humana.
Tecnologia — Android Kotlin + Compose; dados em JSON versionado; Room apenas para favoritos e preferências. Sem servidor no MVP.
## Roadmap indicativo
R0 · 1 semana — Entrevistar 3 gerentes; escrever fichas e casos fictícios; validar conteúdo com fontes e regras internas.
R1 · 2–3 semanas — Biblioteca, busca, dois simuladores, modo apresentação e testes unitários de cálculos.
R2 · 2 semanas — Piloto com 10 conversas autorizadas ou simuladas; medir compreensão, tempo e correções.
R3 · após validação — PDF educativo, novos segmentos e IA com respostas limitadas a conteúdo aprovado; integração somente se autorizada.
## Aceite e riscos
Meta piloto: preparar explicação em até 60 s; 8/10 participantes conseguem explicar custo e risco; 100% dos cálculos de teste conferem. Bloquear valores inválidos, mostrar data/versão da ficha, impedir dados reais em serviço externo. Não usar marca, dados internos, taxas comerciais ou compartilhamento com clientes sem autorização do banco.

> “Impedir dados reais em serviço externo”: Revogada em 2026-12-13 pelo autor: dados fictícios, sem regras de privacidade.

01 / TRADUTOR PJ
# Referências de interface
Direção visual: azul profundo, contraste forte, tipografia legível, um objetivo por tela.

Figura 1 — Catálogo por necessidade, com busca e seleção de conceito.

Figura 2 — Explicação e cenário comparativo. Números meramente ilustrativos, não uma simulação validada.
Requisitos visuais: ocultar elementos de edição no modo cliente; oferecer leitura clara em ambiente iluminado; não usar verde para sugerir benefício garantido. Os valores da arte não constituem dados oficiais.

