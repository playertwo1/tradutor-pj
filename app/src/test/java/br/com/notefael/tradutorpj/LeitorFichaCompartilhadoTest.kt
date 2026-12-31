package br.com.notefael.tradutorpj

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeitorFichaCompartilhadoTest {
    private val dadosBase =
        """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Exemplo","risco":"Sem garantia","fonte":"Teste","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""

    private fun fichaFicticia(aprovada: Boolean = false) = Ficha(
        id = "f-1",
        grupo = "g-1",
        produto = "Consórcio",
        cliente = "Alfa Ltda",
        versao = 1,
        dados = dadosBase,
        aprovada = aprovada
    )

    @Test
    fun criarAcoesHistoricoRevisoesComparaOrdenadoReabreERestaura() = runBlocking {
        val repo = RepositorioMemoria()
        val r1 = registrarRevisao(repo, "g-1", "rev-1", dadosBase)
        val r2 = registrarRevisao(repo, "g-1", "rev-2", dadosBase.replace(""""taxa":16""", """"taxa":18"""))
        var escolhas = emptyList<String>()
        var diferencas: List<ValorAlterado>? = null
        var abertaId: String? = null
        var abertaTela: String? = null
        var restaurada: Pair<String, String>? = null
        val f = fichaFicticia(aprovada = true)

        val acoes = criarAcoesHistoricoRevisoes(
            f = f,
            revisoes = repo,
            scope = this,
            lerEscolhas = { escolhas },
            definirEscolhas = { escolhas = it },
            definirDiferencas = { diferencas = it },
            aoAbrirRevisao = { id, tela ->
                abertaId = id
                abertaTela = tela
            },
            aoRestaurarRevisao = { ficha, id ->
                restaurada = ficha.id to id
            },
            dispatcherIo = Dispatchers.Unconfined
        )

        // Escolher em ordem inversa (r2, depois r1) deve comparar da menor revisão para a maior.
        acoes.aoEscolher(r2.id)
        assertEquals(listOf(r2.id), escolhas)
        assertNull(diferencas)

        acoes.aoEscolher(r1.id)
        yield()
        assertEquals(listOf(r2.id, r1.id), escolhas)
        assertEquals(listOf(ValorAlterado("taxa", "16", "18")), diferencas)

        // Desmarcar limpa as diferenças.
        acoes.aoEscolher(r1.id)
        assertEquals(listOf(r2.id), escolhas)
        assertNull(diferencas)

        acoes.aoReabrir(r1.id)
        assertEquals(r1.id, abertaId)
        assertEquals(telaDeAcesso(OrigemAcesso.HISTORICO, f.aprovada, "Apresentar"), abertaTela)

        acoes.aoRestaurar(r1.id)
        assertEquals(f.id to r1.id, restaurada)
    }

    @Test
    fun criarAcoesHistoricoRevisoesRascunhoReabreEmRevisar() = runBlocking {
        val repo = RepositorioMemoria()
        var abertaTela: String? = null
        val f = fichaFicticia(aprovada = false)

        val acoes = criarAcoesHistoricoRevisoes(
            f = f,
            revisoes = repo,
            scope = this,
            lerEscolhas = { emptyList() },
            definirEscolhas = {},
            definirDiferencas = {},
            aoAbrirRevisao = { _, tela -> abertaTela = tela },
            aoRestaurarRevisao = { _, _ -> },
            dispatcherIo = Dispatchers.Unconfined
        )

        acoes.aoReabrir("rev-1")
        assertEquals("Revisar", abertaTela)
    }

    @Test
    fun transitarComCapturaBloqueiaRascunhoEAvisaSemLeitor() {
        var destinoNavegado: String? = null
        var aviso: String? = null

        transitarComCaptura(
            f = fichaFicticia(aprovada = false),
            destino = "Apresentar",
            web = null,
            aoNavegar = { destinoNavegado = it },
            aoSalvarRascunho = {},
            aoAvisar = { aviso = it }
        )
        assertEquals("Revisar", destinoNavegado)
        assertNull(aviso)

        destinoNavegado = null
        transitarComCaptura(
            f = fichaFicticia(aprovada = true),
            destino = "Apresentar",
            web = null,
            aoNavegar = { destinoNavegado = it },
            aoSalvarRascunho = {},
            aoAvisar = { aviso = it }
        )
        assertNull(destinoNavegado)
        assertEquals("Aguarde o carregamento do explicador.", aviso)
        assertTrue(podeExportarOuApresentar(true, "Apresentar"))
    }
}
