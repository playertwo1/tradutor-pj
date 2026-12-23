package br.com.notefael.tradutorpj

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** M65 · Revisor de escrita. Dados fictícios, sem rede e sem IA. */
class RevisorEscritaTest {
    private val natural =
        "A parcela fica em R$ 1.966,67 por mês, durante 120 meses. O consórcio junta empresas que pagam parcelas e, " +
            "a cada mês, algumas são contempladas por sorteio ou lance. O total pago chega a R$ 236 mil."
    private val riscos =
        "Não há data garantida de contemplação. Tributos, seguros e tarifas não entram na conta. O índice pode mudar a parcela."

    private fun motivos(explicacao: String, risco: String = "") = revisarEscrita(explicacao, risco).flatMap { it.motivos }

    private fun semAviso(explicacao: String, risco: String = "") = assertEquals(explicacao, emptyList<ApontamentoEscrita>(), revisarEscrita(explicacao, risco))

    @Test fun textoNaturalNaoAvisa() {
        semAviso(natural, riscos)
        semAviso("Isto é uma simulação, não é proposta oficial.")
        semAviso("O custo não é só a parcela.")
        semAviso("Este plano conta com fundo de reserva de 2%.")
    }

    @Test fun doisSinaisFracosNaMesmaFraseAvisam() {
        val aviso = revisarEscrita("A parcela é fixa. É uma solução robusta — crucial para a empresa.", "").single()
        assertEquals("Explicação", aviso.campo)
        assertEquals("É uma solução robusta — crucial para a empresa.", aviso.trecho)
        assertEquals(listOf("travessão ligando frases", "palavra inflada"), aviso.motivos)
        assertEquals("Risco", revisarEscrita("", "O crédito sai rápido, garantindo um caixa robusto.").single().campo)
        assertTrue(motivos("A linha é rápida, simples e segura, proporcionando caixa.").contains("três elogios em fila"))
    }

    @Test fun umSinalFracoSozinhoOuEmFrasesDiferentesNaoAvisa() {
        semAviso("A parcela é fixa — cabe no caixa.")
        semAviso("O crédito sai em parcelas, garantindo previsibilidade.")
        semAviso("A parcela é fixa — cabe no caixa. A linha é robusta.")
        semAviso("Ficam de fora tributos, seguros e tarifas — confirme antes.")
    }

    @Test fun sinaisFortesAvisamSozinhos() {
        for (texto in listOf(
            "O consórcio não é só uma compra, é um planejamento.",
            "Não se trata apenas de crédito, mas de planejamento.",
            "A linha não é apenas um empréstimo. É um fôlego para o caixa.",
            "Vale ressaltar que o lance não garante a contemplação.",
            "É importante destacar que há fundo de reserva.",
            "Vamos entender como a parcela é calculada.",
            "A parcela fica em R$ 1.966,67. Espero ter ajudado!",
            "Claro! Aqui está a explicação do consórcio."
        )) {
            assertTrue(texto, revisarEscrita(texto, "").isNotEmpty())
        }
        assertEquals(
            "A linha não é apenas um empréstimo. É um fôlego para o caixa.",
            revisarEscrita("A parcela é fixa. A linha não é apenas um empréstimo. É um fôlego para o caixa.", "").single().trecho
        )
    }

    @Test fun citacaoNomeFaixaERodapeNuncaSaoApontados() {
        semAviso("O cliente disse \"não é só preço, é vale ressaltar o robusto — crucial\" na reunião.")
        semAviso("O lema é “Espero ter ajudado” e «é importante destacar».")
        semAviso("A empresa Jornada Robusta — Ecossistema Ltda pediu a simulação.")
        semAviso("Robusto Móveis e a Padaria Jornada pediram a simulação.")
        semAviso("O prazo vai de 12–24 meses e o valor, de R$ 10 mil — R$ 20 mil, com taxa de 1,5% – 2%.")
        semAviso(aviso, aviso)
        semAviso("A parcela é fixa. $aviso")
        semAviso("Isto não é proposta nem oferta oficial — as condições não são robustas nem definitivas.")
    }

