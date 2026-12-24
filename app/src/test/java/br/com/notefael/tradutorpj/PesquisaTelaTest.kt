package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** M24/M25 · tela "Pesquisar fontes". Transporte simulado na forma do SGS, dados fictícios, sem rede. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PesquisaTelaTest {
    @get:Rule(order = 0)
    val registrarActivity = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<android.app.Application>()
            val info = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(info)
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val hoje = LocalDate.of(2026, 12, 14)

    /** Referência bem anterior a hoje: o valor gravado está vencido. */
    private val selic = LeituraOficial(
        BigDecimal("12.25"),
        SerieOficial.SELIC.orgao,
        SerieOficial.SELIC,
        LocalDate.of(2025, 1, 2),
        LocalDate.of(2025, 1, 2)
    )

    private val dados = JSONObject()
        .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício").put("fonte", "BCB").put("formula", "valor ÷ prazo")
        .put("calculo", "original").put("valor", 10000).put("prazo", 12).put("taxa", 2).put("reserva", 0).put("lance", 0)
        .put("resultado", 945.6).put("indices", textoDosIndices(listOf(ResultadoIndice.Confirmado(selic)))).toString()

    private val ficha = Ficha(
        id = "f1",
        grupo = "g",
        produto = "Capital de giro",
        cliente = "Padaria Aurora Fictícia",
        versao = 1,
        dados = dados,
        data = 1000L,
        aprovada = true
    )

    private val urlDataAntiga =
        "https://api.bcb.gov.br/dados/serie/bcdata.sgs.432/dados?formato=json&dataInicial=02/01/2025&dataFinal=02/01/2025"

    private val urls = mutableListOf<String>()
    private val criados = mutableListOf<Ficha>()

    private fun abrir(busca: BuscaPublica? = null, responder: (String) -> String) {
        val sgs = TransporteSgs { url ->
            urls += url
            responder(url)
        }
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f1", "g", 1, null, conteudoDe(registroPlano(dados)))) }
        val coordenador = CoordenadorPesquisa(
            busca = busca ?: BuscaSeriesSuportadas(sgs) { hoje },
            sgs = sgs,
            revisor = SemAcesso.revisor,
            repositorio = repo,
            hoje = { hoje },
            revisorConectado = false,
            io = Dispatchers.Unconfined
        )
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PesquisaTela(ficha, coordenador) { criados += it }
            }
        }
    }

    private fun perguntar(texto: String) {
        compose.onNodeWithText("Pergunta para pesquisar").performTextInput(texto)
        tocar("Pesquisar fontes")
    }

    private fun tocar(texto: String) {
        compose.onNodeWithText(texto).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun quantos(texto: String) = compose.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().size

    private fun ve(texto: String) = assertTrue("faltou: $texto", quantos(texto) > 0)

    private fun naoVe(texto: String) = assertEquals("não deveria aparecer: $texto", 0, quantos(texto))

    private val atualizadas: (String) -> String = { url ->
        if (url == urlDataAntiga) """[{"data":"02/01/2025","valor":"12.25"}]""" else """[{"data":"14/12/2026","valor":"13.75"}]"""
    }

    @Test fun buscaSoAconteceAoTocarEMostraOHistoricoComLacunaSemGravar() {
        abrir {
            """[{"data":"02/01/2025","valor":"0.045513"},{"data":"31/01/2025","valor":"0.045513"},{"data":"31/03/2025","valor":"0.049037"}]"""
        }
        compose.onNodeWithText("Pergunta para pesquisar").performTextInput("CDI histórico em 2025")
        compose.waitForIdle()
        assertEquals(0, urls.size)

        tocar("Pesquisar fontes")
        assertEquals(1, urls.size)
        ve("CDI (SGS 12) · % a.d. · 02/01/2025 a 31/03/2025")
        ve("CDI · 31/03/2025 · 0,049037 % a.d.")
        ve("Lacuna: CDI sem dado em 02/2025.")
        ve("Lacuna: CDI sem dado de 04/2025 a 12/2025.")
        assertEquals(dados, ficha.dados)
        assertTrue(criados.isEmpty())
    }

    @Test fun serieQueFalhaECitadaEOResultadoNaoPassaPorCompleto() {
        abrir { url ->
            if ("sgs.433/" in url) throw IOException("sem rede")
            """[{"data":"02/01/2025","valor":"12.25"},{"data":"31/12/2025","valor":"15.00"}]"""
        }
        perguntar("Selic e IPCA em 2025")
        ve("Resultado parcial. Não consultadas: IPCA (SGS 433).")
        ve("Sem cobertura de 01/01/2025 a 31/12/2025 (IPCA (SGS 433)).")
        ve("Selic (SGS 432) · % a.a.")
        naoVe("Busca indisponível")
    }

    @Test fun todasAsSeriesFalhandoMantemAMensagemDeBuscaIndisponivel() {
        abrir { throw IOException("sem rede") }
        perguntar("Selic e IPCA em 2025")
        ve("Busca indisponível. Nenhuma fonte consultada.")
        ve("Nenhum dado histórico incluído.")
        naoVe("Resultado parcial")
    }

    @Test fun normaVigenteSemConfirmacaoOficialNuncaEAfirmada() {
        abrir(busca = BuscaPublica { listOf(AchadoBruto("Blog fictício", "https://blog.exemplo.com/norma", vigente = true)) }) { "[]" }
        perguntar("Qual a norma vigente sobre consórcio?")
        ve("Vigência: não confirmada. Não afirmar que a norma está em vigor.")
        naoVe("confirmada por fonte oficial.")
    }

    @Test fun valorGravadoVencidoNaoApareceComoCotacaoAtual() {
        abrir { throw IOException("sem rede") }
        ve("referência 02/01/2025 · consultado em 02/01/2025. Dado observado, não é o valor de hoje.")
        naoVe("Consultado hoje")
        tocar("Atualizar em rascunho novo")
        ve("Dado observado, não é o valor de hoje.")
        naoVe("Consultado hoje")
    }

    @Test fun manterNaoConsulta() {
        abrir(responder = atualizadas)
        tocar("Manter original")
        ve("Original mantido")
        assertEquals(0, urls.size)
        assertTrue(criados.isEmpty())
    }

    @Test fun compararMostraAntesEDepoisSemOferecerRascunho() {
        val copia = ficha.copy()
        abrir(responder = atualizadas)
        compose.onNodeWithText("Nova taxa em % (só se o gerente informar)").performScrollTo().performTextInput("3,5")
        tocar("Comparar com os valores atuais")
        ve("de 12,25 % a.a. (02/01/2025) para 13,75 % a.a. (14/12/2026)")
        ve("Taxa de 2% para 3,5%.")
        // Price de 10.000 em 12 meses: 945,60 a 2% e 1.034,84 a 3,5%.
        ve("945,60 →")
        ve("1.034,84")
        naoVe("Criar rascunho novo")
        assertTrue(criados.isEmpty())
        assertEquals(copia, ficha)
    }

    @Test fun compararSemTaxaNovaDizQueOCustoNaoMuda() {
        abrir(responder = atualizadas)
        tocar("Comparar com os valores atuais")
        ve("sem uma nova taxa informada, o custo permanece o mesmo")
        naoVe("Criar rascunho novo")
    }

    @Test fun atualizarCriaRascunhoNaoAprovadoEOAprovadoFicaIgual() {
        val copia = ficha.copy()
        abrir(responder = atualizadas)
        tocar("Atualizar em rascunho novo")
        assertTrue(criados.isEmpty())
        tocar("Criar rascunho novo (não aprovado)")

        val novo = criados.single()
        assertFalse(novo.aprovada)
        assertTrue(novo.id != ficha.id)
        assertEquals(2, novo.versao)
        assertTrue("13.75" in novo.dados)
        assertEquals(copia, ficha)
        ve("Rascunho novo criado (versão 2), não aprovado.")
    }

    @Test fun falhaNoMeioDaAtualizacaoNaoSubstituiOConjuntoAnterior() {
        abrir { url ->
            if (url == urlDataAntiga) throw IOException("sem rede")
            atualizadas(url)
        }
        tocar("Atualizar em rascunho novo")
        assertEquals(2, urls.size)
        ve("Nada foi substituído")
        naoVe("Criar rascunho novo")
        ve("Selic (SGS 432): 12,25 % a.a. · referência 02/01/2025")
        assertTrue(criados.isEmpty())
        assertEquals(dados, ficha.dados)
    }

    @Test fun taxaInvalidaMostraErroInlineELimpaAoEditar() {
        abrir(responder = atualizadas)
        val campoTaxa = compose.onNodeWithText("Nova taxa em % (só se o gerente informar)").performScrollTo()
        campoTaxa.performTextInput("abc")
        tocar("Comparar com os valores atuais")
        ve("Taxa inválida: use um número, por exemplo 3,5.")
        assertEquals(0, urls.size)

        campoTaxa.performTextReplacement("3,5")
        compose.waitForIdle()
        naoVe("Taxa inválida: use um número, por exemplo 3,5.")
    }

    @Test fun pesquisaOcupadaDesabilitaBotoes() {
        val liberacao = CountDownLatch(1)
        val entrou = CountDownLatch(1)
        val sgs = TransporteSgs {
            entrou.countDown()
            liberacao.await(5, TimeUnit.SECONDS)
            """[{"data":"02/01/2025","valor":"12.25"}]"""
        }
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f1", "g", 1, null, conteudoDe(registroPlano(dados)))) }
        val coordenador = CoordenadorPesquisa(
            busca = BuscaSeriesSuportadas(sgs) { hoje },
            sgs = sgs,
            revisor = SemAcesso.revisor,
            repositorio = repo,
            hoje = { hoje },
            revisorConectado = false,
            io = Dispatchers.IO
        )
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PesquisaTela(ficha, coordenador) { criados += it }
            }
        }
        compose.onNodeWithText("Pergunta para pesquisar").performTextInput("Selic em 2025")
        compose.onNodeWithText("Pesquisar fontes").performScrollTo().performClick()
        assertTrue(entrou.await(5, TimeUnit.SECONDS))
        compose.waitForIdle()
        compose.onNodeWithText("Aguarde…").assertIsNotEnabled()
        compose.onNodeWithText("Manter original").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Comparar com os valores atuais").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Atualizar em rascunho novo").performScrollTo().assertIsNotEnabled()
        liberacao.countDown()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Pesquisar fontes").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun botaoFecharDaTelaCheiaTemAlturaMinimaDe48dp() {
        val repo = RepositorioMemoria().also { it.gravar(Revisao("f1", "g", 1, null, conteudoDe(registroPlano(dados)))) }
        val cofre = Cofre(ApplicationProvider.getApplicationContext())
        compose.setContent {
            AcessoPesquisaAuditoria(ficha, repo, cofre) {}
        }
        compose.onNodeWithText("Pesquisar fontes").performClick()
        compose.onNodeWithText("Fechar").assertHeightIsAtLeast(48.dp)
    }
}
