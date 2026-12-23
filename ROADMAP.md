# Tradutor PJ · Roadmap de entrega

**16/12/2026 · Base V0.1.0 · [Checkpoint ativo M03](docs/roadmap/v02/M03.md) · Compilação debug e release verificada em 16/12/2026**

O gerente pede uma explicação, confere de onde vieram os números, aprova uma versão, explora alternativas com o cliente e entrega o cenário escolhido. O primeiro ensaio começa na V0.2. A validação do atendimento com o autor continua em M22.

[80 referências de telas](design/referencias-v2/README.md) · [Galeria local](design/referencias-v2/index.html) · [Fluxos e usabilidade](docs/roadmap/EXPERIENCIA.md) · [Auditoria de 16/12](docs/roadmap/PROPOSTA-2026-12-16.md) · [Critérios de aceite](docs/roadmap/ACEITE.md)

## Agora · estabilizar a base

1. **Compilação e exportação de backup recuperadas.** Vínculos de materiais, origem temporária e exportação de backup na tela integrados, com validação de origem, espaço e teto de 5 MB em UTF-8 antes de abrir o seletor de arquivo. Gradle gerou os APKs debug e release e aprovou as suítes unitárias nas duas variantes.
2. **Acervo protegido após restauração.** Favoritos e coleções são recarregados na tela depois de importar o backup. Conferido no emulador com favoritos (dois explicadores fictícios continuaram favoritos após reiniciar); coleções na tela NOT_RUN. [M54](docs/reviews/M54.md) e a V0.8 seguem abertos.
3. **Premissas conferidas.** O índice atrasado agora mantém o aviso de defasagem sem conexão ([M16](docs/reviews/M16.md)). Abrir o acervo com 500 fichas fictícias levou 43 ms de mediana no emulador: não há motivo para mudar a estratégia. As consultas ao SGS são em série e uma resposta lenta segura as demais (limite de leitura atual: 50 s por série); mudar isso fica como sugestão.
4. **Retomar M03.** [M01](docs/reviews/M01.md) e [M02](docs/reviews/M02.md) têm evidências anteriores. O mapa de saídas de [M03](docs/reviews/M03.md) foi corrigido em 22/12/2026 e ainda exige revisão do autor. Os logins reais do ChatGPT e do Gemini foram liberados no release (R7); a execução autenticada está NOT_RUN. O pacote QA segue sem login, com dados fictícios.
5. **M04 em emulador (22/12/2026).** Vazamento de rede por WebRTC/preconnect e rotação do rascunho corrigidos; 679 testes por variante e 8 instrumentados. Aparelho físico NOT_RUN ([M04](docs/reviews/M04.md)).
6. **Testes de tela M09–M19 e M54 (22/12/2026).** Defeitos encontrados e corrigidos; "Ajustar pedido" muda números em nova revisão, por decisão do autor ([registro](docs/reviews/QA-smoke-2026-12-22.md)).
7. **Apresentação corrigida (23/12/2026).** Depois de mudar o rascunho e aprovar, a apresentação podia abrir com o valor antigo. Corrigido e conferido no emulador ([M20](docs/reviews/M20.md)).
8. **Texto e conversa com cara de gente (23/12/2026).** M64 a M67 com código e testes locais; M68 exige IA real e o autor.
9. **Link público (23/12/2026).** M33.1 lê páginas públicas reais no emulador e guarda o texto como material; página montada por JavaScript não é lida e o app avisa ([M33](docs/reviews/M33.md)).
10. **Número trocado pela IA (23/12/2026).** Na primeira geração o app não comparava valor, prazo e taxa devolvidos com os confirmados pelo gerente. Agora pede correção e, se persistir, bloqueia ([M17](docs/reviews/M17.md)).
11. **Índices do Banco Central (23/12/2026).** O SGS às vezes responde 304 sem corpo para Selic e TR, e a Selic vem com data futura. O app busca os últimos dias até hoje ([M16](docs/reviews/M16.md)).
12. **Fontes e documentos (23/12/2026).** Origem dos números no HTML e no PDF, histórico do período na pesquisa e comparação de documentos com testes de tela ([M26](docs/reviews/M26.md), [M25](docs/reviews/M25.md), [M33](docs/reviews/M33.md)).
13. **Queda ao rolar Compartilhar (23/12/2026).** Rolar a tela até o fim fechava o app. Corrigido e conferido no emulador; falta o celular ([M44](docs/reviews/M44.md)).
14. **Arquivos e regras (23/12/2026).** Origem dos números também no PowerPoint, Excel, cards e vídeo, central ligada ao aprovado e regras pessoais no pedido à IA ([M26](docs/reviews/M26.md), [M49](docs/reviews/M49.md), [M51](docs/reviews/M51.md)). Aceites abertos.
15. **Capítulos no explicador aprovado (23/12/2026).** O leitor em capítulos existia sem nenhuma tela que o abrisse. Agora Apresentar tem "Ver em capítulos" nos quatro produtos, com quatro formatos, comparação de prazos e o mesmo cenário da apresentação ([M37](docs/reviews/M37.md), [M38](docs/reviews/M38.md), [M39](docs/reviews/M39.md)). Aceites abertos; linha do tempo depende de decisão ([M40](docs/reviews/M40.md)).
16. **Memória, reuso e capítulos (23/12/2026).** Memória editável uma a uma, outro formato pedido por escrito, um só prazo da comparação alterado e cópia sem dados do atendimento anterior em nenhuma saída. Corrigidos: trecho de conversa temporária que ficava gravado e número ilustrativo da cópia mostrado como conferido pelo gerente ([M35](docs/reviews/M35.md), [M38](docs/reviews/M38.md), [M39](docs/reviews/M39.md), [M52](docs/reviews/M52.md), [M53](docs/reviews/M53.md)). Aceites abertos.
17. **Espaço, backup e restauração (23/12/2026).** A medição passou a contar materiais, memórias, jeito de escrever e tudo o que o app grava; a tela diz o que fica fora do pacote. Ida e volta, conflito, arquivo ruim e disco cheio conferidos no emulador ([M54](docs/reviews/M54.md)). Aceite aberto.

