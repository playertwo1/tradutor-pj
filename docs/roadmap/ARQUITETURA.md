# Arquitetura proposta · Tradutor PJ

[Voltar ao índice](../../ROADMAP.md) · [Implementação observada](BASE.md) · [H1–H12](../questionario/2026-12-12-reestruturacao.md)

Este é um desenho de responsabilidades para orientar as fatias. Os nomes abaixo não exigem módulos, tabelas ou bibliotecas adicionais antes do uso. Preservar Android nativo, Room, arquivos locais, WebView e ausência de servidor próprio. Mudanças de custo, provedor ou destino de dados voltam ao autor.

## Fluxo de ponta a ponta

1. O gerente escolhe um atendimento ou cria um contexto isolado. O app diferencia preferências globais, regras de assunto e instruções temporárias. A orientação explícita mais recente governa o modo, respeitando as salvaguardas.
2. Texto, voz e anexos passam por extração e inspeção locais. Mostrar os campos ambíguos e as hipóteses. No material anexado, conferir a prévia e obter autorização para o destino antes de enviá-lo.
3. Um pedido mínimo de pesquisa, sem identidade do atendimento, recupera somente referências pertinentes. Guardar valor, unidade e datas. Manter publicações históricas separadas de projeções.
4. O adaptador escolhido recebe o contexto permitido, a revisão de origem e a versão das instruções. A sessão pertence ao adaptador, nunca ao HTML. Apenas a decisão explícita do gerente autoriza o revisor adicional.
5. A resposta forma um pacote local. Validar estrutura e isolamento antes de testar controles e fórmulas. Uma resposta antiga só pode atualizar o pedido que a originou.
6. O gerente revisa dados, riscos, diferenças e pareceres. A aprovação congela uma revisão local. A visualização trabalha com uma cópia dos parâmetros. Os exportadores recebem uma seleção revisada e livre de informações privadas.

## Contratos a especificar nas respectivas fatias

| Unidade | Campos observáveis | Invariante |
|---|---|---|
| Atendimento | ID local, modo e origem da escolha, mensagens, anexos permitidos, escopo de memória | Uma troca de atendimento invalida respostas pendentes para a tela ativa |
| Pedido | ID da tentativa, versão de origem, objetivo, idioma, parâmetros confirmados, dados ausentes e destino | Repetição e troca de provedor passam por nova inspeção |
| Premissa | ID, valor, unidade, período, classificação, origem e data | Valores ausentes não viram zero implicitamente |
| Fonte | Instituição, URL ou referência local, página ou célula, datas de referência e consulta, restrições | Documento restrito não se torna público pelo uso na geração |
| Pacote | Versões de formato, prompt e modelo, HTML, CSS, JS, fontes incorporadas, recursos, controles, limites, fórmulas e resultados | Artefato legível sem rede, sem segredos e sem depender do DOM de um produto específico |
| Cenário | Revisão de origem, valores do cenário, parâmetros editáveis, resultados, referências | Mudar uma entrada atualiza todos os capítulos no mesmo cenário |
| Verificação | Resultado por fórmula, tolerância, origem, gravidade, justificativa, estado da revisão e eventual parecer | Consenso de IAs não comprova matemática. Resultado crítico pendente impede apresentar e compartilhar. Proposta para M18 — bloquear também a aprovação |
| Preparação | Revisão aprovada, seleção, formato, opções, data e situação do arquivo | Preparar ou abrir a folha de envio não comprova recebimento |

Decidir em M02 como representar o pacote de forma compatível, como preservar recursos no HTML único e como identificar cópias iguais. A saída do modelo é material não confiável. Evitar importar funções nativas ou executar JS para descobrir se o pacote é aceitável. Validar limites e referências antes da execução isolada. O HTML compartilhado deve funcionar fora da WebView, sem depender das proteções específicas do Android.

## Transições que precisam de teste

| Origem e ação | Destino e efeito |
|---|---|
| Pedido com dado proibido | Revisão local. Nenhuma chamada externa, inclusive pesquisa |
| Pedido conferido → gerar | Tentativa cancelável com destino identificado. Falha preserva a entrada |
| Geração completa → validar | Rascunho com classificação por resultado e parecer opcional |
| Cálculo reproduzido | Rascunho verificado, ainda dependente de aprovação |
| Fórmula inédita sem reprodução | Conferência explícita pelo gerente, com ressalva preservada |
| Inconsistência comprovada | Bloqueado. Reparo limitado, nova validação e comparação com a versão inicial |
| Aprovar | Nova revisão imutável. Salvar metadados e arquivo de modo recuperável |
| Explorar controle autorizado | Cenário temporário reversível dentro do intervalo aprovado |
| Alterar texto, cliente, fonte, fórmula ou hipótese fora do aprovado | Nova cópia em revisão. Não sobrescrever nem herdar a aprovação |
| Exportar | Prévia, verificação de conteúdo, gesto do gerente e registro local |
| Importar | Validar integridade, separar atendimento e solicitar nova revisão |

## Preservação e recuperação

- Registrar a versão do formato independentemente da versão do app. Ler acervo 0.1.0 com adaptador compatível. Nunca reconstruir silenciosamente um documento aprovado com o prompt novo.
- Ensaiar falha entre gravação do HTML e confirmação no Room. Listar itens incompletos como recuperáveis, sem liberar apresentação ou apagar o original. Verificar integridade após reiniciar.
- Na troca de conta, preservar conteúdo local e encerrar apenas a sessão escolhida. A falta de rede não bloqueia os aprovados. Diferenciar sessão vencida, falta de cota, recusa de acesso, falha de fonte e recusa por termos.
- Definir por medição limites de recursos, repetições, documentos e vídeo. Registrar a escolha e o comportamento ao excedê-la na ficha correspondente. Não assumir acesso a APIs pagas, publicação ou uso de conta real.
