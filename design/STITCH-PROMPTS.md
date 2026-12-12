# Tradutor PJ — prompts para o Google Stitch

Como usar:
1. Cole o **Prompt mestre** primeiro (modo Mobile). Ele define app, estilo e componentes.
2. Depois, gere uma tela por vez colando cada **prompt de tela**. Cada um já repete o essencial do estilo, porque o Stitch perde contexto entre gerações.
3. Gere tudo em **tema claro**; no fim use o prompt "Variante escura" em cada tela aprovada.

As instruções estão em inglês, que o Stitch segue melhor; **todo o texto da interface está em português do Brasil**, entre aspas.

---

## Prompt mestre

```
Design a native Android app (Material 3, portrait phone 412x915) called "Tradutor PJ".

WHAT IT IS: a personal tool for a bank relationship manager who serves small businesses in Brazil. Sitting at the client's table, the manager asks an AI, by voice or text, to explain a financial product ("explain a R$ 200k consórcio over 120 months for Padaria Silva"). The AI generates an INTERACTIVE EXPLAINER: sliders change numbers and charts live, in front of the client. Every explainer shows a "calculation memory" (how each number was computed) and the official SOURCE of each data point (e.g. Banco Central do Brasil, SGS series, date). The manager must APPROVE a draft before showing it. Approved explainers go to an offline library, can be reopened with a new client name and values, presented full-screen without editing UI, and shared by WhatsApp as PDF (default) or interactive HTML.

STYLE: "playful professional" — like a clean financial infographic. Light background (#F5F8FC), deep blue primary (#0D3B7A, secondary #1954A6), ink #0F1F38, muted text #475B78, borders #CBD7E8, soft blue surfaces #EAF0FA / #DCE8FB, warm accent amber #D97706 (used for "draft" badges and highlights), info cyan #0EA5E9. NEVER use green to suggest a guaranteed benefit. Simple flat illustrations and icons, rounded cards (16–24px radius), generous spacing, large numbers in bold, friendly but serious. Font: a modern geometric sans (e.g. Plus Jakarta Sans / Inter), numbers tabular. Touch targets ≥ 48dp. One goal per screen. Readable in bright environments.

RULES: all UI copy in Brazilian Portuguese. All data fictional and labeled "Dados ilustrativos". No bank brand, logo or bank colors. No CPF/CNPJ anywhere. Every explainer has a fixed footer: "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."

AI LOGIN: "Entrar com ChatGPT" is active; Gemini shows as "Em breve".
```

---

## Telas (gere uma por vez)

Prefixo curto para colar antes de cada tela, se o Stitch tiver esquecido o estilo:
```
Tradutor PJ, Android Material 3, 412x915, playful professional infographic style, light #F5F8FC background, deep blue #0D3B7A primary, amber #D97706 for draft badges, no green for benefits, rounded cards, Brazilian Portuguese copy, fictional data.
```

### 01 — Boas-vindas / Login
```
Welcome screen. Top: app mark (speech bubble + bar chart icon in deep blue square) and name "Tradutor PJ", tagline "Explique números com clareza na frente do cliente". Center: friendly flat illustration of a manager showing a phone with a colorful chart to a small business owner. Three short value bullets with icons: "Peça por voz ou texto", "Contas com memória de cálculo e fonte oficial", "Biblioteca offline para reusar". Primary full-width button "Entrar com ChatGPT" (OpenAI-neutral icon, no logos). Secondary disabled button "Entrar com Gemini" with chip "Em breve". Small footer text: "Uso pessoal. Não envie CPF, CNPJ ou dados bancários."
```

