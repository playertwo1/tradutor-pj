# Tradutor PJ — reestruturação do roadmap

Status confirmado pelo autor · 12/12/2026 · [Roadmap consolidado](../../ROADMAP.md)

Combinado — uma pergunta por vez. Consolidar o roadmap após a confirmação do autor. Sem alterações no código durante a discussão.

## Objetivo

Permitir ao gerente criar no celular um explicador financeiro interativo para um assunto que ainda não tenha simulador programado. O cliente deve conseguir entender custo e risco (D13).

## Roteiro de decisões

### H1 — Sistema híbrido inteligente

O autor escolheu a opção C. A IA poderá produzir HTML, CSS e JavaScript, combinar componentes existentes e criar interações inéditas. O app fornecerá funções financeiras verificadas, dados oficiais, identidade visual, execução isolada, testes de cálculos e interações e um mecanismo de correção automática.

Manter a memória de cálculo, as fontes e a aprovação humana antes de apresentar ou compartilhar (D7). O catálogo de funções não deve limitar os assuntos que o gerente pode pedir.

### H2 — Validação em camadas e auditoria opcional

O autor escolheu a opção E. Por padrão, usar funções financeiras testadas, recálculo independente quando possível, testes de consistência e dos controles, correção automática e revisão humana. Mostrar ao gerente a memória, as fontes e o resultado das verificações.

- Verificado — o app reproduziu e conferiu os cálculos. A aprovação humana continua obrigatória (D7).
- Revisão necessária — fórmula sem verificação independente. Permitir aprovação manual após conferência explícita.
- Inconsistência encontrada — bloquear apresentação e compartilhamento até a correção.

Consultar uma segunda IA somente a pedido do gerente, respeitando D9 em cada envio. A auditoria pode examinar premissas, fontes e cálculos. Concordância entre modelos não vale como verificação matemática independente.

> D9: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

### H3 — Auditoria por gravidade, correção automática e controle humano

O autor escolheu a opção D. Exibir a justificativa de cada apontamento e distinguir objeção de erro comprovado.

| Gravidade | Tratamento |
|---|---|
| Crítica | Erro de cálculo comprovado ou fonte inventada bloqueia apresentação e compartilhamento. Solicitar correção automática e repetir as verificações de H2. |
| Alta | Premissa sem comprovação exige esclarecimento ou confirmação do gerente. |
| Média | Sugerir a inclusão de risco relevante omitido para aprovação do gerente. |
| Baixa | Oferecer melhoria opcional de texto ou gráfico. |
| Informativa | Disponibilizar uma explicação alternativa como complemento. |

Preservar o original e permitir comparar versões. O gerente pode aceitar sugestões não bloqueantes em conjunto ou individualmente e solicitar debate entre as IAs sobre uma divergência específica. A correção gera novo rascunho e mantém a aprovação humana de D7.

### H4 — Assistente adaptativo

O autor escolheu a opção D. O gerente escolhe o modo conforme o atendimento.

- **Rápido** — gerar um rascunho imediato com hipóteses identificadas e controles editáveis.
- **Conversacional** — fazer perguntas progressivas por voz ou texto para construir a explicação com o cliente.
- **Detalhado** — preparar a reunião com questionário dinâmico, pesquisa aprofundada, cenários e verificações adicionais.

Em todos os modos, aproveitar as informações já fornecidas, distinguir dados essenciais de opcionais, sugerir alternativas e manter o contexto para ajustes. Aceitar “não sei”, “use um exemplo” e “deixe editável”. Permitir interromper as perguntas e gerar um rascunho. H2 e H3 continuam valendo antes de apresentar ou compartilhar.

Exemplo para teste — se o lucro adicional de um forno for desconhecido, o gerente pode pedir um controle para variá-lo e ver o prazo de retorno mudar durante a conversa.

### H5 — Início unificado e escolha automática de modo

O autor escolheu a opção D. Após o login, abrir Início em vez da Biblioteca do protótipo original. Manter a Biblioteca acessível pela navegação principal, ao lado de Início e Ajustes.

Permitir iniciar um pedido por texto ou voz diretamente na tela inicial, retomar rascunhos com contexto e acessar favoritos e recentes. Preservar a distinção entre rascunhos e aprovados (D7).

Por padrão, selecionar automaticamente um dos três modos de H4 conforme o pedido e a urgência. Automático é uma forma de seleção, não um quarto modo de criação. O gerente pode substituir a escolha manualmente e configurar o modo preferido para novos pedidos.

### H6 — Autonomia contextual

O autor escolheu a opção D. Em Automático, o assistente escolhe e adapta o modo conforme a conversa. Se o gerente escolheu um modo específico, respeitá-lo e apenas sugerir a troca. Instruções explícitas durante a conversa prevalecem sobre a preferência inicial.

