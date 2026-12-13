package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Test

class FilaImportacaoTest {
    @Test fun importarPreencheETerminarOuCancelarEsvazia() {
        val fila = filaApos(emptyList(), PassoFila.Importou(listOf("a", "b")))
        assertEquals(listOf("a", "b"), fila)
        assertEquals(emptyList<String>(), filaApos(fila, PassoFila.TerminouOuCancelou))
    }

    @Test fun abrirOutraFichaEsvaziaEReabrirAMesmaMantem() {
        val fila = listOf("a", "b")
        assertEquals(fila, filaApos(fila, PassoFila.AbriuFicha("a")))
        assertEquals(emptyList<String>(), filaApos(fila, PassoFila.AbriuFicha("aprovado")))
        assertEquals(emptyList<String>(), filaApos(emptyList(), PassoFila.AbriuFicha("a")))
    }

    @Test fun aprovarAvancaENoUltimoAFilaTermina() {
        assertEquals(listOf("b"), filaApos(listOf("a", "b"), PassoFila.Aprovou))
        assertEquals(emptyList<String>(), filaApos(listOf("b"), PassoFila.Aprovou))
        assertEquals(emptyList<String>(), filaApos(emptyList(), PassoFila.Aprovou))
    }
}
