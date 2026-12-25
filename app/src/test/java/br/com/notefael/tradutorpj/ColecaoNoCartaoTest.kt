package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Defeito do smoke test da 0.2: sem filtro, o cartão da Biblioteca tem de incluir e tirar da coleção. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ColecaoNoCartaoTest {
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

    @Test fun semFiltroOCartaoIncluiETiraDaColecao() {
        val ficha = Ficha(grupo = "g", produto = "Consórcio", cliente = "Cliente Fictício", versao = 1, dados = JSONObject().toString(), aprovada = true)
        val pedidos = mutableListOf<Triple<String, String, Boolean>>()
        tela.setContent {
            var colecoes by remember { mutableStateOf(criarColecao(EstadoColecoes(), "Visitas", id = "c1")) }
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BibliotecaConteudo(
                        lista = listOf(ficha),
                        favoritos = emptySet(),
                        colecoes = colecoes,
                        busca = "",
                        aoMudarBusca = {},
                        abaAtual = AbaBiblioteca.entries.first(),
                        aoEscolherAba = {},
                        filtros = FiltrosBiblioteca(),
                        aoAbrirFiltros = {},
                        aoLimparFiltros = {},
                        aoAbrirColecoes = {},
                        aoSeguirContinuidade = { _, _ -> },
                        aoAbrirDetalhes = {},
                        aoAlternarFavorito = {},
                        aoAlternarColecao = { id, grupo, dentro ->
                            pedidos += Triple(id, grupo, dentro)
                            colecoes = if (dentro) removerDaColecao(colecoes, id, grupo) else incluirNaColecao(colecoes, id, grupo)
                        },
                        corRascunho = Color.Red
                    )
                }
            }
        }
        tela.onNodeWithContentDescription("Mais opções de ${ficha.cliente}").performScrollTo().performClick()
        tela.onNodeWithText("Incluir em Visitas").performClick()
        tela.onNodeWithContentDescription("Mais opções de ${ficha.cliente}").performScrollTo().performClick()
        tela.onNodeWithText("Remover de Visitas").performClick()
        assertEquals(listOf(Triple("c1", "g", false), Triple("c1", "g", true)), pedidos)
    }
}
