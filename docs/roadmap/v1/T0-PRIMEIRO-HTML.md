# T0 — Primeiro HTML

> Histórico T0–T6. Consulte o [roadmap vigente](../../../ROADMAP.md) e a [correspondência das fases](../BASE.md).

**Estado:** Não iniciada. **Checkpoint:** CP0. **Índice:** [V1](../V1.md).

**Resultado:** no celular do autor, um pedido de texto sobre consórcio vira um explicador HTML interativo gerado pela IA, exibido na WebView, em até 1 min.

**Pré-requisito:** nenhum.

## Subfases
- [ ] **T0.1** Decidir o caminho de login: registro no "Sign in with ChatGPT" oficial ou plano B (OAuth do Codex fora do programa). Registrar a decisão e a fonte no questionário. (D8, D16)
- [ ] **T0.2** Criar o projeto Android (Kotlin, Compose, Material 3) com build de debug instalável; registrar os comandos em `AGENTS.md`.
- [ ] **T0.3** Interface `Ia` com uma implementação ChatGPT; token só no Keystore. (D16)
- [ ] **T0.4** Bloqueio de CPF/CNPJ (padrões com e sem máscara, 11 e 14 dígitos) antes de qualquer chamada, com testes de unidade. (D9)
- [ ] **T0.5** Prompt de geração v1 + modelo HTML base com o guia de estilo do `DESIGN.md`, memória de cálculo e aviso fixo; ambos versionados. (D7, D11, D15)
- [ ] **T0.6** Tela mínima: campo de texto → "Gerar" → WebView com o HTML retornado.
- [ ] **T0.7** Gerar no aparelho o caso consórcio R$ 200 mil / 120 meses / taxa adm 16% e conferir a parcela na calculadora (R$ 1.966,67).

## Aceite (CP0)
- Explicador de consórcio gerado no celular real, com sliders funcionando e memória de cálculo visível; tempo medido ≤ 60 s.
- Teste de bloqueio: pedidos com CPF e CNPJ fictícios não chegam à rede (teste PASS).
- Nenhum token em log, repositório ou captura.
