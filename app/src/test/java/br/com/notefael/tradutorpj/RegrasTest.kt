package br.com.notefael.tradutorpj
import org.junit.Assert.*
import org.junit.Test

class RegrasTest {
    @Test fun rascunho() {
        val f = Ficha(grupo = "teste", produto = "Consórcio", cliente = "Exemplo", versao = 1, dados = "{}")
        assertThrows(IllegalArgumentException::class.java) { f.verificar() }
        f.copy(aprovada = true).verificar()
    }
}
