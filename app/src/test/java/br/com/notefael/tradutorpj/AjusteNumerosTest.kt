package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M09 · "Ajustar pedido" com número novo. Dados fictícios. */
class AjusteNumerosTest {
    private val atuais = mapOf("valor" to 80000.0, "prazo" to 18.0, "taxa" to 2.1, "reserva" to 0.0, "lance" to 0.0)
    private val consorcio = mapOf("valor" to 200000.0, "prazo" to 120.0, "taxa" to 16.0, "reserva" to 2.0, "lance" to 20.0)

    private fun ler(texto: String, produto: String = "Capital de giro") = numerosDoAjuste(texto, produto, if (produto == "Consórcio") consorcio else atuais)

    private fun pede(texto: String, vararg novos: Pair<String, Double>, produto: String = "Capital de giro") {
        val lido = ler(texto, produto)
        assertTrue("$texto -> $lido", lido is LeituraDoAjuste.Numeros)
        assertEquals(texto, novos.toMap(), (lido as LeituraDoAjuste.Numeros).novos)
    }

    @Test fun prazoValorETaxaPedidosSaoLidos() {
        pede("mude o prazo para 24 meses", "prazo" to 24.0)
        pede("Passe para 24 parcelas mensais", "prazo" to 24.0)
        pede("mude o prazo para 2 anos e meio", "prazo" to 30.0)
    }

    @Test fun formasUsuaisDePedir() {
        pede("valor de 100 mil", "valor" to 100000.0)
        pede("mude o valor para R$ 100.000", "valor" to 100000.0)
        pede("aumente o valor para cem mil", "valor" to 100000.0)
        pede("R$ 100 mil", "valor" to 100000.0)
        pede("taxa 1,8% ao mês", "taxa" to 1.8)
        pede("mude a taxa para 1,8 ao mês", "taxa" to 1.8)
        pede("juros de 1.8% a.m.", "taxa" to 1.8)
        pede("24 meses", "prazo" to 24.0)
        pede("refaça em 24 meses", "prazo" to 24.0)
        pede("mude o prazo de 18 meses para 24 meses", "prazo" to 24.0)
        pede("em vez de 18 meses, use 24 meses", "prazo" to 24.0)
        pede("mude o valor para 100 mil e o prazo para 24 meses", "valor" to 100000.0, "prazo" to 24.0)
        pede("Linguagem mais simples e mude o prazo para 24 meses", "prazo" to 24.0)
        pede("mude o prazo para 24 meses e adicione um exemplo do dia a dia", "prazo" to 24.0)
        pede("mantenha o valor e mude o prazo para 24 meses", "prazo" to 24.0)
        pede("taxa de administração de 18%", "taxa" to 18.0, produto = "Consórcio")
        pede("mude o fundo de reserva para 3%", "reserva" to 3.0, produto = "Consórcio")
        pede("lance de 30%", "lance" to 30.0, produto = "Consórcio")
        pede("simplifique e use prazo de 24 meses", "prazo" to 24.0)
        pede("mude tudo para 24 meses e 100 mil", "prazo" to 24.0, "valor" to 100000.0)
    }

    @Test fun linguagemExemploENumeroCitadoNaoMudamNada() {
        for (texto in listOf(
            "Linguagem mais simples", "Mais visual", "Adicionar exemplo do dia a dia", "explique em 5 minutos",
            "resuma em 3 frases", "reduza o texto para 1.000 caracteres", "reduza a linguagem técnica em 50%",
            "adicione um exemplo com valor de 100 mil e prazo de 12 meses", "por exemplo, uma padaria que fatura R$ 30 mil",
            "imagine uma compra de R$ 50 mil", "explique o prazo de 24 meses em linguagem simples",
            "o cliente volta em 2 meses", "o faturamento da empresa é de R$ 500 mil", "não mude o prazo, simplifique",
            "mantenha o prazo de 18 meses", "mostre o valor com mais clareza", "explique melhor a parcela",
            "mude a forma de explicar o prazo", "mantenha o prazo de 18 meses e deixe mais curto",
            "use linguagem de quem tem 40 anos", "quero mostrar que em 6 meses o caixa melhora", "não quero 24 meses",
            "compare com 36 meses", "adicione um cenário com prazo de 36 meses",
            "prazo de 18 meses", "a taxa de 2,1% ao mês precisa ficar clara"
        )) {
            assertEquals(texto, LeituraDoAjuste.SoTexto, ler(texto))
        }
    }

