# Atendimento e experiência de uso

[Roadmap](../../ROADMAP.md) · [Catálogo das telas](../../design/referencias-v2/README.md) · [Galeria](../../design/referencias-v2/index.html) · [Identidade](../../DESIGN.md)

As imagens são estudos de estados, reunindo páginas, painéis, diálogos e adaptações de tela. Os números abaixo remetem ao catálogo. A implementação pode abrir uma folha sobre a tela atual para perguntas breves, reservando páginas para leitura, edição longa e comparação. Os exemplos são fictícios e independentes. Não representam uma sessão real nem substituem o aceite do autor.

## Caminhos principais

| Ponto de entrada | Caminho | Retorno e recuperação |
|---|---|---|
| Boas-vindas 01 | Conectar 03 → Início 02 ou Biblioteca offline 20 | Cota 04 e rede 11 preservam o pedido. Não repetir envio ao recuperar a sessão. |
| Início 02 | Escrever 05 ou ditar 07 → conferir 08 → conversar 09 → gerar 10 | Modo 06 é opcional. Permissão negada 73 leva ao texto. Cancelar geração retorna ao pedido editável. |
| Rascunhos 21 | Abrir 12–14 → verificações 18 → corrigir 16 → aprovar 19 | Comparar revisões 15 sem destruir a anterior. Falha ao salvar preserva rascunho e revisão. |
| Biblioteca 20 | Aprovado 23 → apresentar 24 → explorar 25 → preparar 26–27 | Material antigo 22 oferece consulta e cópia. Busca vazia 74 preserva a consulta. Excluir 66 mostra alcance e cancelamento. |
| Evidências | Índices 17 → pesquisa 28 e 75 → histórico 29 → cálculo 30 → fonte 76 | Voltar ao mesmo número e cenário. Segunda opinião 31 é opcional. Divergências 32 levam à evidência antes de corrigir. |
| Materiais | Anexos 33 → conferir 34–36 → base 38 | Mostrar leitura parcial e permitir retirar trechos. Memória 71 e conversa temporária 72 deixam visível a origem. |
| Reunião | Capítulos 39 → formatos 40–48 e comparador 25 → superfícies 67–70 | Voltar restaura o capítulo. Explorar altera apenas o cenário de trabalho. Espelhamento mostra somente conteúdo do cliente. |
| Entrega | Central 49 → cenários 77 → versão 50 → PDF/HTML 26–27 ou formatos 51–54 → mensagem 55 → histórico 56 | Cancelar o seletor conserva a preparação. Mudança de premissa exige nova revisão. Preparado não significa enviado. |
| Ajustes 57 | Regras 58, modelos 59, coleções 60, armazenamento 61, aparência 64, guia 80 | Conflitos 78 antes de confirmar 62. Explicar bloqueio 63 antes do seletor. Diferenciar primeira utilização 65 de busca vazia 74. |

## Ensaio de atendimento

Usar apenas o pacote QA com dados sintéticos. A simulação disponível em debug pode não produzir uma máquina CNC. Nesse caso registrar o passo ausente como NOT_RUN e manter a prova inédita de M11 pendente. Nenhum login real até liberação R7.

1. **Pedido.** Ditar “Compare 24 e 36 meses para uma máquina de R$ 120 mil”. Interromper, girar e retomar. Confirmar texto e pedir esclarecimento quando houver taxa sem período.
2. **Conferência.** Em um exemplo separado e explicitamente sem juros ou encargos, dividir R$ 120.000 por 24. Conferir R$ 5.000 por mês, fonte informada e fórmula. Para 36 meses, mostrar média arredondada de R$ 3.333,33 e conferir a soma com ajuste de centavos. Não misturar este exemplo com o pedido de 1,2% ao mês.
3. **Aprovação.** Introduzir um erro conhecido de unidade. Conferir apontamento, corrigir e tentar voltar. Confirmar que a versão anterior segue acessível e que só a ação humana libera apresentar e compartilhar.
4. **Reunião.** Reabrir A offline em até 5 s conforme PRODUCT. Explorar B dentro dos limites autorizados. Restaurar A, alternar capítulo, girar e verificar que nenhuma nota interna apareceu.
5. **Entrega.** Escolher A, entrar na prévia e alterar a exploração para B. Abrir os arquivos em outro leitor offline. Comparar valores, versão, origem, riscos e aviso com A. Repetir com B e com ambos quando o formato admitir.
6. **Retomada.** Encerrar e reabrir. Conferir o aprovado, os rascunhos e o histórico. Restaurar backup sintético em perfil descartável, editar um favorito e verificar persistência após reinício.

## Critérios visuais para cada versão

- **Crítica.** Observar se o gerente identifica o próximo passo, a versão e o estado sem instrução. Registrar hesitações, correções e toques repetidos. Não tratar análise por IA como observação do autor.
- **Acabamento.** Uma ação principal por estado, nome de ação específico e motivo visível para bloqueios. Usar âmbar com texto para rascunho. Sempre diferenciar verificação técnica, aprovação e exploração.
- **Layout.** Verificar 320, 360 e 412 dp, paisagem, tablet e teclado aberto. Usar áreas de toque de pelo menos 48 dp. Barras e o aviso respeitam as áreas do sistema e não cobrem o último controle. Preservar posição ao fechar folha e usar Voltar.
- **Tipografia.** Plus Jakarta Sans nos títulos e Inter nos dados. Testar 100%, 150% e 200% (79). Quebrar linhas e empilhar valores antes de reduzir texto. Anunciar moeda, unidade, período e erro no TalkBack. Legendas e tabelas acompanham os gráficos.
- **Movimento.** Durante arraste, atualizar valores relacionados juntos e anunciar o resultado no fim. Oferecer digitação, avanço manual e quadro estático com movimento reduzido. Não animar dados antigos como se fossem uma atualização.

## Registro de validação

Para cada passo, registrar versão, ficha, revisão do código, variante, aparelho, orientação, tema, escala, entrada fictícia, esperado, observado, resultado e caminho da evidência. Anotar separadamente o aceite do autor. As referências PNG não contam como capturas do aplicativo.
