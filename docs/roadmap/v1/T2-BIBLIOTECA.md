# T2 — Biblioteca

> Histórico T0–T6. Consulte o [roadmap vigente](../../../ROADMAP.md) e a [correspondência das fases](../BASE.md).

**Estado:** Não iniciada. **Checkpoint:** CP2. **Índice:** [V1](../V1.md).

**Resultado:** todo explicador aprovado fica numa biblioteca offline, com versões, e pode ser reaberto para outro cliente sem chamar a IA.

**Pré-requisito:** CP1 aprovado.

## Subfases
- [ ] **T2.1** Room com explicador, versões, cliente, categoria e versão do prompt; HTML autocontido em arquivo. (D12, D15)
- [ ] **T2.2** Tela Biblioteca com busca, filtros por categoria e estado vazio; FAB sem cobrir botões.
- [ ] **T2.3** Reabrir: trocar nome do cliente e valores nos controles sem nova chamada à IA. (D12)
- [ ] **T2.4** Detalhe do salvo com lista de versões e data de aprovação.
- [ ] **T2.5** Medir abertura de um salvo em modo avião.

## Aceite (CP2)
- Salvo abre em ≤ 5 s em modo avião (medido no celular do autor, 5 aberturas). (D13)
- Reabrir com outro cliente não gera tráfego de rede (verificado).
- Apagar explicador pede confirmação.