## Entregas e fichas

A versão abre o roteiro, os riscos e as referências visuais. O número abre a ficha original. A situação abaixo representa a evidência disponível na auditoria de 16/12. As tabelas das versões conservam o estado formal dos checkpoints.

| Versão | Resultado | Fatias | Situação |
|---|---|---|---|
| [V0.2](docs/roadmap/V02.md)  | Gerar e revisar | [01](docs/roadmap/v02/M01.md) [02](docs/roadmap/v02/M02.md) [03](docs/roadmap/v02/M03.md) [04](docs/roadmap/v02/M04.md) [05](docs/roadmap/v02/M05.md) [06](docs/roadmap/v02/M06.md) [07](docs/roadmap/v02/M07.md) [08](docs/roadmap/v02/M08.md) [09](docs/roadmap/v02/M09.md) [10](docs/roadmap/v02/M10.md) [11](docs/roadmap/v02/M11.md) [12](docs/roadmap/v02/M12.md) | Em validação · M03 |
| [V0.3](docs/roadmap/V03.md)  | Atender e entregar | [13](docs/roadmap/v03/M13.md) [14](docs/roadmap/v03/M14.md) [15](docs/roadmap/v03/M15.md) [16](docs/roadmap/v03/M16.md) [17](docs/roadmap/v03/M17.md) [18](docs/roadmap/v03/M18.md) [19](docs/roadmap/v03/M19.md) [20](docs/roadmap/v03/M20.md) [21](docs/roadmap/v03/M21.md) [64](docs/roadmap/v03/M64.md) [65](docs/roadmap/v03/M65.md) [66](docs/roadmap/v03/M66.md) [67](docs/roadmap/v03/M67.md) [68](docs/roadmap/v03/M68.md) [22](docs/roadmap/v03/M22.md) [23](docs/roadmap/v03/M23.md) | Código local · aceite pendente |
| [V0.4](docs/roadmap/V04.md)  | Explicar as fontes | [24](docs/roadmap/v04/M24.md) [25](docs/roadmap/v04/M25.md) [26](docs/roadmap/v04/M26.md) [27](docs/roadmap/v04/M27.md) [28](docs/roadmap/v04/M28.md) [29](docs/roadmap/v04/M29.md) | Código local · aceite pendente |
| [V0.5](docs/roadmap/V05.md)  | Usar documentos | [30](docs/roadmap/v05/M30.md) [31](docs/roadmap/v05/M31.md) [32](docs/roadmap/v05/M32.md) [33](docs/roadmap/v05/M33.md) [34](docs/roadmap/v05/M34.md) [35](docs/roadmap/v05/M35.md) [36](docs/roadmap/v05/M36.md) | Código local · aceite pendente |
| [V0.6](docs/roadmap/V06.md)  | Apresentar em vários formatos | [37](docs/roadmap/v06/M37.md) [38](docs/roadmap/v06/M38.md) [39](docs/roadmap/v06/M39.md) [40](docs/roadmap/v06/M40.md) [41](docs/roadmap/v06/M41.md) [42](docs/roadmap/v06/M42.md) [43](docs/roadmap/v06/M43.md) | Artefatos locais · validar |
| [V0.7](docs/roadmap/V07.md)  | Preparar arquivos | [44](docs/roadmap/v07/M44.md) [45](docs/roadmap/v07/M45.md) [46](docs/roadmap/v07/M46.md) [47](docs/roadmap/v07/M47.md) [48](docs/roadmap/v07/M48.md) [49](docs/roadmap/v07/M49.md) [50](docs/roadmap/v07/M50.md) | Artefatos locais · validar |
| [V0.8](docs/roadmap/V08.md)  | Reutilizar e restaurar | [51](docs/roadmap/v08/M51.md) [52](docs/roadmap/v08/M52.md) [53](docs/roadmap/v08/M53.md) [54](docs/roadmap/v08/M54.md) [55](docs/roadmap/v08/M55.md) | Artefatos locais · validar |
| [V0.9](docs/roadmap/V09.md)  | Homologar com o autor | [56](docs/roadmap/v09/M56.md) [57](docs/roadmap/v09/M57.md) [58](docs/roadmap/v09/M58.md) [59](docs/roadmap/v09/M59.md) [60](docs/roadmap/v09/M60.md) | Aguardando versões anteriores |
| [V1.0](docs/roadmap/V10.md)  | Entregar a versão 1.0 | [61](docs/roadmap/v10/M61.md) [62](docs/roadmap/v10/M62.md) [63](docs/roadmap/v10/M63.md) | Aguardando homologação |

