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
}