Priorizar rapidez e poucas perguntas durante o atendimento, e profundidade ao preparar uma reunião. Se faltarem dados, oferecer perguntas, hipóteses identificadas ou controles editáveis. Nos ajustes, preservar o contexto e o conteúdo fora do pedido. Alertar sobre riscos relevantes mesmo no modo Rápido. Manter D7, D9 e H2–H3, inclusive a exigência de pedido explícito para consultar a segunda IA.

> D9: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

### H7 — Pesquisa inteligente, atualização, histórico e rastreabilidade

O autor escolheu a opção D. Identificar as necessidades de pesquisa pelo assunto, priorizar APIs, documentos oficiais e normas vigentes, e complementar com instituições reconhecidas e pesquisa na web. Respeitar instruções como “somente fontes oficiais” e “sem projeções”. Permitir pesquisa aprofundada sob demanda. As instituições sugeridas são candidatas, com acesso e adequação a verificar. Aplicar D9 antes das chamadas.

> D9: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

Manter histórico local dos indicadores com origem e data de referência. Ao reabrir, oferecer manter os valores, atualizar e recalcular ou comparar os cenários. Preservar o aprovado e criar novo rascunho para alterações (D7).

Em “Fontes e metodologia”, indicar a origem de cada dado (oficial, informado, calculado, projeção, hipotético ou não confirmado). Registrar instituição, URL, datas de consulta e referência, código de série quando aplicável, fórmulas, premissas, informações fornecidas e limitações.

Se uma fonte falhar, procurar alternativa confiável. Conforme o caso, oferecer o último valor datado, pedir o dado ou usar controle editável ou hipótese identificada. Não apresentar como vigente uma norma não confirmada nem como atual um dado histórico. Bloquear afirmações que exijam confirmação oficial indisponível.

> H7 (pesquisa sem dados do atendimento, chamadas sob D9): Revogada em 2026-12-13 pelo autor: dados fictícios, sem regras de privacidade. Fontes, histórico e rastreabilidade continuam.

### H8 — Anexos, base de conhecimento própria e rastreabilidade documental

O autor escolheu a opção D. Aceitar texto, voz, conteúdo colado, PDF, fotos e imagens com OCR local, Excel, CSV, Word e links públicos. Permitir múltiplos anexos, comparação entre documentos, cadastro de materiais autorizados, pesquisa interna e reutilização. Vincular cada informação extraída à origem, com página e trecho ou, para planilhas, aba e células quando disponíveis.

Extrair e conferir o conteúdo localmente antes de qualquer envio. Remover dados proibidos, mostrar ao gerente o conteúdo a enviar e exigir autorização. Se não for possível assegurar a remoção, bloquear o envio (D9). Respeitar a confidencialidade dos materiais internos. Em buscas públicas, usar consultas genéricas sem nome do cliente ou detalhes privados do atendimento.

> D9: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

> H8 (autorização antes do envio, remoção de dados, confidencialidade e busca sem nome do cliente): Revogada em 2026-12-13 pelo autor: dados fictícios, sem regras de privacidade. Anexos, OCR e rastreabilidade continuam.

### H9 — Memória local em múltiplas camadas

O autor escolheu a opção D. Guardar preferências e regras gerais ou por assunto somente com aprovação explícita. Correções recorrentes podem gerar sugestões de regras locais, sem treinar modelos.

Organizar o conhecimento técnico autorizado em coleções pesquisáveis por assunto. Identificar materiais atualizados, a revisar, desatualizados, de referência ou restritos. Permitir ver quais memórias foram usadas, editar, desativar ou excluir memórias, desligar o recurso e iniciar conversa temporária.

Isolar por atendimento mensagens, anexos, valores, premissas, versões, ajustes, auditorias e aprovações. Nenhum anexo entra automaticamente na base global. Exigir seleção manual para reutilizar materiais autorizados e aplicar D9 antes de qualquer envio.

> D9: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

Sugerir apresentações semelhantes e oferecer reutilizar a estrutura, adaptar uma apresentação ou começar do zero. Ao reutilizar, remover os dados específicos do atendimento anterior e preservar os componentes visuais e interativos. A adaptação nasce como rascunho (D7).

> H9, só a parte de privacidade (isolamento entre atendimentos como proteção): Revogada em 2026-12-13 pelo autor: dados fictícios, sem regras de privacidade. A organização dos dados por atendimento e a memória continuam.

### H10 — Motor de apresentações multiformato

O autor escolheu a opção D. Permitir que a IA sugira o formato conforme o assunto e que o gerente escolha ou peça uma transformação por linguagem natural. Suportar infográfico vertical, slides interativos, simulador, explicação animada, painel de indicadores, comparador, linha do tempo, estudo de caso, miniaplicativo e relatório executivo.

