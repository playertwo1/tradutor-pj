package br.com.notefael.tradutorpj

import org.junit.Assert.assertEquals
import org.junit.Test

/** O mesmo caminho da tela "Confira antes de gerar": leituraDaConferencia → camposInferidos. */
class ConferenciaTaxasTest {
    private fun tela(pedido: String) = camposInferidos(leituraDaConferencia("", pedido), "")

    private fun confere(pedido: String, taxa: String, reserva: String) {
        val c = tela(pedido)
        assertEquals(pedido, taxa to reserva, c.taxa.substringBefore(" ") to c.reserva)
    }

    @Test fun percentualDeReservaOuLanceNaoEhTaxa() {
        confere("Consórcio, taxa de administração 16%, reserva 2%", "16%", "2")
        confere("Consórcio, taxa de administração 16%, 2% de reserva", "16%", "2")
        confere("Consórcio, reserva 3%, taxa de administração 16%", "16%", "3")
        confere("Consórcio, 3% de fundo de reserva e 16% de taxa", "16%", "3")
        confere("Consórcio, taxa 16%, fundo de reserva de 3%.", "16%", "3")
        confere("Consórcio, taxa 16% e 30% de lance", "16%", "2")
        confere("Consórcio, taxa 16%, lance de 30%", "16%", "2")
        confere("Consórcio com reserva de 3 por cento", "", "3")
    }

    @Test fun pontoComUmaOuDuasCasasEhDecimal() {
        confere("Capital de giro, taxa 1.5% ao mês", "1,5%", "2")
        confere("Capital de giro, taxa 2.1 por cento ao mês", "2,1%", "2")
        confere("Capital de giro, 1.45% ao mês", "1,45%", "2")
        confere("Consórcio, taxa 16%, reserva 2.5%", "16%", "2,5")
    }

    @Test fun pontoEmValorEPrazo() {
        assertEquals("1,5 mil", tela("Capital de giro de R$ 1.5 mil").valor)
        assertEquals("80.000", tela("Capital de giro de R$ 80.000").valor)
        assertEquals("80.000,50", tela("Capital de giro de R$ 80.000,50").valor)
        assertEquals("1,5", tela("Capital de giro, prazo 1.5 meses").prazo)
    }
}
