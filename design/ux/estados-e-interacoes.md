# Estados, Interações, Gestos e Microcopy — Tradutor PJ

Especificação de comportamento interativo por tela para implementação Android (Jetpack Compose / Material 3).

---

## Padrões globais (todas as telas)

- **Botão Voltar do Android (`OnBackPressed`)**:
  - Se um Bottom Sheet modal estiver aberto (`05`, `06`, `08`), o botão Voltar fecha o sheet primeiro antes de sair da tela.
  - Em `04-gerando.html`, voltar exibe confirmação simples ou cancela a requisição em andamento e retorna para `03-novo-pedido.html` mantendo o texto digitado.
  - Em `07-apresentacao.html`, voltar retorna para `02-biblioteca.html` (ou para o rascunho de origem se veio de uma aprovação recém-feita).
- **Vibração / Háptica (`HapticFeedback`)**:
  - `LONG_PRESS` / `TextHandleMove`: leve tick ao cruzar pontos-chave dos sliders (`05`, `06`, `07`) e ao iniciar/parar gravação de voz (`03`).
  - `CONFIRM` (ou confirmação suave): ao aprovar rascunho (`05`, `06`) e ao detectar bloqueio de CPF/CNPJ (`03` / `10`, pulso duplo de alerta).
- **Transições**:
  - Navegação hierárquica (`02 → 03`, `02 → 09`): *Material Shared Axis X* (250 ms).
  - Entrada no Modo Apresentação (`05/06 → 07`): *Fade through + scale* suave (220 ms) ocultando barras de edição.
  - Bottom Sheets (`05`, `06`, `08`): slide vertical `easeOutCubic` (240 ms) com scrim semitransparente.

---

## O que fica escondido no Modo Apresentação (`07-apresentacao.html`)

Para manter o foco do cliente e evitar ruído operacional na mesa:
1. **Escondido**: selo `"Rascunho · Revisar"`, barra inferior `"Ajustar pedido"` / `"Aprovar"`, botão de configurações, barra de busca, painel expansível `"Ver como calculei e fontes"`, sliders secundários de premissas internas no consórcio (`Taxa adm.` e `Fundo reserva` ficam resumidos como `Adm. 16% · F.R. 2%`), e barra de status do sistema (modo imersivo/limpo).
2. **Mantido visível**: título e nome fantasia ilustrativo, KPIs principais, controles interativos essenciais ao cliente (Carta, Prazo, Lance no Consórcio; Valor, Prazo, Juros no SAC × Price), gráficos de composição/curva, ações discretas no topo (`Compartilhar` e `Fechar`), e o **rodapé educativo obrigatório** (`Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise.`).

---

## Matriz por tela: estados, gestos e microcopy definitivo

### `01-login.html` — Boas-vindas e Login
- **Estados**:
  - *Padrão*: cartão hero azul profundo + destaques + CTA `"Entrar com ChatGPT"` + botão desabilitado `"Entrar com Gemini"` com selo `"Em breve"`.
  - *Carregando*: spinner inline no botão `"Entrar com ChatGPT"` com texto `"Conectando sua conta..."` enquanto abre Custom Tab / OAuth.
  - *Erro*: snackbar `"Não foi possível concluir o acesso. Tente novamente."` mantendo o botão habilitado.
  - *Sucesso*: redireciona para `02-biblioteca.html`.
- **Gestos**: toque simples em `"Entrar com ChatGPT"`. Tocar no item `"Em breve"` exibe tooltip/snackbar `"Integração Gemini disponível em versão futura."`.
- **Microcopy**:
  - Título: `"Explique números com clareza na frente do cliente"`
  - CTA: `"Entrar com ChatGPT"`
  - Nota: `"Uso pessoal de apoio educativo. Não insira CPF, CNPJ ou dados bancários sigilosos nos pedidos."`