Combinar formatos em capítulos com navegação por gestos e botões. Compartilhar os valores entre os capítulos e recalcular os resultados dependentes quando um controle mudar. Adaptar a apresentação a celular em retrato e paisagem, tablet, monitor externo, TV por espelhamento e computador via HTML compartilhado. Manter funcionamento offline após salvar (D15).

Exemplo de aceite — em uma apresentação de energia solar, alterar o prazo no simulador e conferir se as parcelas, a comparação de despesas, a linha do tempo de retorno e o resumo refletem o mesmo cenário, inclusive offline.

### H11 — Central inteligente de compartilhamento

O autor escolheu a opção D. Permitir selecionar um ou mais cenários explorados durante o atendimento, inclusive o original, e conferir valores e conteúdo na prévia. Oferecer versões resumida, completa, executiva, educativa e interativa, preservando riscos, premissas, fontes, memória de cálculo e aviso obrigatório.

Prever PDF diagramado, HTML autocontido e offline, infográfico PNG, sequência de cards, PowerPoint editável, Excel com simulações e memória de cálculo, vídeo MP4 e texto para WhatsApp. No HTML, permitir somente leitura, edição de parâmetros selecionados ou todos os controles autorizados, com opção de restaurar o cenário original.

Preparar mensagem de acompanhamento com tom ajustável. O envio depende de ação do gerente. Guardar histórico local de preparação com data, versão, formato, cenários e valores para reproduzir o material. Não presumir entrega ao destinatário.

Antes de compartilhar, validar aprovação, cenários, privacidade, ausência de comentários internos e dados de outros atendimentos, avisos e funcionamento do arquivo. Novos textos, premissas ou cálculos exigem nova revisão (D7, D9, D15).

> D9: Revogada em 2026-12-13 pelo autor: dados fictícios, sem bloqueio no aparelho.

> H11, validação de privacidade e de dados de outros atendimentos: Revogada em 2026-12-13 pelo autor: dados fictícios, sem regras de privacidade. A ausência de comentários internos continua.

### H12 — Entregas progressivas da V0.2 à V1.0

O autor escolheu a opção D. Esta sequência substitui a proposta preliminar F0–F12. Partir do APK 0.1.0, preservar dados e funcionalidades existentes e distinguir implementação, validação local, integração real e aceite humano.

| Versão | Resultado esperado |
|---|---|
| V0.2 | Autenticar ChatGPT e Gemini, gerar HTML, CSS e JavaScript inéditos com o motor híbrido, executar em isolamento, ajustar por conversa e corrigir erros. Provar com um assunto sem simulador pré-programado. |
| V0.3 | Realizar o atendimento no celular com os três modos e seleção automática, voz, pesquisa oficial, validação matemática, aprovação, apresentação, PDF e HTML profissionais, biblioteca e histórico. |
| V0.4 | Aprofundar pesquisa e rastreabilidade, atualizar indicadores, auditar com segunda IA sob demanda, classificar e corrigir divergências e comparar versões. |
| V0.5 | Integrar anexos, OCR, links, comparação, base de conhecimento, pesquisa interna, memória e isolamento dos atendimentos. |
| V0.6 | Completar os formatos interativos, animações, adaptação a dispositivos e orientações e refinamento das telas. |
| V0.7 | Completar exportações PNG, cards, PowerPoint, Excel, MP4 e texto, controle de interatividade e histórico de preparação. |
| V0.8 | Consolidar preferências, regras, reutilização, favoritos, coleções, sugestões e gestão de armazenamento. |
| V0.9 | Homologar segurança, privacidade, desempenho, acessibilidade, situações adversas e uso real, corrigindo os problemas encontrados. |
| V1.0 | Consolidar funcionalidades, identidade visual, migração e preservação de dados, documentação e validação final do release assinado. |

> V0.9, homologação de privacidade: Revogada em 2026-12-13 pelo autor: dados fictícios, sem regras de privacidade.

Cada marco exige APK de release assinado, critérios de aceite objetivos, testes automatizados, emulador, conferência visual e registro de evidências e pendências. Simulações não substituem integração real. Não concluir marcos com ações fictícias ou botões inoperantes. Manter R7 até autorização do autor para os logins reais.

### H13 — Texto e conversa com cara de gente

Pedido do autor em 23/12/2026: criar fatias, a partir do [humanizer](https://github.com/blader/humanizer), para o app parecer uma conversa com uma pessoa e não com uma IA. Viraram [M64](../roadmap/v03/M64.md) a [M68](../roadmap/v03/M68.md), na V0.3, antes do primeiro atendimento. O estilo nunca muda número, fonte, risco, incerteza nem o aviso do rodapé, e o app não se passa por pessoa nem tenta enganar detector de IA.

## Encerramento

- O autor escolheu A para consolidar H1–H12 em um índice enxuto, arquivos por fatia e critérios detalhados. Em seguida autorizou iniciar o processo com swarm e roteamento. O início da M01 não libera logins, publicação ou commits.
