package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pedidos fictícios. Sem microfone e sem rede. */
class DitadoTelaTest {
    @Test fun bloqueioAntesDeGravar() {
        assertEquals(BloqueioDitado.SEM_RECONHECIMENTO, bloqueioParaGravar(false, false, false))
        assertEquals(BloqueioDitado.SEM_IDIOMA, bloqueioParaGravar(true, false, true))
        assertEquals(BloqueioDitado.SEM_PERMISSAO, bloqueioParaGravar(true, true, false))
        assertNull(bloqueioParaGravar(true, true, null))
        assertNull(bloqueioParaGravar(true, true, true))
        val mensagens = BloqueioDitado.entries.map { mensagemDitado(it) }
        assertEquals(3, mensagens.distinct().size)
        assertTrue(mensagens.all { it.contains("digitar") && it.contains("permanece") })
    }

    @Test fun soPtBrInstaladoConta() {
        assertTrue(ptBrInstalado(listOf("en-US", "pt-BR")))
        assertTrue(ptBrInstalado(listOf("PT-br")))
        assertTrue(ptBrInstalado(listOf("pt-BR-x-private")))
        assertFalse(ptBrInstalado(listOf("pt", "pt-PT", "en-BR", "por")))
        assertFalse(ptBrInstalado(emptyList()))
    }

    @Test fun mesclaAcrescentaEFinalSubstituiSemDuplicar() {
        assertEquals("já tinha", mesclarTranscricao("já tinha", "", ""))
        assertEquals("já tinha", mesclarTranscricao("já tinha", "  ", " "))
        assertEquals("duzentos mil", mesclarTranscricao("", " duzentos mil ", ""))
        assertEquals("Explique duzentos", mesclarTranscricao("Explique ", "duzentos", ""))
        assertEquals("Explique duzentos mil", mesclarTranscricao("Explique ", "duzentos mil", ""))
        assertEquals("Explique duzentos mil reais", mesclarTranscricao("Explique ", "duzentos mil", "duzentos mil reais"))
        assertEquals("Explique duzentos mil", mesclarTranscricao("Explique duzentos mil", "duzentos mil", ""))
        assertEquals("A final", mesclarTranscricao("A", "parcial", "final"))
    }

    @Test fun parciaisSeguidosNaoSeEmpilhamESegundaFalaAcrescenta() {
        var s = iniciarCaptura("Pedido: ")
        s = aplicarParcial(s, "duzentos")
        s = aplicarParcial(s, "duzentos mil")
        s = aplicarParcial(s, " ")
        assertEquals("Pedido: duzentos mil", s.texto)
        s = aplicarFinal(s, "duzentos mil reais")
        assertEquals("Pedido: duzentos mil reais", s.texto)
        assertFalse(s.ouvindo)
        s = aplicarFinal(s, "não entra")
        assertEquals("Pedido: duzentos mil reais", s.texto)
        s = iniciarCaptura(s.texto)
        s = aplicarParcial(s, "em 120 meses")
        assertEquals("Pedido: duzentos mil reais em 120 meses", s.texto)
    }

    @Test fun editarTravaAHipoteseENaoDuplica() {
        var s = iniciarCaptura("Explique ")
        s = aplicarParcial(s, "duzentos mil")
        s = editarCaptura(s, "Explique 200 mil")
        s = aplicarParcial(s, "duzentos mil em cento e vinte")
        assertEquals("Explique 200 mil", s.texto)
        s = aplicarFinal(s, "duzentos mil reais")
        assertEquals("Explique 200 mil", s.texto)
        assertFalse(s.ouvindo)
    }

    @Test fun pararConfirmaECancelarVoltaAoPedido() {
        var s = iniciarCaptura("já digitado")
        s = aplicarParcial(s, "lixo")
        assertEquals("já digitado", encerrarCaptura(s, FimCaptura.CANCELAR).texto)
        s = editarCaptura(s, "já digitado, corrigido")
        assertEquals("já digitado, corrigido", encerrarCaptura(s, FimCaptura.CANCELAR).texto)
        s = iniciarCaptura("base")
        s = aplicarParcial(s, "um")
        val parado = encerrarCaptura(s, FimCaptura.PARAR)
        assertEquals("base um", parado.texto)
        assertEquals("base um", aplicarFinal(parado, "um tardio").texto)
    }

