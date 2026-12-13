# T1 — Fatia vertical

> Histórico T0–T6. Consulte o [roadmap vigente](../../../ROADMAP.md) e a [correspondência das fases](../BASE.md).

**Estado:** Não iniciada. **Checkpoint:** CP1. **Índice:** [V1](../V1.md).

**Resultado:** o autor faz o caminho inteiro na frente de um cliente: pedido → rascunho → aprovar → apresentar → compartilhar PDF pelo WhatsApp, com um APK assinado.

**Pré-requisito:** CP0 aprovado.

## Subfases
- [ ] **T1.1** Consulta à API SGS do BCB (Selic, CDI, IPCA, TR) com data e código da série enviados no pedido; falha de rede mostra erro, não valor inventado. (D15)
- [ ] **T1.2** Estado de rascunho com selo âmbar; "Ajustar pedido" gera nova versão; "Aprovar" congela a versão. (D7, D15)
- [ ] **T1.3** Folha "Como calculei" com fórmula, valores e fonte; atualiza ao mexer nos controles. (D15)
- [ ] **T1.4** Modo apresentação em tela cheia, sem controles de edição nem selo de rascunho. (D5)
- [ ] **T1.5** Compartilhar: PDF por padrão e HTML como opção, ambos com o aviso fixo, via folha de compartilhamento do Android. (D10, D15)
- [ ] **T1.6** Gerar e conferir na calculadora o explicador SAC × Price (R$ 200 mil, 60 meses, 1,45% a.m.: 1ª parcela SAC 6.233,33; Price 5.013,63).
- [ ] **T1.7** APK de release assinado (chave fora do repositório) instalado no celular do autor.

## Aceite (CP1)
- O autor usou o app com pelo menos 1 cliente real e registrou data e reação em `docs/reviews/T1.md`.
- PDF compartilhado abre num celular sem o app e mostra o aviso.
- Nenhum explicador não aprovado pode ser apresentado ou compartilhado (teste).
