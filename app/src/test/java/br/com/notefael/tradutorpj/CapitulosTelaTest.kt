package br.com.notefael.tradutorpj

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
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

/** M37–M39 · Edição numérica dos capítulos. No Robolectric a WebView não carrega; a página é conferida no emulador. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CapitulosTelaTest {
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

    private val f = Ficha(
        grupo = "g",
        produto = "Consórcio",
        cliente = "Padaria Aurora",
        versao = 1,
        aprovada = true,
        dados = JSONObject().put("valor", 200000).put("prazo", 120).put("taxa", 16).put("reserva", 2).put("lance", 20)
            .put("explicacao", "e").put("risco", "r").put("fonte", "f").put("formula", "f").put("calculo", "c").toString()
    )
    private val posicao = mutableStateOf<String?>(null)
    private var dados by mutableStateOf(f.dadosDoLeitor())

    private fun abrir() = tela.setContent { MaterialTheme { Column { CapitulosTela(f, dados, false, posicao, { dados = it }, {}) } } }

    @Test fun mudarValoresRecusaForaDoLimiteAplicaERestaura() {
        abrir()
        tela.onNodeWithText("Cenário: valores aprovados").assertExists()
        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Prazo (meses)").performTextReplacement("900")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.onNodeWithText("fora do limite", substring = true).assertExists()
        assertEquals(120, JSONObject(dados).getInt("prazo"))

        tela.onNodeWithText("Prazo (meses)").performTextReplacement("100")
        tela.onNodeWithText("Aplicar").performScrollTo().performClick()
        tela.waitForIdle()
        assertEquals(100, JSONObject(dados).getInt("prazo"))
        tela.onNodeWithText("Cenário: exploração").assertExists()

        tela.onNodeWithText("Mudar valores").performClick()
        tela.onNodeWithText("Voltar aos valores aprovados").performScrollTo().performClick()
        tela.waitForIdle()
        assertEquals(120, JSONObject(dados).getInt("prazo"))
        tela.onNodeWithText("Cenário: valores aprovados").assertExists()
    }
}
