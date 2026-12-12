# Brief — telas de UI/UX do Tradutor PJ (para aprovação)

## Objetivo
Criar um protótipo navegável, em HTML estático, de todas as telas do app Android "Tradutor PJ", para o dono aprovar antes de qualquer código Kotlin.

## O app em 5 linhas
App Android pessoal de um gerente PJ de banco. Na frente do cliente, ele pede por voz ou texto ("explica consórcio de R$ 200 mil em 120 meses para a Padaria Silva") e uma IA (login ChatGPT) gera um **explicador interativo em HTML**: controles (sliders/campos) que mudam números e gráficos ao vivo. Todo explicador mostra a **memória de cálculo** (como calculou) e a **fonte** de cada dado (ex.: BCB, série SGS, data). O gerente **aprova** o rascunho antes de mostrar; o aprovado vai para uma **biblioteca offline**, pode ser reaberto trocando nome e valores, apresentado em **tela cheia limpa** e **compartilhado** por WhatsApp como PDF (padrão) ou HTML.

## Telas obrigatórias (uma página HTML cada)
1. `01-login.html` — boas-vindas + "Entrar com ChatGPT" (Gemini aparece como "em breve").
2. `02-biblioteca.html` — início: busca, explicadores salvos em cartões (Consórcio, SAC × Price, Capital de giro, Antecipação), botão principal "Novo explicador".
3. `03-novo-pedido.html` — campo de texto + botão de microfone grande; abaixo, o pedido transcrito para conferir números antes de "Gerar".
4. `04-gerando.html` — estado de progresso (etapas: buscando dados oficiais → calculando → montando visual), meta de até 1 min.
5. `05-rascunho-consorcio.html` — explicador de consórcio em modo rascunho: carta, prazo, taxa de administração, fundo de reserva, para onde vai cada real da parcela, simulação de lance; painel "Ver como calculei" com fórmulas e fontes; barra com "Ajustar pedido" e "Aprovar".
6. `06-rascunho-sac-price.html` — SAC × Price lado a lado: parcela inicial, curva de saldo devedor, juros totais; mesmo painel de memória de cálculo.
7. `07-apresentacao.html` — modo tela cheia limpo (sem botões de edição, sem anotações), só o explicador e os controles.
8. `08-compartilhar.html` — escolher PDF (padrão) ou HTML, prévia, enviar por WhatsApp.
9. `09-configuracoes.html` — conta de IA conectada, provedor, sobre/versão.
10. `10-erros.html` — estados: sem internet (salvos continuam abrindo), cota da IA esgotada (oferecer outro provedor), CPF/CNPJ detectado no pedido (bloqueado com explicação).
Mais `index.html` com links para todas e uma linha de descrição de cada.

## Estilo (obrigatório)
- "Profissional lúdico": fundo claro, **azul profundo** como cor principal, ilustrações simples, ícones, gráficos com animação leve, cara de infográfico. Legível em ambiente iluminado.
- Não usar verde para sugerir benefício garantido. Sem marca, logo ou cores de qualquer banco real.
- Cada tela num quadro de celular Android retrato (412 × 915 px), Material 3, alvos de toque ≥ 48 dp, português do Brasil.
- Explicadores (telas 5–7) com a mesma família visual entre si.
- Rodapé fixo de todo explicador: "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."
- Dados todos fictícios e marcados como ilustrativos; nenhum CPF/CNPJ.

## Restrições técnicas
- Pasta de saída: `C:\Users\notefael\projetos\tradutor-pj\design\telas\` (crie). Não toque em nada fora de `design\`.
- HTML + CSS + JS puros, autocontidos, sem CDN, sem build, sem servidor: abrem com duplo clique no navegador.
- Controles das telas 5–7 funcionam de verdade (mudar slider recalcula). Fórmulas corretas: Price `PMT = PV·i/(1−(1+i)^−n)`; SAC amortização `PV/n`; consórcio parcela = (carta·(1+taxa adm+fundo reserva))/prazo.
- Não faça commit.

## Critério de aceite
- 11 arquivos existem (`index.html` + 10 telas) e abrem sem erro no console.
- Navegação entre telas pelos botões principais funciona.
- Telas 5 e 6 recalculam ao mexer nos controles e os números batem com as fórmulas acima.
- Responda no fim com a lista dos arquivos criados e o que ficou de fora, se algo ficou.
