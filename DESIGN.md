---
name: "Tradutor PJ"
description: "Profissional lúdico: infográfico financeiro claro, azul profundo, âmbar para rascunho; escuro azul-acinzentado."
colors:
  light-canvas: "#F5F8FC"
  light-surface: "#FFFFFF"
  light-surface-soft: "#EAF0FA"
  light-surface-blue: "#DCE8FB"
  light-border: "#CBD7E8"
  light-ink: "#0F1F38"
  light-muted: "#475B78"
  light-primary: "#0D3B7A"
  light-secondary: "#1954A6"
  light-draft: "#D97706"
  light-info: "#0EA5E9"
  light-danger: "#E11D48"
  dark-canvas: "#0B1424"
  dark-surface: "#131F33"
  dark-container: "#1A2A44"
  dark-text: "#E8EEF8"
  dark-muted: "#9FB0C8"
  dark-primary: "#3B82F6"
  dark-chart: "#60A5FA"
  dark-draft: "#FBBF24"
typography:
  display:
    fontFamily: "Plus Jakarta Sans, Inter, system-ui, sans-serif"
    fontSize: "32px"
    fontWeight: 800
    lineHeight: 1.15
  headline:
    fontFamily: "Plus Jakarta Sans, Inter, system-ui, sans-serif"
    fontSize: "24px"
    fontWeight: 700
    lineHeight: 1.25
  title:
    fontFamily: "Plus Jakarta Sans, Inter, system-ui, sans-serif"
    fontSize: "18px"
    fontWeight: 600
    lineHeight: 1.35
  body:
    fontFamily: "Inter, system-ui, sans-serif"
    fontSize: "16px"
    fontWeight: 400
    lineHeight: 1.5
  number:
    fontFamily: "Inter, system-ui, sans-serif"
    fontSize: "28px"
    fontWeight: 700
    fontFeature: "tnum"
rounded:
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "24px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "24px"
---

# Design System: Tradutor PJ

## Overview

**North Star: "O infográfico na mesa do cliente".** Um gerente mostra o celular a um empresário. A tela precisa ser legível num ambiente claro, parecer séria o suficiente para falar de dinheiro e simpática o bastante para o cliente querer olhar (D11).

Referência aprovada: `design/telas/index.html` (11 telas, claro e escuro) e `design/ux/`. Telas extras descritas em `design/STITCH-PROMPTS.md`.

Há duas camadas visuais:
- **App** (Compose, Material 3 com os tokens acima): biblioteca, pedido, conferência, geração, configurações.
- **Explicador** (HTML gerado pela IA dentro da WebView): segue o mesmo guia de estilo, enviado em todo pedido junto com um modelo HTML base, para todos parecerem da mesma família.

## Colors

- **Azul profundo** (`light-primary`): ação principal, cabeçalhos de explicador, barras principais dos gráficos.
- **Azul secundário** (`light-secondary`) e superfícies azuladas: cartões de destaque, trilhos de slider.
- **Âmbar** (`light-draft`): estado de **rascunho** e destaques de custo (ex.: taxa de administração). Nunca indica erro.
- **Ciano** (`light-info`): dado informativo e terceira série de gráfico.
- **Rosa** (`light-danger`): só erro e bloqueio (ex.: CPF/CNPJ detectado), sempre com ícone e texto.
- **Escuro:** fundo azul-acinzentado (`#0B1424`), não preto puro; azul `#3B82F6` nas ações, `#60A5FA` nos gráficos, âmbar `#FBBF24`.

### Named Rules
**No Green Promise.** Verde não aparece para sugerir ganho ou benefício garantido.
**Draft Is Amber.** Todo rascunho mostra o selo âmbar "Rascunho · Revisar" até ser aprovado.
**Contrast AA.** Texto ≥ 4,5:1 nos dois temas, inclusive o rodapé do aviso.

## Typography

Sans geométrica moderna (Plus Jakarta Sans para títulos, Inter para texto). **Números grandes em negrito e tabulares** (`tnum`), para valores de parcela e total se alinharem.

## Layout

- Celular retrato 412 × 915 de referência; uma meta por tela.
- Cartões de 16–24 px de raio, espaço generoso, base de 4 px.
- Barra de ação fixa no rodapé das telas de rascunho ("Ajustar pedido" / "Aprovar").
- FAB "Novo explicador" com espaço no fim da lista para nunca cobrir botões.

## Components

- **Cartão de explicador (biblioteca):** etiqueta de categoria, data, título "Cliente — produto", uma linha de números-chave, ações "Reabrir", "Apresentar" e compartilhar.
- **Herói do explicador:** faixa em gradiente azul com nome do cliente, "Dados ilustrativos" e 2 blocos de número.
- **Slider com valor:** rótulo, valor atual em destaque e ícone de informação que abre a explicação do parâmetro.
- **Barra empilhada "Para onde vai cada R$ 1,00":** azul, âmbar e ciano, com legenda e valores escritos.
- **Folha "Como calculei":** fórmula, valores usados e fonte (órgão, série, data, URL).
- **Rodapé de aviso:** fixo em todo explicador, HTML e PDF.
- **Modo apresentação:** tela cheia, sem barras de edição, selo de rascunho ou atalhos; só conteúdo e aviso.
- **Selo de privacidade:** "Sem CPF/CNPJ" no pedido; alerta rosa quando detectar.

## Do's and Don'ts

- **Do** mostrar a fonte de todo número e o selo "Dados ilustrativos".
- **Do** manter o modo apresentação limpo, legível de longe.
- **Don't** usar logo, nome ou cores de banco real.
- **Don't** mostrar CPF, CNPJ ou conta em nenhuma tela.
- **Don't** usar verde para benefício ou vermelho para custo; custo é âmbar e texto.