    @Test fun silencioInterrupcaoEPausaPreservam() {
        var s = iniciarCaptura("pedido firme")
        assertEquals("pedido firme", encerrarCaptura(s, FimCaptura.SILENCIO).texto)
        s = aplicarParcial(s, "parcial ouvido")
        listOf(FimCaptura.SILENCIO, FimCaptura.INTERRUPCAO, FimCaptura.PAUSA).forEach { fim ->
            val fimSessao = encerrarCaptura(s, fim)
            assertEquals("pedido firme parcial ouvido", fimSessao.texto)
            assertFalse(fimSessao.ouvindo)
        }
        assertEquals(FimCaptura.SILENCIO, fimPorErro(6))
        assertEquals(FimCaptura.SILENCIO, fimPorErro(7))
        assertNull(fimPorErro(5))
        assertEquals(FimCaptura.INTERRUPCAO, fimPorErro(3))
        assertEquals(FimCaptura.INTERRUPCAO, fimPorErro(9))
        assertTrue(avisoDeFim(FimCaptura.SILENCIO)!!.contains("digitar"))
        assertTrue(avisoDeFim(FimCaptura.INTERRUPCAO)!!.contains("permanece"))
        assertNull(avisoDeFim(FimCaptura.PAUSA))
    }

    @Test fun telasQueOuvem() {
        assertTrue(telaOuveDitado("Início"))
        assertTrue(telaOuveDitado("Novo explicador"))
        assertFalse(telaOuveDitado("Confira antes de gerar"))
        assertFalse(telaOuveDitado("Biblioteca"))
    }

    @Test fun conferenciaPreencheSoOVazioEMostraCorrecao() {
        val pedido = "consórcio de duzentos mil reais em cento e vinte meses " +
            "a um vírgula quarenta e cinco por cento ao mês e reserva de três por cento"
        val p = completarComDitado("", "", "", "", "", pedido)
        assertEquals("Consórcio", p.produto)
        assertEquals("200000", p.valor)
        assertEquals("120", p.prazo)
        assertEquals("1,45% ao mês", p.taxa)
        assertEquals("3", p.reserva)
        assertEquals(
            listOf(
                CorrecaoDitado("duzentos mil", "200000"),
                CorrecaoDitado("cento e vinte", "120"),
                CorrecaoDitado("um vírgula quarenta e cinco por cento", "1,45%"),
                CorrecaoDitado("três por cento", "3%")
            ),
            p.correcoes
        )
        assertTrue(p.ambiguidades.isEmpty())
        val cheio = completarComDitado("Capital de giro", "9", "8", "7%", "6", pedido)
        assertEquals("Capital de giro", cheio.produto)
        assertEquals("9", cheio.valor)
        assertEquals("8", cheio.prazo)
        assertEquals("7%", cheio.taxa)
        assertEquals("6", cheio.reserva)
        assertEquals(p.correcoes, cheio.correcoes)
    }

    @Test fun anoEPrazoSemUnidadeNaoConvertem() {
        val anos = completarComDitado("", "", "", "", "", "prazo de dez anos")
        assertEquals("", anos.prazo)
        assertEquals(CampoDitado.PRAZO, anos.ambiguidades.single().campo)
        assertTrue(anos.ambiguidades.single().pergunta.contains("Nada foi convertido"))
        assertEquals("10 anos", anos.ambiguidades.single().trecho)
        val solto = completarComDitado("", "", "", "", "", "prazo de dez")
        assertEquals("", solto.prazo)
        assertEquals(CampoDitado.PRAZO, solto.ambiguidades.single().campo)
        assertEquals("O prazo é em meses ou anos?", solto.ambiguidades.single().pergunta)
    }