    @Test fun duvidaPedeOValorEmVezDeChutar() {
        for (texto in listOf(
            "aumente o prazo", "diminua a taxa", "altere o valor", "quero um prazo maior", "mude o prazo para 36",
            "prazo de 2 anos", "mude a taxa para 1,8%", "taxa de 20% ao ano", "mude para 2%",
            "aumente o prazo em 12 meses", "aumente o valor em R$ 20 mil", "mais 6 parcelas", "dobre o valor",
            "mude a parcela para 5 mil", "quero uma parcela menor", "mude para 36",
            "mude o prazo para 24 meses ou 36 meses", "mude o prazo para 24 meses e depois para 36 meses de prazo",
            "mude o valor para US$ 100 mil", "mude o fundo de reserva para 3%", "mude o prazo para 2000 meses"
        )) {
            val lido = ler(texto)
            assertTrue("$texto -> $lido", lido is LeituraDoAjuste.Falta)
        }
        assertTrue(ler("mude a taxa para 2% ao mês", "Consórcio") is LeituraDoAjuste.Falta)
    }

    @Test fun lanceComMilharMalformadoOuDecimalEhTratadoComSeguranca() {
        pede("lance de 12,5%", "lance" to 12.5, produto = "Consórcio")
        pede("lance de 12.5%", "lance" to 12.5, produto = "Consórcio")

        for (texto in listOf("lance de 1.200,50", "lance de 10.000,00", "lance de 1.000.000", "lance de 1.200")) {
            val lido = ler(texto, "Consórcio")
            assertTrue("$texto -> $lido", lido is LeituraDoAjuste.Falta)
            assertEquals("Número fora do limite para lance.", (lido as LeituraDoAjuste.Falta).pergunta)
        }

        for (texto in listOf("lance de 1.2.3", "lance de 1,2,3")) {
            val lido = ler(texto, "Consórcio")
            assertTrue("$texto -> $lido", lido is LeituraDoAjuste.Falta)
            assertEquals("Informe o novo lance. Ex.: lance de 30%.", (lido as LeituraDoAjuste.Falta).pergunta)
        }

        for (texto in listOf("lance de 1.200,50", "lance de 1.200", "lance de 30%")) {
            val lido = ler(texto, "Capital de giro")
            assertTrue("$texto -> $lido", lido is LeituraDoAjuste.Falta)
            assertEquals("Fundo de reserva e lance só existem no consórcio.", (lido as LeituraDoAjuste.Falta).pergunta)
        }

        val malformadoForaDoConsorcio = ler("lance de 1.2.3", "Capital de giro")
        assertTrue("$malformadoForaDoConsorcio", malformadoForaDoConsorcio is LeituraDoAjuste.Falta)
        assertEquals("Informe o novo lance. Ex.: lance de 30%.", (malformadoForaDoConsorcio as LeituraDoAjuste.Falta).pergunta)
    }

    private val origemDados = """{"valor":80000,"prazo":18,"taxa":2.1,"reserva":0,"lance":0,"explicacao":"Exemplo","risco":"Risco","fonte":"Fictícia","formula":"pmt","calculo":"c","resultado":5383.2}"""

    private fun resposta(valor: Double = 80000.0, prazo: Int = 18, taxa: Double = 2.1, lance: Int = 0): String {
        val parcela = Math.round(resultadoEsperado("Capital de giro", valor, prazo, taxa, 0.0)!! * 100) / 100.0
        return """{"valor":$valor,"prazo":$prazo,"taxa":$taxa,"reserva":0,"lance":$lance,"explicacao":"Novo","risco":"Risco","fonte":"Fictícia","formula":"pmt","calculo":"c","resultado":$parcela}"""
    }

