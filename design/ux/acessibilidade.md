# Acessibilidade e Ergonomia — Tradutor PJ

Especificação de acessibilidade para o app Android (Material 3 / Jetpack Compose) nos temas claro e escuro.

---

## 1. Alvos de toque ≥ 48 dp

Todos os elementos interativos respeitam área mínima clicável de **48 × 48 dp** (Material 3):
- **Botões da barra superior** (voltar, configurações, compartilhar, fechar): `48 × 48 dp`.
- **Botões principais / CTAs**: altura mínima `50–56 dp` (`Entrar com ChatGPT` = 54 dp, FAB `Novo explicador` = 56 dp, `Gerar explicador` = 54 dp, `Aprovar` / `Ajustar pedido` = 50 dp).
- **Chips de filtro (`02`) e presets (`03`)**: altura mínima `48 dp` com espaçamento horizontal ≥ 8 dp entre alvos.
- **Sliders (`05`, `06`, `07`)**: container de toque com `min-height: 48 dp` ao redor da trilha (`8 dp`) e polegar (`24 dp`), evitando toques acidentais em cartões adjacentes.
- **Ações de cartão (`02`)**: botões `Editar / Reabrir`, `Apresentar` e compartilhar (`48 × 48 dp`) com gap de `8 dp` e clearance inferior na lista (`128 px`) para o FAB nunca obstruir o último cartão.

---

## 2. Tamanho de fonte dinâmico (Font Scaling até 200%)

- Usar `sp` em toda tipografia no Kotlin/Compose (`MaterialTheme.typography`), respeitando a preferência do sistema até `2.0x`.
- **Regras de adaptação quando fonte ≥ 1.3x**:
  - Cartões em grid de 2 colunas (`kpi-grid`, `compare-grid`, `format-grid`, `slider-grid-2`) devem empilhar para 1 coluna se a largura disponível por coluna cair abaixo de `150 dp` ou quando `fontScale >= 1.5f`.
  - Labels de sliders (`slider-head`) permitem quebra em 2 linhas (`flex-wrap`) mantendo o valor numérico destacado em `tabular-nums`.
  - Nenhum texto fica preso em `maxLines = 1` com `ellipsis` em valores monetários ou avisos obrigatórios.
  - O rodapé educativo obrigatório deve permanecer 100% legível e rolável em todas as escalas de fonte.

---

## 3. Leitor de tela (TalkBack)

### Rótulos de controles
- **Sliders (`05`, `06`, `07`)**: expor `stateDescription` / `aria-valuetext` dinâmico com unidade falada em português claro:
  - Carta: `"R$ 200.000"` (não `"200000"`).
  - Prazo: `"120 meses"`.
  - Taxa adm. / Juros: `"16,0 por cento"` / `"1,45 por cento ao mês"`.
- **Alternadores e abas (`role="tab"` / `role="switch"`)**: anunciar estado selecionado (`aria-selected="true/false"`, `aria-checked="true/false"`).
- **Chips de categoria (`02`)**: ao filtrar, anunciar em `liveRegion` (`POLITE`) a contagem visível: `"Mostrando 2 explicadores de Crédito PJ"`.
- **Validação de CPF/CNPJ (`03`)**: selo `"Dado sensível detectado"` dentro de região `aria-live="polite"` anuncia imediatamente ao usuário que há dado bloqueado.
- **Progresso (`04`)**: barra com `role="progressbar"`, `aria-valuenow` (`34`, `72`, `100`) e título atualizado para `"Rascunho pronto!"`.

### Gráficos com valores falados
- **Barra de composição (`05`, `07`)**: a barra visual tem `aria-hidden="true"` para não duplicar ruído; imediatamente abaixo, cada linha da lista (`Fundo comum`, `Taxa de administração`, `Fundo de reserva`) é lida como bloco único: `"Fundo comum (carta): R$ 1.666,67, R$ 0,85 por real"`.
- **Curva de saldo devedor (`06`, `07`)**: o SVG possui `role="img"` e `aria-label` recalculado ao vivo sempre que os sliders mudam, por exemplo:
  > *"Curva de saldo devedor de R$ 200.000 em 60 meses: SAC tem juros totais de R$ 88.450 e Price de R$ 100.823."*
- Nunca depender apenas da cor (azul vs. âmbar) para diferenciar séries: sempre acompanhar legenda textual (`SAC` / `Price`) e rótulos numéricos.

---

## 4. Contraste nos dois temas (WCAG AA ≥ 4,5:1)

Sem preto puro (`#000000`) no escuro e mantendo a identidade em azul profundo:

| Papel visual | Modo Claro (Hex) | Fundo Claro | Contraste Claro | Modo Escuro (Hex) | Fundo Escuro | Contraste Escuro |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Texto principal (`--ink`)** | `#0f1f38` | `#ffffff` | **16,2:1** | `#edf3fc` | `#162235` | **13,7:1** |
| **Texto secundário (`--ink-muted`)** | `#475b78` | `#ffffff` | **6,8:1** | `#a8bdd8` | `#162235` | **7,9:1** |
| **Texto sobre superfície variant** | `#475b78` | `#eaf0fa` | **5,9:1** | `#a8bdd8` | `#1e2d45` | **6,7:1** |
| **Texto acento (`--primary-ink`)** | `#0d3b7a` | `#ffffff` | **10,9:1** | `#93c5fd` | `#162235` | **8,9:1** |
| **Botão primário (`#fff` sobre `--primary`)** | `#ffffff` | `#0d3b7a` | **10,9:1** | `#ffffff` | `#1a56b0` | **7,2:1** |
| **Selo âmbar (`--amber-ink` / `--amber-soft`)** | `#92400e` | `#fef3c7` | **6,4:1** | `#fde68a` | `#3b290c` | **11,2:1** |
| **Selo coral (`--coral-ink` / `--coral-soft`)** | `#c2410c` | `#ffedd5` | **4,8:1** | `#fed7aa` | `#3d1e14` | **10,6:1** |
| **Linha do gráfico SAC (`--chart-sac`)** | `#0d3b7a` | `#f5f8fc` | **10,3:1** | `#60a5fa` | `#0f1726` | **6,5:1** |
| **Linha do gráfico Price (`--chart-price`)** | `#d97706` | `#f5f8fc` | **3,1:1** *(UI ≥ 3:1)* | `#fbbf24` | `#0f1726` | **10,9:1** |

*Observação*: os sliders usam trilha de alto contraste (`#dce8fb` no claro, `#294269` no escuro) e polegar com borda separadora (`#ffffff` no claro, `#0f1726` no escuro), atendendo ≥ 3:1 para componentes de UI.

---

## 5. Uso com uma mão (Ergonomia de polegar)

- **Ações primárias no terço inferior**:
  - `02`: FAB `"Novo explicador"` no canto inferior direito (mão direita padrão).
  - `03`: Botão `"Gerar explicador"` fixo no rodapé (`bottom-cta`) e botão de microfone centralizado logo abaixo dos presets.
  - `05` e `06`: Barra fixa `"Ajustar pedido"` + `"Aprovar"` ancorada na base; Bottom Sheet de pós-aprovação abre de baixo para cima.
  - `08`: `"Enviar por WhatsApp"` fixo na base.
- **Cabeçalho reservado para contexto e saída segura**: título, indicador de rascunho e botão voltar/fechar ficam no topo para evitar toques acidentais enquanto o gerente segura o celular ou o passa ao cliente.
- **Estabilidade na mão**: em `07-apresentacao.html`, controles com sliders largos evitam necessidade de digitação em pé ou na mesa do cliente.
