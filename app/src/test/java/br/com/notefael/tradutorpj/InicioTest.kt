package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dados fictícios. Sem Room, rede ou login. */
class InicioTest {
    private fun cartao(id: String, grupo: String, produto: String, cliente: String, versao: Int, data: Long, aprovada: Boolean) =
        CartaoInicio(id, grupo, produto, cliente, versao, data, aprovada, false)

    @Test
    fun sessaoVencidaAbreInicioSemForcarLogin() {
        assertNotEquals(TELA_INICIO, TELA_BOAS_VINDAS)
        assertEquals(TELA_INICIO, destinoInicial(Estado.Expirada, acervoVazio = true))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Expirada, acervoVazio = false))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Ativa(9L), acervoVazio = true))
        assertEquals(TELA_BOAS_VINDAS, destinoInicial(Estado.Ausente, acervoVazio = true))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Ausente, acervoVazio = false))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Recusada, acervoVazio = false))
        assertFalse(loginRealLiberado())
    }

    @Test
    fun modoPreferidoIncluiAutomatico() {
        assertEquals(listOf("Rápido", "Conversacional", "Detalhado"), MODOS_PEDIDO)
        assertFalse(SELECAO_AUTOMATICA in MODOS_PEDIDO)
        assertEquals(SELECAO_AUTOMATICA, modoPersistido(null))
        assertEquals(SELECAO_AUTOMATICA, modoPersistido("Automático"))
        assertEquals("Detalhado", modoPersistido("Detalhado"))
        assertEquals(SELECAO_AUTOMATICA, modoPersistido("outro"))
    }

    @Test
    fun secoesSeparamRascunhoFavoritoEAprovado() {
        val rascunho = cartao("r1", "g-padaria", "Consórcio", "Padaria Norte", 2, 2_000, false)
        val aprovado = cartao("a1", "g-padaria", "Consórcio", "Padaria Norte", 1, 1_000, true)
        val outro = cartao("b1", "g-beta", "Capital de giro", "Beta Ltda", 1, 3_000, true)
        val secoes = secoesInicio(listOf(aprovado, rascunho, outro), setOf("g-padaria"))

        assertEquals(listOf("r1"), secoes.rascunhos.map { it.id })
        assertEquals("Rascunho · Revisar", if (secoes.rascunhos.single().aprovada) "Aprovado · offline" else "Rascunho · Revisar")
        assertEquals(listOf("b1", "a1"), secoes.aprovados.map { it.id })
        assertEquals("r1", secoes.favoritos.single().id)
        assertEquals("Padaria Norte", secoes.favoritos.single().cliente)
        assertEquals("Beta Ltda", secoes.aprovados.single { it.id == "b1" }.cliente)
        assertFalse(secoes.favoritos.single().aprovada)
    }

    @Test
    fun rascunhoFavoritoNaoTemAtalhoDeApresentacao() {
        val rascunho = cartao("r1", "g-padaria", "Consórcio", "Padaria Norte", 1, 2_000, false)
        val favorito = secoesInicio(listOf(rascunho), setOf("g-padaria")).favoritos.single()
        assertTrue(favorito.favorito)
        assertEquals(emptyList<String>(), atalhosDeApresentacao(favorito.aprovada))
        assertEquals("Revisar", destinoDoCartao(false, "Apresentar"))
        assertEquals("Revisar", destinoDoCartao(false, "Compartilhar"))
        assertEquals(listOf("Apresentar", "Compartilhar"), atalhosDeApresentacao(true))
        assertEquals("Apresentar", destinoDoCartao(true, "Apresentar"))
        assertEquals("Compartilhar com o cliente", destinoDoCartao(true, "Compartilhar"))
    }

    @Test
    fun primeiraAberturaNaoMostraSecoes() {
        val secoes = secoesInicio(emptyList(), emptySet())
        assertFalse(secoes.temAlguma)
        assertTrue(secoes.rascunhos.isEmpty())
        assertTrue(secoes.favoritos.isEmpty())
        assertTrue(secoes.aprovados.isEmpty())
    }

    @Test
    fun retomadaReabreMesmaFichaERevisao() {
        val salva = Retomada("Revisar", "ficha-1", "rev-2", "padaria", TELA_BIBLIOTECA)
        assertEquals(salva, retomar(salva, mapOf("ficha-1" to false)))
    }

    @Test
    fun retomadaDeFichaAusenteNaoCriaOutra() {
        val salva = Retomada("Revisar", "sumiu", "rev-2", "padaria", TELA_INICIO)
        val out = retomar(salva, emptyMap())
        assertEquals(TELA_INICIO, out.tela)
        assertEquals("", out.fichaId)
        assertEquals("", out.revisaoId)
        assertEquals("padaria", out.busca)
    }

    @Test
    fun apresentacaoDeRascunhoCaiNaMesmaRevisao() {
        val salva = Retomada("Apresentar", "ficha-1", "rev-2", "padaria", TELA_INICIO)
        val out = retomar(salva, mapOf("ficha-1" to false))
        assertEquals("Revisar", out.tela)
        assertEquals("ficha-1", out.fichaId)
        assertEquals("rev-2", out.revisaoId)
    }

    @Test
    fun sairNaoCriaCopia() {
        assertFalse(criaCopiaAoReceberSnapshot(saindo = true, aprovada = true, conteudoMudou = true))
        assertTrue(criaCopiaAoReceberSnapshot(saindo = false, aprovada = true, conteudoMudou = true))
        assertFalse(criaCopiaAoReceberSnapshot(saindo = false, aprovada = false, conteudoMudou = true))
        assertFalse(criaCopiaAoReceberSnapshot(saindo = false, aprovada = true, conteudoMudou = false))
        assertTrue(ignorarSnapshotDaFicha(saindo = true, tela = "Revisar"))
        assertTrue(ignorarSnapshotDaFicha(saindo = false, tela = TELA_INICIO))
        assertTrue(ignorarSnapshotDaFicha(saindo = false, tela = TELA_BIBLIOTECA))
        assertFalse(ignorarSnapshotDaFicha(saindo = false, tela = "Revisar"))
        assertFalse(ignorarSnapshotDaFicha(saindo = false, tela = "Apresentar"))
    }

    @Test
    fun voltarDeFavoritoPreservaBuscaENaoCopia() {
        val aberto = Retomada("Revisar", "fav-1", "rev-3", "Padaria", TELA_BIBLIOTECA)
        val volta = voltarSemCopia(aberto, retomarErro = false, temAjuste = false)
        assertEquals("fav-1", volta.fichaId)
        assertEquals("Padaria", volta.busca)
        assertEquals(TELA_BIBLIOTECA, volta.tela)
        assertEquals("", volta.revisaoId)
        assertEquals(TELA_INICIO, voltarSemCopia(
            Retomada("Confira antes de gerar", "", "", "Padaria", TELA_INICIO),
            retomarErro = false,
            temAjuste = false,
        ).tela)
        assertEquals("Revisar", voltarSemCopia(
            Retomada("Apresentar", "fav-1", "rev-3", "Padaria", TELA_BIBLIOTECA),
            retomarErro = false,
            temAjuste = false,
        ).tela)
    }

    @Test
    fun favoritosRoundtrip() {
        assertEquals(setOf("g1", "g2"), lerFavoritos(gravarFavoritos(setOf("g2", "g1"))))
        assertEquals(emptySet<String>(), lerFavoritos(null))
        assertEquals(emptySet<String>(), lerFavoritos("  \n"))
    }

    @Test
    fun ocultaRascunhoDeVersaoMenorOuIgualAAprovadaMesmoComDataMaisRecente() {
        val rascunhoMenor = cartao("r1", "g-menor", "Consórcio", "Padaria Norte", 1, 9_000, false)
        val aprovadoMaior = cartao("a2", "g-menor", "Consórcio", "Padaria Norte", 2, 1_000, true)

        val rascunhoIgual = cartao("r2", "g-igual", "Capital de giro", "Beta Ltda", 2, 9_000, false)
        val aprovadoIgual = cartao("a2b", "g-igual", "Capital de giro", "Beta Ltda", 2, 1_000, true)

        val secoes = secoesInicio(
            listOf(rascunhoMenor, aprovadoMaior, rascunhoIgual, aprovadoIgual),
            setOf("g-menor", "g-igual"),
        )

        assertTrue(secoes.rascunhos.isEmpty())
        assertEquals(listOf("a2", "a2b"), secoes.aprovados.map { it.id })
        assertEquals(listOf("a2", "a2b"), secoes.favoritos.map { it.id })
        assertTrue(secoes.favoritos.all { it.aprovada && it.favorito })
    }

    @Test
    fun preservaRascunhoMaisNovoEGrupoSemAprovacao() {
        val aprovado = cartao("a1", "g-novo", "Consórcio", "Padaria Norte", 1, 5_000, true)
        val rascunhoNovo = cartao("r2", "g-novo", "Consórcio", "Padaria Norte", 2, 2_000, false)
        val rascunhoSemAprovacao = cartao("r-solo", "g-solo", "Capital de giro", "Solo SA", 1, 3_000, false)

        val secoes = secoesInicio(
            listOf(aprovado, rascunhoNovo, rascunhoSemAprovacao),
            setOf("g-solo"),
        )

        assertEquals(listOf("r-solo", "r2"), secoes.rascunhos.map { it.id })
        assertEquals(listOf("a1"), secoes.aprovados.map { it.id })
        assertEquals(listOf("r-solo"), secoes.favoritos.map { it.id })
    }

    @Test
    fun voltarDeColecoesRetornaParaOrigemEPreservaBusca() {
        val daBiblioteca = Retomada(TELA_COLECOES, "f-1", "rev-1", "solar", TELA_BIBLIOTECA)
        val voltaBib = voltarSemCopia(daBiblioteca, retomarErro = false, temAjuste = false)
        assertEquals(TELA_BIBLIOTECA, voltaBib.tela)
        assertEquals("solar", voltaBib.busca)
        assertEquals("", voltaBib.revisaoId)

        val dosAjustes = Retomada(TELA_COLECOES, "", "", "cnc", TELA_AJUSTES)
        val voltaAjustes = voltarSemCopia(dosAjustes, retomarErro = false, temAjuste = false)
        assertEquals(TELA_AJUSTES, voltaAjustes.tela)
        assertEquals("cnc", voltaAjustes.busca)

        val origemDesconhecida = Retomada(TELA_COLECOES, "", "", "giro", "Outra")
        val voltaPadrao = voltarSemCopia(origemDesconhecida, retomarErro = false, temAjuste = false)
        assertEquals(TELA_BIBLIOTECA, voltaPadrao.tela)
        assertEquals("giro", voltaPadrao.busca)
    }
}