## Guia visual das nove versões

[80 telas e estados](design/referencias-v2/README.md) · [16 apresentações em 32 imagens](design/apresentacoes/index.html) · [Casos e notas para o gerente](design/apresentacoes/README.md)

Cada versão reúne as imagens da etapa e liga os exemplos às fichas. Abra a prévia para ver a imagem inteira. Os casos 01–08 adaptam os cenários comerciais do [Negotiation Arena](https://github.com/playertwo1/negotiation-arena) para a conversa com o cliente. As notas ficam com o gerente. A integração técnica entre aplicativos está fora desta entrega visual.

| Fase | Exemplo de apresentação | O que observar |
|---|---|---|
| [V0.2](docs/roadmap/V02.md#referências-de-interface) | <a href="design/apresentacoes/10-cnc-2.png"><img src="design/apresentacoes/10-cnc-2.png" width="240" alt="Máquina CNC"></a> | **Máquina CNC** — Preservar premissas entre o pedido, a conversa e o rascunho da máquina. |
| [V0.3](docs/roadmap/V03.md#referências-de-interface) | <a href="design/apresentacoes/05-objecao_taxa-2.png"><img src="design/apresentacoes/05-objecao_taxa-2.png" width="240" alt="Taxa da maquininha"></a> | **Taxa da maquininha** — Explicar quando o aluguel supera a economia de taxa e conferir o arquivo escolhido. |
| [V0.4](docs/roadmap/V04.md#referências-de-interface) | <a href="design/apresentacoes/15-cambio-2.png"><img src="design/apresentacoes/15-cambio-2.png" width="240" alt="Importação"></a> | **Importação** — Distinguir câmbio hipotético, dado observado e conclusão da segunda análise. |
| [V0.5](docs/roadmap/V05.md#referências-de-interface) | <a href="design/apresentacoes/09-estoque-2.png"><img src="design/apresentacoes/09-estoque-2.png" width="240" alt="Estoque sazonal"></a> | **Estoque sazonal** — Confrontar a data do pagamento com a planilha e o documento original. |
| [V0.6](docs/roadmap/V06.md#referências-de-interface) | <a href="design/apresentacoes/11-solar-2.png"><img src="design/apresentacoes/11-solar-2.png" width="240" alt="Energia solar"></a> | **Energia solar** — Propagar a alteração de economia entre capítulos, painel, prazo e resumo. |
| [V0.7](docs/roadmap/V07.md#referências-de-interface) | <a href="design/apresentacoes/12-consorcio-2.png"><img src="design/apresentacoes/12-consorcio-2.png" width="240" alt="Consórcio"></a> | **Consórcio** — Conferir se cada arquivo preserva a decomposição da carta, a fonte e o aviso. |
| [V0.8](docs/roadmap/V08.md#referências-de-interface) | <a href="design/apresentacoes/14-reserva-2.png"><img src="design/apresentacoes/14-reserva-2.png" width="240" alt="Reserva operacional"></a> | **Reserva operacional** — Reutilizar a estrutura e restaurar o acervo sem levar premissas de outra empresa. |
| [V0.9](docs/roadmap/V09.md#referências-de-interface) | <a href="design/apresentacoes/07-pos_venda-2.png"><img src="design/apresentacoes/07-pos_venda-2.png" width="240" alt="Pós-venda"></a> | **Pós-venda** — Observar se o autor consegue acompanhar o pedido de pós-venda em diferentes escalas de texto. |
| [V1.0](docs/roadmap/V10.md#referências-de-interface) | <a href="design/apresentacoes/02-abordagem_consultiva-2.png"><img src="design/apresentacoes/02-abordagem_consultiva-2.png" width="240" alt="Diagnóstico consultivo"></a> | **Diagnóstico consultivo** — Reproduzir no APK final o ciclo de pagamentos e recebimentos explicado no guia. |

M34 e M57 permanecem no histórico. A imagem 37 acompanha a decisão de retirada de M34. Os exemplos de regressão em fases já concluídas não reabrem checkpoints.

## Como avançar

- Para cada fatia, anotar na revisão o código integrado, variante, revisão Git e alterações locais, testes, dispositivo, resultado visual e aceite humano. Usar PASS, FAIL ou NOT_RUN por verificação. Uma referência de design não comprova funcionamento.
- Em cada versão, repetir a parte disponível do [ensaio de atendimento](docs/roadmap/EXPERIENCIA.md#ensaio-de-atendimento). Qualquer passo ainda ausente fica NOT_RUN. O último checkpoint continua responsável pelo APK.
- Ao fechar um checkpoint, atualizar a ficha, o índice da versão e esta página. Não avançar o aceite humano com simulação. A leitura de documentos e o login não autorizam envio para segunda IA.

[Base e lacunas](docs/roadmap/BASE.md) · [Arquitetura](docs/roadmap/ARQUITETURA.md) · [Produto](PRODUCT.md) · [Design](DESIGN.md) · [H1–H12](docs/questionario/2026-12-12-reestruturacao.md) · [R1–R7](docs/questionario/2026-12-12-release.md) · [Histórico T0–T6](docs/roadmap/V1.md)
