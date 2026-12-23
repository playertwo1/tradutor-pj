package br.com.notefael.tradutorpj

import org.junit.Assert.*
import org.junit.Test

/** M09 · dados fictícios. O provedor simulado nunca é chamado pelo histórico: só o app o faz, com o contexto devolvido. */
class RevisoesTest {
    private var seq = 0
    private fun historico(repo: RepositorioRevisoes = RepositorioMemoria(), at: String = "at-A") = Historico(repo, at) { "r${++seq}" }

    private val base = Conteudo(
        texto = "A prestação é de R$ 5.013,63 por mês.",
        premissas = listOf("Taxa de 1,45% ao mês", "Prazo de 60 meses"),
        valores = mapOf("taxa" to 1.45, "prazo" to 60.0, "valor" to 200000.0),
        cenarios = listOf(Cenario("base", mapOf("taxa" to 1.45)))
    )

    @Test fun soLinguagemConservaValoresPremissasECenarios() {
        val h = historico()
        val r1 = h.iniciar(base)
        val r2 = h.ajustar(r1, Ajuste.SoLinguagem("Mude só a linguagem"), base.copy(texto = "Você paga cerca de R$ 5.013,63 por mês."))
        assertEquals(2, r2.numero)
        assertEquals(r1.id, r2.origemId)
        assertEquals(listOf("texto"), h.comparar(r1, r2).map { it.campo })
        assertEquals(r1.conteudo.valores, r2.conteudo.valores)
    }

    @Test fun soLinguagemQueAlteraTaxaEhRecusadoSemGravar() {
        val h = historico()
        val r1 = h.iniciar(base)
        val ruim = base.copy(texto = "Nova redação", valores = base.valores + ("taxa" to 1.6))
        assertThrows(IllegalArgumentException::class.java) { h.ajustar(r1, Ajuste.SoLinguagem("Mude só a linguagem"), ruim) }
        assertEquals(1, h.revisoes().size)
    }

    @Test fun novoCenarioGeraRevisaoRastreavelEsoAcrescentaAoFim() {
        val h = historico()
        val r1 = h.iniciar(base)
        val extra = Cenario("juros menores", mapOf("taxa" to 1.1))
        val ajuste = Ajuste.NovoCenario("Adicione um cenário", extra)
        val r2 = h.ajustar(r1, ajuste, base.copy(cenarios = base.cenarios + extra))
        assertEquals(r1.id, r2.origemId)
        assertEquals(listOf("cenarios"), h.comparar(r1, r2).map { it.campo })
        assertThrows(IllegalArgumentException::class.java) { h.ajustar(r2, ajuste, r2.conteudo.copy(cenarios = emptyList())) }
        assertThrows(IllegalArgumentException::class.java) { h.ajustar(r2, ajuste, r2.conteudo.copy(premissas = listOf("outra"))) }
    }

    @Test fun originalAprovadoMantemOConteudo() {
        val h = historico()
        val r1 = h.iniciar(base)
        h.aprovar(r1.id)
        val antes = h.aprovada()!!.conteudo
        h.ajustar(r1, Ajuste.SoLinguagem("Mais formal"), base.copy(texto = "Prestação estimada: R$ 5.013,63."))
        assertEquals(antes, h.aprovada()!!.conteudo)
        assertEquals(base, h.reabrir(r1.id).conteudo)
        assertEquals(2, h.ultimaValida().numero)
    }

    @Test fun reiniciarNoMeioDoAjusteRecuperaUltimaRevisaoValida() {
        val repo = RepositorioMemoria()
        val h = historico(repo)
        val r1 = h.iniciar(base)
        val r2 = h.ajustar(r1, Ajuste.SoLinguagem("Simplifique"), base.copy(texto = "Prestação de R$ 5.013,63."))
        runCatching { h.ajustar(r2, Ajuste.SoLinguagem("Quebra"), r2.conteudo.copy(valores = emptyMap())) }
        // "Reinício": novo objeto sobre o mesmo repositório. Nada depende de memória da tela.
        val depois = historico(repo)
        assertEquals(r2, depois.ultimaValida())
        assertEquals(r1.id, depois.ultimaValida().origemId)
    }