    @Test fun taxaSemPeriodoFicaVisivelENaoEscolheSozinha() {
        val uma = completarComDitado("", "", "", "", "", "taxa de um vírgula quarenta e cinco por cento")
        assertEquals("1,45%", uma.taxa)
        assertEquals(CampoDitado.TAXA, uma.ambiguidades.single().campo)
        val duas = completarComDitado("", "", "", "", "", "taxa de dois por cento e três por cento ao mês")
        assertEquals("", duas.taxa)
        assertTrue(duas.ambiguidades.any { it.campo == CampoDitado.TAXA })
    }

    // ---------- M41: estudo de caso fictício chega à conferência sem redigitar o Produto ----------

    private val pedidoCnc = "Estudo de caso fictício: Oficina Horizonte CNC"

    @Test fun estudoCncPreencheOProdutoSemRedigitar() {
        val p = completarComDitado("", "", "", "", "", pedidoCnc)
        assertEquals("Equipamento CNC", p.produto)
        assertTrue(p.ambiguidades.none { it.campo == CampoDitado.PRODUTO })
        val concorda = completarComDitado("Equipamento CNC", "", "", "", "", pedidoCnc)
        assertEquals("Equipamento CNC", concorda.produto)
        assertTrue(concorda.ambiguidades.none { it.campo == CampoDitado.PRODUTO })
    }

    @Test fun estudoDeConsorcioNaoViraCnc() {
        val p = completarComDitado(
            "",
            "",
            "",
            "",
            "",
            "Estudo de caso fictício de consórcio de duzentos mil reais em cento e vinte meses"
        )
        assertEquals("Consórcio", p.produto)
        assertTrue(p.ambiguidades.none { it.campo == CampoDitado.PRODUTO })
    }

    @Test fun estudoSemProdutoPerguntaEmVezDeEscolher() {
        val p = completarComDitado("", "", "", "", "", "Estudo de caso fictício de duzentos mil reais em cento e vinte meses")
        assertEquals("", p.produto)
        val aberta = p.ambiguidades.single { it.campo == CampoDitado.PRODUTO }
        assertEquals("estudo de caso", aberta.trecho)
        assertEquals("Qual é o produto deste estudo de caso?", aberta.pergunta)
    }

    @Test fun produtoEscolhidoPrevaleceEADivergenciaAparece() {
        val p = completarComDitado("Consórcio", "", "", "", "", pedidoCnc)
        assertEquals("Consórcio", p.produto)
        val divergencia = p.ambiguidades.single { it.campo == CampoDitado.PRODUTO }
        assertEquals("Equipamento CNC", divergencia.trecho)
        assertTrue(divergencia.pergunta.contains("Nada foi trocado"))
        assertTrue(divergencia.pergunta.contains("Consórcio"))
    }

    @Test fun consorcioEcncNoMesmoPedidoFicamAmbiguos() {
        val p = completarComDitado("", "", "", "", "", "Estudo de caso de consórcio ou CNC para a Oficina Horizonte")
        assertEquals("", p.produto)
        val ambigua = p.ambiguidades.single { it.campo == CampoDitado.PRODUTO }
        assertTrue(ambigua.trecho.contains("Consórcio"))
        assertTrue(ambigua.trecho.contains("Equipamento CNC"))
    }

    // ---------- Conferência: seleção manual x produto só inferido (mesmas funções da tela) ----------

    @Test fun cncEscolhidoManualmenteNaoViraConsorcioEADivergenciaAparece() {
        val p = completarComDitado("Equipamento CNC", "", "", "", "", "consórcio de duzentos mil reais em cento e vinte meses")
        assertEquals("Equipamento CNC", p.produto)
        val divergencia = p.ambiguidades.single { it.campo == CampoDitado.PRODUTO }
        assertEquals("Consórcio", divergencia.trecho)
        assertTrue(divergencia.pergunta.contains("Produto escolhido: Equipamento CNC"))
        assertTrue(divergencia.pergunta.contains("Nada foi trocado"))
    }

