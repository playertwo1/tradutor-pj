# Brief 2 — modo escuro + UX do Tradutor PJ

Contexto: as 10 telas em `C:\Users\notefael\projetos\tradutor-pj\design\telas\` foram aprovadas visualmente pelo dono. Leia `design\BRIEF-telas.md` para o produto e as regras. Agora faltam duas coisas.

## 1. Modo escuro em todas as telas
- Toda tela (e `index.html`) segue `prefers-color-scheme` e tem um botão de alternar claro/escuro no topo, fora do quadro do celular, que vale para todas as telas (guardar em `localStorage`).
- Escuro com a mesma identidade: azul profundo como acento, superfícies azul-acinzentadas escuras (não preto puro), contraste de texto ≥ 4.5:1 (WCAG AA), gráficos e sliders legíveis.
- Modo apresentação (07) e explicadores (05, 06) também em escuro, com o rodapé do aviso legível.
- Não mudar layout nem conteúdo do modo claro.
- Tela nova `11-claro-escuro.html`: duas telas lado a lado (biblioteca e consórcio) em claro e escuro, para comparar.

## 2. UX (documentar e prototipar a experiência, não só o visual)
Criar `design\ux\` com:
- `fluxos.html` — mapa navegável dos fluxos principais com setas entre telas (diagrama em SVG/HTML, sem biblioteca externa): (a) primeiro uso → login → biblioteca; (b) conversa com cliente: novo pedido por voz → conferir → gerando → rascunho → ajustar ou aprovar → apresentação → compartilhar PDF; (c) reuso: biblioteca → abrir salvo → trocar nome e valores → apresentar; (d) erros: sem internet, cota esgotada, CPF/CNPJ bloqueado. Cada nó linka para a tela correspondente.
- `jornada.md` — a cena real: gerente na mesa do cliente, celular na mão, até 1 min para gerar; para cada passo, o que o gerente faz, o que o cliente vê, o que pode dar errado e como a tela resolve.
- `estados-e-interacoes.md` — para cada tela: estados (vazio, carregando, erro, sucesso), gestos e feedback (toque, segurar, voltar do Android, vibração, transições), o que fica escondido no modo apresentação, textos de botões e mensagens (microcopy) definitivos.
- `acessibilidade.md` — alvos ≥ 48 dp, tamanho de fonte dinâmico, leitor de tela (rótulos dos controles e dos gráficos com valores falados), contraste nos dois temas, uso com uma mão.
- Ajustar as telas se a análise de UX achar problema; conhecido: na `02-biblioteca.html` o botão flutuante "Novo explicador" cobre o botão de compartilhar do terceiro cartão (dar espaço no fim da lista).

## Restrições
- Só dentro de `C:\Users\notefael\projetos\tradutor-pj\design\`. HTML/CSS/JS puros, autocontidos, sem CDN, abrem com duplo clique. Português do Brasil. Não faça commit.
- Evite `100vh`/unidades de viewport na altura do corpo da página; use alturas fixas em px no quadro do celular.

## Critério de aceite
- As 11 telas + índice alternam claro/escuro sem erro de console; contraste AA nos dois temas.
- `design\ux\` com os 4 arquivos; todos os nós de `fluxos.html` abrem a tela certa.
- FAB da biblioteca não cobre mais nenhum botão.
- No fim, liste os arquivos criados/alterados e o que ficou de fora.
