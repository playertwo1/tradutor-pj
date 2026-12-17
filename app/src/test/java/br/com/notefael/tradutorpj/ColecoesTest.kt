package br.com.notefael.tradutorpj

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dados fictícios. Sem Room, rede, arquivo ou login. */
class ColecoesTest {
    private val hoje = LocalDate.of(2026, 12, 12)

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        produto: String = "Consórcio",
        cliente: String = "Oficina Boreal",
        aprovada: Boolean = true,
        versao: Int = 1,
        data: Long = 1_700_000_000_000,
        dados: String = "{}",
    ) = Ficha(id, grupo, produto, cliente, versao, dados, data, 2, 3, aprovada)

    private fun indices(referencia: String) =
        "Banco Central do Brasil (Copom) · SGS 432 Selic · 10.5 % a.a. · referência $referencia · obtido $referencia · confirmado"

    @Test
    fun colecoesSobrevivemAoReinicio() {
        val estado = incluirNaColecao(
            incluirNaColecao(
                criarColecao(criarColecao(EstadoColecoes(), "Visitas", id = "c1"), "Mesa", id = "c2"),
                "c1",
                "g-aurora",
            ),
            "c2",
            "g-aurora",
        )
        val json = gravarColecoes(estado)
        val lido = lerColecoes(json)
        assertEquals(estado, lido)
        assertTrue(json.contains("g-aurora"))
        assertFalse(json.contains("Padaria"))
        assertFalse(json.contains("<"))
        assertEquals(EstadoColecoes(), lerColecoes(null))
        assertEquals(EstadoColecoes(), lerColecoes("{"))
        assertEquals(EstadoColecoes(), lerColecoes(""))
        assertEquals(setOf("g1", "g2"), lerFavoritos(gravarFavoritos(setOf("g2", "g1"))))
    }

    @Test
    fun buscaConsorcioIgnoraAcento() {
        val f = ficha("a", produto = "Consórcio", cliente = "Oficina Boreal")
        val com = filtrarBiblioteca(listOf(f), emptySet(), EstadoColecoes(), FiltroColecao(texto = "consórcio"), hoje)
        val sem = filtrarBiblioteca(listOf(f), emptySet(), EstadoColecoes(), FiltroColecao(texto = "consorcio"), hoje)
        assertEquals(listOf(f.id), com.map { it.ficha.id })
        assertEquals(com.map { it.ficha.id }, sem.map { it.ficha.id })
    }

    @Test
    fun favoritoDoInicioApareceNaBiblioteca() {
        val f = ficha("a", grupo = "g-aurora", cliente = "Padaria Norte")
        val lidos = lerFavoritos(gravarFavoritos(setOf("g-aurora")))
        val cartao = secoesInicio(listOf(cartaoDe(f)), lidos).favoritos.single()
        val item = filtrarBiblioteca(
            listOf(f),
            lidos,
            EstadoColecoes(),
            FiltroColecao(somenteFavoritos = true),
            hoje,
        ).single()
        assertEquals(cartao.grupo, item.ficha.grupo)
        assertTrue(item.favorito)
        assertTrue(item.ficha.aprovada)
        assertEquals(emptyList<String>(), atalhosDeApresentacao(false))
    }

    @Test
    fun itemEmDuasColecoes() {
        val f = ficha("a", grupo = "g-aurora", cliente = "Padaria Norte")
        val estado = incluirNaColecao(
            incluirNaColecao(
                criarColecao(criarColecao(EstadoColecoes(), "Visitas", id = "c1"), "Mesa", id = "c2"),
                "c1",
                f.grupo,
            ),
            "c2",
            f.grupo,
        )
        val naVisita = filtrarBiblioteca(listOf(f), emptySet(), estado, FiltroColecao(colecaoId = "c1"), hoje).single()
        val naMesa = filtrarBiblioteca(listOf(f), emptySet(), estado, FiltroColecao(colecaoId = "c2"), hoje).single()
        assertEquals(f.id, naVisita.ficha.id)
        assertEquals(f.id, naMesa.ficha.id)
        assertEquals(listOf("c1", "c2"), naVisita.colecoes)
        assertEquals(1, filtrarBiblioteca(listOf(f), emptySet(), estado, FiltroColecao(texto = "consorcio"), hoje).size)
    }

    @Test
    fun renomearERemoverNaoApagamNemAlteramAprovacao() {
        val f = ficha("a", grupo = "g-aurora", aprovada = true)
        val html = "<html>congelado ficticio</html>"
        val estado = incluirNaColecao(criarColecao(EstadoColecoes(), "Visitas", id = "c1"), "c1", f.grupo)
        val renomeada = renomearColecao(estado, "c1", "Reuniões")
        assertEquals("Reuniões", renomeada.colecoes.single().nome)
        assertEquals("c1", renomeada.colecoes.single().id)
        assertEquals(setOf(f.grupo), renomeada.colecoes.single().grupos)
        assertTrue(f.aprovada)
        assertEquals("<html>congelado ficticio</html>", html)
        val sem = removerDaColecao(renomeada, "c1", f.grupo)
        assertTrue(sem.colecoes.single().grupos.isEmpty())
        assertEquals(renomeada.colecoes.single().nome, sem.colecoes.single().nome)
        assertTrue(f.aprovada)
        assertEquals(f, ficha("a", grupo = "g-aurora", aprovada = true))
    }

    @Test
    fun acaoDiferenciaAprovadoRascunhoEDesatualizado() {
        val aprovado = ficha("a", dados = JSONObject().put("indices", indices("10/12/2026")).toString(), data = 30)
        val rascunho = ficha("r", aprovada = false, dados = JSONObject().put("indices", indices("10/12/2026")).toString(), data = 20)
        val velho = ficha("v", dados = JSONObject().put("indices", indices("10/01/2025")).toString(), data = 10)
        val semSerie = ficha("s", dados = JSONObject().put("fonteData", "01/01/2020").toString(), data = 5)
        val fonteNova = ficha("n", dados = JSONObject().put("fonteData", "01/12/2026").toString(), data = 4)
        val visualVelho = ficha(
            "w",
            dados = JSONObject().put(
                "visual",
                JSONObject().put("fontes", JSONArray().put(JSONObject().put("data", "01/01/2020"))),
            ).toString(),
            data = 3,
        )
        assertEquals(AcaoContinuidade.ABRIR, acaoDe(situacaoDaFicha(aprovado, hoje)))
        assertEquals("Apresentar", AcaoContinuidade.ABRIR.destino)
        assertEquals(AcaoContinuidade.CONTINUAR, acaoDe(situacaoDaFicha(rascunho, hoje)))
        assertEquals("Revisar", AcaoContinuidade.CONTINUAR.destino)
        assertEquals(emptyList<String>(), atalhosDeApresentacao(rascunho.aprovada))
        assertEquals(AcaoContinuidade.ATUALIZAR, acaoDe(situacaoDaFicha(velho, hoje)))
        assertEquals("Revisar", AcaoContinuidade.ATUALIZAR.destino)
        assertEquals(SituacaoRevisao.DESATUALIZADO, situacaoDaFicha(semSerie, hoje))
        assertEquals(SituacaoRevisao.APROVADO, situacaoDaFicha(fonteNova, hoje))
        assertEquals(SituacaoRevisao.DESATUALIZADO, situacaoDaFicha(visualVelho, hoje))
        val ordem = recentes(listOf(aprovado, rascunho, velho), hoje).map { it.ficha.id to it.acao }
        assertEquals(listOf("a" to AcaoContinuidade.ABRIR, "r" to AcaoContinuidade.CONTINUAR, "v" to AcaoContinuidade.ATUALIZAR), ordem)
    }

    @Test
    fun sugestaoGeralAchaPorNomeOuTrechoERotulaSoProdutoECliente() {
        val f = ficha("p", grupo = "g", cliente = "Oficina Boreal", dados = JSONObject().put("explicacao", "trecho-unico").toString())
        for (busca in listOf("boreal", "trecho-unico")) {
            assertEquals(listOf(SugestaoGeral("g", "${f.produto} · Oficina Boreal")), sugestoesGerais(listOf(f), busca, hoje))
        }
    }

    @Test
    fun filtroSeparaProdutoDataESituacao() {
        val aprovado = ficha("a", produto = "Consórcio", data = 100, dados = JSONObject().put("indices", indices("10/12/2026")).toString())
        val giro = ficha("g", produto = "Capital de giro", data = 200, dados = JSONObject().put("indices", indices("10/12/2026")).toString())
        val rascunho = ficha("r", aprovada = false, data = 300)
        val velho = ficha("v", data = 50, dados = JSONObject().put("indices", indices("10/01/2025")).toString())
        val fichas = listOf(aprovado, giro, rascunho, velho)
        assertEquals(listOf("a"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(produto = "Consórcio", situacao = SituacaoRevisao.APROVADO), hoje).map { it.ficha.id })
        assertEquals(listOf("g"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(desde = 150, ate = 250), hoje).map { it.ficha.id })
        assertEquals(listOf("r"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.RASCUNHO), hoje).map { it.ficha.id })
        assertEquals(listOf("v"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.DESATUALIZADO), hoje).map { it.ficha.id })
        assertEquals(AcaoContinuidade.ATUALIZAR, filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.DESATUALIZADO), hoje).single().acao)
    }

    @Test
    fun limparFiltrosPreservaBuscaEAtualizaContagem() {
        val estado = criarColecao(EstadoColecoes(), "Máquinas", id = "c-maq")
        val ativo = FiltrosBiblioteca(
            produto = "Consórcio",
            desdeTexto = "12/12/2026",
            somenteFavoritos = true,
            colecaoId = "c-maq",
        )
        assertEquals(4, ativo.ativosCount(estado))
        assertEquals(3, ativo.ativosCount(EstadoColecoes()))

        val limpo = ativo.limpar()
        assertEquals(0, limpo.ativosCount(estado))
        val filtro = limpo.paraFiltroColecao(busca = "aurora", situacao = AbaBiblioteca.APROVADOS.situacao, colecoes = estado)
        assertEquals("aurora", filtro.texto)
        assertEquals(null, filtro.produto)
        assertEquals(null, filtro.desde)
        assertEquals(false, filtro.somenteFavoritos)
        assertEquals(null, filtro.colecaoId)
        assertEquals(SituacaoRevisao.APROVADO, filtro.situacao)
    }

    @Test
    fun abasBibliotecaMapeiamSituacoesEDataDoDatePickerConverteSemDesvio() {
        assertEquals(SituacaoRevisao.APROVADO, AbaBiblioteca.porRotulo("Aprovados").situacao)
        assertEquals(SituacaoRevisao.RASCUNHO, AbaBiblioteca.porRotulo("Rascunhos").situacao)
        assertEquals(SituacaoRevisao.DESATUALIZADO, AbaBiblioteca.porRotulo("Rever").situacao)

        val utc = millisUtcDoTexto("15/12/2026")!!
        val formatada = formatarDataFiltroUtc(utc)
        assertEquals("15/12/2026", formatada)
        assertTrue(millisDoDia(formatada) != null)
        assertEquals(null, millisUtcDoTexto("invalida"))
    }
}