### 02 — Biblioteca (início)
```
Home / library screen. Top app bar: app mark, title "Biblioteca", subtitle "Pronto para abrir sem internet", settings icon button. Search field "Buscar cliente ou produto (ex.: Padaria)". Horizontal filter chips: "Todos (4)", "Consórcio", "Financiamento", "Crédito PJ", "Recebíveis". Section label "Explicadores salvos" with small chip "4 offline". List of cards, each: colored category tag, date ("Hoje · Ilustrativo"), title "Padaria Silva — Carta de R$ 200 mil", one line of key numbers "120 meses · Parcela ref. R$ 1.966,67", and three actions: tonal "Editar / Reabrir", filled "Apresentar", icon button share. Cards: Consórcio (Padaria Silva), SAC × Price (Marcenaria Horizonte, R$ 200 mil, 60 meses, 1,45% a.m.), Capital de giro (Oficina Central, R$ 80 mil, 24 meses), Antecipação (Loja Bela Vista, R$ 50 mil em recebíveis). Extended FAB bottom-right "+ Novo explicador"; leave bottom padding so FAB never covers card buttons.
```

### 03 — Biblioteca vazia (primeiro uso)
```
Empty state of the library. Same top bar and search as the library. Center illustration of an empty bookshelf with a sparkle. Title "Sua biblioteca está vazia". Body "Peça seu primeiro explicador. Ele fica salvo e abre mesmo sem internet." Primary button "Criar primeiro explicador". Below, three tappable example chips: "Consórcio de R$ 200 mil", "SAC × Price no imobiliário", "Antecipação de recebíveis".
```

### 04 — Novo pedido (voz ou texto)
```
New request screen. Top bar: back arrow, title "Novo explicador", right chip "Sem CPF/CNPJ" with shield icon. Large multiline text field with placeholder "Ex.: Explica consórcio de R$ 200 mil em 120 meses para a Padaria Silva, taxa adm 16%". Example chips row: "Consórcio", "SAC × Price", "Capital de giro", "Antecipação", "CDB × LCI". Center-bottom: big circular microphone button (72dp) in deep blue with label "Toque para ditar". Primary button "Continuar" (disabled until text exists).
```

### 05 — Ditando (voz ativa)
```
Voice dictation state of the new request screen. Microphone button active with animated sound waves around it, label "Ouvindo… fale o produto, valores e prazo". Live transcription appearing in the text field: "consórcio de duzentos mil em cento e vinte meses para a padaria silva". Buttons: "Parar" (outlined) and "Usar texto" (filled).
```

### 06 — Conferir pedido
```
Confirm request screen. Title "Confira antes de gerar". Card "Pedido transcrito" with the sentence. Below, extracted fields as editable pill rows with icons: "Produto: Consórcio", "Cliente: Padaria Silva", "Valor: R$ 200.000", "Prazo: 120 meses", "Taxa de administração: 16%", "Fundo de reserva: 2%". Amber info banner: "Números ditados podem sair errados. Toque para corrigir." Privacy row with check icon: "Nenhum CPF ou CNPJ detectado". Primary button "Gerar explicador", secondary "Editar texto".
```

### 07 — CPF/CNPJ bloqueado
```
Blocking state on the confirm screen. A red-outlined inline alert (use a muted rose #E11D48 only for this error): icon shield-alert, title "Pedido bloqueado", body "Encontramos algo parecido com CPF ou CNPJ. Esses dados não podem ir para a IA. O nome da empresa pode." The detected text is highlighted with strikethrough. Buttons: "Remover e continuar" (filled), "Editar texto" (outlined).
```

### 08 — Gerando
```
Generating screen. Top: chip "Meta: até 1 min" and text button "Cancelar". Center: playful illustration of chart pieces assembling. Title "Montando seu explicador". Vertical stepper with 3 steps and live state: "1. Buscando dados oficiais — Banco Central (Selic, IPCA, TR)" done check, "2. Calculando parcelas e cenários" in progress spinner, "3. Montando visual interativo" pending. Linear progress bar 60%. Small text "Você pode voltar à biblioteca; avisamos quando ficar pronto."
```