    @Test fun reabrirRevisaoAnteriorNaoSobrescreveAAtual() {
        val h = historico()
        val r1 = h.iniciar(base)
        val r2 = h.ajustar(r1, Ajuste.SoLinguagem("Outra redação"), base.copy(texto = "Texto novo"))
        assertEquals(r1, h.reabrir(r1.id))
        assertEquals(r2, h.ultimaValida())
    }

    @Test fun atendimentosNaoMisturamRevisoes() {
        val repo = RepositorioMemoria()
        val a = historico(repo, "at-A")
        val b = historico(repo, "at-B")
        val ra = a.iniciar(base.copy(texto = "Marcador ALFA fictício"))
        val rb = b.iniciar(base.copy(texto = "Marcador BETA fictício"))
        val contexto = b.contextoDoAjuste(rb, Ajuste.SoLinguagem("Mude só a linguagem"))
        assertTrue(contexto.contains("BETA"))
        assertFalse(contexto.contains("ALFA"))
        assertThrows(IllegalArgumentException::class.java) { b.comparar(ra, rb) }
        assertThrows(IllegalArgumentException::class.java) { b.ajustar(ra, Ajuste.SoLinguagem("x"), ra.conteudo) }
    }

    @Test fun contextoTrazSoOPermitidoEListaConstantes() {
        val h = historico()
        val r1 = h.iniciar(base)
        val c = h.contextoDoAjuste(r1, Ajuste.SoLinguagem("Mude só a linguagem"))
        assertTrue(c.contains("Mude só a linguagem"))
        assertTrue(c.contains("valor:taxa"))
        assertTrue(c.contains("taxa = 1.45"))
        assertFalse(c.contains(r1.id))
    }

    @Test fun respostaTardiaOuCanceladaNaoAlteraOAtendimentoAtivo() {
        val p = Pedidos()
        p.ativar("at-A")
        val p1 = p.iniciar()
        p.cancelar()
        assertFalse(p.aceitar(p1))
        val p2 = p.iniciar()
        val p3 = p.iniciar()
        assertFalse(p.aceitar(p2))
        assertTrue(p.aceitar(p3))
        assertFalse(p.aceitar(p3))
        val p4 = p.iniciar()
        p.ativar("at-B")
        assertFalse(p.aceitar(p4))
        assertThrows(IllegalStateException::class.java) { Pedidos().iniciar() }
    }

    @Test fun restaurarComoRascunhoCriaNovaRevisaoSemAlterarHistoricoNemAprovada() {
        val h = historico()
        val r1 = h.iniciar(base)
        val r2 = h.ajustar(r1, Ajuste.SoLinguagem("Mais direto"), base.copy(texto = "Versão 2 mais direta."))
        h.aprovar(r2.id)
        val r3 = h.ajustar(r2, Ajuste.SoLinguagem("Outro tom"), base.copy(texto = "Versão 3 indesejada."))

        // Reabrir continua somente leitura e não muda ultimaValida
        val vista = vistaReaberta(h, r2.id)
        assertEquals(r2.id, vista.id)
        assertEquals(r2.numero, vista.numero)
        assertEquals(r3.numero, vista.atualNumero)
        assertFalse(vista.atual)
        assertTrue(vista.aprovada)
        assertEquals(r3, h.ultimaValida())

        // Restaurar r2 cria r4 com origemId = r2.id, mesmo conteúdo, sem alterar aprovada()
        val r4 = h.restaurarComoRascunho(r2.id)
        assertEquals(4, r4.numero)
        assertEquals(r2.id, r4.origemId)
        assertEquals(r2.conteudo, r4.conteudo)
        assertEquals(r2, h.aprovada())
        assertEquals(4, h.revisoes().size)
        assertEquals(r4, h.ultimaValida())

        // linhasDoHistorico rotula r4 como restaurada da revisão 2
        val linhas = linhasDoHistorico(h.revisoes(), emptyMap(), h.aprovada()?.id)
        val linha4 = linhas.last()
        assertEquals("Restaurada da revisão 2", linha4.motivo)
        assertTrue(linha4.atual)
        assertFalse(linha4.aprovada)

        // Revisão atual reaberta marca atual = true
        assertTrue(vistaReaberta(h, r4.id).atual)
    }
}
