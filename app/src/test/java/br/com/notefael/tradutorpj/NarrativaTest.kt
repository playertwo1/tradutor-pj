package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrativaTest {
    private val estado = CasoSolar.modelo().inicial()
    private val roteiro = roteiroSolar()

    private fun gerar(formato: FormatoNarrativa) = gerarNarrativa(estado, roteiro, formato)

    @Test
    fun formatosDoMesmoEstadoPreservamResultadosCustosRiscosEReferencias() {
        val versoes = FormatoNarrativa.entries.map(::gerar)
        val base = versoes.first()
        for (v in versoes) {
            assertEquals(base.resultados, v.resultados)
            assertEquals(base.custos, v.custos)
            assertEquals(base.secoes.map { it.destaque }, v.secoes.map { it.destaque })
            val texto = v.textoCompleto()
            (v.riscos + v.limitacoes + v.referencias + v.aviso).forEach { assertTrue(texto.contains(it)) }
            v.custos.forEach { assertTrue(texto.contains("${it.rotulo}: ${it.texto}")) }
            v.secoes.forEach {
                assertTrue(listOf(it.titulo, it.pergunta, it.destaque.texto, it.legenda, it.transicao).all(String::isNotBlank))
                assertFalse(it.legenda.contains("{{"))
            }
        }
        val parcela = estado.leitura.valores.getValue("parcela").texto
        assertTrue(base.secoes[0].legenda.contains(parcela))
        assertEquals("Slide 2 de 3", gerar(FormatoNarrativa.SLIDES).posicao(1))
        assertTrue(gerar(FormatoNarrativa.SLIDES).descricaoAcessivel(1).startsWith("Slide 2 de 3: O que deixa de ser pago."))
    }

    @Test
    fun conversaoPedidaListaOCondensadoENaoMexeNoAprovado() {
        val aprovada = gerar(FormatoNarrativa.RELATORIO).copy(aprovada = true)
        val antes = aprovada.textoCompleto()
        val r = pedirConversao(aprovada, "Transforme o relatório em resumo") as PedidoNarrativa.Convertida
        val c = r.conversao
        assertEquals(FormatoNarrativa.RESUMO, c.derivada.formato)
        assertFalse(c.derivada.aprovada)
        assertTrue(c.original === aprovada)
        assertTrue(aprovada.aprovada)
        assertEquals(antes, c.original.textoCompleto())
        assertEquals(aprovada.custos, c.derivada.custos)
        assertEquals(aprovada.riscos, c.derivada.riscos)
        assertTrue(c.condensado.any { it.contains("texto corrido") })
        assertTrue(c.condensado.any { it.contains("Juros totais") })
        assertTrue(c.condensado.any { it.contains("gráfico") })
        // O destaque continua na seção: não pode constar como retirado.
        for (s in c.derivada.secoes) {
            assertTrue(c.condensado.none { it.startsWith("${s.titulo}: ") && "da seção" in it && s.destaque.rotulo in it })
        }
        assertTrue(c.condensado.filter { "da seção" in it }.all { ("saíram" in it) == ("," in it) })
        val slides = converterNarrativa(aprovada, FormatoNarrativa.SLIDES)
        assertEquals(3, slides.condensado.size)
        // Voltar ao relatório recupera o conteúdo sem reler o estado.
        assertEquals(aprovada.secoes, converterNarrativa(c.derivada, FormatoNarrativa.RELATORIO).derivada.secoes)
    }

    @Test
    fun pedidoSemFormatoUnicoERoteiroIncompletoSaoRecusados() {
        assertEquals(FormatoNarrativa.SLIDES, formatoPedido("transforme em slides"))
        assertEquals(FormatoNarrativa.INFOGRAFICO, formatoPedido("faça um infográfico"))
        assertNull(formatoPedido("deixa mais bonito"))
        assertNull(formatoPedido("transforme em slides ou relatório"))
        assertTrue(pedirConversao(gerar(FormatoNarrativa.SLIDES), "vira um vídeo") is PedidoNarrativa.Negada)
        for (ruim in listOf(
            roteiro.copy(secoes = roteiro.secoes.drop(1)),
            roteiro.copy(secoes = roteiro.secoes.map { it.copy(idDestaque = "lucro") }),
            roteiro.copy(secoes = roteiro.secoes.map { it.copy(transicao = " ") }),
            roteiro.copy(riscos = emptyList()),
            roteiro.copy(idsCusto = emptyList())
        )) {
            assertThrows(IllegalArgumentException::class.java) { gerarNarrativa(estado, ruim, FormatoNarrativa.SLIDES) }
        }
    }

    @Test
    fun navegacaoChegaAoMesmoCapituloEFonteAmpliadaNaoPerdePosicao() {
        val inicio = NavegacaoNarrativa.de(estado)
        val linear = inicio.proximo().proximo()
        val salto = inicio.saltar("retorno")
        val gesto = inicio.gesto(GestoLateral.PARA_ESQUERDA).gesto(GestoLateral.PARA_ESQUERDA)
        assertEquals("retorno", linear.idAtual)
        assertEquals(linear, salto)
        assertEquals(linear, gesto)
        assertEquals(linear, linear.proximo())
        assertEquals("despesas", linear.gesto(GestoLateral.PARA_DIREITA).idAtual)
        assertEquals(inicio, inicio.anterior())

        val ampliada = salto.voltarAoResumo().comEscala(2f)
        assertTrue(ampliada.noResumo && ampliada.fonteAmpliada)
        assertEquals("Resumo (parou na seção 3 de 3) · fonte ampliada em 200%", ampliada.indicador)
        assertEquals("retorno", ampliada.proximo().idAtual)
        assertEquals("Seção 3 de 3 · fonte ampliada em 200%", ampliada.retomar().indicador)
        assertThrows(IllegalArgumentException::class.java) { inicio.saltar("lucro") }
    }
}
