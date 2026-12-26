package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Testes de UI Compose e semântica TalkBack para Boas-vindas, Início, PainelDoModo e ListaInicio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BoasVindasEInicioUiTest {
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

    private val ehCabecalho = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    @Test
    fun boasVindasExpoeCabecalhoOcultaSimbolosDecorativosEGaranteAlvoDe48Dp() {
        compose.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TelaBoasVindas(
                            aoEntrarChatGpt = {},
                            aoEntrarGemini = {},
                            aoContinuarOffline = {},
                            aoAbrirBibliotecaOffline = {}
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Explique números com clareza na frente do cliente")
            .assertIsDisplayed()
            .assert(ehCabecalho)

        compose.onNodeWithText("Tradutor PJ").assertIsDisplayed()
        compose.onNodeWithText("Peça por voz ou texto").assertIsDisplayed()
        compose.onNodeWithText("Contas com memória de cálculo e fonte oficial").assertIsDisplayed()
        compose.onNodeWithText("Biblioteca offline para reusar").assertIsDisplayed()

        // Símbolos decorativos não devem aparecer na árvore de semântica do TalkBack.
        for (simbolo in listOf("▂", "▅", "▇", "✓")) {
            assertEquals(
                "Símbolo decorativo $simbolo não deve ser exposto na semântica",
                0,
                compose.onAllNodesWithText(simbolo, substring = true).fetchSemanticsNodes().size
            )
        }

        compose.onNodeWithText("Entrar com ChatGPT").performScrollTo().assertHeightIsAtLeast(52.dp)
        compose.onNodeWithText("Entrar com Gemini").performScrollTo().assertHeightIsAtLeast(52.dp)
        compose.onNodeWithText("Continuar offline").performScrollTo().assertHeightIsAtLeast(52.dp)
        compose.onNodeWithText("Abrir biblioteca offline").performScrollTo().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun hierarquiaDeBotoesEmBoasVindasEInicioMantemApenasUmPrimario() {
        val mainKt = File("src/main/java/br/com/notefael/tradutorpj/MainActivity.kt").readText()
        val blocoBoasVindas = mainKt.substringAfter("internal fun TelaBoasVindas(").substringBefore("internal fun CompositorInicio(")
        val botoesPrimariosBoasVindas = Regex("""\bBotao\(""").findAll(blocoBoasVindas).count()
        assertEquals(1, botoesPrimariosBoasVindas)
        assertTrue("Botao(\"Entrar com ChatGPT\"" in blocoBoasVindas)
        assertTrue("BotaoSecundario(\"Entrar com Gemini\"" in blocoBoasVindas)
        assertTrue("BotaoSecundario(\"Continuar offline\"" in blocoBoasVindas)
        assertTrue("BotaoTerciario(\"Abrir biblioteca offline\"" in blocoBoasVindas)

        val blocoInicio = mainKt.substringAfter("internal fun CompositorInicio(").substringBefore("@Composable fun Campo(")
        val botoesPrimariosInicio = Regex("""\bBotao\(""").findAll(blocoInicio).count()
        assertEquals(1, botoesPrimariosInicio)
        assertTrue("BotaoSecundario(if (ouvir) \"Microfone ativo · Parar\" else \"Ditar pedido\"" in blocoInicio)
        assertTrue("BotaoTerciario(\"Cancelar ditado\"" in blocoInicio)
        assertTrue("Botao(\"Conferir pedido\"" in blocoInicio)
    }

    @Test
    fun compositorInicioExpoeCabecalhoEAlvosDe48DpDuranteDitado() {
        compose.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CompositorInicio(
                            pedido = "Explique Consórcio",
                            ouvir = true,
                            modo = SELECAO_AUTOMATICA,
                            aoMudarPedido = {},
                            aoTentarDitar = {},
                            aoCancelarDitado = {},
                            aoEscolherModo = {},
                            aoConferir = {}
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Início").assertIsDisplayed().assert(ehCabecalho)
        compose.onNodeWithText("Microfone ativo · Parar").performScrollTo().assertHeightIsAtLeast(52.dp)
        compose.onNodeWithText("Cancelar ditado").performScrollTo().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Conferir pedido").performScrollTo().assertHeightIsAtLeast(52.dp)
    }

    @Test
    fun listaInicioMarcaCabecalhosEQuebraAcoesDeCartaoCom48DpEmFonte200PorCento() {
        val rascunho = CartaoInicio("r1", "g1", "Consórcio", "Padaria Norte", 1, 1_700_000_000_000L, aprovada = false, favorito = false)
        val aprovadoFav = CartaoInicio("a1", "g2", "Capital de giro", "Beta Ltda", 1, 1_700_000_001_000L, aprovada = true, favorito = true)
        val secoes = SecoesInicio(
            rascunhos = listOf(rascunho),
            favoritos = listOf(aprovadoFav),
            aprovados = listOf(aprovadoFav)
        )

        compose.setContent {
            val densidadeBase = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densidadeBase.density, fontScale = 2f)) {
                MaterialTheme(colorScheme = coresDoApp(false)) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ListaInicio(
                                secoes = secoes,
                                corRascunho = corDeRascunho(false),
                                aoAbrir = {},
                                aoAtalho = { _, _ -> },
                                aoFavorito = {}
                            )
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Rascunhos").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("Favoritos").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("Aprovados").performScrollTo().assert(ehCabecalho)

        compose.onNodeWithText("Favoritar").performScrollTo().assertHeightIsAtLeast(48.dp)

        val botoesFavoritos = compose.onAllNodesWithText("Remover dos favoritos")
        assertTrue(botoesFavoritos.fetchSemanticsNodes().isNotEmpty())
        val remover = botoesFavoritos[0].performScrollTo()
        val apresentar = compose.onAllNodesWithText("Apresentar")[0].performScrollTo()
        val compartilhar = compose.onAllNodesWithText("Compartilhar")[0].performScrollTo()

        remover.assertHeightIsAtLeast(48.dp)
        apresentar.assertHeightIsAtLeast(48.dp)
        compartilhar.assertHeightIsAtLeast(48.dp)

        // Em 200% de fonte, os botões devem caber na largura de 412dp sem estourar a tela nem se sobrepor.
        val limites = listOf(remover, apresentar, compartilhar).map { it.getUnclippedBoundsInRoot() }
        limites.forEach { b ->
            assertTrue("Botão ultrapassou largura da tela: $b", b.right <= 412.dp)
        }
        for (i in limites.indices) {
            for (j in i + 1 until limites.size) {
                val a = limites[i]
                val b = limites[j]
                val sobrepoeX = a.left < b.right && b.left < a.right
                val sobrepoeY = a.top < b.bottom && b.top < a.bottom
                assertTrue("Botões não podem se sobrepor: $a vs $b", !(sobrepoeX && sobrepoeY))
            }
        }
    }

    @Test
    fun painelDoModoMarcaSubcabecalhosEGarante48DpEmConfirmarModo() {
        val efeito = EfeitoModo(
            preferencia = SELECAO_AUTOMATICA,
            modo = "Rápido",
            origem = ORIGEM_AUTOMATICA,
            pendente = "Detalhado",
            sugestao = "Detalhado",
            instrucao = null,
            campos = CamposPedido(produto = "Consórcio", valor = "200000"),
            plano = PlanoModo(
                modo = "Rápido",
                hipoteses = listOf("Prazo padrão de 120 meses"),
                perguntas = listOf("taxa"),
                questionario = listOf("Objetivo do cliente"),
                cenarios = emptyList(),
                rotulosCenarios = listOf("Base", "Otimista"),
                riscos = "Sem garantia de contemplação",
                pesquisa = "",
                gerarAgora = false
            )
        )

        compose.setContent {
            MaterialTheme(colorScheme = coresDoApp(false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PainelDoModo(
                            efeito = efeito,
                            pendente = "Detalhado",
                            aoPropor = {},
                            aoConfirmar = {}
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Confirmar modo Detalhado").performScrollTo().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Hipóteses assumidas").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("Falta responder").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("Questionário").performScrollTo().assert(ehCabecalho)
        compose.onNodeWithText("Cenários").performScrollTo().assert(ehCabecalho)
    }
}
