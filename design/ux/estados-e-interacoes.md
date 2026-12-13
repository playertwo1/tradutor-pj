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
- **Privacidade antes de qualquer envio (D9, H8)**:
  - O filtro de CPF, CNPJ e dados bancários roda no aparelho antes da chamada à IA, em texto, voz, anexos e links.
  - Antes do envio, o app mostra ao gerente o conteúdo que vai sair e exige autorização. Se não der para garantir a remoção de dado proibido, bloqueia o envio.
  - Busca pública usa consulta genérica, sem nome do cliente nem detalhe privado do atendimento.
  - Atendimentos são isolados: mensagens, anexos, valores e versões de um cliente não aparecem em outro, salvo reutilização por seleção manual (H9).
- **Dado indisponível (H7)**:
  - Se a fonte oficial falhar, o app procura alternativa confiável. Sem ela, oferece o último valor com data, pede o dado ou usa controle editável. Nunca apresenta dado histórico como atual nem norma não confirmada como vigente.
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
  - *Padrão*: cartão hero azul profundo + destaques + CTA `"Entrar com ChatGPT"` + botão `"Entrar com Gemini"` habilitado (R4). O login real dos dois provedores aguarda autorização do autor (R7).
  - *Carregando*: spinner inline no botão `"Entrar com ChatGPT"` com texto `"Conectando sua conta..."` enquanto abre Custom Tab / OAuth.
  - *Erro*: snackbar `"Não foi possível concluir o acesso. Tente novamente."` mantendo o botão habilitado.
  - *Sucesso*: redireciona para `Início` (H5).
  - *Gemini bloqueado por termos (403 confirmado)*: desliga o Gemini, avisa `"Gemini desativado após recusa de acesso."` e mantém os rascunhos (T6.3). Em `09` o provedor aparece como `"Gemini indisponível"`.
- **Gestos**: toque simples em `"Entrar com ChatGPT"` ou `"Entrar com Gemini"`. O Gemini abre o login com conta Google diferente das contas Antigravity do autor (T6.1).
- **Microcopy**:
  - Título: `"Explique números com clareza na frente do cliente"`
  - CTA: `"Entrar com ChatGPT"`
  - Nota: `"Uso pessoal de apoio educativo. Não insira CPF, CNPJ ou dados bancários sigilosos nos pedidos."`

### `Início` — Tela principal após o login (alvo H5, V0.3; sem tela no protótipo)
- **Estados**:
  - *Primeiro uso, sem rascunhos*: campo de pedido com chips de exemplo, sem seções vazias.
  - *Com rascunhos ou aprovados*: seções `"Rascunhos"` (cliente, produto, última edição, selo `"Rascunho · Revisar"`), `"Favoritos"` e `"Recentes"`. Aprovados mostram `"Aprovado · offline"`; rascunho e aprovado nunca usam o mesmo selo (H5, D7).
  - *Sem internet*: campo e rascunhos seguem disponíveis; gerar leva a `10-erros.html?estado=offline`.
- **Gestos**: toque no campo para escrever ou ditar (mesmo fluxo de `03`); toque num rascunho retoma com o contexto (`03`, `04`, `05` ou `06`); toque num aprovado recente abre `"Apresentar"` ou compartilhar. A navegação principal tem `Início`, `Biblioteca` e `Ajustes`.
- **Microcopy** (proposta, a validar no protótipo):
  - Campo: `"Peça um explicador por voz ou texto"`
  - Chip de modo: `"Automático · trocar"`

### `02-biblioteca.html` — Biblioteca Offline
- **Estados**:
  - *Vazio (inicial ou busca sem resultado)*: cartão tracejado `"Nenhum explicador encontrado para essa busca. Crie um novo abaixo com voz ou texto."`
  - *Carregando*: skeleton de 3 cartões (somente na primeira indexação local).
  - *Erro*: não bloqueia leitura; se armazenamento local falhar, alerta discreto `"Não foi possível carregar um item salvo."`
  - *Sucesso*: lista de cartões com selo `"4 offline"`, busca instantânea sem acento e chips de filtro (`Todos`, `Consórcio`, `Crédito PJ`, `Recebíveis`). Só aprovados aparecem aqui, com `"Aprovado v… · offline"`; rascunhos ficam em `Início` e em `05`/`06` (H5, D7).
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
  - *Anexo (alvo H8)*: antes do envio, mostra o texto extraído com a origem (página e trecho, ou aba e células) e pede autorização. Se não der para garantir a remoção de dado proibido, bloqueia com o mesmo aviso de CPF/CNPJ.
  - *Sucesso*: selo `"Números prontos"` com os 4 campos extraídos (`Produto identificado`, `Empresa (ilustrativa)`, `Valor base`, `Prazo detectado`).
  - *Dado faltando (alvo H4, H6)*: o app sugere a pergunta, a hipótese identificada ou um controle editável. O gerente responde, escolhe `"use um exemplo"`, `"deixe editável"` ou `"não sei"`, ou interrompe e gera o rascunho.
  - *Modo (alvo H4, H5, H6)*: chip `"Automático · trocar"` mostra o modo escolhido (Rápido, Conversacional ou Detalhado). A escolha manual do gerente prevalece e o assistente só sugere trocar.
