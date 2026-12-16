# Apresentações PJ · 16 casos em 32 imagens

[Galeria offline](index.html) · [V0.6](../../docs/roadmap/V06.md) · [Referências de interface](../referencias-v2/README.md)

Estudos de composição em 1920 × 1080 para M37–M42. As imagens contêm dados ilustrativos e não representam materiais aprovados no aplicativo. A primeira página abre uma pergunta. A segunda mostra o raciocínio, uma comparação ou o encerramento. Os apontamentos abaixo são para o gerente e ficam fora das imagens.

## Conversas comerciais

Os casos 01–08 adaptam os oito identificadores do [Negotiation Arena](https://github.com/playertwo1/negotiation-arena) na revisão local `b7bf566`, em `content/cenarios.json`. O [README](https://github.com/playertwo1/negotiation-arena#o-que-é) descreve avaliação por evidência da conversa. Aqui, a avaliação, os fatos ocultos e a persona não aparecem para o cliente. Não há integração de contas, chamadas à IA ou transferência de conversas. Os casos 06 e 07 são alternativas de encerramento e atendimento, sem insistência comercial.

### 01 · Primeiro contato

[Já tenho um parceiro. O que vale rever?](01-relacionamento_inicial-1.png) · [Segunda página](01-relacionamento_inicial-2.png) · Cenário `relacionamento_inicial`

Peça permissão antes de propor uma conversa. Se houver interesse, combine assunto, participantes e data.

### 02 · Diagnóstico consultivo

[Eu só pago e recebo. O caixa acompanha?](02-abordagem_consultiva-1.png) · [Segunda página](02-abordagem_consultiva-2.png) · Cenário `abordagem_consultiva`

Confirme as datas com o cliente. O exemplo não prova uma necessidade de crédito.

### 03 · Renovação de giro

[A outra taxa é menor. E o custo até o fim?](03-renovacao-1.png) · [Segunda página](03-renovacao-2.png) · Cenário `renovacao`

Verifique condições equivalentes. Não apresentar o comparativo simplificado como CET.

### 04 · Concorrência

[A tarifa é zero. O que está incluído?](04-concorrencia-1.png) · [Segunda página](04-concorrencia-2.png) · Cenário `concorrencia`

Confirme franquia, frequência e serviços antes de montar a comparação.

### 05 · Taxa da maquininha

[Uma taxa menor sempre compensa?](05-objecao_taxa-1.png) · [Segunda página](05-objecao_taxa-2.png) · Cenário `objecao_taxa`

Pergunte sobre mix, prazo de recebimento e aluguel. Comparar somente o caso fictício à vista.

### 06 · Depois do não

[Prefiro não seguir. Entendido.](06-recusa-1.png) · [Segunda página](06-recusa-2.png) · Cenário `recusa`

Respeite a recusa. Encerre sem projetar nada se a pessoa não quiser continuar. A página seguinte serve apenas se solicitada.

### 07 · Pós-venda

[Quero cancelar. Como acompanhar?](07-pos_venda-1.png) · [Segunda página](07-pos_venda-2.png) · Cenário `pos_venda`

Não condicione cancelamento a tentativa de retenção. Nunca invente protocolo ou prazo.

### 08 · Operação estável

[Tudo funciona bem. Vamos manter assim?](08-falta_interesse-1.png) · [Segunda página](08-falta_interesse-2.png) · Cenário `falta_interesse`

Não crie urgência. Só faça diagnóstico se houver interesse.

## Simulações operacionais

### 09 · Estoque sazonal

[A venda vem depois da compra do estoque.](09-estoque-1.png) · [Segunda página](09-estoque-2.png)

Variação de saldo mensal com uma compra e dois recebimentos. Simule um atraso de setembro.

### 10 · Máquina CNC

[Mais prazo muda o desembolso mensal.](10-cnc-1.png) · [Segunda página](10-cnc-2.png)

Conferir as parcelas finais e o arredondamento em centavos. Não misturar com a hipótese de taxa mensal.

### 11 · Energia solar

[Quando a economia cobre a instalação?](11-solar-1.png) · [Segunda página](11-solar-2.png)

Alterar a economia e acompanhar o prazo. Não tratar o retorno simples como previsão garantida.

### 12 · Consórcio

[O valor da carta é o total pago?](12-consorcio-1.png) · [Segunda página](12-consorcio-2.png)

Deixar explícitos os valores hipotéticos e a ausência de hipótese de contemplação.

### 13 · Recebíveis

[Receber hoje ou esperar 30 dias?](13-recebiveis-1.png) · [Segunda página](13-recebiveis-2.png)

Confirmar data, valor de face e custos adicionais antes de mudar as premissas.

### 14 · Reserva operacional

[Quanto tempo a reserva cobre?](14-reserva-1.png) · [Segunda página](14-reserva-2.png)

Explorar os dois níveis de despesa e indicar itens que não entraram no exemplo.

### 15 · Importação

[E se o dólar subir antes do pagamento?](15-cambio-1.png) · [Segunda página](15-cambio-2.png)

Não usar cotação simulada como cotação vigente. Conferir custos não incluídos.

### 16 · Ponto de equilíbrio

[Quantas peças cobrem os custos do mês?](16-equilibrio-1.png) · [Segunda página](16-equilibrio-2.png)

Variar volume, margem ou custo fixo. Indicar quando a margem deixa de ser positiva.

## Conferência antes de implementar

Reproduzir a pergunta com dados fictícios, abrir o cálculo, mudar uma premissa por vez e verificar a segunda página. Confirmar que apresentação e exportação preservam o cenário selecionado, o aviso e a fonte sem revelar o roteiro interno. Conferir legibilidade na TV e na orientação paisagem do celular. O apresentador local exibe apenas a dupla escolhida, sem passar ao próximo atendimento automaticamente.

Ilustrações próprias com [ícones Lucide](../referencias-v2/LICENCA-LUCIDE.txt). Fontes Inter e Plus Jakarta Sans.