### `02-biblioteca.html` — Biblioteca Offline
- **Estados**:
  - *Vazio (inicial ou busca sem resultado)*: cartão tracejado `"Nenhum explicador encontrado para essa busca. Crie um novo abaixo com voz ou texto."`
  - *Carregando*: skeleton de 3 cartões (somente na primeira indexação local).
  - *Erro*: não bloqueia leitura; se armazenamento local falhar, alerta discreto `"Não foi possível carregar um item salvo."`
  - *Sucesso*: lista de cartões com selo `"4 offline"`, busca instantânea sem acento e chips de filtro (`Todos`, `Consórcio`, `Crédito PJ`, `Recebíveis`).
- **Gestos**:
  - Toque em cartão/botões: `"Editar / Reabrir"` (`05`/`06`), `"Apresentar"` (`07`), ícone compartilhar (`08`).
  - Segurar (long-press) num cartão: menu rápido (`Duplicar para outro cliente`, `Compartilhar PDF`, `Excluir do aparelho`).
  - Scroll vertical até o fim: espaço extra inferior (`128 px`) garante que o FAB `"Novo explicador"` não cubra o botão de compartilhar do último cartão.
- **Microcopy**:
  - Subtítulo: `"Pronto para abrir sem internet"`
  - Busca: `"Buscar cliente ou produto (ex.: Padaria)"`
  - Toast de modelo: `"<Modelo> · pronto offline."` com ação `"Trocar cliente →"`

### `03-novo-pedido.html` — Novo Pedido (Voz ou Texto)
- **Estados**:
  - *Vazio*: campo com placeholder + chips de exemplo + resumo mostrando traços `"—"` até o primeiro número detectado.
  - *Ouvindo (voz)*: botão microfone pulsa em âmbar com texto `"Ouvindo... toque novamente para finalizar"`.
  - *Erro / Bloqueio local*: selo coral `"Dado sensível detectado"` ao encontrar padrão de CPF/CNPJ ou palavras `"cpf"`/`"cnpj"`. Ao tocar em `"Gerar explicador"`, redireciona para `10-erros.html?estado=cpf`.
  - *Sucesso*: selo `"Números prontos"` com os 4 campos extraídos (`Produto identificado`, `Empresa (ilustrativa)`, `Valor base`, `Prazo detectado`).
- **Gestos**: toque para ditar (toggle ou segurar para gravar — suporta os dois modos), toque nos chips para preencher exemplo, rolagem suave.
- **Microcopy**:
  - CTA: `"Gerar explicador"`
  - Aviso fixo: `"Filtro local ativo: CPFs ou CNPJs são bloqueados antes do envio."`

### `04-gerando.html` — Gerando Explicador
- **Estados**:
  - *Carregando (etapas 1 → 2 → 3)*: barra de progresso de `34%` → `72%` → `100%` com checklist animada.
  - *Erro*: queda de rede leva a `10-erros.html?estado=offline`; limite de uso leva a `10-erros.html?estado=cota`.
  - *Sucesso*: título muda para `"Rascunho pronto!"` e abre automaticamente `05` ou `06` (ou via botão `"Abrir rascunho para conferência"`).
- **Gestos**: toque em `"Cancelar"` aborta chamada e volta para `03-novo-pedido.html`.
- **Microcopy**:
  - Selo de tempo: `"Meta: até 1 min"`
  - Etapas: `"1. Buscando dados oficiais"`, `"2. Calculando parcelas e cenários"`, `"3. Montando visual interativo"`

### `05-rascunho-consorcio.html` — Rascunho Consórcio
- **Estados**:
  - *Sucesso (ao vivo)*: todos os sliders recalculam instantaneamente KPIs, barra `"Para onde vai cada R$ 1,00"`, simulação de lance e fórmula preenchida.
  - *Expansão*: `<details>` `"Ver como calculei e fontes"` fechado por padrão, abre ao toque.
  - *Aprovação*: Bottom Sheet `"Explicador aprovado e salvo offline!"`.
