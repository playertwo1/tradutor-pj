package br.com.notefael.tradutorpj

import android.app.Application
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardsExportRenderTest {
    @Test fun gravaSerieEImagemUnica() {
        val o = JSONObject().put("valor", 100000).put("prazo", 80).put("taxa", 18).put("reserva", 2)
            .put("explicacao", "Explicação fictícia do consórcio.").put("risco", "Risco fictício: contemplação sem data certa.")
            .put("fonte", "Fonte fictícia, 10/12/2026").put("formula", "f").put("calculo", "c")
        val f = Ficha(grupo = "g", produto = "Consórcio", cliente = "Padaria Exemplo", versao = 1, dados = o.toString(), aprovada = true)
        // Pasta de build: as imagens ficam disponíveis para conferência visual.
        val dir = File("build/cards-m45").apply { mkdirs() }
        val serie = gravarPngs(dir, f, montarCards(f, medidaAndroid()))
        val unica = gravarPngs(dir, f, listOf(montarImagemUnica(f, medidaAndroid()))).single()
        assertEquals(7, serie.size)
        assertEquals(serie.map { it.name }, serie.map { it.name }.sorted())
        for (arq in serie + unica) {
            val b = BitmapFactory.decodeFile(arq.path)
            assertEquals(CARD_LARGURA, b.width)
            val pixels = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            assertTrue("desenho vazio: ${arq.name}", pixels.count { it != Color.WHITE } > 1000)
        }
    }
}
