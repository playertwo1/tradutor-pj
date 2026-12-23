package br.com.notefael.tradutorpj

/**
 * Geração sintética, sem rede, pelo mesmo caminho do release. Palavras no pedido simulam falhas: cota, offline,
 * divergente (fica bloqueado) e reparo (primeira resposta inválida, segunda válida). "simples" muda só a linguagem.
 * "trocado" devolve valor, prazo e taxa diferentes dos pedidos (fica bloqueado).
 * "robotizado" devolve texto com cara de IA, para ver o aviso da M65; "Reescrever só o texto" devolve texto natural.
 * Produto "Estudo de caso" ou "Equipamento CNC" gera o pacote de [CasoSinteticoEstudo] passando por [solicitar],
 * leitura do contrato, diagnóstico e captura de controles. O texto "estudo de caso" sozinho não decide: com outro
 * produto escolhido (por exemplo Consórcio) vale a escolha, e um estudo de consórcio nunca vira CNC por conta própria.
 * A conferência preenche o produto CNC quando o pedido diz CNC (ver [completarComDitado]).
 */
fun geracaoDoBuild(pedido: String, provedor: String, cofre: Cofre, produto: String, opcoes: Opcoes): String {
    Thread.sleep(1800)
    val ehEstudoCaso = produto.equals("Estudo de caso", ignoreCase = true) ||
        produto.equals("Equipamento CNC", ignoreCase = true)
    val resposta = Ia { envio, _ ->
        if (pedido.contains("cota", true) && provedor == GPT) throw Falha(429)
        val errado = pedido.contains("divergente", true) || (pedido.contains("reparo", true) && !envio.contains("Diagnóstico:"))
        if (ehEstudoCaso) {
            val caso = CasoSinteticoEstudo.criar().let { base ->
                if (pedido.contains("simples", true)) {
                    base.aplicarInteracaoNatural("Destacar resumo com linguagem mais simples")
                } else {
                    base
                }
            }
            val pacote = caso.paraPacoteHibrido(modo = "estudo-de-caso")
            if (errado) {
                pacote.getJSONObject("visual").put("js", "fetch('https://exemplo.invalid');")
            }
            pacote.toString()
        } else {
            // No ajuste, devolve os valores da revisão de origem que vieram no pedido; na primeira geração, os campos conferidos.
            fun campo(nome: String) = Regex("(?m)^$nome: (.*)$").findAll(pedido).lastOrNull()?.groupValues?.get(1).orEmpty()
            val campos = if (pedido.contains("trocado", true)) emptyMap() else numerosDoPedido(produto, campo("Valor"), campo("Meses"), campo("Taxa"))
            fun valor(nome: String, padrao: Double) = Regex("(?m)^$nome = ([0-9.E]+)$").find(pedido)?.groupValues?.get(1)?.toDouble() ?: campos[nome] ?: padrao
            val v = valor("valor", 200000.0)
            val n = valor("prazo", 120.0).toInt()
            val t = valor("taxa", 16.0)
            val r = valor("reserva", 2.0)
            val parcela = if (errado) 0.0 else Math.round((resultadoEsperado(produto, v, n, t, r) ?: 0.0) * 100) / 100.0
            val mensagem = when {
                pedido.contains("Reescreva só o texto") -> "A parcela é fixa e cabe no caixa."
                pedido.contains("robotizado", true) -> "Vale ressaltar que esta é uma solução robusta — crucial para a empresa."
                pedido.contains("simples", true) -> "Conta simplificada."
                else -> "Cenário de teste."
            }
            """{"valor":$v,"prazo":$n,"taxa":$t,"reserva":$r,"lance":${valor("lance", 20.0)},"explicacao":"$mensagem","risco":"Lance sem garantia.","fonte":"Exemplo fictício","formula":"v*(1+i+r)/n","calculo":"Exemplo sintético","resultado":$parcela}"""
        }
    }
    return solicitar(pedido, produto, "teste", resposta, opcoes) {
        if (pedido.contains("offline", true)) throw java.io.IOException()
        "Simulação local"
    }
}