### 09 — Rascunho: Consórcio
```
Draft explainer for consórcio. Top bar: back, title "Consórcio", amber chip "Rascunho · Revisar". Hero card in deep blue gradient: "Padaria Silva · Dados ilustrativos", title "Simulador de Consórcio PJ", two stat tiles "Parcela mensal estimada R$ 1.966,67" and "Total pago ao final R$ 236.000". Card "Ajuste os parâmetros ao vivo" with sliders and values: "Carta de crédito R$ 200.000", "Prazo 120 meses", "Taxa adm. 16,0%", "Fundo reserva 2,0%" (each with info icon). Card "Para onde vai cada R$ 1,00": stacked horizontal bar (deep blue fundo comum 85%, amber taxa adm 14%, cyan fundo reserva 1%) with legend and values R$ 1.666,67 / R$ 266,67 / R$ 33,33. Card "Simular lance": toggle "Lance livre / Lance embutido", slider "Lance 20% = R$ 40.000", result "Saldo após contemplação R$ 196.000 · parcela segue R$ 1.966,67 por 100 meses". Text button "Ver como calculei e fontes". Fixed footer disclaimer. Sticky bottom bar: outlined "Ajustar pedido", filled "Aprovar" with check.
```

### 10 — Rascunho: SAC × Price
```
Draft explainer comparing SAC vs Price amortization for a real-estate loan. Top bar: back, title "SAC × Price", amber chip "Rascunho · Revisar". Hero deep-blue card "Marcenaria Horizonte · Dados ilustrativos", title "Comparativo de Amortização", two columns: "SAC (decrescente) 1ª parcela R$ 6.233,33, Juros totais R$ 88.450, Última R$ 3.381,67" and "Price (fixa) Parcela R$ 5.013,63, Juros totais R$ 100.818, Total R$ 300.818", footer row "Diferença nos juros totais R$ 12.368". Card "Curva do saldo devedor": line chart over 60 months, SAC deep blue straight line, Price amber curve, axis labels "Mês 0 / 30 / 60", values "200k / 100k / 0". Card "Parcela mês a mês": small bar chart SAC decreasing vs Price flat. Sliders: "Valor financiado R$ 200.000", "Prazo 60 meses", "Juros 1,45% a.m.". Plain-language tip with bulb icon: "No SAC você paga mais no começo e menos juros no total. Na Price a parcela cabe melhor no início." Text button "Ver como calculei e fontes". Disclaimer footer. Bottom bar "Ajustar pedido" / "Aprovar".
```

### 11 — Memória de cálculo e fontes (bottom sheet)
```
Modal bottom sheet over the draft explainer, title "Como calculei", handle at top, close button. Sections with monospace formula chips: "Parcela Price = PV × i ÷ (1 − (1 + i)^−n)", substituted values "200.000 × 0,0145 ÷ (1 − 1,0145^−60) = R$ 5.013,63"; "Amortização SAC = PV ÷ n = R$ 3.333,33"; "Juros do mês = saldo × i". Section "Fontes" with list items: "Banco Central do Brasil — SGS 432 (Selic meta) — consultado 08/12/2026", "Lei 11.795/2008 — Lei do Consórcio", each with external-link icon. Section "Premissas" bullet list: "Taxa fixa durante todo o prazo", "Sem seguros e tarifas", "Valores ilustrativos". Note: "A IA mostrou as contas para você conferir antes de apresentar."
```

### 12 — Ajustar pedido
```
Adjust request bottom sheet. Title "O que mudar?". Text field with placeholder "Ex.: troque para 80 meses e mostre o lance embutido". Quick suggestion chips: "Linguagem mais simples", "Mais visual", "Adicionar exemplo do dia a dia", "Comparar com financiamento". Primary button "Regerar", secondary "Cancelar". Small note "Uma nova versão será criada; a anterior fica no histórico."
```

### 13 — Aprovado
```
Approval confirmation. Snackbar-like success card on top of the explainer, deep blue check icon (not green): "Aprovado e salvo na biblioteca · versão 1". Explainer chip changes from amber "Rascunho" to blue "Aprovado v1". Bottom bar now shows: filled "Apresentar", outlined "Compartilhar", icon "Mais".
```