- **Gestos**: arrastar sliders (alvo ≥ 48 dp), alternar abas `"Reduzir prazo"` / `"Reduzir parcela"`, toque em `"Aprovar"` ou `"Ajustar pedido"`.
- **Microcopy**:
  - Selo topo: `"Rascunho · Revisar"`
  - Ações fixas: `"Ajustar pedido"` | `"Aprovar"`
  - Rodapé obrigatório: `"Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."`

### `06-rascunho-sac-price.html` — Rascunho SAC × Price
- **Estados**:
  - *Sucesso (ao vivo)*: recalcula 1ª/última parcela SAC, parcela fixa Price, juros totais, diferença de juros e redesenha a curva SVG de saldo devedor.
  - *Aprovação*: Bottom Sheet `"Comparativo aprovado e salvo offline!"`.
- **Gestos**: arrastar sliders `PV`, `Prazo (n)` e `Juros (i a.m.)`; expandir `"Ver como calculei e fontes"`.
- **Microcopy**:
  - Destaque: `"Diferença nos juros totais"`
  - Legenda do gráfico: `"SAC (azul) · Price (âmbar)"`

### `07-apresentacao.html` — Modo Apresentação
- **Estados**:
  - *Consórcio* ou *SAC × Price* (selecionado por parâmetro da navegação).
  - Sem estado de rascunho ou erro bloqueante: funciona 100% offline sobre o pacote HTML aprovado.
- **Gestos**: deslizar sliders com o cliente olhando a tela; toque no ícone compartilhar (`08`) ou fechar (`02`).
- **Microcopy**: idêntico aos títulos e KPIs aprovados, sem termos internos de edição.

### `08-compartilhar.html` — Compartilhar (PDF ou HTML)
- **Estados**:
  - *Padrão*: `PDF` selecionado (`"Padrão"`), `HTML` como alternativa (`"Interativo"`), switch `"Incluir memória de cálculo e fontes"` ligado.
  - *Prévia atualizada*: nome do arquivo alterna entre `.pdf` e `.html`, rodapé da prévia reflete estado do switch.
  - *Sucesso*: Bottom Sheet `"Arquivo PDF pronto para o WhatsApp"` (ou HTML) simulando a Share Sheet nativa do Android.
- **Gestos**: toque nos cards de formato, toque no switch, toque em `"Enviar por WhatsApp"`.
- **Microcopy**:
  - CTA: `"Enviar por WhatsApp"`
  - Subtítulo PDF: `"Leitura direta no WhatsApp em qualquer celular."`
  - Subtítulo HTML: `"Arquivo único para o cliente mexer nos sliders."`

### `09-configuracoes.html` — Configurações e Conta IA
- **Estados**:
  - *Conectada*: mostra avatar, email, selo `"Conectada"`, provedor `ChatGPT` ativo e `Gemini` como `"Em breve"`.
  - *Desconectar*: toque em `"Desconectar conta"` limpa token local e volta para `01-login.html` (explicadores salvos permanecem na biblioteca offline).
- **Gestos**: toque nos itens de diagnóstico abre `10-erros.html` no estado escolhido.

### `10-erros.html` — Estados de Erro e Bloqueio
- **Estados**:
  - *Sem internet (`?estado=offline`)*: informa que nova geração exige rede e lista atalhos clicáveis dos explicadores já salvos offline.
  - *Cota esgotada (`?estado=cota`)*: oferece `"Trocar conta ou provedor"` (`09`) ou `"Abrir biblioteca offline"` (`02`).
  - *CPF/CNPJ bloqueado (`?estado=cpf`)*: mostra trecho mascarado (`"••.•••.•••/••••-••"`) e botão `"Remover dado e editar pedido"` (`03`).
- **Gestos**: alternar abas superiores (`Sem internet`, `Cota da IA`, `CPF / CNPJ`) ou usar botão voltar do Android para retornar ao fluxo anterior.
