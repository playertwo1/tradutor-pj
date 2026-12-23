package br.com.notefael.tradutorpj

import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** M44–M49 · Lógica pura da central. A tela Compose é coberta por CentralCompartilhamentoUiTest e CentralCompartilhamentoInstrumentadaTest. */
class CentralCompartilhamentoTest {
    private fun dados() = JSONObject().put("valor", 100000).put("prazo", 48).put("taxa", 15).put("reserva", 2)
        .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício")
        .put("fonte", "Banco Central, série 4390 10/12/2026").put("indices", "Selic referência 10/12/2026")
        .put("formula", "credito").put("calculo", "parcela").put("comentarioInterno", "segredo interno")

    private fun ficha(o: JSONObject = dados(), aprovada: Boolean = true) = Ficha(id = "f1", grupo = "g", produto = "Consórcio", cliente = "Padaria Exemplo", versao = 2, dados = o.toString(), aprovada = aprovada)

    private fun explorados() = listOf(36, 48, 60).map { Explorado("$it meses", JSONObject().put("prazo", it).toString()) }

    private val blocoMaterial = Regex("""(?s)<script type="application/json" id="material">(.*?)</script>""")

    private fun escolha36e60() = EscolhaCentral(ids = setOf("e1", "e3"), versao = VersaoMaterial.INTERATIVA, alcance = AlcanceHtml.TODOS_AUTORIZADOS)

    @Test fun indiceDoPacoteSoExisteParaCenarioDoPacote() {
        assertNull(indiceDoPacote("original"))
        assertEquals(0, indiceDoPacote("c1"))
        assertEquals(1, indiceDoPacote("c2"))
        assertNull(indiceDoPacote("c0"))
        assertNull(indiceDoPacote("e1"))
    }

    @Test fun releituraRecusaFichaSumidaRascunhoOuAlterada() {
        val f = ficha()
        assertNull(impedimentoDaReleitura(f, f.copy()))
        assertTrue(impedimentoDaReleitura(f, null)!!.contains("não está mais"))
        assertTrue(impedimentoDaReleitura(f, f.copy(aprovada = false))!!.contains("rascunho"))
        for (mudada in listOf(f.copy(versao = 3), f.copy(dados = dados().put("taxa", 20).toString()), f.copy(cliente = "Outro"))) {
            assertTrue(impedimentoDaReleitura(f, mudada)!!.contains("mudou"))
        }
    }

    @Test fun formatoInicialLeAsPreferenciasEVoltaParaPdf() {
        assertEquals(FormatoCentral.MP4, formatoInicial("MP4"))
        assertEquals(FormatoCentral.HTML, formatoInicial("HTML"))
        assertEquals(FormatoCentral.PDF, formatoInicial("PDF"))
        assertEquals(FormatoCentral.PDF, formatoInicial("qualquer"))
    }

    // Aceite M44: apenas 36 e 60 excluem o cenário de 48 meses; o HTML restaura os valores da seleção.
    @Test fun selecionar36e60ExcluiOCenarioDe48() {
        val f = ficha()
        val lista = cenariosDePreparacao(f, explorados())
        val material = materialDaEscolha(f, lista, escolha36e60())
        assertEquals(listOf("e1", "e3"), material.cenarios.map { it.id })
        assertTrue(material.html.contains("id=\"cenario-e1\""))
        assertTrue(material.html.contains("id=\"cenario-e3\""))
        assertFalse(material.html.contains("cenario-e2"))
        assertTrue(material.html.contains("Restaurar"))
        val prazos = JSONObject(blocoMaterial.find(material.html)!!.groupValues[1]).getJSONArray("cenarios")
            .let { a -> (0 until a.length()).map { a.getJSONObject(it).getJSONObject("valores").getDouble("prazo") } }
        assertEquals(listOf(36.0, 60.0), prazos)
        assertEquals(emptyList<String>(), impedimentosDaCentral(f, escolha36e60(), material))
    }