### 14 — Detalhe do explicador salvo (reabrir)
```
Saved explainer detail. Header: category tag "Consórcio", title "Padaria Silva — Carta de R$ 200 mil", chip "Aprovado v2 · offline". Section "Trocar para outro cliente": fields "Nome do cliente" (Padaria Silva), and value fields "Carta", "Prazo", "Taxa adm." with current values. Section "Versões": list v2 (atual), v1, each with date and "Abrir". Buttons: filled "Apresentar", outlined "Duplicar para novo cliente", text "Compartilhar". Overflow menu with "Excluir".
```

### 15 — Modo apresentação (tela cheia)
```
Full-screen presentation mode, no app bars, no edit buttons, no draft chips, no internal notes. Only the explainer: large title "Seu consórcio, Padaria Silva", big parcel number "R$ 1.966,67 por mês", the stacked "Para onde vai cada R$ 1,00" bar, and 2 big friendly sliders (Carta, Prazo) the client can touch. Large type for reading across a table. Discreet top-right close "X" (48dp) at 40% opacity. Disclaimer footer visible. Landscape-friendly composition hint.
```

### 16 — Compartilhar
```
Share screen. Title "Compartilhar com o cliente". Two selectable format cards side by side: "PDF" (selected by default, chip "Padrão", subtitle "Abre em qualquer celular") and "HTML interativo" (subtitle "Cliente mexe nos valores no navegador"). Preview card of page 1 of the PDF with the explainer summary and disclaimer. Toggle "Incluir memória de cálculo e fontes" on. Text "O aviso de simulação vai em todas as páginas." Primary button "Enviar pelo WhatsApp", secondary "Salvar no aparelho".
```

### 17 — Configurações
```
Settings screen. Sections: "Conta de IA" — card "ChatGPT conectado" with masked account email and button "Desconectar"; row "Gemini" with chip "Em breve". "Aparência" — segmented control "Claro / Escuro / Sistema". "Privacidade" — switch "Bloquear CPF/CNPJ no pedido" (on, locked), row "O que vai para a IA" opening explanation. "Dados" — "Exportar biblioteca", "Importar biblioteca". "Sobre" — "Versão 0.1.0", "Aviso legal".
```

### 18 — O que vai para a IA (explicação)
```
Info screen "O que vai para a IA". Two columns with icons: "Pode ir" — produto, valores, prazos, taxas, segmento, nome da empresa; "Nunca vai" — CPF, CNPJ, dados de conta, senhas, documentos. Footer note "Explicadores salvos ficam só no seu celular."
```

### 19 — Sem internet
```
Error state: offline. Illustration of a cloud with a slash. Title "Sem conexão com a internet". Body "Para criar um explicador novo precisamos de rede, mas os aprovados continuam funcionando." List "Disponíveis offline agora" with 2 saved items and "Abrir" buttons. Primary "Tentar novamente".
```

### 20 — Cota da IA esgotada
```
Error state: AI quota exhausted. Gauge illustration at 100%. Title "Sua cota do ChatGPT acabou por agora". Body "Explicadores salvos seguem funcionando. A cota volta em 3 h 20 min." Buttons: "Usar explicador salvo" (filled), "Gerar com Gemini" (disabled, chip "Em breve").
```

### 21 — Erro na geração
```
Error state: generation failed validation. Icon warning in amber. Title "Não consegui montar com segurança". Body "A conta não fechou com a memória de cálculo. Prefiro não mostrar número errado ao cliente." Buttons "Tentar de novo" (filled), "Ajustar pedido" (outlined).
```

---

## Variante escura (aplique em cada tela aprovada)
```
Create the dark theme variant of this exact screen, same layout and content. Background deep blue-gray #0B1424 (not pure black), surfaces #131F33 / #1A2A44, primary blue #3B82F6 for buttons, chart blue #60A5FA, amber #FBBF24, text #E8EEF8, muted #9FB0C8. Keep WCAG AA contrast (≥ 4.5:1). Charts and sliders clearly readable. Disclaimer footer still legible.
```
