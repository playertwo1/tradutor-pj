package br.com.notefael.tradutorpj

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** M35. Dados fictícios. */
class ConhecimentoTest {
    private val hoje = LocalDate.of(2026, 12, 12)
    private val a = SessaoConhecimento("atendimento-a")
    private val b = SessaoConhecimento("atendimento-b")
    private val temporaria = SessaoConhecimento("atendimento-a", temporaria = true)

    private fun novo(
        titulo: String,
        texto: String,
        validade: LocalDate? = LocalDate.of(2027, 12, 31),
        referencia: Boolean = false,
        colecao: String = "Consórcio"
    ) = MaterialNovo(titulo, colecao, "Manual fictício", texto, validade, referencia, autorizado = true)

    private fun BaseConhecimento.com(
        sessao: SessaoConhecimento, id: String, material: MaterialNovo, global: Boolean = false
    ) = (cadastrar(sessao, material, global, id) as ResultadoCadastro.Aceito).base

    private fun BaseConhecimento.lembrando(
        sessao: SessaoConhecimento, id: String, texto: String, geral: Boolean = false, fontes: List<String> = emptyList()
    ) = (memorizar(sessao, texto, geral, fontes, id = id) as ResultadoMemoria.Gravada).base

    private fun exemplo() = BaseConhecimento()
        .com(a, "global", novo("Guia de lance", "O lance embutido reduz o crédito liberado."), global = true)
        .com(a, "so-a", novo("Proposta Padaria Fictícia", "Lance combinado na assembleia de maio.", colecao = "Proposta A"))
        .com(b, "so-b", novo("Proposta Oficina Fictícia", "Lance livre previsto para junho.", colecao = "Proposta B"))

    private fun BaseConhecimento.ids(sessao: SessaoConhecimento, assunto: String = "lance") =
        consultar(sessao, assunto, hoje).trechos.map { it.materialId }.toSet()

    @Test fun atendimentoNaoRecuperaNemSugereMaterialDeOutro() {
        val base = exemplo()
        assertEquals(setOf("global", "so-a"), base.ids(a))
        assertEquals(setOf("global", "so-b"), base.ids(b))
        assertTrue(base.ids(b, "padaria maio").isEmpty())
        assertFalse("Proposta A" in base.colecoes(b))
        assertFalse(base.materiais(b).any { it.id == "so-a" })
        val erro = assertThrows(IllegalArgumentException::class.java) { base.removerFonte(b, "so-a") }
        assertEquals("Fonte desconhecida", erro.message)
    }

    @Test fun buscaIgnoraAcentosEPluralEDevolveTrechoLiteral() {
        val base = BaseConhecimento().com(
            a, "g", novo("Regras", "Primeira linha sem relação.\nA antecipação de recebíveis tem custo."), global = true
        )
        val trecho = base.consultar(a, "ANTECIPACAO custos", hoje).trechos.single()
        assertEquals("A antecipação de recebíveis tem custo.", trecho.texto)
        assertEquals(2, trecho.posicao)
        assertEquals("Regras · Manual fictício · válido até 31/12/2027 · trecho 2", trecho.citacao())
        assertTrue(base.consultar(a, "de para", hoje).trechos.isEmpty())
    }

    @Test fun estadosDosTrechos() {
        val base = BaseConhecimento()
            .com(a, "atual", novo("A", "prazo"), global = true)
            .com(a, "perto", novo("B", "prazo", validade = hoje.plusDays(5)), global = true)
            .com(a, "semdata", novo("C", "prazo", validade = null), global = true)
            .com(a, "velho", novo("D", "prazo", validade = hoje.minusDays(1)), global = true)
            .com(a, "ref", novo("E", "prazo", referencia = true), global = true)
            .com(a, "restrito", novo("F", "prazo"))
        val estados = base.consultar(a, "prazo", hoje).trechos.associate { it.materialId to it.estado }
        assertEquals(EstadoFonte.ATUALIZADO, estados["atual"])
        assertEquals(EstadoFonte.REVISAR, estados["perto"])
        assertEquals(EstadoFonte.REVISAR, estados["semdata"])
        assertEquals(EstadoFonte.DESATUALIZADO, estados["velho"])
        assertEquals(EstadoFonte.REFERENCIA, estados["ref"])
        assertEquals(EstadoFonte.RESTRITO, estados["restrito"])
    }

    @Test fun referenciaVencidaNaoGanhaVigenciaPorReutilizacao() {
        val base = BaseConhecimento()
            .com(a, "antiga", novo("Tabela antiga", "Taxa de administração.", hoje.minusYears(1), true), global = true)
            .lembrando(a, "m", "Usar a tabela antiga de taxa.", fontes = listOf("antiga"))
        repeat(2) {
            val relida = BaseConhecimento.deJson(base.paraJson())
            listOf(a, b).forEach { sessao ->
                val trecho = relida.consultar(sessao, "taxa", hoje).trechos.single()
                assertEquals(EstadoFonte.DESATUALIZADO, trecho.estado)
                assertTrue(trecho.vencido)
            }
        }
    }