    @Test fun escolhaImpossivelDizPorqueEBloqueia() {
        val f = ficha()
        val lista = cenariosDePreparacao(f, explorados())
        assertThrows(IllegalArgumentException::class.java) { materialDaEscolha(f, lista, EscolhaCentral(ids = emptySet())) }
        val semControle = EscolhaCentral(alcance = AlcanceHtml.TODOS_AUTORIZADOS, versao = VersaoMaterial.RESUMIDA)
        assertThrows(IllegalArgumentException::class.java) { materialDaEscolha(f, lista, semControle) }
        assertTrue(bloqueiosDaEscolha(f, semControle).contains("Controles só na versão interativa."))
        val semParametro = EscolhaCentral(alcance = AlcanceHtml.PARAMETROS_SELECIONADOS, versao = VersaoMaterial.INTERATIVA)
        assertTrue(bloqueiosDaEscolha(f, semParametro).any { it.contains("parâmetro") })
        assertTrue(bloqueiosDaEscolha(f, EscolhaCentral(ids = emptySet())).contains("Escolha ao menos um cenário."))
    }

    // D7: rascunho nunca chega à central nem gera material.
    @Test fun rascunhoEBloqueadoEmTodaAEtapa() {
        val rascunho = ficha(aprovada = false)
        assertTrue(bloqueiosDaEscolha(rascunho, EscolhaCentral()).contains("Aprove o explicador antes de enviar."))
        assertThrows(IllegalArgumentException::class.java) { cenariosDePreparacao(rascunho) }
    }

    @Test fun arquivoAlteradoDepoisDaPreviaImpedeOEnvio() {
        val f = ficha()
        val material = materialDaEscolha(f, cenariosDePreparacao(f, explorados()), escolha36e60())
        val adulterado = material.html.replace("Padaria Exemplo", "Outro cliente")
        assertTrue(impedimentosDoMaterial(material, f, adulterado).isNotEmpty())
        val outraVersao = f.copy(versao = 3)
        assertTrue(impedimentosDoMaterial(material, outraVersao, material.html).contains("O aprovado mudou. Prepare de novo."))
    }

    // Aceite M49: texto sem campos internos; abrir a folha exige gesto e o texto revisado.
    @Test fun mensagemExigeGestoETextoRevisadoESemCamposInternos() {
        val f = ficha()
        val material = materialDaEscolha(f, cenariosDePreparacao(f, explorados()), escolha36e60())
        val texto = textoDaMensagem(material, TomMensagem.CONSULTIVO, "")
        assertTrue(texto.contains(material.arquivo))
        assertTrue(texto.contains(aviso))
        assertFalse(texto.contains("segredo"))
        assertFalse(texto.contains("comentarioInterno"))

        assertThrows(IllegalArgumentException::class.java) { pedidoDaMensagem(material, texto, gestoExplicito = false) }
        val pedido = pedidoDaMensagem(material, texto, gestoExplicito = true)
        assertEquals(texto, pedido.texto)
        assertEquals(material.arquivo, pedido.arquivo)

        val erro = assertThrows(IllegalArgumentException::class.java) {
            pedirEnvio(vincular(texto, material), material, texto + " editado depois", gestoExplicito = true)
        }
        assertTrue(erro.message!!.contains("Revise"))
        assertThrows(IllegalArgumentException::class.java) { pedidoDaMensagem(material, "  ", gestoExplicito = true) }
    }

    @Test fun personalizadoSemTextoNaoGeraMensagem() {
        val f = ficha()
        val material = materialDaEscolha(f, cenariosDePreparacao(f), EscolhaCentral())
        assertThrows(IllegalArgumentException::class.java) { textoDaMensagem(material, TomMensagem.PERSONALIZADO, " ") }
    }

