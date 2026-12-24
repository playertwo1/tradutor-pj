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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Testes da edição manual offline de texto na aba Revisão (Solução #2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class EditorTextoRevisaoTest {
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

    private fun dadosBase(): JSONObject = JSONObject()
        .put("explicacao", "Vale ressaltar que a parcela é fixa.")
        .put("risco", "Risco original.")
        .put("fonte", "BCB fictício")
        .put("formula", "valor ÷ prazo")
        .put("calculo", "10000 ÷ 10")
        .put("valor", 10000)
        .put("prazo", 10)
        .put("taxa", 2.5)
        .put("reserva", 0)
        .put("lance", 0)
        .put("resultado", 1142.59)
        .put(
            "cenarios",
            JSONArray()
                .put(JSONObject().put("nome", "Base").put("valor", 10000).put("prazo", 10).put("taxa", 2.5).put("formula", "v/n").put("calculo", "10000/10"))
                .put(JSONObject().put("nome", "Longo").put("valor", 10000).put("prazo", 20).put("taxa", 2.5).put("formula", "v/n").put("calculo", "10000/20"))
        )
        .put("selecionado", 0)

    private fun fichaBase(aprovada: Boolean = false, dados: String = dadosBase().toString()) = Ficha(
        id = "f-ed-1",
        grupo = "g-ed-1",
        produto = "Capital de giro",
        cliente = "Padaria Aurora Fictícia",
        versao = 1,
        dados = dados,
        data = 1_700_000_000_000L,
        aprovada = aprovada
    )

    @Test fun edicaoDeRascunhoPreservaNumerosVisualEGeraRevisaoMudouTexto() {
        val visual = JSONObject()
            .put("html", "<div id=\"app\"></div>")
            .put("css", "body{}")
            .put("js", "")
            .put("dadosIniciais", dadosBase())
        val pacote = JSONObject()
            .put("formato", PacoteHibrido.VERSAO)
            .put("visual", visual)
            .toString()
        val origem = fichaBase(aprovada = false, dados = pacote)
        val repo = RepositorioMemoria()
        val rev1 = registrarRevisao(repo, origem.grupo, origem.id, origem.dados)

        val resultado = aplicarEdicaoDeTexto(
            origem = origem,
            explicacao = "A parcela é fixa todo mês.",
            risco = "Atraso gera juros de mora.",
            fonte = "Tabela de taxas 2026"
        ) as ResultadoEdicaoTexto.Sucesso

        assertFalse(resultado.novaVersao)
        assertFalse(resultado.ficha.aprovada)
        assertNotNull(visualEmbutido(resultado.ficha.dados))

        val plano = registroPlano(resultado.ficha.dados)
        assertEquals("A parcela é fixa todo mês.", plano.getString("explicacao"))
        assertEquals("Atraso gera juros de mora.", plano.getString("risco"))
        assertEquals("Tabela de taxas 2026", plano.getString("fonte"))
        assertEquals(10000.0, plano.getDouble("valor"), 0.0)
        assertEquals(10, plano.getInt("prazo"))
        assertEquals(2.5, plano.getDouble("taxa"), 0.0)
        assertEquals("valor ÷ prazo", plano.getString("formula"))
        assertEquals(2, plano.getJSONArray("cenarios").length())

        val htmlPadrao = html(resultado.ficha)
        assertTrue(htmlPadrao.contains("A parcela é fixa todo mês."))
        val htmlHibrido = htmlParaLeitor(resultado.ficha)
        assertTrue(htmlHibrido.contains("<p id=\"texto\">A parcela é fixa todo mês.</p>"))
        assertTrue(htmlHibrido.contains("<p id=\"risco\">Atraso gera juros de mora.</p>"))
        assertTrue(htmlHibrido.contains("<p id=\"fonte\">Tabela de taxas 2026 "))

        val rev2 = registrarRevisao(repo, resultado.ficha.grupo, resultado.ficha.id, resultado.ficha.dados)
        val historico = Historico(repo, origem.grupo)
        val diff = historico.comparar(rev1, rev2)
        assertTrue(valoresAlterados(diff).isEmpty())
        assertEquals("Mudou texto", motivoEntre(rev1.conteudo, rev2.conteudo))
    }

    @Test fun edicaoDeAprovadoCriaNovoRascunhoSemAlterarOriginal() {
        val aprovada = fichaBase(aprovada = true)
        val copiaOriginal = aprovada.copy()

        val resultado = aplicarEdicaoDeTexto(
            origem = aprovada,
            explicacao = "Nova explicação direta.",
            risco = "Risco revisado.",
            fonte = "BCB atualizado",
            agora = 1_800_000_000_000L,
            novoId = { "f-ed-2" }
        ) as ResultadoEdicaoTexto.Sucesso

        assertTrue(resultado.novaVersao)
        assertEquals("f-ed-2", resultado.ficha.id)
        assertEquals(2, resultado.ficha.versao)
        assertFalse(resultado.ficha.aprovada)
        assertEquals(copiaOriginal, aprovada)
    }

    @Test fun camposVaziosBloqueiamSalvamentoComErroPorCampo() {
        val origem = fichaBase()
        val resultado = aplicarEdicaoDeTexto(origem, "   ", "", "  ")
        assertTrue(resultado is ResultadoEdicaoTexto.Invalido)
        val invalido = resultado as ResultadoEdicaoTexto.Invalido
        assertNotNull(invalido.erroExplicacao)
        assertNotNull(invalido.erroRisco)
        assertNotNull(invalido.erroFonte)
    }

    @Test fun editorAtualizaAvisoDeEscritaAoVivoEBloqueiaCampoVazioNaTela() {
        val origem = fichaBase()
        var salvo: Ficha? = null
        compose.setContent {
            MaterialTheme {
                var editando by remember { mutableStateOf(false) }
                var exp by remember { mutableStateOf("Vale ressaltar que a parcela é fixa.") }
                var rsc by remember { mutableStateOf("Risco original.") }
                var fnt by remember { mutableStateOf("BCB fictício") }
                var erroExp by remember { mutableStateOf<String?>(null) }
                var erroRsc by remember { mutableStateOf<String?>(null) }
                var erroFnt by remember { mutableStateOf<String?>(null) }
                val apontamentos = remember(exp, rsc) { revisarEscrita(exp, rsc) }

                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AvisoDeEscrita(
                        apontamentos = apontamentos,
                        cor = Color.Black,
                        aoReescrever = null,
                        aoEditarTexto = if (!editando) {
                            { editando = true }
                        } else {
                            null
                        }
                    )
                    if (editando) {
                        EditorTextoRevisao(
                            explicacao = exp,
                            risco = rsc,
                            fonte = fnt,
                            erroExplicacao = erroExp,
                            erroRisco = erroRsc,
                            erroFonte = erroFnt,
                            onExplicacao = {
                                exp = it
                                erroExp = null
                            },
                            onRisco = {
                                rsc = it
                                erroRsc = null
                            },
                            onFonte = {
                                fnt = it
                                erroFnt = null
                            },
                            onSalvar = {
                                when (val r = aplicarEdicaoDeTexto(origem, exp, rsc, fnt)) {
                                    is ResultadoEdicaoTexto.Invalido -> {
                                        erroExp = r.erroExplicacao
                                        erroRsc = r.erroRisco
                                        erroFnt = r.erroFonte
                                    }
                                    is ResultadoEdicaoTexto.Sucesso -> {
                                        salvo = r.ficha
                                        editando = false
                                    }
                                }
                            },
                            onCancelar = { editando = false }
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Este texto está com cara de IA").assertExists()
        compose.onNodeWithText("Editar texto").performClick()

        // Tentar salvar vazio bloqueia e mostra erro inline.
        compose.onNodeWithText("Explicação").performScrollTo().performTextReplacement("")
        compose.onNodeWithText("Salvar texto").performScrollTo().performClick()
        compose.onNodeWithText("Preencha a explicação antes de salvar.").assertExists()
        assertEquals(null, salvo)

        // Remover frase com cara de IA limpa o aviso ao vivo e permite salvar.
        compose.onNodeWithText("Explicação").performScrollTo().performTextReplacement("A parcela é fixa todo mês.")
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Este texto está com cara de IA").fetchSemanticsNodes().size)
        compose.onNodeWithText("Salvar texto").performScrollTo().performClick()
        assertNotNull(salvo)
        assertEquals("A parcela é fixa todo mês.", registroPlano(salvo!!.dados).getString("explicacao"))
    }
}
