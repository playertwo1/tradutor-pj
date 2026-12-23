package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Integração pura (M37–M40) com o caso solar fictício. Sem Android, rede ou emulador. */
class LeitorCapitulosTest {
    private val modelo = CasoSolar.modelo()
    private val estado = modelo.inicial()
    private val roteiro = roteiroSolar()
    private val posicao = PosicaoLeitor.padrao(modelo)

    private fun payload(
        e: EstadoCapitulos = estado,
        operacao: OperacaoTemporal? = null,
        cenarios: Comparador = cenariosDePrazo(e)
    ) = payloadLeitor(e, roteiro, "Caso solar fictício", PosicaoLeitor.padrao(e.modelo), operacao, cenarios)

    private fun lista(a: JSONArray) = (0 until a.length()).map { a.get(it).toString() }

    /** Tabela independente: Price em BigDecimal, sem passar por conferir(). */
    private fun parcelaTabela(valor: String, taxaPercentual: String, prazo: Int): BigDecimal {
        val mc = MathContext(60)
        val i = BigDecimal(taxaPercentual).divide(BigDecimal(100), mc)
        val fator = BigDecimal.ONE.add(i).pow(prazo, mc)
        return BigDecimal(valor).multiply(i).multiply(fator).divide(fator.subtract(BigDecimal.ONE), mc)
            .setScale(2, RoundingMode.HALF_UP)
    }

    private fun texto(c: JSONObject, id: String): String {
        val valores = c.getJSONArray("valores")
        return (0 until valores.length()).map { valores.getJSONObject(it) }.first { it.getString("id") == id }.getString("texto")
    }

    @Test
    fun formatosDaMesmaNarrativaPreservamCustosRiscosLimitacoesEReferencias() {
        val formatos = payload().getJSONObject("formatos")
        assertEquals(setOf("infografico", "slides", "relatorio", "resumo"), formatos.keys().asSequence().toSet())
        val base = formatos.getJSONObject("relatorio")
        for (nome in formatos.keys().asSequence()) {
            val f = formatos.getJSONObject(nome)
            for (campo in listOf("custos", "riscos", "limitacoes", "referencias")) {
                assertEquals("$nome/$campo", lista(base.getJSONArray(campo)), lista(f.getJSONArray(campo)))
            }
            assertEquals(
                nome,
                modelo.capitulos.map { it.id },
                (0 until f.getJSONArray("secoes").length()).map {
                    f.getJSONArray("secoes").getJSONObject(it).getString("id")
                }
            )
        }
        assertTrue(lista(base.getJSONArray("riscos")).isNotEmpty())
        // O relatório traz o texto; o resumo, não.
        assertTrue(base.getJSONArray("secoes").getJSONObject(0).getString("texto").isNotBlank())
        assertEquals("", formatos.getJSONObject("resumo").getJSONArray("secoes").getJSONObject(0).getString("texto"))
    }

    @Test
    fun comparacao364860ConfereComTabelaIndependenteEAlterarUmNaoMudaOsOutros() {
        val antes = cenariosDePrazo(estado)
        assertEquals(listOf("prazo-36", "prazo-48", "prazo-60"), antes.cenarios.map { it.id })
        val json = payload(cenarios = antes).getJSONArray("cenarios")
        for ((i, prazo) in PRAZOS_COMPARADOS.withIndex()) {
            val esperado = UnidadeCapitulo.REAL_MES.formatar(parcelaTabela("30000", "1.50", prazo), 2)
            assertEquals("Parcela em $prazo meses", esperado, texto(json.getJSONObject(i), "parcela"))
            assertEquals("$prazo meses", json.getJSONObject(i).getString("rotulo"))
        }

        val depois = (antes.definirTexto("prazo-48", "prazo", "72") as EdicaoComparador.Aplicada).comparador
        val jsonDepois = payload(cenarios = depois).getJSONArray("cenarios")
        assertEquals(json.getJSONObject(0).toString(), jsonDepois.getJSONObject(0).toString())
        assertEquals(json.getJSONObject(2).toString(), jsonDepois.getJSONObject(2).toString())
        assertNotEquals(json.getJSONObject(1).toString(), jsonDepois.getJSONObject(1).toString())
        assertEquals("72 meses (editado)", jsonDepois.getJSONObject(1).getString("rotulo"))
        assertEquals(
            UnidadeCapitulo.REAL_MES.formatar(parcelaTabela("30000", "1.50", 72), 2),
            texto(jsonDepois.getJSONObject(1), "parcela")
        )
    }

