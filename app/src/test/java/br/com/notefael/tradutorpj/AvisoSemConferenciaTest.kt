package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AvisoSemConferenciaTest {
    @Test fun foraDoCatalogoAvisaQueNaoConferiu() {
        assertEquals(AVISO_SEM_CONFERENCIA, avisoSemConferencia("Expansão de loja"))
    }

    @Test fun produtoConferidoNaoAvisa() {
        produtos.forEach { assertNull(it, avisoSemConferencia(it)) }
    }
}
