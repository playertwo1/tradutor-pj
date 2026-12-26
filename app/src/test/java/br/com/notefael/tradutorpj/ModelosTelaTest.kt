package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** M52 na tela. Dados fictícios; a gravação é a mesma do app ([copiarComoRascunho]). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ModelosTelaTest {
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
    val tela = createComposeRule()

    private val fundo = Executors.newSingleThreadExecutor()
    private val bib by lazy { Biblioteca(RuntimeEnvironment.getApplication()) }
    private val criados = mutableListOf<Ficha>()
    private val abertos = mutableListOf<Ficha>()
    private var doZero = 0
    private var pedidos = 0

    @After fun fechar() {
        noFundo { bib.db.close() }
        fundo.shutdown()
    }

    private fun <T> noFundo(acao: () -> T): T = fundo.submit(Callable { acao() }).get()

    private val registro = JSONObject()
        .put("valor", 137911).put("prazo", 137).put("taxa", 1.37)
        .put("explicacao", "Padaria Aurora Teste paga R$ 137.911,00").put("risco", "Sem garantia de contemplação")
        .put("fonte", "NOTA-SECRETA-A").put("formula", "v/n").put("calculo", "137911/137")

    private val origem = Ficha("a", "grupo-a", "Consórcio", "Padaria Aurora Teste", 2, registro.toString(), 1_700_000_000_000, 2, 3, true)

    private fun abrir(fichas: List<Ficha>, memoria: suspend () -> Boolean = { true }) {
        noFundo { fichas.forEach(bib.dao::gravar) }
        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelosTela(
                        fichas = fichas,
                        corRascunho = Color.Red,
                        carregarMemoriaLigada = memoria,
                        criarCopia = { escolha, o, cliente ->
                            pedidos++
                            withContext(fundo.asCoroutineDispatcher()) { bib.copiarComoRascunho(escolha, o, cliente) }
                        },
                        aoCriarDoZero = { doZero++ },
                        aoCriarRascunho = { criados += it },
                        aoAbrirRascunho = { abertos += it }
                    )
                }
            }
        }
        tocar("Ver modelos")
    }

    private fun tocar(texto: String) = tela.onNodeWithText(texto).performScrollTo().performClick()

    private fun aparece(texto: String) = tela.waitUntil(5_000) { tela.onAllNodes(hasText(texto, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun nenhum(trecho: String) = tela.onAllNodesWithText(trecho, substring = true).assertCountEquals(0)

    private fun gravadas() = noFundo { bib.dao.todas() }

    @Test fun mostraPorQueSugeriuEAsTresEscolhas() {
        abrir(listOf(origem))
        tocar("Consórcio")
        tela.onNodeWithText("Consórcio · Padaria Aurora Teste · aprovado v2").assertExists()
        tela.onNodeWithText("Por que esta estrutura").assertExists()
        tela.onNodeWithText("• Mesmo produto: Consórcio").assertExists()
        tela.onNodeWithText("• Campos da estrutura: prazo, taxa, valor").assertExists()
        tela.onNodeWithText("• Formato: padrão do app").assertExists()
        EscolhaReuso.entries.forEach {
            tela.onNodeWithText(it.rotulo).assertExists()
            tela.onNodeWithText(it.explicacao).assertExists()
        }
        tocar(EscolhaReuso.DO_ZERO.rotulo)
        assertEquals(1, doZero)
        assertEquals(0, pedidos)
        assertEquals(listOf(origem), gravadas())
    }

    private fun copiar(escolha: EscolhaReuso, cliente: String?): Ficha {
        abrir(listOf(origem))
        tocar("Consórcio")
        if (cliente != null) tela.onAllNodes(hasSetTextAction())[1].performScrollTo().performTextReplacement(cliente)
        tocar(escolha.rotulo)
        aparece("Rascunho criado")
        val novo = criados.single()
        assertFalse(novo.aprovada)
        assertEquals(1, novo.versao)
        assertNotEquals(origem.id, novo.id)
        assertNotEquals(origem.grupo, novo.grupo)
        assertEquals(setOf(origem, novo), gravadas().toSet())
        assertTrue("A tem os marcadores", origem.dados.contains("137911") && origem.dados.contains("NOTA-SECRETA-A"))
        listOf("Aurora", "137911", "137.911", "NOTA-SECRETA-A").forEach { assertFalse(it, (novo.dados + novo.cliente).contains(it)) }
        tocar("Abrir rascunho para revisar")
        assertEquals(listOf(novo), abertos)
        return novo
    }

    @Test fun reutilizarCriaRascunhoComGrupoProprio() {
        assertEquals("Mercado Fictício", copiar(EscolhaReuso.REUTILIZAR, "Mercado Fictício").cliente)
    }

    @Test fun adaptarMantemTextoSemNumero() {
        val novo = copiar(EscolhaReuso.ADAPTAR, "Mercado Fictício")
        assertEquals("Sem garantia de contemplação", JSONObject(novo.dados).getString("risco"))
    }

    /** O campo é opcional: em branco (só espaços) não leva o cliente de A nem grava nome vazio. */
    @Test fun clienteEmBrancoUsaONomeNeutro() {
        assertEquals("Dados ilustrativos", copiar(EscolhaReuso.REUTILIZAR, "   ").cliente)
    }

    @Test fun recusaMostraOMotivoSemRepetirDadoDeA() {
        val visual = JSONObject().put("html", "<h1>x</h1>").put("css", "").put("js", "var total137911=1;").put("recursos", JSONObject())
        val comVisual = origem.copy(dados = JSONObject(registro.toString()).put("visual", visual).toString())
        assertTrue(comVisual.dados.contains("total137911"))
        abrir(listOf(comVisual))
        tocar("Consórcio")
        tocar(EscolhaReuso.REUTILIZAR.rotulo)
        aparece("Não foi possível copiar")
        val motivo = (reusar(CaminhoReuso.REUTILIZAR_ESTRUTURA, comVisual) as ResultadoReuso.Recusado).motivo
        tela.onNodeWithText("• $motivo").assertExists()
        listOf("Aurora", "137911", "NOTA-SECRETA-A").forEach { assertFalse(it, motivo.contains(it)) }
        nenhum("137911")
        nenhum("137.911")
        nenhum("NOTA-SECRETA-A")
        // O único nome de A na tela é o rótulo da própria sugestão.
        tela.onAllNodesWithText("Aurora", substring = true).assertCountEquals(1)
        assertTrue(criados.isEmpty())
        assertEquals(listOf(comVisual), gravadas())
    }

    private fun semSugestaoDeOutro(memoria: suspend () -> Boolean) {
        abrir(listOf(origem), memoria)
        tocar("Consórcio")
        aparece("Memória desligada")
        nenhum("Aurora")
        nenhum("Por que esta estrutura")
        tela.onAllNodesWithText(EscolhaReuso.REUTILIZAR.rotulo).assertCountEquals(0)
        tela.onAllNodesWithText(EscolhaReuso.ADAPTAR.rotulo).assertCountEquals(0)
        tela.onNodeWithText(EscolhaReuso.DO_ZERO.rotulo).assertExists()
    }

    @Test fun memoriaDesligadaNaoSugereOutroAtendimento() = semSugestaoDeOutro { false }

    @Test fun falhaAoLerAMemoriaContaComoDesligada() = semSugestaoDeOutro { error("preferência ilegível") }

    @Test fun restauraEstadoDoPainelEResumoAposRecriacao() {
        noFundo { bib.dao.gravar(origem) }
        var fichasNaTela by mutableStateOf(listOf(origem))
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelosTela(
                        fichas = fichasNaTela,
                        corRascunho = corDeRascunho(false),
                        carregarMemoriaLigada = { true },
                        criarCopia = { escolha, o, cliente ->
                            pedidos++
                            withContext(fundo.asCoroutineDispatcher()) { bib.copiarComoRascunho(escolha, o, cliente) }
                        },
                        aoCriarDoZero = { doZero++ },
                        aoCriarRascunho = { novo ->
                            criados += novo
                            fichasNaTela = fichasNaTela + novo
                        },
                        aoAbrirRascunho = { abertos += it }
                    )
                }
            }
        }
        tocar("Ver modelos")
        tocar("Consórcio")
        tela.onAllNodes(hasSetTextAction())[0].performScrollTo().performTextReplacement("prazo, taxa")
        tela.onAllNodes(hasSetTextAction())[1].performScrollTo().performTextReplacement("Mercado Fictício")
        tocar(EscolhaReuso.REUTILIZAR.rotulo)
        aparece("Rascunho criado")
        val novo = criados.single()

        restauracao.emulateSavedInstanceStateRestore()

        aparece("Por que esta estrutura")
        tela.onAllNodesWithText("Ver modelos").assertCountEquals(0)
        tela.onNodeWithText("Fechar modelos").performScrollTo().assertExists()
        tela.onNodeWithText("prazo, taxa").assertExists()
        tela.onNodeWithText("Mercado Fictício").assertExists()
        tela.onNodeWithText("Rascunho · Revisar").performScrollTo().assertExists()
        tela.onNodeWithText("Rascunho criado").performScrollTo().assertExists()
        tocar("Abrir rascunho para revisar")
        assertEquals(listOf(novo), abertos)
    }

    @Test fun restauracaoSemRascunhoNaListaMantemResumoEOcultaBotaoAbrir() {
        noFundo { bib.dao.gravar(origem) }
        val restauracao = StateRestorationTester(tela)
        restauracao.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelosTela(
                        fichas = listOf(origem),
                        corRascunho = corDeRascunho(false),
                        carregarMemoriaLigada = { true },
                        criarCopia = { escolha, o, cliente ->
                            withContext(fundo.asCoroutineDispatcher()) { bib.copiarComoRascunho(escolha, o, cliente) }
                        },
                        aoCriarDoZero = {},
                        aoCriarRascunho = { criados += it },
                        aoAbrirRascunho = { abertos += it }
                    )
                }
            }
        }
        tocar("Ver modelos")
        tocar("Consórcio")
        tocar(EscolhaReuso.REUTILIZAR.rotulo)
        aparece("Rascunho criado")
        tela.onNodeWithText("Abrir rascunho para revisar").performScrollTo().assertExists()

        restauracao.emulateSavedInstanceStateRestore()

        aparece("Rascunho criado")
        tela.onNodeWithText("Rascunho · Revisar").performScrollTo().assertExists()
        tela.onNodeWithText("Rascunho criado").performScrollTo().assertExists()
        tela.onAllNodesWithText("Abrir rascunho para revisar").assertCountEquals(0)
    }

    @Test fun mostraProgressoEDesabilitaAcoesEnquantoCarregaOuCopia() {
        noFundo { bib.dao.gravar(origem) }
        val memoriaPendente = CompletableDeferred<Boolean>()
        val copiaPendente = CompletableDeferred<ResultadoReuso>()
        val progressoIndeterminado = SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo,
            ProgressBarRangeInfo.Indeterminate
        )
        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelosTela(
                        fichas = listOf(origem),
                        corRascunho = corDeRascunho(false),
                        carregarMemoriaLigada = { memoriaPendente.await() },
                        criarCopia = { _, _, _ ->
                            pedidos++
                            copiaPendente.await()
                        },
                        aoCriarDoZero = { doZero++ },
                        aoCriarRascunho = { criados += it },
                        aoAbrirRascunho = { abertos += it }
                    )
                }
            }
        }
        tocar("Ver modelos")
        tela.onNodeWithText("Conferindo a memória...").assertExists()
        tela.onNode(progressoIndeterminado).assertExists()

        memoriaPendente.complete(true)
        aparece("Consórcio")
        tocar("Consórcio")
        tocar(EscolhaReuso.REUTILIZAR.rotulo)

        aparece("Criando rascunho...")
        tela.onNode(progressoIndeterminado).assertExists()
        tela.onNodeWithText("Criando rascunho...")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        tela.onNodeWithText(EscolhaReuso.REUTILIZAR.rotulo).performScrollTo().assertIsNotEnabled()
        tela.onNodeWithText(EscolhaReuso.ADAPTAR.rotulo).performScrollTo().assertIsNotEnabled()
        tela.onNodeWithText(EscolhaReuso.DO_ZERO.rotulo).performScrollTo().assertIsNotEnabled()
        assertEquals(1, pedidos)

        val resultado = noFundo { bib.copiarComoRascunho(EscolhaReuso.REUTILIZAR, origem, "Mercado Fictício") }
        copiaPendente.complete(resultado)

        aparece("Rascunho criado")
        tela.onAllNodesWithText("Criando rascunho...").assertCountEquals(0)
        tela.onNodeWithText(EscolhaReuso.REUTILIZAR.rotulo).performScrollTo().assertIsEnabled()
        tela.onNodeWithText(EscolhaReuso.ADAPTAR.rotulo).performScrollTo().assertIsEnabled()
        tela.onNodeWithText(EscolhaReuso.DO_ZERO.rotulo).performScrollTo().assertIsEnabled()
    }

    @Test fun alvosDeToqueCabecalhosERegiaoVivaAtendemAcessibilidade() {
        noFundo { bib.dao.gravar(origem) }
        tela.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelosTela(
                        fichas = listOf(origem),
                        corRascunho = corDeRascunho(false),
                        carregarMemoriaLigada = { true },
                        criarCopia = { escolha, o, cliente ->
                            withContext(fundo.asCoroutineDispatcher()) { bib.copiarComoRascunho(escolha, o, cliente) }
                        },
                        aoCriarDoZero = {},
                        aoCriarRascunho = { criados += it },
                        aoAbrirRascunho = { abertos += it }
                    )
                }
            }
        }
        val ehCabecalho = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        fun conferirAlturaMinima(rotulo: String) {
            val altura = tela.onNodeWithText(rotulo).performScrollTo().getUnclippedBoundsInRoot().height
            assertTrue("$rotulo deveria ter pelo menos 48dp, mas teve $altura", altura >= 48.dp)
        }

        tela.onNodeWithText("Modelos").assert(ehCabecalho)
        conferirAlturaMinima("Ver modelos")

        tocar("Ver modelos")
        tocar("Consórcio")
        tela.onNodeWithText("Por que esta estrutura").performScrollTo().assert(ehCabecalho)
        conferirAlturaMinima(EscolhaReuso.REUTILIZAR.rotulo)
        conferirAlturaMinima(EscolhaReuso.ADAPTAR.rotulo)
        conferirAlturaMinima(EscolhaReuso.DO_ZERO.rotulo)
        conferirAlturaMinima("Fechar modelos")

        tocar(EscolhaReuso.REUTILIZAR.rotulo)
        aparece("Rascunho criado")
        conferirAlturaMinima("Abrir rascunho para revisar")
        tela.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
                .and(hasAnyDescendant(hasText("Rascunho criado")))
        ).assertExists()
    }

    @Test fun digitarEmCamposOuClienteNaoReanalisaFichas() {
        var leiturasDaLista = 0
        val base = listOf(
            origem,
            origem.copy(
                id = "b",
                grupo = "grupo-b",
                data = 1_710_000_000_000,
                dados = JSONObject(registro.toString()).put("lance", 20).toString()
            )
        )
        val fichasObservadas = object : List<Ficha> by base {
            override fun iterator(): Iterator<Ficha> {
                leiturasDaLista++
                return base.iterator()
            }
        }
        noFundo { base.forEach(bib.dao::gravar) }
        tela.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ModelosTela(
                        fichas = fichasObservadas,
                        corRascunho = Color.Red,
                        carregarMemoriaLigada = { true },
                        criarCopia = { escolha, o, cliente ->
                            withContext(fundo.asCoroutineDispatcher()) { bib.copiarComoRascunho(escolha, o, cliente) }
                        },
                        aoCriarDoZero = {},
                        aoCriarRascunho = {},
                        aoAbrirRascunho = {}
                    )
                }
            }
        }

        tocar("Ver modelos")
        tocar("Consórcio")
        tela.onNodeWithText("• Campos da estrutura: lance, prazo, taxa, valor").assertExists()

        val leiturasAposSelecionarProduto = leiturasDaLista
        assertTrue("Esperava ao menos 2 leituras iniciais (produtos + indexação)", leiturasAposSelecionarProduto >= 2)

        val campoCampos = tela.onAllNodes(hasSetTextAction())[0]
        val campoCliente = tela.onAllNodes(hasSetTextAction())[1]

        campoCampos.performScrollTo().performTextReplacement("lance")
        tela.waitForIdle()
        tela.onNodeWithText("• Campos em comum: lance").assertExists()

        campoCampos.performScrollTo().performTextReplacement("lance, prazo")
        tela.waitForIdle()
        tela.onNodeWithText("• Campos em comum: lance, prazo").assertExists()

        campoCliente.performScrollTo().performTextReplacement("Mercado")
        tela.waitForIdle()
        campoCliente.performScrollTo().performTextReplacement("Mercado Aurora")
        tela.waitForIdle()

        assertEquals(
            "Digitar em campos ou cliente não deve reindexar nem reanalisar as fichas",
            leiturasAposSelecionarProduto,
            leiturasDaLista
        )
    }
}
