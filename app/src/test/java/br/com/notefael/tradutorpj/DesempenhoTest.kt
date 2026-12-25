package br.com.notefael.tradutorpj

import br.com.notefael.tradutorpj.MarcoDesempenho.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** M58.3 · Instantes fictícios; nenhuma medição de aparelho. */
class DesempenhoTest {
    @Test fun separaProvedorRenderizacaoCapturaEControle() {
        val d = medirDuracoes(
            mapOf(
                PROVEDOR_INICIO to 1_000L,
                PROVEDOR_FIM to 31_000L,
                RENDER_INICIO to 31_100L,
                RENDER_FIM to 31_500L,
                CONTROLE_UTILIZAVEL to 31_900L,
                CAPTURA_INICIO to 40_000L,
                CAPTURA_FIM to 40_250L
            )
        )
        assertEquals(DuracoesDesempenho(30_000, 400, 250, 800), d)
    }

    @Test fun etapaIncompletaOuInvertidaFicaSemValor() {
        val d = medirDuracoes(mapOf(PROVEDOR_INICIO to 5L, RENDER_INICIO to 10L, RENDER_FIM to 20L, CAPTURA_INICIO to 30L, CAPTURA_FIM to 29L))
        assertNull(d.provedor)
        assertEquals(10L, d.renderizacao)
        assertNull(d.captura)
        assertNull(d.controle)
    }

    @Test fun registroPreservaPrimeiroControleEReiniciaLeituraSemApagarProvedor() {
        var relogio = 100L
        val r = RegistroDesempenho { relogio }
        r.marcar(PROVEDOR_INICIO)
        relogio = 500L
        r.marcar(PROVEDOR_FIM)
        relogio = 550L
        r.reiniciarLeitura()
        r.marcar(RENDER_INICIO)
        relogio = 700L
        r.marcar(RENDER_FIM)
        relogio = 750L
        r.marcar(CAPTURA_INICIO)
        relogio = 780L
        r.marcar(CAPTURA_FIM)
        r.marcarSeAusente(CONTROLE_UTILIZAVEL)
        relogio = 1200L
        r.marcarSeAusente(CONTROLE_UTILIZAVEL)

        assertEquals(DuracoesDesempenho(400L, 150L, 30L, 230L), r.duracoes())
        assertEquals("provedor=400ms render=150ms captura=30ms controle=230ms", r.resumo())

        r.reiniciarLeitura()
        assertEquals(DuracoesDesempenho(400L, null, null, null), r.duracoes())
    }
}