    @Test fun escolhaManualResolveAPerguntaDeProdutoDoTexto() {
        val concorda = completarComDitado("Consórcio", "", "", "", "", "Explique Consórcio para a Oficina Horizonte")
        assertEquals("Consórcio", concorda.produto)
        assertTrue(concorda.ambiguidades.none { it.campo == CampoDitado.PRODUTO })
        val ambiguo = completarComDitado("Consórcio", "", "", "", "", "Estudo de caso de consórcio ou CNC para a Oficina Horizonte")
        assertEquals("Consórcio", ambiguo.produto)
        assertTrue(ambiguo.ambiguidades.none { it.campo == CampoDitado.PRODUTO })
        // Sem escolha, a pergunta continua.
        assertTrue(ambiguidadesDeProduto("", "Estudo de caso de consórcio ou CNC para a Oficina Horizonte").isNotEmpty())
    }

    @Test fun semEscolhaManualValeSoOPedidoAtualENuncaUmaInferenciaAntiga() {
        // A tela só passa a escolha manual. Quem inferiu Consórcio antes não segura o pedido novo.
        assertEquals("Consórcio", produtoDaConferencia("", "Explique Consórcio para a Oficina Horizonte"))
        assertEquals("Equipamento CNC", produtoDaConferencia("", pedidoCnc))
        assertEquals("", produtoDaConferencia("", "Explique duzentos mil reais em cento e vinte meses"))
        assertEquals("Capital de giro", produtoDaConferencia("Capital de giro", pedidoCnc))
        assertEquals("Equipamento CNC", completarComDitado("", "", "", "", "", pedidoCnc).produto)
    }

    @Test fun editarOPedidoRefazAsAmbiguidadesDeProdutoSemTrocarOProduto() {
        assertTrue(ambiguidadesDeProduto("Consórcio", "Explique Consórcio para a Oficina Horizonte").isEmpty())
        val depois = ambiguidadesDeProduto("Consórcio", pedidoCnc)
        assertEquals("Equipamento CNC", depois.single().trecho)
        assertEquals("Consórcio", produtoDaConferencia("Consórcio", pedidoCnc))
        assertTrue(ambiguidadesDeProduto("", pedidoCnc).isEmpty())
        assertEquals(
            "estudo de caso",
            ambiguidadesDeProduto("", "Estudo de caso fictício de duzentos mil reais").single().trecho
        )
    }

    // ---------- M15.2 a M15.4: editar o pedido na conferência refaz o que foi inferido ----------

    private fun lido(pedido: String, manual: String = "", cliente: String = "") = camposInferidos(completarComDitado(manual, "", "", "", "", pedido), cliente)

    private val pedidoA = "Consórcio de duzentos mil reais em cento e vinte meses"
    private val pedidoB = "Consórcio de trezentos mil reais em cento e oitenta meses"

    @Test fun editarOPedidoTrocaValorEPrazoInferidos() {
        val antes = lido(pedidoA)
        assertEquals("200000", antes.valor)
        assertEquals("120", antes.prazo)
        val t = trocarInferidos(antes, emptyList(), lido(pedidoB))
        assertEquals("300000", t.valor)
        assertEquals("180", t.prazo)
        assertEquals("2", t.reserva)
    }

    @Test fun campoRetiradoDoPedidoEsvaziaESemReusarOAntigo() {
        val antes = lido("$pedidoA e reserva de três por cento", cliente = "Padaria Sol")
        assertEquals("3", antes.reserva)
        val depois = lido("Consórcio de duzentos mil reais")
        val t = trocarInferidos(antes, emptyList(), depois)
        assertEquals("200000", t.valor)
        assertEquals("", t.prazo)
        assertEquals("2", t.reserva)
        assertEquals("", t.cliente)
        // Pedido de outro assunto: nada do anterior sobra.
        val outro = trocarInferidos(antes, emptyList(), lido("Explique capital de giro"))
        assertEquals(CamposInferidos(reserva = "2"), outro)
    }

