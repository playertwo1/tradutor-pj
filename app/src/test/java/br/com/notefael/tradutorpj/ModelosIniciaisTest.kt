package br.com.notefael.tradutorpj

import android.app.Application
import androidx.room.Room
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ModelosIniciaisTest {

    private fun bibliotecaEmMemoria(): Biblioteca {
        val ctx = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(ctx, Banco::class.java).allowMainThreadQueries().build()
        return Biblioteca(ctx, db)
    }

    @Test
    fun catalogoCobreOsQuatroProdutosEPassaValidacaoEConferencia() {
        assertEquals(produtos, MODELOS_INICIAIS.map { it.produto })
        assertEquals(4, MODELOS_INICIAIS.map { it.id }.toSet().size)
        assertEquals(4, MODELOS_INICIAIS.map { it.grupo }.toSet().size)

        for (modelo in MODELOS_INICIAIS) {
            assertTrue(modelo.produto, ehModeloInicial(modelo))
            assertTrue(modelo.produto, modelo.aprovada)
            assertEquals(ROTULO_DADOS_ILUSTRATIVOS, modelo.cliente)
            assertEquals(promptVersao, modelo.prompt)
            assertEquals(modeloVersao, modelo.modelo)

            val json = JSONObject(modelo.dados)
            validar(json)
            assertEquals(aviso, json.getString("aviso"))
            assertTrue(modelo.produto, json.getString("fonte").contains("12/12/2026"))
            assertTrue(modelo.produto, json.getString("explicacao").contains(ROTULO_EXEMPLO_ILUSTRATIVO, ignoreCase = true))

            val laudo = laudoParaRevisao(modelo.produto, modelo.dados)
            assertNotNull(modelo.produto, laudo)
            assertEquals(modelo.produto, ClassificacaoConferencia.Verificado, laudo!!.classificacao)
        }
    }

    @Test
    fun modelosIniciaisRenderizamOfflineComAvisoESemRede() {
        assertTrue(leitorBloqueiaRede())
        val bib = bibliotecaEmMemoria()
        try {
            assertTrue(bib.dao.todas().isEmpty())
            assertEquals(TELA_BOAS_VINDAS, destinoInicial(Estado.Ausente, bib.dao.todas().isEmpty()))

            for (modelo in MODELOS_INICIAIS) {
                for (escuro in listOf(false, true)) {
                    val reabertura = bib.reabrir(modelo, escuro)
                    assertTrue(modelo.produto, reabertura is ReaberturaAcervo.Congelado)
                    val documento = documentoDeAbertura(reabertura)
                    assertNotNull(modelo.produto, documento)
                    assertTrue(modelo.produto, webViewDocumentoCabe(documento!!))
                    assertTrue(modelo.produto, documento.contains(aviso))
                    assertTrue(modelo.produto, documento.contains("Como calculei"))
                    assertTrue(modelo.produto, documento.contains(ROTULO_DADOS_ILUSTRATIVOS))
                    assertTrue(modelo.produto, documento.contains("default-src 'none'"))
                }
                val htmlCliente = htmlDoCliente(modelo)
                assertTrue(modelo.produto, htmlCliente.contains(aviso))
                assertTrue(modelo.produto, blocosDoPdf(modelo).isNotEmpty())
            }
            // Apresentar ou preparar compartilhamento não grava modelos iniciais no Room.
            assertTrue(bib.dao.todas().isEmpty())
        } finally {
            bib.db.close()
        }
    }

    @Test
    fun reusarEDuplicarTodosOsModelosGeraRascunhoIndependenteSemAlterarOrigem() {
        val bib = bibliotecaEmMemoria()
        try {
            for (modelo in MODELOS_INICIAIS) {
                val copiaAntes = modelo.copy()
                for (caminho in listOf(CaminhoReuso.REUTILIZAR_ESTRUTURA, CaminhoReuso.ADAPTAR_COPIA)) {
                    val res = reusar(caminho, modelo)
                    assertTrue("${modelo.produto}/$caminho: $res", res is ResultadoReuso.Criado)
                    val criado = (res as ResultadoReuso.Criado).ficha
                    assertFalse(criado.aprovada)
                    assertEquals(1, criado.versao)
                    assertEquals(modelo.produto, criado.produto)
                    assertNotEquals(modelo.id, criado.id)
                    assertNotEquals(modelo.grupo, criado.grupo)
                    assertFalse(ehModeloInicial(criado))
                    validar(JSONObject(criado.dados))
                    assertEquals(copiaAntes, modelo)
                }

                val noAcervo = bib.reusarNoAcervo(CaminhoReuso.REUTILIZAR_ESTRUTURA, modelo, "Padaria Teste")
                assertTrue(modelo.produto, noAcervo is ResultadoReuso.Criado)
                val salvo = (noAcervo as ResultadoReuso.Criado).ficha
                assertFalse(salvo.aprovada)
                assertEquals("Padaria Teste", salvo.cliente)
                assertTrue(bib.dao.todas().any { it.id == salvo.id })
                assertFalse(bib.dao.todas().any { ehModeloInicial(it) })
            }
            assertEquals(4, bib.dao.todas().size)
        } finally {
            bib.db.close()
        }
    }

    @Test
    fun modelosTelaEnxergaIniciaisComAcervoVazioEMemoriaLigadaOuDesligada() {
        val combinadas = combinarComModelosIniciais(emptyList())
        assertEquals(produtos, produtosComEstrutura(combinadas))

        for (produto in produtos) {
            val comMemoria = painelDeModelos(combinadas, produto, "", memoriaLigada = true)
            assertEquals(1, comMemoria.sugestoes.size)
            assertTrue(ehModeloInicial(comMemoria.sugestoes.single().origem))

            val semMemoria = painelDeModelos(combinadas, produto, "", memoriaLigada = false)
            assertEquals(1, semMemoria.sugestoes.size)
            assertTrue(ehModeloInicial(semMemoria.sugestoes.single().origem))
        }
    }

    @Test
    fun exportacaoExcluiModelosIniciaisEVoltaNavegaLimpo() {
        val bib = bibliotecaEmMemoria()
        try {
            // Com Room vazio, exportar falha por não haver aprovado do usuário (modelos iniciais não entram).
            assertTrue(runCatching { exportarPortavel(bib.acervoLocal()) }.isFailure)
            assertEquals(0, JSONObject(bib.exportarComResumo().texto).getJSONArray("itens").length())
        } finally {
            bib.db.close()
        }

        assertEquals("Apresentar", voltarDeModeloInicial("Compartilhar com o cliente", TELA_INICIO))
        assertEquals(TELA_INICIO, voltarDeModeloInicial("Apresentar", TELA_INICIO))
        assertEquals(TELA_BIBLIOTECA, voltarDeModeloInicial("Apresentar", TELA_BIBLIOTECA))
    }
}