    @Test fun trechoLongoECortado() {
        val longa = "A parcela do plano, com os valores informados, ".repeat(8) + "vale ressaltar, muda com o índice."
        val trecho = revisarEscrita(longa, "").single().trecho
        assertTrue(trecho.length <= 162)
        assertTrue(trecho.contains("vale ressaltar"))
    }

    @Test fun pedidoDeReescritaCabeNoAjusteECitaOsTrechos() {
        val um = revisarEscrita("Vale ressaltar que a parcela é fixa.", "")
        assertTrue(pedidoDeReescrita(um).contains("Explicação: “Vale ressaltar que a parcela é fixa.”"))
        val muitos = revisarEscrita((1..30).joinToString(" ") { "Vale ressaltar o ponto número $it da conversa fictícia." }, "")
        val pedido = pedidoDeReescrita(muitos)
        assertEquals(30, muitos.size)
        assertTrue(pedido.length in 500..1_000)
        Ajuste.SoLinguagem(pedido)
    }

    private val origem =
        """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Vale ressaltar que a parcela é de R$ 1.966,67.","risco":"Sem garantia","fonte":"BCB","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""

    /** O mesmo caminho do botão: ajuste só de linguagem, com a conferência de números do texto. */
    private fun reescrever(resposta: String): Revisao {
        val repo = RepositorioMemoria()
        val base = registrarRevisao(repo, "g-padaria", "f-1", origem)
        val registro = registroPlano(origem)
        val apontado = revisarEscrita(registro.getString("explicacao"), registro.getString("risco"))
        val ajuste = Ajuste.SoLinguagem(pedidoDeReescrita(apontado))
        val historico = Historico(repo, "g-padaria")
        val constantes = conferirConstantes(base.conteudo, ajuste)
        val numeros = conferirNumerosDaReescrita(registro)
        val opcoes = Opcoes(maximoPedido = MAXIMO_CONTEXTO, conferir = { o -> constantes(o) ?: numeros(o) })
        val dados = solicitar(historico.contextoDoAjuste(base, ajuste), "Consórcio", "token", opcoes = opcoes, ia = Ia { _, _ -> resposta }) { "BCB" }
        return historico.ajustar(base, ajuste, conteudoDe(JSONObject(dados)))
    }

    @Test fun reescreverGeraNovaRevisaoComOsMesmosNumeros() {
        val nova = reescrever(origem.replace("Vale ressaltar que a parcela é de R$ 1.966,67.", "A parcela é de R$ 1.966,67 e o total, R$ 236 mil."))
        assertEquals(2, nova.numero)
        assertEquals(200000.0, nova.conteudo.valores.getValue("valor"), 0.0)
        assertTrue(revisarEscrita(nova.conteudo.texto, "").isEmpty())
    }

    @Test fun reescreverQueMudaNumeroERecusado() {
        val outroValor = origem.replace("\"prazo\":120", "\"prazo\":100").replace("1966.67}", "2360.0}")
        val outroNoTexto = origem.replace("R$ 1.966,67", "R$ 1.900,00")
        val outroCenario = origem.replace(
            "\"resultado\":",
            "\"cenarios\":[{\"nome\":\"A\",\"valor\":1000,\"prazo\":10,\"taxa\":1,\"formula\":\"f\",\"calculo\":\"c\"},{\"nome\":\"B\",\"valor\":1000,\"prazo\":20,\"taxa\":1,\"formula\":\"f\",\"calculo\":\"c\"}],\"resultado\":"
        )
        for (resposta in listOf(outroValor, outroNoTexto, outroCenario)) {
            assertThrows(RascunhoBloqueado::class.java) { reescrever(resposta) }
        }
    }
}