    @Test fun campoCorrigidoAMaoSobreviveAEdicaoDoPedido() {
        val antes = lido(pedidoA, cliente = "Padaria Sol")
        val mostrado = antes.copy(valor = "250000", cliente = "Mercado Lua")
        val marcados = listOf(CampoConferido.VALOR, CampoConferido.CLIENTE)
        val t = trocarInferidos(mostrado, marcados, lido(pedidoB, cliente = "Padaria Sol"))
        assertEquals("250000", t.valor)
        assertEquals("Mercado Lua", t.cliente)
        assertEquals("180", t.prazo)
        // Campo digitado vazio também é escolha da pessoa.
        val vazio = trocarInferidos(antes.copy(prazo = ""), listOf(CampoConferido.PRAZO), lido(pedidoB))
        assertEquals("", vazio.prazo)
        assertEquals("300000", vazio.valor)
    }

    // ---------- Auditoria M15: a marca de edição manual vale por campo, não por valor ----------

    private val pedido250 = "Consórcio de duzentos e cinquenta mil reais em cento e vinte meses"

    @Test fun manualQueVirariaInferidoSobreviveDuasEdicoesDoPedido() {
        // Inferido 200 mil. A pessoa fixa 250 mil. O texto vai a 250 mil e depois a 300 mil: o manual fica.
        val marcados = marcarEditado(emptyList(), CampoConferido.VALOR)
        var mostrado = lido(pedidoA)
        assertEquals("200000", mostrado.valor)
        mostrado = mostrado.copy(valor = "250000")
        mostrado = trocarInferidos(mostrado, marcados, lido(pedido250))
        assertEquals("250000", mostrado.valor)
        mostrado = trocarInferidos(mostrado, marcados, lido(pedidoB))
        assertEquals("250000", mostrado.valor)
        // Quem não foi editado segue o texto.
        assertEquals("180", mostrado.prazo)
        // Sem a marca, o mesmo 250 mil seria tratado como inferido e perdido (o defeito antigo).
        assertEquals("300000", trocarInferidos(mostrado, emptyList(), lido(pedidoB)).valor)
    }

    @Test fun marcaSemMudarOValorTambemSobrevive() {
        // A pessoa digitou exatamente o valor inferido: ainda é escolha dela.
        val inferido = lido(pedidoA)
        val marcados = marcarEditado(emptyList(), CampoConferido.VALOR)
        val t = trocarInferidos(inferido, marcados, lido(pedidoB))
        assertEquals("200000", t.valor)
        assertEquals("180", t.prazo)
    }

    @Test fun campoLimpoAMaoNaoVoltaComOTexto() {
        val marcados = marcarEditado(emptyList(), CampoConferido.PRAZO)
        val t = trocarInferidos(lido(pedidoA).copy(prazo = ""), marcados, lido(pedidoB))
        assertEquals("", t.prazo)
        assertEquals("300000", t.valor)
    }

    @Test fun variasEdicoesAcumulamMarcasSemDuplicar() {
        var marcados = emptyList<CampoConferido>()
        marcados = marcarEditado(marcados, CampoConferido.VALOR)
        marcados = marcarEditado(marcados, CampoConferido.VALOR)
        assertEquals(listOf(CampoConferido.VALOR), marcados)
        var mostrado = lido(pedidoA, cliente = "Padaria Sol").copy(valor = "250000")
        mostrado = trocarInferidos(mostrado, marcados, lido(pedidoB, cliente = "Padaria Sol"))
        // Depois da primeira troca a pessoa edita o cliente e o texto muda de novo.
        marcados = marcarEditado(marcados, CampoConferido.CLIENTE)
        mostrado = mostrado.copy(cliente = "Mercado Lua")
        mostrado = trocarInferidos(mostrado, marcados, lido(pedido250, cliente = "Padaria Sol"))
        assertEquals(listOf(CampoConferido.VALOR, CampoConferido.CLIENTE), marcados)
        assertEquals("250000", mostrado.valor)
        assertEquals("Mercado Lua", mostrado.cliente)
        assertEquals("120", mostrado.prazo)
    }