    @Test
    fun edicaoNumericaRecusaForaDoLimiteERestauraOValorInicial() {
        val editado = (estado.definirTexto("investimento", "45.000,50") as Edicao.Aplicada).estado
        assertEquals("R$ 45.000,50", editado.leitura.valores.getValue("investimento").texto)
        assertNotEquals(
            texto(payload(editado).getJSONArray("cenarios").getJSONObject(1), "parcela"),
            texto(payload().getJSONArray("cenarios").getJSONObject(1), "parcela")
        )
        // Recusa com motivo e sem mudar o estado.
        val negada = editado.definirTexto("investimento", "999") as Edicao.Negada
        assertTrue(negada.motivo.contains("fora do limite"))
        val restaurado = (editado.restaurar("investimento") as Edicao.Aplicada).estado
        assertEquals(payload().getJSONArray("cenarios").toString(), payload(restaurado).getJSONArray("cenarios").toString())
    }

    @Test
    fun posicaoVoltaAoPadraoQuandoVersaoOuIdsNaoServem() {
        val salva = PosicaoLeitor("retorno", "slides", "prazo-60", 2)
        assertEquals(salva, PosicaoLeitor.reabrir(salva.paraJson(), modelo))
        val padrao = PosicaoLeitor.padrao(modelo)
        assertEquals(padrao, PosicaoLeitor.reabrir(null, modelo))
        assertEquals(padrao, PosicaoLeitor.reabrir("não é json", modelo))
        assertEquals(padrao, PosicaoLeitor.reabrir(JSONObject(salva.paraJson()).put("versao", 99).toString(), modelo))
        val parcial = PosicaoLeitor.reabrir(JSONObject(salva.paraJson()).put("capitulo", "inexistente").put("passo", -4).toString(), modelo)
        assertEquals(padrao.capitulo, parcial.capitulo)
        assertEquals("slides", parcial.formato)
        assertEquals(0, parcial.passo)
    }

    @Test
    fun linhaDoTempoConfereComTabelaIndependenteEMostraSoEstimativas() {
        val parcela = BigDecimal("1000.10")
        val receita = BigDecimal("1500.25")
        val desembolso = BigDecimal("2000")
        for (entrada in listOf(1, 4, 13, 24)) {
            val op = OperacaoTemporal(12, parcela, receita, entrada, horizonteMeses = 24, desembolsoInicial = desembolso)
            val etapas = payload(operacao = op).getJSONObject("tempo").getJSONArray("etapas")
            assertEquals(25, etapas.length())
            for (mes in 0..24) {
                val parcelasPagas = parcela.multiply(BigDecimal(minOf(mes, 12)))
                val recebido = receita.multiply(BigDecimal(maxOf(0, mes - entrada + 1)))
                val esperado = recebido - parcelasPagas - desembolso
                val e = etapas.getJSONObject(mes)
                assertEquals("entrada $entrada, mês $mes", UnidadeCapitulo.REAL.formatar(esperado, 2), e.getString("saldo"))
                assertEquals("estimativa", e.getString("natureza"))
                assertFalse(e.getBoolean("realizado"))
            }
        }
    }

    @Test
    fun retornoQueNuncaOcorreNaoViraPromessa() {
        val op = OperacaoTemporal(12, BigDecimal("1000.10"), BigDecimal("1500.25"), null, horizonteMeses = 24, desembolsoInicial = BigDecimal("2000"))
        val tempo = payload(operacao = op).getJSONObject("tempo")
        assertFalse(tempo.getBoolean("retorno"))
        assertTrue(tempo.getString("conclusao").contains("Não há retorno"))
        // Sem operação, a seção da linha do tempo não existe no payload.
        assertFalse(payload().has("tempo"))
    }

    @Test
    fun htmlEAutocontidoSemRedeComAvisoEPosicaoPersistivel() {
        val op = OperacaoTemporal(12, BigDecimal("1000.10"), BigDecimal("1500.25"), 4, horizonteMeses = 24)
        val html = htmlLeitorCapitulos(estado, roteiro, "Caso solar </script><b>fictício", posicao, op)
        assertTrue(html.contains("default-src 'none'"))
        assertFalse(Regex("(src|href)\\s*=\\s*[\"']?https?:", RegexOption.IGNORE_CASE).containsMatchIn(html))
        assertFalse(html.contains("fetch(") || html.contains("XMLHttpRequest"))
        // O "<" do título entra escapado, então só o script do leitor fecha a tag.
        assertEquals(1, Regex("</script>").findAll(html).count())
        assertTrue(html.contains("window.estadoLeitor"))
        assertTrue(html.contains("prefers-reduced-motion"))
        assertTrue(html.contains("touchstart") && html.contains("ArrowRight") && html.contains("id=\"avancar\""))
        for (id in listOf("tocar", "repetir", "passoAnt", "passoProx", "resumo")) assertTrue(id, html.contains("id=\"$id\""))
        // O aviso fixo (D15) e o selo de versão viajam no payload que o rodapé mostra.
        val dados = payload(operacao = op)
        assertEquals(aviso, dados.getString("aviso"))
        assertEquals(VERSAO_LEITOR_CAPITULOS, dados.getInt("versao"))
    }
}
