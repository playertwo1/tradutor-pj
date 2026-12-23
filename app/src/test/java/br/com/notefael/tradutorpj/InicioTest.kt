package br.com.notefael.tradutorpj

import android.app.Application
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dados fictícios. Sem Room, rede ou login. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InicioTest {
    private fun cartao(id: String, grupo: String, produto: String, cliente: String, versao: Int, data: Long, aprovada: Boolean) = CartaoInicio(id, grupo, produto, cliente, versao, data, aprovada, false)

    @Test
    fun sessaoVencidaAbreInicioSemForcarLogin() {
        assertNotEquals(TELA_INICIO, TELA_BOAS_VINDAS)
        assertEquals(TELA_INICIO, destinoInicial(Estado.Expirada, acervoVazio = true))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Expirada, acervoVazio = false))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Ativa(9L), acervoVazio = true))
        assertEquals(TELA_BOAS_VINDAS, destinoInicial(Estado.Ausente, acervoVazio = true))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Ausente, acervoVazio = false))
        assertEquals(TELA_INICIO, destinoInicial(Estado.Recusada, acervoVazio = false))
    }

    @Test
    fun loginRealSoNoPacoteDeUsoReal() {
        assertTrue(loginRealLiberado("br.com.notefael.tradutorpj"))
        assertFalse(loginRealLiberado("br.com.notefael.tradutorpj.qa"))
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
        assertEquals(
            TELA_INICIO,
            voltarSemCopia(
                Retomada("Confira antes de gerar", "", "", "Padaria", TELA_INICIO),
                retomarErro = false,
                temAjuste = false
            ).tela
        )
        assertEquals(
            "Revisar",
            voltarSemCopia(
                Retomada("Apresentar", "fav-1", "rev-3", "Padaria", TELA_BIBLIOTECA),
                retomarErro = false,
                temAjuste = false
            ).tela
        )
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
            setOf("g-menor", "g-igual")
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
            setOf("g-solo")
        )

        assertEquals(listOf("r-solo", "r2"), secoes.rascunhos.map { it.id })
        assertEquals(listOf("a1"), secoes.aprovados.map { it.id })
        assertEquals(listOf("r-solo"), secoes.favoritos.map { it.id })
    }

    private fun fichaFicticia(indice: Int): Ficha {
        val grupo = "g-${indice / 2}"
        val aprovada = indice % 2 == 0
        val versao = if (aprovada) 1 else 2
        return Ficha(
            id = "f-$indice",
            grupo = grupo,
            produto = if (indice % 3 == 0) "Consórcio" else "Capital de giro",
            cliente = "Empresa Exemplo $indice",
            versao = versao,
            dados = "{}",
            data = 1_700_000_000_000L + indice * 1_000L,
            aprovada = aprovada
        )
    }

    private class ApplierVazio : AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private fun rodarComposicao(
        conteudo: @Composable () -> Unit,
        acoes: suspend (avancarQuadro: suspend () -> Unit) -> Unit
    ) = runBlocking {
        val relogio = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + relogio)
        val tarefa = launch(relogio, start = CoroutineStart.UNDISPATCHED) {
            recomposer.runRecomposeAndApplyChanges()
        }
        val composicao = Composition(ApplierVazio(), recomposer)
        var tempoNanos = 0L
        suspend fun avancarQuadro() {
            Snapshot.sendApplyNotifications()
            yield()
            tempoNanos += 16_000_000L
            relogio.sendFrame(tempoNanos)
            yield()
        }
        try {
            composicao.setContent(conteudo)
            avancarQuadro()
            acoes(::avancarQuadro)
        } finally {
            composicao.dispose()
            recomposer.cancel()
            tarefa.join()
        }
    }

    @Composable
    private fun EspiaoListaInicio(
        secoes: SecoesInicio,
        corRascunho: Color,
        aoAbrir: (CartaoInicio) -> Unit,
        aoAtalho: (CartaoInicio, String) -> Unit,
        aoFavorito: (CartaoInicio) -> Unit,
        aoCompor: () -> Unit
    ) {
        // Consome os parâmetros estáveis como ListaInicio faz para validar skippability de SecoesInicio.
        if (secoes.temAlguma && corRascunho != Color.Unspecified) {
            aoAbrir.hashCode()
            aoAtalho.hashCode()
            aoFavorito.hashCode()
        }
        aoCompor()
    }

    @Test
    fun secoesMemoizadasNaoRecalculamAoDigitarEAtualizamComAcervoOuFavoritos() {
        var pedido by mutableStateOf("")
        var lista by mutableStateOf(listOf(fichaFicticia(0), fichaFicticia(1), fichaFicticia(2)))
        var favoritos by mutableStateOf(setOf("g-0"))
        var recomposicoesTela = 0
        var derivacoes = 0
        var recomposicoesLista = 0
        var ultimasSecoes: SecoesInicio? = null

        rodarComposicao(
            conteudo = {
                recomposicoesTela++
                val textoAtual = pedido
                assertTrue(textoAtual.length >= 0)
                val secoes = lembrarSecoesInicio(lista, favoritos) { fichas, favs ->
                    derivacoes++
                    secoesInicio(fichas.map { cartaoDe(it) }, favs)
                }
                val fichasPorId = remember(lista) { lista.associateBy { it.id } }
                val aoAbrir = remember(fichasPorId) {
                    { item: CartaoInicio ->
                        fichasPorId[item.id]
                        Unit
                    }
                }
                val aoAtalho = remember(fichasPorId) {
                    { item: CartaoInicio, _: String ->
                        fichasPorId[item.id]
                        Unit
                    }
                }
                val aoFavorito = remember { { _: CartaoInicio -> Unit } }
                val contarLista = remember {
                    {
                        recomposicoesLista++
                        Unit
                    }
                }
                ultimasSecoes = secoes
                EspiaoListaInicio(secoes, Color.Red, aoAbrir, aoAtalho, aoFavorito, contarLista)
            }
        ) { avancarQuadro ->
            assertEquals(1, recomposicoesTela)
            assertEquals(1, derivacoes)
            assertEquals(1, recomposicoesLista)

            repeat(50) { i ->
                pedido = "pedido ${i + 1}"
                avancarQuadro()
            }
            assertEquals(51, recomposicoesTela)
            assertEquals(1, derivacoes)
            assertEquals(1, recomposicoesLista)

            favoritos = setOf("g-0", "g-1")
            avancarQuadro()
            assertEquals(2, derivacoes)
            assertEquals(2, recomposicoesLista)
            assertEquals(setOf("g-0", "g-1"), ultimasSecoes!!.favoritos.map { it.grupo }.toSet())

            lista = lista + fichaFicticia(4)
            avancarQuadro()
            assertEquals(3, derivacoes)
            assertEquals(3, recomposicoesLista)
            assertTrue(ultimasSecoes!!.aprovados.any { it.id == "f-4" })
        }
    }

    @Test
    fun benchmark50TeclasEm500FichasReduzDerivacoesDe50Para1() {
        val fichas = List(500) { fichaFicticia(it) }
        val favoritosIniciais = (0 until 50).map { "g-$it" }.toSet()

        // Aquecimento leve do JIT antes da medição.
        secoesInicio(fichas.map { cartaoDe(it) }, favoritosIniciais)

        var pedidoAntes by mutableStateOf("")
        var derivacoesAntes = 0
        var secoesAntes: SecoesInicio? = null
        val inicioAntes = System.nanoTime()
        rodarComposicao(
            conteudo = {
                if (pedidoAntes.isNotEmpty()) {
                    derivacoesAntes++
                    secoesAntes = secoesInicio(fichas.map { cartaoDe(it) }, favoritosIniciais)
                }
            }
        ) { avancarQuadro ->
            repeat(50) { i ->
                pedidoAntes = "a".repeat(i + 1)
                avancarQuadro()
            }
        }
        val duracaoAntesMs = (System.nanoTime() - inicioAntes) / 1_000_000.0

        var pedidoDepois by mutableStateOf("")
        var derivacoesDepois = 0
        var secoesDepois: SecoesInicio? = null
        val inicioDepois = System.nanoTime()
        rodarComposicao(
            conteudo = {
                if (pedidoDepois.isNotEmpty()) {
                    secoesDepois = lembrarSecoesInicio(fichas, favoritosIniciais) { listaAtual, favsAtuais ->
                        derivacoesDepois++
                        secoesInicio(listaAtual.map { cartaoDe(it) }, favsAtuais)
                    }
                }
            }
        ) { avancarQuadro ->
            repeat(50) { i ->
                pedidoDepois = "a".repeat(i + 1)
                avancarQuadro()
            }
        }
        val duracaoDepoisMs = (System.nanoTime() - inicioDepois) / 1_000_000.0

        assertEquals(50, derivacoesAntes)
        assertEquals(1, derivacoesDepois)
        assertEquals(secoesAntes, secoesDepois)
        println(
            "BENCHMARK_INICIO: antes=%d derivacoes (%.2f ms) | depois=%d derivacao (%.2f ms)"
                .format(derivacoesAntes, duracaoAntesMs, derivacoesDepois, duracaoDepoisMs)
        )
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
