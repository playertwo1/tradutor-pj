package br.com.notefael.tradutorpj

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compatibility checks for the fictitious records and their legacy HTML renderer. */
class BaseLegadaTest {
    private fun exemplos(): JSONArray {
        val fixture = generateSequence(File(System.getProperty("user.dir")!!)) { it.parentFile }
            .map { File(it, "docs/reviews/exemplos-ficticios.json") }
            .first { it.isFile }
        return JSONArray(fixture.readText(Charsets.UTF_8))
    }

    @Test fun exemplosFicticiosContinuamValidosEComOsResultadosDeReferencia() {
        val registros = exemplos()
        assertEquals(2, registros.length())

        val esperados = mapOf("qa-0" to 1966.67, "qa-1" to 5013.63)
        for (i in 0 until registros.length()) {
            val ficha = registros.getJSONObject(i)
            val dados = JSONObject(ficha.getString("dados"))
            validar(dados)

            val resultado = resultadoEsperado(
                ficha.getString("produto"),
                dados.getDouble("valor"),
                dados.getInt("prazo"),
                dados.getDouble("taxa"),
                dados.optDouble("reserva", 0.0)
            )
            assertEquals(
                ficha.getString("grupo"),
                esperados[ficha.getString("grupo")]!!,
                resultado!!,
                0.005
            )
            assertTrue(dados.getString("formula").isNotBlank())
            assertTrue(dados.getString("calculo").isNotBlank())
        }
    }

    @Test fun htmlLegadoMantemComposicaoMemoriaAvisoEExecucaoAutocontida() {
        val registros = exemplos()
        val consorcio = registros.getJSONObject(0)
        val f = Ficha(
            grupo = consorcio.getString("grupo"),
            produto = consorcio.getString("produto"),
            cliente = consorcio.getString("cliente"),
            versao = consorcio.getInt("versao"),
            dados = consorcio.getString("dados"),
            data = consorcio.getLong("data")
        )

        val documento = html(f)
        assertTrue(documento.startsWith("<!doctype html><html lang=\"pt-BR\">"))
        assertTrue(documento.contains("Content-Security-Policy"))
        assertTrue(documento.contains("default-src 'none'"))
        assertTrue(documento.contains("Composição: crédito"))
        assertTrue(documento.contains("fundo de reserva"))
        assertTrue(documento.contains("aria-label"))
        assertTrue(documento.contains("Como calculei"))
        assertTrue(documento.contains(aviso))
        assertTrue(documento.contains("atualizar(!!evento)"))
        assertTrue(documento.contains("if(usuario&&(c||s||a||g)&&d.resultado!=null)d.resultado="))
        assertFalse(Regex("(?i)(src|href)\\s*=\\s*[\"']https?://").containsMatchIn(documento))
    }

    @Test fun htmlLegadoEscapaMarcacaoDoClienteAntesDeInserirDadosNoScript() {
        val exemplo = exemplos().getJSONObject(0)
        val f = Ficha(
            grupo = exemplo.getString("grupo"),
            produto = exemplo.getString("produto"),
            cliente = "</script><script>alert(1)</script>",
            versao = exemplo.getInt("versao"),
            dados = exemplo.getString("dados")
        )

        val documento = html(f)
        assertFalse(documento.contains("</script><script>alert(1)"))
        assertFalse(documento.contains("</script><script>"))
        assertTrue(documento.contains("textContent=d.produto+' · '+d.cliente"))
    }
}