    // Aceite M49: abrir ou cancelar a folha não cria confirmação de recebimento.
    @Test fun abrirACancelarAFolhaNuncaViraEntrega() {
        val f = ficha()
        val material = materialDaEscolha(f, cenariosDePreparacao(f, explorados()), escolha36e60())
        val registro = registrarPreparacao("r1", 1_700_000_000_000L, material, FormatoCentral.CARDS, mapOf("tom" to "CONSULTIVO"))
        assertEquals(FormatoCentral.CARDS, registro.formato)
        assertEquals(EstadoPreparacao.PREPARADO, registro.estado)
        assertEquals(listOf("e1", "e3"), registro.cenarios.map { it.id })

        val aberta = aoAbrirFolha(registro)
        assertEquals(EstadoPreparacao.FOLHA_ABERTA, aberta.estado)
        assertEquals(EstadoPreparacao.FOLHA_ABERTA, aoAbrirFolha(aberta).estado)
        assertEquals("Folha aberta · entrega não confirmada", rotuloDoEstado(aberta.estado))

        val cancelada = mudarEstado(aberta, EstadoPreparacao.CANCELADO)
        assertThrows(IllegalArgumentException::class.java) { mudarEstado(cancelada, EstadoPreparacao.ENTREGA_DECLARADA) }
        assertThrows(IllegalArgumentException::class.java) { mudarEstado(registro, EstadoPreparacao.ENTREGA_DECLARADA) }
        assertEquals(EstadoPreparacao.ENTREGA_DECLARADA, mudarEstado(aberta, EstadoPreparacao.ENTREGA_DECLARADA).estado)
    }

    @Test fun historicoLocalGuardaFormatoRealEPremissas() {
        val f = ficha()
        val material = materialDaEscolha(f, cenariosDePreparacao(f, explorados()), escolha36e60())
        for (formato in FormatoCentral.entries) {
            val r = registrarPreparacao("r-${formato.name}", 1_700_000_000_000L, material, formato)
            val volta = preparacoesDeJson(preparacoesParaJson(listOf(r))).single()
            assertEquals(formato, volta.formato)
            assertEquals(r, volta)
            assertEquals(VersaoMaterial.INTERATIVA, volta.versaoMaterial)
            assertEquals(AlcanceHtml.TODOS_AUTORIZADOS, volta.alcance)
            assertEquals(36.0, volta.cenarios.first().valores.getValue("prazo"), 0.0)
        }
    }

    @Test fun reproducaoUsaPremissasOriginaisECompararMostraOQueMudou() {
        val f = ficha()
        val material = materialDaEscolha(f, cenariosDePreparacao(f, explorados()), escolha36e60())
        val registro = registrarPreparacao("r1", 1_700_000_000_000L, material, FormatoCentral.PPTX)
        val reproduzido = reproduzirPreparacao(registro, f)
        assertEquals(material.cenarios.map { it.id }, reproduzido.cenarios.map { it.id })
        assertEquals(material.cenarios.map { it.dados }, reproduzido.cenarios.map { it.dados })

        val original = registrarPreparacao("r2", 1_700_000_000_000L, materialDaEscolha(f, cenariosDePreparacao(f), EscolhaCentral()), FormatoCentral.XLSX)
        assertEquals(emptyList<String>(), compararComAtual(original, f))
        val atualizado = f.copy(dados = dados().put("taxa", 20).toString())
        assertTrue(compararComAtual(original, atualizado).any { it.contains("taxa") })
    }

    @Test fun compartilharRolaComPreviaLimitadaERevisarEApresentarSeguemFixas() {
        assertEquals(300.dp, ALTURA_PREVIA_COMPARTILHAMENTO)
        assertTrue(telaCompartilharRolavel("Compartilhar com o cliente", temFicha = true))
        assertFalse(telaCompartilharRolavel("Compartilhar com o cliente", temFicha = false))
        assertFalse(telaCompartilharRolavel("Revisar", temFicha = true))
        assertFalse(telaCompartilharRolavel("Apresentar", temFicha = true))

        assertTrue(telaComLeitorFixo("Revisar", temFicha = true))
        assertTrue(telaComLeitorFixo("Apresentar", temFicha = true))
        assertFalse(telaComLeitorFixo("Compartilhar com o cliente", temFicha = true))
        assertFalse(telaComLeitorFixo("Revisar", temFicha = false))
    }

    @Test fun guardaReentradaBloqueiaDuplicataELiberaNoFinallyAposFalha() {
        val guarda = GuardaReentrada()
        assertTrue(guarda.entrar())
        assertTrue(guarda.ocupada())
        assertFalse(guarda.entrar())

        val falha = runCatching {
            try {
                throw IllegalStateException("falha simulada")
            } finally {
                guarda.liberar()
            }
        }.exceptionOrNull()
        assertNotNull(falha)
        assertFalse(guarda.ocupada())
        assertTrue(guarda.entrar())
        guarda.liberar()
    }
}