    @Test fun temporariaNaoAlimentaMemoriaNemBaseGeral() {
        var base = exemplo().lembrando(a, "geral", "Explicar lance com exemplo.", geral = true)
        assertFalse(base.persistencia(temporaria).gravaMemorias)
        assertTrue(base.consultar(temporaria, "lance", hoje).memoriasUsadas.isEmpty())
        listOf(true, false).forEach { geral ->
            assertEquals(
                ResultadoMemoria.Recusada(RecusaMemoria.TEMPORARIA),
                base.memorizar(temporaria, "Lance da conversa.", geral)
            )
        }
        assertEquals(
            ResultadoCadastro.Recusado(RecusaCadastro.GLOBAL_EM_TEMPORARIA),
            base.cadastrar(temporaria, novo("T", "lance"), noIndiceGlobal = true)
        )
        base = base.com(temporaria, "efemero", novo("Rascunho", "Lance temporário."))
        assertTrue("efemero" in base.ids(temporaria))
        assertFalse("efemero" in base.ids(b))
        assertFalse(base.paraJson().contains("efemero"))
        assertFalse("efemero" in base.encerrar(temporaria).ids(a))
        assertTrue("so-a" in base.encerrar(temporaria).ids(a))
    }

    @Test fun inspecaoListaSomenteAsMemoriasUsadas() {
        val base = exemplo()
            .lembrando(a, "geral", "Explicar lance com exemplo.", geral = true)
            .lembrando(a, "de-a", "Este atendimento prefere lance fixo.")
            .lembrando(b, "de-b", "Este atendimento prefere lance livre.")
            .lembrando(a, "outro-tema", "Mostrar o prazo em meses.", geral = true)
        assertEquals(listOf("geral", "de-a"), base.consultar(a, "lance", hoje).memoriasUsadas.map { it.id })
        assertEquals(listOf("geral", "de-b"), base.consultar(b, "lance", hoje).memoriasUsadas.map { it.id })
        assertEquals(listOf("de-a"), base.esquecer(a, "geral").consultar(a, "lance", hoje).memoriasUsadas.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { base.esquecer(b, "de-a") }
    }

    @Test fun memoriaDesligadaNaoUsaNemGrava() {
        val base = exemplo().lembrando(a, "geral", "Explicar lance com exemplo.", geral = true).ligarMemoria(false)
        assertTrue(base.consultar(a, "lance", hoje).memoriasUsadas.isEmpty())
        assertEquals(ResultadoMemoria.Recusada(RecusaMemoria.DESLIGADA), base.memorizar(a, "Lance novo."))
        assertFalse(BaseConhecimento.deJson(base.paraJson()).memoriaLigada)
        assertEquals(1, base.ligarMemoria(true).consultar(a, "lance", hoje).memoriasUsadas.size)
    }

    @Test fun memoriaGeralNaoLevaFonteRestritaNemNomeDeCliente() {
        val base = exemplo()
        assertEquals(
            ResultadoMemoria.Recusada(RecusaMemoria.FONTE_INDISPONIVEL),
            base.memorizar(a, "Explicar lance.", geral = true, fontes = listOf("so-a"))
        )
        assertEquals(
            ResultadoMemoria.Recusada(RecusaMemoria.FONTE_INDISPONIVEL),
            base.memorizar(a, "Explicar lance.", fontes = listOf("so-b"))
        )
        assertEquals(
            ResultadoMemoria.Recusada(RecusaMemoria.TEXTO_RECUSADO),
            base.memorizar(a, "Padaria prefere lance.", geral = true, identidades = listOf("Padaria Fictícia"))
        )
    }

    @Test fun fonteRemovidaDeixaDeSerRecuperada() {
        val base = exemplo()
            .lembrando(a, "apoiada", "Lance embutido reduz o crédito.", geral = true, fontes = listOf("global"))
        assertEquals(1, base.consultar(b, "lance", hoje).memoriasUsadas.size)

        val semGlobal = base.removerFonte(a, "global")
        assertEquals(setOf("so-a"), semGlobal.ids(a))
        assertEquals(setOf("so-b"), semGlobal.ids(b))
        assertTrue(semGlobal.consultar(b, "lance", hoje).memoriasUsadas.isEmpty())

        val semA = BaseConhecimento.deJson(semGlobal.removerFonte(a, "so-a").paraJson())
        assertTrue(semA.ids(a).isEmpty())
        assertEquals(setOf("so-b"), semA.ids(b))
    }

    @Test fun cadastroRecusaNaoAutorizadoEVazio() {
        val base = BaseConhecimento()
        assertEquals(
            ResultadoCadastro.Recusado(RecusaCadastro.NAO_AUTORIZADO),
            base.cadastrar(a, novo("Ficha", "lance").copy(autorizado = false))
        )
        assertEquals(
            ResultadoCadastro.Recusado(RecusaCadastro.CAMPO_VAZIO),
            base.cadastrar(a, novo("Ficha", " "))
        )
    }

    @Test fun anexoEntraSoNoIndiceDoProprioAtendimento() {
        val anexo = Anexo(
            "x1", a.atendimentoId, "proposta.txt", "text/plain", TipoAnexo.TEXTO, OrigemAnexo.ARQUIVOS, 20,
            EstadoAnexo.PreviaPronta("Lance fictício do anexo.")
        )
        val base = BaseConhecimento()
        assertThrows(IllegalArgumentException::class.java) { base.cadastrarAnexo(b, anexo, "Propostas", autorizado = true) }
        val aceito = base.cadastrarAnexo(a, anexo, "Propostas", autorizado = true) as ResultadoCadastro.Aceito
        assertTrue(aceito.base.global.isEmpty())
        assertEquals(setOf("anexo:x1"), aceito.base.ids(a))
        assertTrue(aceito.base.ids(b).isEmpty())
        assertTrue(aceito.base.removerFonte(a, "anexo:x1").ids(a).isEmpty())
    }

    @Test fun jsonPreservaIndicesSeparados() {
        val base = exemplo().lembrando(a, "de-a", "Prefere lance fixo.")
        assertEquals(base, BaseConhecimento.deJson(base.paraJson()))
    }
}