- **Gestos**: toque para ditar (toggle ou segurar para gravar — suporta os dois modos), toque nos chips para preencher exemplo, rolagem suave.
- **Microcopy**:
  - CTA: `"Gerar explicador"`
  - Aviso fixo: `"Filtro local ativo: CPFs ou CNPJs são bloqueados antes do envio."`

### `04-gerando.html` — Gerando Explicador
- **Estados**:
  - *Carregando (etapas 1 → 2 → 3)*: barra de progresso de `34%` → `72%` → `100%` com checklist animada.
  - *Erro*: queda de rede leva a `10-erros.html?estado=offline`; limite de uso leva a `10-erros.html?estado=cota`, que oferece `"Gerar com o outro provedor"` quando houver (T6.2, D15).
  - *Sucesso*: título muda para `"Rascunho pronto!"` e abre automaticamente `05` ou `06` (ou via botão `"Abrir rascunho para conferência"`). Se a verificação der **Inconsistência**, o rascunho abre com o motivo e sem liberar apresentação nem compartilhamento (H2, H3).
  - *Fonte indisponível (H7)*: a etapa 1 mostra `"Dado oficial indisponível: usando o último valor de [data]"` ou pede o dado ao gerente.
- **Gestos**: toque em `"Cancelar"` aborta chamada e volta para `03-novo-pedido.html`.
- **Microcopy**:
  - Selo de tempo: `"Meta: até 1 min"`
  - Etapas: `"1. Buscando dados oficiais"`, `"2. Calculando parcelas e cenários"`, `"3. Montando visual interativo"`

### `05-rascunho-consorcio.html` — Rascunho Consórcio
- **Estados**:
  - *Sucesso (ao vivo)*: todos os sliders recalculam instantaneamente KPIs, barra `"Para onde vai cada R$ 1,00"`, simulação de lance e fórmula preenchida.
  - *Expansão*: `<details>` `"Ver como calculei e fontes"` fechado por padrão, abre ao toque com fórmula, valores usados, origem de cada dado (oficial, informado, calculado, projeção, hipotético ou não confirmado), órgão, série, datas de consulta e de referência, URL, premissas, limitações e o resultado da verificação (H2, H7).
  - *Verificado*: selo de verificação em azul; aprovação normal. Verificado não substitui a aprovação (D7).
  - *Revisão necessária*: fórmula sem verificação independente. Aprovar exige marcar `"Conferi os cálculos"` (H2).
  - *Inconsistência*: `Apresentar` e compartilhar ficam bloqueados com o motivo. `"Corrigir automaticamente"` gera novo rascunho e repete as verificações (H3).
  - *Apontamentos (H3)*: Crítica bloqueia; Alta pede esclarecimento ou confirmação de premissa; Média, Baixa e Informativa são opcionais e podem ser aceitos um a um ou em conjunto. Cada um mostra a justificativa e separa objeção de erro comprovado.
  - *Aprovação*: Bottom Sheet `"Explicador aprovado e salvo offline!"`.
- **Gestos**: arrastar sliders (alvo ≥ 48 dp), alternar abas `"Reduzir prazo"` / `"Reduzir parcela"`, toque em `"Aprovar"` ou `"Ajustar pedido"`. Alvo V0.4: `"Pedir segunda opinião"` (só por pedido do gerente, com o filtro de privacidade antes do envio) e `"Comparar versões"` (H2, H3, H6).
- **Microcopy**:
  - Selo topo: `"Rascunho · Revisar"`
  - Selo de verificação (proposta, a validar): `"Verificado"`, `"Revisão necessária"`, `"Inconsistência"`
  - Ações fixas: `"Ajustar pedido"` | `"Aprovar"`
  - Rodapé obrigatório: `"Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."`

### `06-rascunho-sac-price.html` — Rascunho SAC × Price
- **Estados**:
  - *Sucesso (ao vivo)*: recalcula 1ª/última parcela SAC, parcela fixa Price, juros totais, diferença de juros e redesenha a curva SVG de saldo devedor.
  - *Verificações*: mesmas regras de `05` (Verificado, Revisão necessária, Inconsistência e apontamentos por gravidade).
  - *Aprovação*: Bottom Sheet `"Comparativo aprovado e salvo offline!"`.
- **Gestos**: arrastar sliders `PV`, `Prazo (n)` e `Juros (i a.m.)`; expandir `"Ver como calculei e fontes"`.
- **Microcopy**:
  - Destaque: `"Diferença nos juros totais"`
  - Legenda do gráfico: `"SAC (azul) · Price (âmbar)"`

### `07-apresentacao.html` — Modo Apresentação
- **Estados**:
  - *Consórcio* ou *SAC × Price* (selecionado por parâmetro da navegação).
  - Entra só com versão aprovada e sem Inconsistência (H2). Sem estado de rascunho ou erro bloqueante: funciona 100% offline sobre o pacote HTML aprovado.
  - Alvo H10: capítulos e outros formatos usam os mesmos valores; trocar um controle recalcula os resultados dependentes.
