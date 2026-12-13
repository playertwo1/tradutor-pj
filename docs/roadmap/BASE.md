# Da base 0.1.0 ao primeiro explicador inédito

[Índice](../../ROADMAP.md) · [Começar em M01](v02/M01.md) · [Decisões](../questionario/2026-12-12-reestruturacao.md)

## Diagnóstico em 12/12/2026

A árvore de trabalho contém um app Android e o [relatório de QA da 0.1.0](../reviews/qa-0.1.0/README.md). Na inspeção inicial, `git ls-files app` não retornou arquivos. Projeto, wrapper, testes, questionários de dezembro e evidências estavam em parte fora do rastreamento. Um clone do commit atual pode não reproduzir o diretório de trabalho. Não descartar, mover ou publicar esses arquivos como efeito colateral do planejamento.

O relatório anterior indica oito testes de unidade, um APK assinado instalado e fluxos locais com exemplos fictícios. A cota, a geração e a troca de provedor do pacote QA são sintéticas. Esse relatório não comprova uma sessão autenticada, geração inédita, ditado real, envio a outro telefone, revisão visual do autor ou quatro semanas de uso. Para fechar um novo marco, repetir o que lhe cabe.

## Inventário dirigido

Os caminhos Kotlin abaixo são relativos a [fontes do aplicativo](../../app/src/main/java/br/com/notefael/tradutorpj). Os números de linha são da base consultada. Procure o símbolo se o arquivo mudar.

| Componente observado | Tratamento proposto | Ponto de verificação |
|---|---|---|
| [Gradle](../../app/build.gradle), [manifesto](../../app/src/main/AndroidManifest.xml), JDK, SDK 36 e pacote da R2 | Reaproveitar a identidade, o empacotamento, a assinatura externa e a separação de variantes. Confirmar nas builds a continuidade da atualização | M01, M12, M61 |
| [Debug](../../app/src/debug/java/br/com/notefael/tradutorpj/Geracao.kt) e [release](../../app/src/release/java/br/com/notefael/tradutorpj/Geracao.kt) | Preservar a distinção. A palavra “cota” em QA é um gatilho de teste. Não confundir com consumo real | M01, M07 |
| [Ia.kt](../../app/src/main/java/br/com/notefael/tradutorpj/Ia.kt) · Cofre, loginCodex, Chat e Gemini | Reavaliar autorização, renovação, expiração e erros por serviço. A mera existência dos clientes não comprova direito de uso ou consumo da assinatura | M05–M07 |
| Ia.kt · solicitar, linhas 115 em diante, e Dados.kt · html, linha 85 | Substituir a exigência universal de JSON com valor, prazo e taxa. Hoje o HTML vem do modelo local e temas extras recebem cenários. Preservar o leitor legado | M02, M08–M11 |
| [Dados.kt](../../app/src/main/java/br/com/notefael/tradutorpj/Dados.kt) · protegido, Ficha, Biblioteca, resultadoEsperado | Reaproveitar bloqueio e regressões conhecidas. Ampliar os caminhos protegidos, migrar sem perda e distinguir cálculo parcial de conferência integral | M03, M17–M19 |
| Room versão 1 e arquivo por ID | Refatorar a dupla gravação e a leitura. A aprovação escreve HTML e a WebView recompõe pelo modelo corrente. Uma atualização pode mudar a aparência de um aprovado | M09, M18–M19, M54 |
| [MainActivity.kt](../../app/src/main/java/br/com/notefael/tradutorpj/MainActivity.kt) · Aplicativo, conferir, gerarAgora, transitar | Separar sessão, estado do atendimento, navegação e ciclo de vida. Início atual corresponde às boas-vindas. O destino pós-login é Biblioteca. H5 exige outra tela | M09, M13–M15, M20 |
| MainActivity.kt · WebView e troca de dados JS | Reavaliar o isolamento antes de executar código gerado. O acesso direto a elementos e variáveis do modelo atual acopla a exportação ao DOM específico | M04, M08, M21 |
| Ia.kt · indicesOficiais | Desacoplar a consulta das quatro séries em toda geração. Vincular unidade, data e fonte a cada premissa efetivamente necessária | M16, M24–M26 |
| [Saida.kt](../../app/src/main/java/br/com/notefael/tradutorpj/Saida.kt) · compartilhar | Reaproveitar FileProvider e folha Android. Trocar extração textual rígida por representação aprovada com gráficos, paginação e opções de cenário | M21, M44–M49 |
| [RegrasTest e GeracaoTest](../../app/src/test/java/br/com/notefael/tradutorpj), [amostras](../reviews/exemplos-ficticios.json) | Manter como referências de regressão. Acrescentar testes de integração, migração, privacidade e comportamento visual sem incorporar fixtures à geração real | M01, M56–M58 |
| Anexos, memória contextual, auditoria cruzada e outros formatos | Implementar nas versões próprias. Não criar dependências antecipadas para passar no caso CNC | V0.4–V0.8 |

## Para quem retoma uma tarefa antiga

| Origem histórica | Local vigente |
|---|---|
| T0 · geração | [V0.2](V02.md), índices e cálculos em [V0.3](V03.md) |
| T1 · aprovação e entrega | M18, M20–M23 e [V0.7](V07.md) |
| T2 · acervo | M19 e [V0.8](V08.md) |
| T3 · voz | M13–M15 |
| T4 · temas e acessibilidade | M13, M42, M58 |
| T5 · uso real | M22, M59 e [diário](../reviews/T5.md) |
| T6 · Gemini | M05 e M07 por R4, segunda opinião em M27 por H2 |

D16 e a antiga condição de aguardar T5 para Gemini foram revistas por R4 e H12. R7 continua restringindo o teste de login. H5 altera a navegação do protótipo e H11 amplia D10. A antiga condição de reavaliar o produto se o uso real não começar foi mantida em M22.
