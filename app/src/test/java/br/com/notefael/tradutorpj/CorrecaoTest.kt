package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

/** M10 · dados fictícios. O reparador simulado devolve respostas roteirizadas e registra cada pedido recebido. */
class CorrecaoTest {
    private class Reparo(private vararg val respostas: String) : Reparador {
        val pedidos = mutableListOf<String>()
        override fun reparar(pedido: String): String {
            pedidos += pedido
            return respostas[minOf(pedidos.size, respostas.size) - 1]
        }
    }

    private val diag = Diagnostico(Categoria.CALCULO, "visual.resultados[0].valorInicial", "Resultado deve conferir com a fórmula")
    private val validar: (String) -> Diagnostico? = { if (it.startsWith("OK")) null else diag }
    private var relogio = 0L
    private val agora = { relogio }

    @Test fun originalValidoNaoChamaOGerador() {
        val r = Reparo("OK")
        assertTrue(Correcao.executar("OK original", validar, r, agora) is Desfecho.Valido)
        assertTrue(r.pedidos.isEmpty())
    }

    @Test fun invalidaSeguidaDeValidaLiberaRevisaoHumanaEConservaDiagnostico() {
        val r = Reparo("ruim", "OK corrigido")
        val d = Correcao.executar("linha1\noriginal ruim", validar, r, agora) as Desfecho.AguardandoRevisao
        assertEquals(2, d.tentativas)
        assertEquals(diag, d.diagnosticoInicial)
        assertEquals("linha1\noriginal ruim", d.original)
        assertEquals("linha1\noriginal ruim", d.descartar())
        assertEquals("OK corrigido", d.aprovar())
        assertTrue(d.alteracoes.contains("- linha1") && d.alteracoes.contains("+ OK corrigido"))
    }

    @Test fun erroPersistenteParaNoLimiteEBloqueia() {
        val r = Reparo("ruim")
        val d = Correcao.executar("original ruim", validar, r, agora, Politica(maximoReparos = 2)) as Desfecho.Bloqueado
        assertEquals(MotivoBloqueio.LIMITE_REPAROS, d.motivo)
        assertEquals(2, r.pedidos.size)
        assertFalse(d.podeApresentar)
        assertFalse(d.podeCompartilhar)
        assertTrue(d.ajusteManualDisponivel)
        assertEquals("original ruim", d.original)
    }

    @Test fun pedidoDeReparoLevaSoODiagnostico() {
        val r = Reparo("ruim")
        Correcao.executar("segredo-do-original ruim", validar, r, agora)
        val p = r.pedidos.first()
        assertTrue(p.contains("CALCULO") && p.contains("visual.resultados[0].valorInicial"))
        assertFalse(p.contains("segredo-do-original"))
    }

    @Test fun cancelamentoAntesEDepoisDescartaResposta() {
        val r = Reparo("OK")
        val antes = Correcao.executar("ruim", validar, r, agora, cancelado = { true }) as Desfecho.Bloqueado
        assertEquals(MotivoBloqueio.CANCELADO, antes.motivo)
        assertTrue(r.pedidos.isEmpty())
        var chamadas = 0
        val depois = Correcao.executar("ruim", validar, r, agora, cancelado = { chamadas++ >= 1 }) as Desfecho.Bloqueado
        assertEquals(MotivoBloqueio.CANCELADO, depois.motivo)
        assertEquals(1, r.pedidos.size)
    }

    @Test fun prazoExcedidoDescartaRespostaTardia() {
        relogio = 0
        val lento = Reparador {
            relogio += 61_000
            "OK tarde"
        }
        val d = Correcao.executar("ruim", validar, lento, agora, Politica(prazoMs = 60_000)) as Desfecho.Bloqueado
        assertEquals(MotivoBloqueio.PRAZO, d.motivo)
    }

    @Test fun excecaoDoGeradorContaComoTentativa() {
        var n = 0
        val d = Correcao.executar(
            "ruim",
            validar,
            Reparador {
                n++
                throw java.io.IOException("sem rede")
            },
            agora,
            Politica(maximoReparos = 3)
        ) as Desfecho.Bloqueado
        assertEquals(3, n)
        assertEquals(3, d.tentativas)
    }

    @Test fun validadorQueFalhaViraDiagnosticoDeLeitura() {
        val d = Correcao.executar("x", { throw IllegalStateException("estourou") }, Reparo("y"), agora) as Desfecho.Bloqueado
        assertEquals(Categoria.LEITURA, d.diagnosticoInicial.categoria)
    }

    @Test fun diagnosticoNaoAceitaValores() {
        assertThrows(IllegalArgumentException::class.java) { Diagnostico(Categoria.LEITURA, "campo com espaço", "x") }
        assertThrows(IllegalArgumentException::class.java) { Diagnostico(Categoria.LEITURA, "valor=1000", "x") }
        assertThrows(IllegalArgumentException::class.java) { Politica(maximoReparos = 0) }
        assertThrows(IllegalArgumentException::class.java) { Politica(prazoMs = 10) }
    }
}