- **Gestos**: deslizar sliders com o cliente olhando a tela; toque no ícone compartilhar (`08`) ou fechar (`02`).
- **Microcopy**: idêntico aos títulos e KPIs aprovados, sem termos internos de edição.

### `08-compartilhar.html` — Compartilhar (PDF ou HTML)
- **Estados**:
  - *Padrão*: `PDF` selecionado (`"Padrão"`), `HTML` como alternativa (`"Interativo"`), switch `"Incluir memória de cálculo e fontes"` ligado.
  - *Cenários e versão (alvo H11)*: seleção de um ou mais cenários, inclusive o original; versões `Resumida`, `Completa`, `Executiva`, `Educativa` e `Interativa`. A prévia mostra os valores. Formatos além de PDF e HTML ficam para V0.7.
  - *Validação antes do envio (H11)*: aprovação, cenários, privacidade, ausência de comentários internos e de dados de outros atendimentos, avisos e funcionamento do arquivo. Falha bloqueia com o motivo. Texto, premissa ou cálculo novo exige nova revisão (D7).
  - *HTML interativo (alvo H11, V0.7)*: `Somente leitura`, `Editar parâmetros selecionados` ou `Todos os controles autorizados`, com `Restaurar cenário original`.
  - *Prévia atualizada*: nome do arquivo alterna entre `.pdf` e `.html`, rodapé da prévia reflete estado do switch.
  - *Sucesso*: Bottom Sheet `"Arquivo PDF pronto para o WhatsApp"` (ou HTML) simulando a Share Sheet nativa do Android. O app não presume entrega; o histórico de preparação guarda data, versão, formato, cenários e valores (H11).
- **Gestos**: toque nos cards de formato, toque no switch, toque em `"Enviar por WhatsApp"`.
- **Microcopy**:
  - CTA: `"Enviar por WhatsApp"`
  - Subtítulo PDF: `"Leitura direta no WhatsApp em qualquer celular."`
  - Subtítulo HTML: `"Arquivo único para o cliente mexer nos sliders."`

### `09-configuracoes.html` — Configurações e Conta IA

- **Dados e preferências (R5)** — escolher tema Claro, Escuro ou Sistema e padrão de envio PDF ou HTML. Refletir a escolha na próxima prévia. Manter o bloqueio CPF/CNPJ ativo e explicar “O que vai para a IA”.
- **Exportar biblioteca** — escolher destino para a cópia local. Mostrar conclusão, cancelamento ou erro. O backup não é o documento para o cliente.
- **Importar biblioteca** — validar o arquivo, apresentar itens e conflitos antes de confirmar e encaminhar itens à revisão. Falha preserva o acervo existente.
- **Estados**:
  - *Conectada*: mostra avatar, email, selo `"Conectada"` e os provedores `ChatGPT` e `Gemini`, cada um com seu status. Gemini bloqueado por termos (403 confirmado) aparece como `"Gemini indisponível"` e não é usado (T6.3).
  - *Preferências (alvo H4, H5)*: modo preferido para novos pedidos, `Automático` por padrão.
  - *Memória (alvo H9, V0.8; local a definir)*: ver quais memórias foram usadas, editar, desativar, excluir, desligar o recurso e iniciar conversa temporária.
  - *Desconectar*: toque em `"Desconectar conta"` limpa token local e volta para `01-login.html` (explicadores salvos permanecem na biblioteca offline).
- **Gestos**: toque nos itens de diagnóstico abre `10-erros.html` no estado escolhido.

### `10-erros.html` — Estados de Erro e Bloqueio
- **Estados**:
  - *Sem internet (`?estado=offline`)*: informa que nova geração exige rede e lista atalhos clicáveis dos explicadores já salvos offline.
  - *Cota esgotada (`?estado=cota`)*: oferece `"Gerar com o outro provedor"` quando houver (T6.2), `"Trocar conta ou provedor"` (`09`) ou `"Abrir biblioteca offline"` (`02`).
  - *CPF/CNPJ bloqueado (`?estado=cpf`)*: mostra trecho mascarado (`"••.•••.•••/••••-••"`) e botão `"Remover dado e editar pedido"` (`03`).
- **Gestos**: alternar abas superiores (`Sem internet`, `Cota da IA`, `CPF / CNPJ`) ou usar botão voltar do Android para retornar ao fluxo anterior.

---

## Convenções e propostas a validar

- `Aprovar` com Inconsistência: H2 e H3 bloqueiam apresentação e compartilhamento, mas não dizem se a aprovação em si fica bloqueada. Proposta para M18 — manter o rascunho bloqueado e validar o comportamento do botão com o autor.
- Nome da tela de boas-vindas: o código da 0.1.0 a chama de `Início`; H5 reserva esse nome para a home pós-login. O roadmap prevê a separação em M13.1.
- Cores e microcopy dos estados de verificação, de `Início` e da central de compartilhamento são propostas, a validar no protótipo.
- H12 não cita o Início de H5 nominalmente; o roadmap o coloca em V0.3 (M13). A central de H11 cobre PDF e HTML em V0.3 e os demais formatos em V0.7.
- Onde fica a memória de H9: proposta em Ajustes.