    @Test fun estadoSobreviveARecriacaoDaTela() {
        // A tela guarda os campos e os nomes das marcas. Aqui o que foi guardado volta como texto, sem Activity.
        val marcados = marcarEditado(marcarEditado(emptyList(), CampoConferido.VALOR), CampoConferido.TAXA)
        val mostrado = lido(pedidoA).copy(valor = "250000", taxa = "1,2%")
        val salvoMarcas = marcados.map { it.name }
        val salvoCampos = listOf(mostrado.cliente, mostrado.valor, mostrado.prazo, mostrado.taxa, mostrado.reserva)
        val marcasDepois = salvoMarcas.map { CampoConferido.valueOf(it) }
        val camposDepois = CamposInferidos(salvoCampos[0], salvoCampos[1], salvoCampos[2], salvoCampos[3], salvoCampos[4])
        assertEquals(marcados, marcasDepois)
        assertEquals(mostrado, camposDepois)
        val semRotacao = trocarInferidos(mostrado, marcados, lido(pedidoB))
        val comRotacao = trocarInferidos(camposDepois, marcasDepois, lido(pedidoB))
        assertEquals(semRotacao, comRotacao)
        assertEquals("250000", comRotacao.valor)
        assertEquals("1,2%", comRotacao.taxa)
        assertEquals("180", comRotacao.prazo)
    }

    @Test fun outroPedidoZeraAsMarcasENadaDoAnteriorSobra() {
        // Conferir, "Novo explicador" e "Conferir pedido" do Início trocam as marcas por lista vazia.
        val sujo = lido(pedidoA).copy(valor = "250000", prazo = "", taxa = "9%", cliente = "Mercado Lua")
        assertEquals(lido(pedidoB), trocarInferidos(sujo, emptyList(), lido(pedidoB)))
        assertEquals(CamposInferidos(reserva = "2"), trocarInferidos(sujo, emptyList(), lido("Explique capital de giro")))
    }

    @Test fun conflitoDeProdutoNaEdicaoMantemAEscolhaEMostraSoADivergencia() {
        val escolhido = "Equipamento CNC"
        assertEquals(escolhido, produtoDaConferencia(escolhido, pedidoA))
        val diverge = ambiguidadesDeProduto(escolhido, pedidoA).single()
        assertEquals("Consórcio", diverge.trecho)
        assertTrue(diverge.pergunta.contains("Nada foi trocado"))
        // Texto ambíguo: a pergunta já está resolvida pela escolha. Texto que concorda: nada.
        assertTrue(ambiguidadesDeProduto(escolhido, "Estudo de caso de consórcio ou CNC").isEmpty())
        assertTrue(ambiguidadesDeProduto(escolhido, "Estudo de caso fictício: Oficina Horizonte CNC").isEmpty())
        // Sem escolha o produto segue o pedido novo, nunca o antigo.
        assertEquals("Consórcio", produtoDaConferencia("", pedidoA))
        assertEquals("Equipamento CNC", produtoDaConferencia("", "Estudo de caso fictício: Oficina Horizonte CNC"))
    }

    @Test fun taxaMensalEAnualNaoSaemIguaisENaoSobrevivemAEdicao() {
        val mes = lido("Capital de giro de dez mil reais em doze meses com taxa de um vírgula quarenta e cinco por cento ao mês")
        val ano = lido("Capital de giro de dez mil reais em doze meses com taxa de um vírgula quarenta e cinco por cento ao ano")
        assertEquals("1,45% ao mês", mes.taxa)
        assertEquals("1,45% ao ano", ano.taxa)
        assertEquals("1,45% ao ano", trocarInferidos(mes, emptyList(), ano).taxa)
        val taxaMarcada = listOf(CampoConferido.TAXA)
        assertEquals("1,2%", trocarInferidos(mes.copy(taxa = "1,2%"), taxaMarcada, ano).taxa)
        // Taxa editada à mão com período mantém o período digitado, mesmo quando o texto muda de período.
        assertEquals("1,2% ao mês", trocarInferidos(mes.copy(taxa = "1,2% ao mês"), taxaMarcada, ano).taxa)
        // Taxa retirada do pedido não fica na tela.
        val sem = lido("Capital de giro de dez mil reais em doze meses")
        assertEquals("", trocarInferidos(mes, emptyList(), sem).taxa)
    }
}