    /** O mesmo caminho da tela: lê o pedido, monta o contexto, confere a resposta e grava a revisão. */
    private fun ajustar(texto: String, vararg respostas: String, envios: MutableList<String> = mutableListOf()): Pair<Historico, Revisao> {
        val repo = RepositorioMemoria()
        val origem = registrarRevisao(repo, "g", "v1", origemDados)
        val historico = Historico(repo, "g") { "v2" }
        historico.aprovar(origem.id)
        val ajuste = when (val lido = ler(texto)) {
            is LeituraDoAjuste.Numeros -> Ajuste.MudarNumeros(texto, lido.novos)
            LeituraDoAjuste.SoTexto -> Ajuste.SoLinguagem(texto)
            is LeituraDoAjuste.Falta -> error(lido.pergunta)
        }
        var i = 0
        val dados = solicitar(
            historico.contextoDoAjuste(origem, ajuste),
            "Capital de giro",
            "teste",
            Ia { envio, _ ->
                envios += envio
                respostas[minOf(i++, respostas.lastIndex)]
            },
            Opcoes(maximoPedido = MAXIMO_CONTEXTO, conferir = conferirConstantes(origem.conteudo, ajuste))
        ) { "" }
        val nova = historico.ajustar(origem, ajuste, conteudoDe(JSONObject(dados)))
        assertEquals("v1", historico.aprovada()!!.id)
        assertEquals(origem, historico.reabrir("v1"))
        return historico to nova
    }

    private fun mudou(h: Historico, nova: Revisao) = valoresAlterados(h.comparar(h.reabrir("v1"), nova)).map { "${it.campo}: ${it.antes} → ${it.depois}" }

    @Test fun prazoValorETaxaNovosSaoAceitos() {
        val envios = mutableListOf<String>()
        val (h, v2) = ajustar("mude o prazo para 24 meses", resposta(prazo = 24), envios = envios)
        assertEquals(listOf("prazo: 18 → 24"), mudou(h, v2))
        assertEquals("v1", v2.origemId)
        assertEquals(1, envios.size)
        assertTrue(envios[0].contains("\nprazo = 24.0\n"))
        assertTrue(envios[0].contains("\nvalor = 80000.0\n"))
        assertTrue(envios[0].contains("Valores novos pedidos: prazo (antes 18.0)"))
        assertFalse(envios[0].contains("valor:prazo"))

        val (h2, outra) = ajustar("valor de 100 mil e taxa 1,8% ao mês", resposta(valor = 100000.0, taxa = 1.8))
        assertEquals(listOf("taxa: 2,1 → 1,8", "valor: 80.000 → 100.000"), mudou(h2, outra))
    }

    @Test fun campoNaoPedidoAlteradoEhRecusado() {
        for (ruim in listOf(resposta(prazo = 24, valor = 90000.0), resposta(prazo = 24, taxa = 1.5), resposta(prazo = 24, lance = 10))) {
            val erro = assertThrows(RascunhoBloqueado::class.java) { ajustar("mude o prazo para 24 meses", ruim) }
            assertTrue(erro.desfecho.diagnosticoInicial.texto().startsWith("CALCULO em valor"))
        }
    }

    @Test fun numeroPedidoIgnoradoEhReparado() {
        val envios = mutableListOf<String>()
        val (h, v2) = ajustar("mude o prazo para 24 meses", resposta(), resposta(prazo = 24), envios = envios)
        assertEquals(2, envios.size)
        assertTrue(envios[1].contains("CALCULO em prazo"))
        assertEquals(listOf("prazo: 18 → 24"), mudou(h, v2))
        val erro = assertThrows(RascunhoBloqueado::class.java) { ajustar("mude o prazo para 24 meses", resposta()) }
        assertEquals(MotivoBloqueio.LIMITE_REPAROS, erro.desfecho.motivo)
    }

    @Test fun contaContinuaConferidaComOsValoresNovos() {
        val contaVelha = resposta(prazo = 24).replace(Regex("\"resultado\":[0-9.]+"), "\"resultado\":5383.2")
        val erro = assertThrows(RascunhoBloqueado::class.java) { ajustar("mude o prazo para 24 meses", contaVelha) }
        assertTrue(erro.desfecho.diagnosticoInicial.texto().startsWith("CALCULO em resultado"))
    }

