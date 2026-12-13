package br.com.notefael.tradutorpj

import android.app.Application
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PortabilidadeTest {
    private var bib: Biblioteca? = null

    @After fun fechar() { bib?.db?.close() }

    // O Room recusa acesso na thread principal.
    private fun <T> noFundo(acao: (Biblioteca) -> T): T {
        val b = bib ?: Biblioteca(RuntimeEnvironment.getApplication()).also { bib = it }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try { return executor.submit(java.util.concurrent.Callable { acao(b) }).get() } finally { executor.shutdown() }
    }

    private fun dados(explicacao: String = "Plano de estudo") = JSONObject()
        .put("explicacao", explicacao).put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
        .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString()

    private fun ficha(id: String, grupo: String = "g-$id", versao: Int = 1, aprovada: Boolean = true,
                      cliente: String = "Padaria Aurora Ltda", d: String = dados("Plano $id")) =
        Ficha(id, grupo, "Consórcio", cliente, versao, d, 1_700_000_000_000, 2, 3, aprovada)

    private val origem = AcervoLocal(
        fichas = listOf(
            ficha("a1", "ga", 1), ficha("a2", "ga", 2), ficha("b", "gb"),
            ficha("segredo", "gr", cliente = "Oficina Restrita"), ficha("rascunho", aprovada = false),
            ficha("temp", "gt", cliente = "Loja Temporária"),
        ),
        colecoes = EstadoColecoes(listOf(
            Colecao("c1", "Comércio", setOf("ga", "gr")),
            Colecao("c2", "Sigilosos", setOf("gr"), restrita = true),
        )),
        favoritos = setOf("ga", "gr", "gt"),
    )

    private fun pacote() = exportarPortavel(origem, gruposTemporarios = setOf("gt"))

    /** Perfil descartável em memória. [falhaNaGravacao] simula o disco cheio na n-ésima escrita. */
    private class Perfil(var estado: AcervoLocal = AcervoLocal(), val falhaNaGravacao: Int = 0) : DestinoRestauracao {
        var escritas = 0
        val apagados = mutableListOf<String>()
        override fun ler() = estado
        override fun <T> transacao(acao: () -> T): T {
            val antes = estado
            try { return acao() } catch (e: Exception) { estado = antes; throw e }
        }
        private fun escrever() { if (++escritas == falhaNaGravacao) throw java.io.IOException("No space left on device") }
        override fun gravar(ficha: Ficha) {
            escrever(); estado = estado.copy(fichas = estado.fichas.filter { it.id != ficha.id } + ficha)
        }
        override fun definir(preferencia: Preferencia) {
            escrever()
            estado = if (preferencia.chave == CHAVE_COLECOES) estado.copy(colecoes = lerColecoes(preferencia.valor))
                else estado.copy(favoritos = lerFavoritos(preferencia.valor))
        }
        override fun excluirAprovacao(grupo: String) = Unit
        override fun apagarCongelado(ficha: Ficha) { apagados += ficha.id }
    }

    @Test fun medeCategoriasETratarTemporarioUnicoComoNaoRecriavel() {
        val listagem = ListagemArquivos { listOf(
            ArquivoListado("files/a1.html", 10), ArquivoListado("files/a2.html", 20),
            ArquivoListado("files/b.html.parte", 30), ArquivoListado("files/a2.html.parte", 1),
            ArquivoListado("files/anexos/x/y", 40), ArquivoListado("files/foto.png", 50),
            ArquivoListado("databases/biblioteca.db", 60), ArquivoListado("databases/biblioteca.db-wal", 2),
            ArquivoListado("databases/biblioteca.db-shm", 3), ArquivoListado("cache/envios/u/e.html", 70),
        ) }
        val medicao = medirEspaco(listagem, origem.fichas)
        val bytes = medicao.usos.associate { it.categoria to it.bytes }
        assertEquals(10L, bytes[CategoriaEspaco.VERSOES])
        assertEquals(50L, bytes[CategoriaEspaco.HTML_CONGELADO]) // a2 e o único HTML de b
        assertEquals(40L, bytes[CategoriaEspaco.DOCUMENTOS])
        assertEquals(50L, bytes[CategoriaEspaco.MIDIA])
        assertEquals(62L, bytes[CategoriaEspaco.REGISTROS])
        assertEquals(3L, bytes[CategoriaEspaco.INDICE])
        assertEquals(71L, bytes[CategoriaEspaco.TEMPORARIOS])
        assertEquals(286L, medicao.total)
        assertEquals(74L, medicao.recriavel)
    }

    @Test fun exportaSoOAutorizadoComInventarioEIntegridade() {
        val p = pacote()
        assertEquals(3, p.fichas)
        assertEquals(1, p.restritas)
        assertEquals(0, p.recusadas)
        for (fora in listOf("Oficina Restrita", "Sigilosos", "segredo", "rascunho", "Loja Temporária", "\"gr\""))
            assertFalse(fora, p.texto.contains(fora))
        val inventario = JSONObject(p.texto).getJSONArray("inventario")
        assertEquals(5, inventario.length())
        for (i in 0 until inventario.length()) assertEquals(64, inventario.getJSONObject(i).getString("sha256").length)
        assertThrows(IllegalArgumentException::class.java) { exportarPortavel(AcervoLocal()) }
    }

    @Test fun recusaPacoteAdulteradoIncompletoOuSemItem() {
        val texto = pacote().texto
        assertThrows(IllegalArgumentException::class.java) { previaRestauracao(texto.replace("Plano a1", "Plano xx"), emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { previaRestauracao(texto.dropLast(40), emptyList()) }
        val semItem = JSONObject(texto).also { it.getJSONArray("inventario").remove(0) }.toString()
        assertThrows(IllegalArgumentException::class.java) { previaRestauracao(semItem, emptyList()) }
    }

    @Test fun restauraEmPerfilVazioComVinculosFavoritosEVersoes() {
        val perfil = Perfil()
        val previa = previaRestauracao(pacote().texto, emptyList())
        assertEquals(ResultadoRestauracao.NaoConfirmada, restaurarPortavel(previa, perfil, confirmado = false))
        assertEquals(AcervoLocal(), perfil.estado)

        assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Restaurada)
        val s = perfil.estado
        assertEquals(setOf("a1" to 1, "a2" to 2, "b" to 1), s.fichas.map { it.id to it.versao }.toSet())
        assertTrue(s.fichas.none { it.aprovada })
        assertEquals(listOf(Colecao("c1", "Comércio", setOf("ga"))), s.colecoes.colecoes)
        assertEquals(setOf("ga"), s.favoritos)
        assertTrue(gruposRestritos(s.colecoes).isEmpty())
    }

    @Test fun conflitoSoSubstituiComConfirmacaoEPreservaRestricaoLocal() {
        val local = ficha("b", "gb", d = dados("Texto local"))
        val inicial = AcervoLocal(listOf(local), EstadoColecoes(listOf(Colecao("x", "comércio", setOf("gb"), restrita = true))))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        assertEquals(listOf("b"), previa.acervo.conflitos.map { it.local.id })

        val mantem = Perfil(inicial)
        restaurarPortavel(previa, mantem, confirmado = true)
        assertEquals(local, mantem.estado.fichas.single { it.id == "b" })
        assertTrue(mantem.apagados.isEmpty())
        assertEquals(listOf(Colecao("x", "comércio", setOf("gb", "ga"), restrita = true)), mantem.estado.colecoes.colecoes)

        val troca = Perfil(inicial)
        restaurarPortavel(previa, troca, confirmado = true, substituirConflitos = true)
        assertFalse(troca.estado.fichas.single { it.id == "b" }.aprovada)
        assertEquals(listOf("b"), troca.apagados)
    }

    @Test fun espacoEsgotadoEmQualquerGravacaoMantemOAcervoAnterior() {
        val inicial = AcervoLocal(listOf(ficha("b", "gb", d = dados("Texto local"))), favoritos = setOf("gb"))
        val previa = previaRestauracao(pacote().texto, inicial.fichas)
        // a1, a2, substituta de b, coleções e favoritos.
        for (n in 1..5) {
            val perfil = Perfil(inicial, falhaNaGravacao = n)
            val r = restaurarPortavel(previa, perfil, confirmado = true, substituirConflitos = true)
            assertTrue("gravação $n", r is ResultadoRestauracao.Falhou)
            assertEquals(inicial, perfil.estado)
            assertTrue(perfil.apagados.isEmpty())
        }
    }

    @Test fun recusaQuandoOAcervoMudouDepoisDaPrevia() {
        val previa = previaRestauracao(pacote().texto, emptyList())
        val inicial = AcervoLocal(listOf(ficha("b", "gb", d = dados("Criado depois"))))
        val perfil = Perfil(inicial)
        assertTrue(restaurarPortavel(previa, perfil, confirmado = true) is ResultadoRestauracao.Falhou)
        assertEquals(inicial, perfil.estado)
    }

    @Test fun roomDesfazTudoQuandoAGravacaoFalhaNoMeioEDepoisRestaura() {
        val local = ficha("b", "gb", d = dados("Texto local"))
        noFundo { b ->
            b.salvar(local)
            val previa = previaRestauracao(pacote().texto, b.dao.todas())
            val sql = b.db.openHelper.writableDatabase
            sql.execSQL("CREATE TRIGGER cheio BEFORE INSERT ON Preferencia BEGIN SELECT RAISE(ABORT, 'disk full'); END")
            val falha = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true, substituirConflitos = true)
            assertTrue(falha is ResultadoRestauracao.Falhou)
            assertEquals(listOf(local), b.dao.todas())
            assertTrue(b.arquivo(local).isFile)

            sql.execSQL("DROP TRIGGER cheio")
            val ok = restaurarPortavel(previa, b.destinoDeRestauracao(), confirmado = true)
            assertTrue(ok is ResultadoRestauracao.Restaurada)
            val s = b.acervoLocal()
            assertEquals(setOf("a1", "a2", "b"), s.fichas.map { it.id }.toSet())
            assertEquals(setOf("ga"), s.favoritos)
            assertEquals(setOf("ga"), s.colecoes.colecoes.single().grupos)
        }
    }
}