    @Test fun pedidoSoDeLinguagemSegueTravado() {
        val envios = mutableListOf<String>()
        ajustar("Linguagem mais simples", resposta(), envios = envios)
        assertTrue(envios[0].contains("Não altere: cenarios, premissas, valor:lance, valor:prazo"))
        assertThrows(RascunhoBloqueado::class.java) { ajustar("Linguagem mais simples", resposta(prazo = 24)) }
    }

    private fun cenario(nome: String, prazo: Double, taxa: Double) = Cenario(nome, mapOf("valor" to 80000.0, "prazo" to prazo, "taxa" to taxa))

    @Test fun cenariosSaoRefeitosSemMudarNumeroNaoPedido() {
        val cenarios = listOf(cenario("Base", 18.0, 2.1), cenario("Prazo maior", 30.0, 2.1), cenario("Conservador", 18.0, 2.5))
        val origem = Conteudo("Texto", cenarios.map { it.nome }, atuais, cenarios)
        val ajuste = Ajuste.MudarNumeros("mude o prazo para 24 meses", mapOf("prazo" to 24.0))
        fun com(vararg c: Cenario) = Conteudo("Novo", c.map { it.nome + " refeito" }, atuais + ("prazo" to 24.0), c.toList())
        val bom = com(cenario("Base", 24.0, 2.1), cenario("Prazo maior", 36.0, 2.1), cenario("Conservador", 24.0, 2.5))
        val velho = com(cenario("Base", 18.0, 2.1), cenario("Prazo maior", 36.0, 2.1), cenario("Conservador", 24.0, 2.5))
        val taxaMexida = com(cenario("Base", 24.0, 2.1), cenario("Prazo maior", 36.0, 2.1), cenario("Conservador", 24.0, 2.9))
        val menos = com(cenario("Base", 24.0, 2.1))

        val repo = RepositorioMemoria()
        val h = Historico(repo, "g")
        val r1 = h.iniciar(origem)
        for (ruim in listOf(velho, taxaMexida, menos)) assertThrows(IllegalArgumentException::class.java) { h.ajustar(r1, ajuste, ruim) }
        assertEquals(2, h.ajustar(r1, ajuste, bom).numero)

        val contexto = h.contextoDoAjuste(r1, ajuste)
        assertTrue(contexto.contains("- Base: prazo 24.0, taxa 2.1, valor 80000.0"))
        assertTrue(contexto.contains("- Prazo maior: prazo alternativo ao novo (antes 30.0), taxa 2.1"))
        assertTrue(contexto.contains("- Conservador: prazo 24.0, taxa 2.5"))
        assertFalse(contexto.contains("Premissas:"))
    }

    @Test fun geradorDoBuildDeTesteLeOsValoresNovos() {
        // Mesma expressão do Geracao.kt de debug: a linha "campo = valor" precisa trazer o número novo.
        val repo = RepositorioMemoria()
        val origem = registrarRevisao(repo, "g", "v1", origemDados)
        val contexto = Historico(repo, "g").contextoDoAjuste(origem, Ajuste.MudarNumeros("24 meses", mapOf("prazo" to 24.0)))
        fun valor(nome: String) = Regex("(?m)^$nome = ([0-9.E]+)$").find(contexto)!!.groupValues[1].toDouble()
        assertEquals(24.0, valor("prazo"), 0.0)
        assertEquals(80000.0, valor("valor"), 0.0)
    }

    @Test fun lanceComFormatoBrasileiroOuInvalidoNaoLancaExcecao() {
        pede("lance de 12,5%", "lance" to 12.5, produto = "Consórcio")
        pede("lance de 12.5%", "lance" to 12.5, produto = "Consórcio")

        for (texto in listOf(
            "lance de 1.200,50",
            "lance de 10.000,00",
            "lance de 1.000.000",
            "lance de 1.200",
            "lance de 1.2.3",
            "lance de 1,2,3"
        )) {
            val lido = ler(texto, "Consórcio")
            assertTrue("$texto -> $lido", lido is LeituraDoAjuste.Falta)
        }

        val foraConsorcio = ler("lance de 1.200,50", "Capital de giro")
        assertTrue("fora do consórcio -> $foraConsorcio", foraConsorcio is LeituraDoAjuste.Falta)
    }
}
