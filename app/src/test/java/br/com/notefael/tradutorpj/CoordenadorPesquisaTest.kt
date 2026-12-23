package br.com.notefael.tradutorpj

import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** M24–M28 · coordenador da jornada real. Dados fictícios, adaptadores falsos com contadores, sem rede nem login. */
class CoordenadorPesquisaTest {
    private val hoje = LocalDate.of(2026, 12, 14)

    private val selic = LeituraOficial(
        BigDecimal("14.90"),
        SerieOficial.SELIC.orgao,
        SerieOficial.SELIC,
        LocalDate.of(2026, 12, 1),
        LocalDate.of(2026, 12, 2)
    )

    private val dados = JSONObject()
        .put("explicacao", "Explicação fictícia").put("risco", "Risco fictício").put("fonte", "BCB").put("formula", "valor ÷ prazo")
        .put("calculo", "original").put("valor", 10000).put("prazo", 12).put("taxa", 2).put("reserva", 0).put("lance", 0)
        .put("resultado", 945.6).put("indices", textoDosIndices(listOf(ResultadoIndice.Confirmado(selic)))).toString()

    private val ficha = Ficha(
        id = "f1",
        grupo = "g",
        produto = "Capital de giro",
        cliente = "Padaria Aurora Fictícia",
        versao = 1,
        dados = dados,
        data = 1000L,
        aprovada = true
    )

    private fun repositorio(): RepositorioMemoria = RepositorioMemoria().also {
        it.gravar(Revisao("f1", "g", 1, null, conteudoDe(registroPlano(dados))))
    }

    private fun coordenador(
        busca: BuscaPublica = BuscaPublica { emptyList() },
        sgs: TransporteSgs = TransporteSgs { throw IOException("sem rede") },
        revisor: Revisor = Revisor { _, _ -> RespostaRevisor("ok") },
        repo: RepositorioRevisoes = repositorio()
    ) = CoordenadorPesquisa(busca, sgs, revisor, repo, { hoje })

    private fun achado(titulo: String, url: String, projecao: Boolean = false) = AchadoBruto(
        titulo,
        url,
        publicadaEm = LocalDate.of(2024, 12, 1),
        cobertura = Intervalo(LocalDate.of(2021, 1, 1), LocalDate.of(2024, 12, 31)),
        projecao = projecao
    )

    // ---------- M24 ----------

    @Test fun pesquisaChamaABuscaUmaVezPorQuestaoERegistraMotivosELacuna() {
        val chamadas = AtomicInteger()
        val busca = BuscaPublica {
            chamadas.incrementAndGet()
            listOf(
                achado("Série SGS 12", "https://api.bcb.gov.br/dados/serie/bcdata.sgs.12/dados"),
                achado("Blog de mercado", "https://blog.exemplo.com/cdi")
            )
        }
        val r = coordenador(busca = busca).pesquisarPedido("CDI histórico entre 2020 e 2024, só fontes oficiais, sem projeções")
        assertTrue(r.questoes.isNotEmpty())
        assertEquals(r.questoes.size, chamadas.get())
        assertTrue(r.restricoes.soOficiais)
        assertTrue(r.restricoes.semProjecoes)
        val decisoes = r.questoes.first().decisoes
        assertTrue(decisoes.first { "api.bcb" in it.fonte.achado.url }.incluida)
        val blog = decisoes.first { "blog" in it.fonte.achado.url }
        assertFalse(blog.incluida)
        assertTrue(blog.motivo.contains("só aceita fontes oficiais"))
        assertTrue(r.questoes.first().avisos.any { it.contains("01/01/2020") })
    }

    @Test fun pedidoVazioOuSemQuestaoNaoChamaABusca() {
        val chamadas = AtomicInteger()
        val c = coordenador(
            busca = BuscaPublica {
                chamadas.incrementAndGet()
                emptyList()
            }
        )
        assertTrue(c.pesquisarPedido("   ").aviso.isNotEmpty())
        assertTrue(c.pesquisarPedido("bom dia, tudo bem").questoes.isEmpty())
        assertEquals(0, chamadas.get())
    }

    @Test fun buscaIndisponivelViraAvisoENaoDadoInventado() {
        val chamadas = AtomicInteger()
        val busca = BuscaPublica {
            chamadas.incrementAndGet()
            throw IOException("sem rede")
        }
        val r = coordenador(busca = busca).pesquisarPedido("CDI histórico entre 2020 e 2024")
        assertTrue(chamadas.get() >= 1)
        assertTrue(r.questoes.all { q -> q.incluidas.isEmpty() && q.avisos.any { it.contains("Busca indisponível") } })
        // O adaptador SemAcesso falha do mesmo jeito (nesteAparelho agora usa a rede real e não entra em teste de unidade).
        val sem = CoordenadorPesquisa(SemAcesso.busca, SemAcesso.sgs, SemAcesso.revisor, RepositorioMemoria(), { hoje }, revisorConectado = false)
            .pesquisarPedido("CDI histórico entre 2020 e 2024")
        assertTrue(sem.questoes.all { it.incluidas.isEmpty() })
    }

    // ---------- Adaptadores reais com transporte SGS simulado: sem rede, com contagem de chamadas ----------

    /** Responde por URL, registra cada chamada e falha nas URLs de [falhas]. */
    private class SgsSimulado(private val respostas: Map<String, String>, private val falhas: Set<String> = emptySet()) : TransporteSgs {
        val urls = mutableListOf<String>()

        override fun obter(url: String): String {
            urls += url
            if (url in falhas) throw IOException("sem rede")
            return respostas[url] ?: throw IOException("URL inesperada: $url")
        }
    }

    private val urlSelicDataAntiga =
        "https://api.bcb.gov.br/dados/serie/bcdata.sgs.432/dados?formato=json&dataInicial=01/12/2026&dataFinal=01/12/2026"

    @Test fun buscaRealLeAsSeriesSuportadasSobDemandaEDizACoberturaDoPeriodo() {
        val periodo = Intervalo(LocalDate.of(2020, 1, 1), LocalDate.of(2024, 12, 31))
        val url = urlsSgs(SerieOficial.CDI, periodo).single()
        val sgs = SgsSimulado(mapOf(url to """[{"data":"01/01/2020","valor":"0.034"},{"data":"31/12/2024","valor":"0.040"}]"""))
        val c = coordenador(busca = BuscaSeriesSuportadas(sgs) { hoje }, sgs = sgs)

        // Montar o coordenador e ler o que já está gravado não consulta nada.
        assertEquals(listOf(selic), c.historicoDo(ficha))
        assertEquals(0, sgs.urls.size)

        val r = c.pesquisarPedido("CDI histórico entre 2020 e 2024, só fontes oficiais")
        assertEquals(listOf(url), sgs.urls)
        val q = r.questoes.single()
        val decisao = q.decisoes.single()
        assertTrue(decisao.incluida)
        assertEquals(ClasseFonte.API_OFICIAL, decisao.fonte.classe)
        assertEquals(LocalDate.of(2020, 1, 1), decisao.fonte.achado.cobertura!!.inicio)
        assertTrue(q.lacunas.isEmpty())
        assertTrue(separarHistoricoEProjecoes(r.questoes).projecoes.isEmpty())
    }

    @Test fun buscaRealSinalizaLacunaENaoInventaPontoQuandoASerieComecaDepois() {
        val periodo = Intervalo(LocalDate.of(2020, 1, 1), LocalDate.of(2024, 12, 31))
        val url = urlsSgs(SerieOficial.CDI, periodo).single()
        val sgs = SgsSimulado(mapOf(url to """[{"data":"02/01/2022","valor":"0.040"},{"data":"31/12/2024","valor":"0.041"}]"""))
        val q = coordenador(busca = BuscaSeriesSuportadas(sgs) { hoje })
            .pesquisarPedido("CDI histórico entre 2020 e 2024").questoes.single()
        assertEquals(1, sgs.urls.size)
        assertTrue(q.avisos.any { it.contains("Sem cobertura de 01/01/2020 a 01/01/2022") })
    }

    @Test fun buscaRealComFalhaOuCorpoIlegivelDerrubaAQuestaoSemFonteParcial() {
        val periodo = Intervalo(LocalDate.of(2020, 1, 1), LocalDate.of(2024, 12, 31))
        val url = urlsSgs(SerieOficial.CDI, periodo).single()
        for (sgs in listOf(SgsSimulado(emptyMap(), falhas = setOf(url)), SgsSimulado(mapOf(url to "<html>erro</html>")))) {
            val q = coordenador(busca = BuscaSeriesSuportadas(sgs) { hoje })
                .pesquisarPedido("CDI histórico entre 2020 e 2024").questoes.single()
            assertEquals(1, sgs.urls.size)
            assertTrue(q.incluidas.isEmpty())
            assertTrue(q.avisos.any { it.contains("Busca indisponível") })
        }
    }

    @Test fun atualizacaoCompletaCriaRascunhoNovoEPreservaOOriginal() {
        val sgs = SgsSimulado(
            mapOf(
                urlUltimo(SerieOficial.SELIC) to """[{"data":"15/12/2026","valor":"14.65"}]""",
                urlSelicDataAntiga to """[{"data":"01/12/2026","valor":"14.90"}]"""
            )
        )
        val c = coordenador(sgs = sgs)
        val copia = ficha.copy()

        val r = c.atualizarIndicadores(ficha, DecisaoReabertura.ATUALIZAR)
        // Uma consulta do último ponto e uma da data antiga (correção retrospectiva).
        assertEquals(listOf(urlUltimo(SerieOficial.SELIC), urlSelicDataAntiga), sgs.urls)
        val novo = r.rascunho!!
        assertFalse(novo.aprovada)
        assertTrue(novo.id != ficha.id)
        assertEquals(ficha.versao + 1, novo.versao)
        assertTrue(r.variacoes.single().atualizada)
        assertEquals(listOf(BigDecimal("14.65")), c.historicoDo(novo).map { it.valor })
        // O original e o aprovado continuam com o valor e a data de antes.
        assertEquals(copia, ficha)
        assertTrue(ficha.aprovada)
        assertEquals(listOf(selic), c.historicoDo(ficha))
    }

    @Test fun atualizacaoIncompletaEManterNaoSubstituemNadaEContamChamadas() {
        val sgs = SgsSimulado(
            mapOf(urlUltimo(SerieOficial.SELIC) to """[{"data":"15/12/2026","valor":"14.65"}]"""),
            falhas = setOf(urlSelicDataAntiga)
        )
        val c = coordenador(sgs = sgs)
        val copia = ficha.copy()

        val manter = c.atualizarIndicadores(ficha, DecisaoReabertura.MANTER)
        assertEquals(0, sgs.urls.size)
        assertNull(manter.rascunho)

        val r = c.atualizarIndicadores(ficha, DecisaoReabertura.ATUALIZAR)
        assertEquals(2, sgs.urls.size)
        assertNull(r.rascunho)
        assertTrue(r.aviso.contains("Nada foi substituído"))
        assertEquals(copia, ficha)

        // Recusa pelo gerente depois de ver a comparação: COMPARAR consulta, mas nunca devolve rascunho.
        val comparar = c.atualizarIndicadores(ficha, DecisaoReabertura.COMPARAR)
        assertNull(comparar.rascunho)
        assertEquals(copia, ficha)
    }

    @Test fun historicoEProjecaoFicamSeparados() {
        val busca = BuscaPublica {
            listOf(
                achado("Série SGS 12", "https://api.bcb.gov.br/dados/serie/bcdata.sgs.12/dados"),
                achado("Projeção de mercado", "https://api.bcb.gov.br/expectativas", projecao = true)
            )
        }
        val r = coordenador(busca = busca).pesquisarPedido("CDI histórico entre 2020 e 2024")
        val s = separarHistoricoEProjecoes(r.questoes)
        assertEquals(listOf("Série SGS 12"), s.historico.map { it.achado.titulo })
        assertEquals(listOf("Projeção de mercado"), s.projecoes.map { it.achado.titulo })
    }

    // ---------- M25 ----------

    @Test fun manterNaoConsultaEAtualizacaoSemAcessoNaoSubstituiNada() {
        val chamadas = AtomicInteger()
        val c = coordenador(
            sgs = TransporteSgs {
                chamadas.incrementAndGet()
                throw IOException("sem rede")
            }
        )
        val copia = ficha.copy()

        val manter = c.atualizarIndicadores(ficha, DecisaoReabertura.MANTER)
        assertEquals(0, chamadas.get())
        assertNull(manter.rascunho)

        val atualizar = c.atualizarIndicadores(ficha, DecisaoReabertura.ATUALIZAR, BigDecimal("3"))
        assertTrue(chamadas.get() > 0)
        assertNull(atualizar.rascunho)
        assertTrue(atualizar.falhas.isNotEmpty())
        assertTrue(atualizar.aviso.contains("Nada foi substituído"))
        assertEquals(copia, ficha)

        val historico = c.historicoDo(ficha)
        assertEquals(listOf(selic), historico)
        assertTrue(textoHistorico(historico.single()).contains("não é o valor de hoje"))
    }

    // ---------- M27 ----------

    @Test fun semPedidoZeroChamadasEComAutorizacaoUmaEmCadaDirecao() {
        for ((origem, outro) in listOf(GPT to GEM, GEM to GPT)) {
            val chamadas = AtomicInteger()
            val c = coordenador(
                revisor = Revisor { provedor, _ ->
                    chamadas.incrementAndGet()
                    RespostaRevisor("ok de $provedor")
                }
            )
            val previa = c.preverSegundaOpiniao(ficha, origem) as Previa.Pronta
            assertEquals(outro, previa.proposta.provedor)
            assertTrue(previa.proposta.aviso.contains("cota"))
            assertFalse(previa.proposta.dados.contains("Explicação fictícia"))
            assertFalse(previa.proposta.dados.contains("Aurora"))
            assertEquals(0, chamadas.get())

            val autorizacao = previa.proposta.autorizar()
            val d = c.pedirSegundaOpiniao(autorizacao) as DesfechoRevisao.Recebido
            assertEquals(1, chamadas.get())
            assertTrue(d.parecer.valePara(c.revisaoDo(ficha)!!))
            try {
                c.pedirSegundaOpiniao(autorizacao)
                fail("autorização usada duas vezes")
            } catch (_: IllegalStateException) {
            }
            assertEquals(1, chamadas.get())
        }
    }

    @Test fun semRevisaoRegistradaNaoHaPrevia() {
        val c = coordenador(repo = RepositorioMemoria())
        assertTrue(c.preverSegundaOpiniao(ficha, GPT) is Previa.SemRevisao)
    }

    @Test fun falhasDoRevisorNaoAlteramONada() {
        fun desfecho(revisor: Revisor, tempo: Long = 2000L, controle: ControleRevisao = ControleRevisao()): DesfechoRevisao {
            val c = coordenador(revisor = revisor)
            val p = (c.preverSegundaOpiniao(ficha, GPT) as Previa.Pronta).proposta
            return c.pedirSegundaOpiniao(p.autorizar(), controle, tempo)
        }
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.SEM_SESSAO), desfecho(Revisor { _, _ -> throw Falha(401) }))
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.INDISPONIVEL), desfecho(Revisor { _, _ -> throw Falha(503) }))
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.INDISPONIVEL), desfecho(SemAcesso.revisor))

        val trava = CountDownLatch(1)
        val lento = Revisor { _, _ ->
            trava.await(5, TimeUnit.SECONDS)
            RespostaRevisor("tarde")
        }
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.DEMOROU), desfecho(lento, tempo = 50L))

        val controle = ControleRevisao()
        Thread {
            Thread.sleep(50)
            controle.cancelar()
        }.start()
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.CANCELADO), desfecho(lento, tempo = 5000L, controle = controle))
        trava.countDown()
        assertEquals("Explicação fictícia", JSONObject(ficha.dados).getString("explicacao"))
    }

    // ---------- M28 ----------

    private fun parecer(vararg achados: AchadoAuditoria) = Parecer("g", "f1", GEM, "Resumo do revisor", achados.toList())

    private val cinco = arrayOf(
        AchadoAuditoria("c", Gravidade.CRITICO, "Parcela errada", "Recalculo difere", "Conferência", Mudanca("explicacao", "a", "crit")),
        AchadoAuditoria("a", Gravidade.ALTO, "Premissa sem prova", "Sem fonte", "Fonte"),
        AchadoAuditoria("m", Gravidade.MEDIO, "Risco omitido", "Inadimplência", "Norma"),
        AchadoAuditoria("b", Gravidade.BAIXO, "Texto longo", "Melhor clareza", "Estilo", Mudanca("explicacao", "a", "curto")),
        AchadoAuditoria("i", Gravidade.INFORMATIVO, "Outra explicação", "Alternativa", "Estilo")
    )

    @Test fun cincoGravidadesTemCincoTratamentosELoteNaoResolveCritico() {
        assertEquals(5, Gravidade.entries.map { rotuloGravidade(it) }.distinct().size)
        assertEquals(5, Gravidade.entries.map { it.tratamento }.distinct().size)
        val auditoria = coordenador().auditar(parecer(*cinco), ficha)!!
        assertEquals(listOf("b"), auditoria.aceitarEmLote())
        assertEquals(Situacao.PENDENTE, auditoria.situacao("c"))
        assertEquals(Situacao.APLICADO, auditoria.situacao("b"))
        assertTrue(auditoria.bloqueios().any { it.id == "c" })
        assertTrue(auditoria.bloqueios().any { it.id == "a" })
        assertFalse(auditoria.podeSeguirParaAprovacao())
        // A versão inicial não muda.
        assertEquals(ficha.dadosDoLeitor(), auditoria.dadosIniciais)
        assertEquals("Explicação fictícia", JSONObject(ficha.dados).getString("explicacao"))
    }

    @Test fun parecerDeOutraRevisaoNaoViraAuditoria() {
        val velho = Parecer("g", "r0", GEM, "antigo", emptyList())
        assertNull(coordenador().auditar(velho, ficha))
    }

    @Test fun debateRespeitaLimiteECancelamentoENaoDecideNada() {
        val chamadas = AtomicInteger()
        val c = coordenador(
            revisor = Revisor { _, _ ->
                chamadas.incrementAndGet()
                RespostaRevisor("sem conclusão")
            }
        )
        val auditoria = c.auditar(parecer(*cinco), ficha)!!
        val proposta = (c.preverSegundaOpiniao(ficha, GPT) as Previa.Pronta).proposta
        val ponto = auditoria.achados.first { it.id == "c" }

        val debate = c.debaterPonto(proporDebate(proposta, ponto).autorizar())
        assertEquals(MAXIMO_RODADAS_DEBATE, chamadas.get())
        assertEquals(Posicao.INCONCLUSIVO, debate.posicao)
        assertTrue(rotuloPosicao(debate.posicao).contains("continua visível"))
        assertTrue(auditoria.divergencias().any { it.id == "c" })

        chamadas.set(0)
        val retira = coordenador(
            revisor = Revisor { _, _ ->
                chamadas.incrementAndGet()
                RespostaRevisor("retiro", posicao = Posicao.RETIRA)
            }
        )
        val d2 = retira.debaterPonto(proporDebate(proposta, ponto).autorizar())
        assertEquals(1, chamadas.get())
        assertEquals(Posicao.RETIRA, d2.posicao)
        assertEquals(Situacao.PENDENTE, auditoria.situacao("c"))
    }

    // ---------- Revisor sobre o contrato Ia (sem rede, sem login: tudo simulado) ----------

    private val respostaValida = """{"resumo":"Confere","posicao":"MANTEM","achados":[
        {"id":"x1","gravidade":"MEDIO","achado":"Risco omitido","justificativa":"Inadimplência","referencia":"Norma","diferenca":null},
        {"id":"x2","gravidade":"BAIXO","achado":"Texto longo","justificativa":"Clareza","referencia":"Estilo",
         "diferenca":{"campo":"explicacao","antes":"a","depois":"curto"}}]}"""

    private fun desfechoComRevisor(revisor: Revisor): DesfechoRevisao {
        val c = coordenador(revisor = revisor)
        val p = (c.preverSegundaOpiniao(ficha, GPT) as Previa.Pronta).proposta
        return c.pedirSegundaOpiniao(p.autorizar(), tempoMaximoMs = 2000L)
    }

    @Test fun revisorSemSessaoNaoChamaAIaEFalhaComMotivo() {
        val chamadas = AtomicInteger()
        val revisor = revisorPelaIa(tokenDo = { null }, chamarIa = { _, _, _ ->
            chamadas.incrementAndGet()
            respostaValida
        })
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.SEM_SESSAO), desfechoComRevisor(revisor))
        assertEquals(0, chamadas.get())
    }

    @Test fun contaExcluidaNaoChamaAIa() {
        val chamadas = AtomicInteger()
        val revisor = revisorPelaIa(
            tokenDo = { "token-ficticio" },
            chamarIa = { _, _, _ ->
                chamadas.incrementAndGet()
                respostaValida
            },
            verificarConta = { _, _ -> throw ContaExcluida() }
        )
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.SEM_SESSAO), desfechoComRevisor(revisor))
        assertEquals(0, chamadas.get())
    }

    @Test fun revisorComSessaoChamaOContratoIaUmaVezEDevolveOParecerPresoARevisao() {
        val chamadas = AtomicInteger()
        val enviados = mutableListOf<String>()
        val revisor = revisorPelaIa(
            tokenDo = { provedor -> if (provedor == GEM) "token-ficticio" else null },
            chamarIa = { provedor, texto, token ->
                chamadas.incrementAndGet()
                enviados += "$provedor|$token|$texto"
                respostaValida
            },
            verificarConta = { _, _ -> }
        )
        val d = desfechoComRevisor(revisor) as DesfechoRevisao.Recebido
        assertEquals(1, chamadas.get())
        assertTrue(enviados.single().startsWith("$GEM|token-ficticio|"))
        // Só a cópia mínima sai: sem o texto do explicador nem o nome do cliente.
        assertFalse(enviados.single().contains("Explicação fictícia"))
        assertFalse(enviados.single().contains("Aurora"))
        assertEquals("Confere", d.parecer.resumo)
        assertEquals(listOf("x1", "x2"), d.parecer.achados.map { it.id })
        assertEquals(Mudanca("explicacao", "a", "curto"), d.parecer.achados.last().diferenca)
        assertTrue(d.parecer.valePara(coordenador().revisaoDo(ficha)!!))
    }

    @Test fun respostaForaDoFormatoViraFalhaENaoEAproveitada() {
        fun com(texto: String) = revisorPelaIa(tokenDo = { "t" }, chamarIa = { _, _, _ -> texto }, verificarConta = { _, _ -> })
        for (ruim in listOf(
            "não é json",
            """{"resumo":"ok","posicao":"TALVEZ","achados":[]}""",
            """{"resumo":"ok","achados":[{"id":"a","gravidade":"GRAVISSIMO","achado":"x","justificativa":"y","referencia":"z"}]}""",
            """{"resumo":"ok","achados":[
                {"id":"a","gravidade":"BAIXO","achado":"x","justificativa":"y","referencia":"z"},
                {"id":"a","gravidade":"BAIXO","achado":"x","justificativa":"y","referencia":"z"}]}"""
        )) {
            assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.INDISPONIVEL), desfechoComRevisor(com(ruim)))
        }
    }

    @Test fun semCofreOEnvioFicaDesligadoESemAcessoNaoDevolveParecer() {
        val c = CoordenadorPesquisa(SemAcesso.busca, SemAcesso.sgs, SemAcesso.revisor, repositorio(), { hoje }, revisorConectado = false)
        assertFalse(c.revisorConectado)
        assertEquals(DesfechoRevisao.Falhou(FalhaRevisao.INDISPONIVEL), desfechoComRevisor(SemAcesso.revisor))
    }

    // ---------- Gravar a cópia escolhida como rascunho novo ----------

    /** Produto sem fórmula conferida: a validação da cópia é só o formato, que não depende de cálculo aproximado. */
    private val fichaSemLaudo = ficha.copy(produto = "Produto fictício")

    @Test fun copiaValidadaViraRascunhoNovoSemTocarNoOriginalNemNoAprovado() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val auditoria = c.auditar(parecer(*cinco), fichaSemLaudo)!!
        auditoria.aceitar("c")
        auditoria.confirmarPremissa("a")
        assertTrue(auditoria.bloqueios().isEmpty())
        val copia = fichaSemLaudo.copy()

        val novo = (c.gravarCopiaComoRascunho(fichaSemLaudo, auditoria, novoId = "f2", agora = 2000L) as Gravacao.Gravada).rascunho
        assertEquals("f2", novo.id)
        assertEquals(2, novo.versao)
        assertEquals(2000L, novo.data)
        assertFalse(novo.aprovada)
        assertEquals("crit", JSONObject(novo.dados).getString("explicacao"))
        // O original e o aprovado ficam como estavam; a revisão anterior continua à parte.
        assertEquals(copia, fichaSemLaudo)
        assertTrue(fichaSemLaudo.aprovada)
        assertEquals("Explicação fictícia", JSONObject(fichaSemLaudo.dados).getString("explicacao"))
        assertEquals(2, repo.listar("g").size)
        assertEquals("f1", repo.listar("g").last().origemId)
        assertNotNull(c.revisaoDo(novo))
        assertEquals("f1", c.revisaoDo(fichaSemLaudo)!!.id)
        // O rascunho abre no mesmo leitor híbrido/legado que o app usa.
        PacoteHibrido.ler(novo.dados)
    }

    @Test fun copiaComBloqueioOuSemValidacaoNaoGravaNada() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val comCritico = c.auditar(parecer(*cinco), fichaSemLaudo)!!
        assertEquals(Gravacao.Recusada(MOTIVO_COPIA_BLOQUEADA), c.gravarCopiaComoRascunho(fichaSemLaudo, comCritico, novoId = "f2"))

        // Correção que quebra o formato (campo vazio) não passa nas validações repetidas.
        val vazio = c.auditar(
            parecer(AchadoAuditoria("v", Gravidade.BAIXO, "Apagar fonte", "teste", "teste", Mudanca("fonte", "BCB", " "))),
            fichaSemLaudo
        )!!
        vazio.aceitar("v")
        assertFalse(vazio.validacao().passou)
        assertEquals(Gravacao.Recusada(MOTIVO_COPIA_BLOQUEADA), c.gravarCopiaComoRascunho(fichaSemLaudo, vazio, novoId = "f3"))
        assertEquals(1, repo.listar("g").size)
    }

    // ---------- Gravação: IO, falha, reentrada, versão antiga e pacote híbrido ----------

    /** Repositório que anota em que thread foi tocado e falha sob comando. A falha acontece antes de qualquer escrita. */
    private class RepositorioRastreado(private val base: RepositorioRevisoes) : RepositorioRevisoes {
        val threads = ConcurrentLinkedQueue<Thread>()

        @Volatile var falharAoGravar = false

        @Volatile var falharAoListar = false

        override fun gravar(revisao: Revisao) {
            threads.add(Thread.currentThread())
            if (falharAoGravar) throw IOException("disco cheio")
            base.gravar(revisao)
        }

        override fun listar(atendimentoId: String): List<Revisao> {
            threads.add(Thread.currentThread())
            if (falharAoListar) throw IOException("banco indisponível")
            return base.listar(atendimentoId)
        }

        override fun aprovada(atendimentoId: String) = base.aprovada(atendimentoId)
        override fun marcarAprovada(atendimentoId: String, revisaoId: String) = base.marcarAprovada(atendimentoId, revisaoId)
    }

    private val sugestaoBaixa = AchadoAuditoria("b", Gravidade.BAIXO, "Texto longo", "Clareza", "Estilo", Mudanca("explicacao", "a", "curto"))

    /** Cópia de trabalho com uma diferença aceita, sobre [f]. */
    private fun auditoriaComDiferenca(c: CoordenadorPesquisa, f: Ficha = fichaSemLaudo): Auditoria = c.auditar(parecer(sugestaoBaixa), f)!!.also { it.aceitarEmLote() }

    @Test fun telasSoTocamORepositorioForaDaThreadDoChamador() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "io-teste") }
        try {
            val repo = RepositorioRastreado(repositorio())
            val revisor = Revisor { _, _ -> RespostaRevisor("ok", listOf(sugestaoBaixa)) }
            val c = CoordenadorPesquisa(
                BuscaPublica { emptyList() },
                TransporteSgs { throw IOException("sem rede") },
                revisor,
                repo,
                { hoje },
                io = executor.asCoroutineDispatcher()
            )
            val threadIo = executor.submit<Thread> { Thread.currentThread() }.get()
            assertTrue(Thread.currentThread() !== threadIo)
            runBlocking {
                val previa = c.preverEmIo(fichaSemLaudo, GPT).getOrThrow() as Previa.Pronta
                val consulta = c.consultarRevisorEmIo(previa.proposta.autorizar(), ControleRevisao(), fichaSemLaudo, 2000L).getOrThrow()
                assertFalse(consulta.leituraFalhou)
                val auditoria = consulta.auditoria!!
                auditoria.aceitarEmLote()
                assertTrue(c.gravarCopiaEmIo(fichaSemLaudo, auditoria).getOrThrow() is Gravacao.Gravada)
                assertTrue(c.atualizarEmIo(fichaSemLaudo, DecisaoReabertura.MANTER).isSuccess)
            }
            // Prévia, parecer e gravação leram ou gravaram, e nenhum fora da thread de IO.
            assertTrue(repo.threads.size >= 4)
            assertEquals(setOf(threadIo), repo.threads.toSet())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun falhaDoRepositorioVoltaComoValorEAGravacaoNaoDeixaMeiaRevisao() {
        val base = repositorio()
        val repo = RepositorioRastreado(base)
        val c = coordenador(repo = repo)
        val auditoria = auditoriaComDiferenca(c)

        repo.falharAoListar = true
        assertTrue(runBlocking { c.preverEmIo(fichaSemLaudo, GPT) }.isFailure)
        assertTrue(runBlocking { c.gravarCopiaEmIo(fichaSemLaudo, auditoria) }.isFailure)
        repo.falharAoListar = false

        repo.falharAoGravar = true
        assertTrue(runBlocking { c.gravarCopiaEmIo(fichaSemLaudo, auditoria) }.isFailure)
        assertEquals(1, base.listar("g").size)

        // Repositório de volta: a mesma cópia grava uma vez só. A falha não deixou revisão pela metade.
        repo.falharAoGravar = false
        assertTrue(runBlocking { c.gravarCopiaEmIo(fichaSemLaudo, auditoria) }.getOrThrow() is Gravacao.Gravada)
        assertEquals(2, base.listar("g").size)
    }

    @Test fun parecerRecebidoComRepositorioForaDoArNaoSePerdeNemViraParecerDeOutraRevisao() {
        val repo = RepositorioRastreado(repositorio())
        val revisor = Revisor { _, _ -> RespostaRevisor("ok", listOf(sugestaoBaixa)) }
        val c = coordenador(revisor = revisor, repo = repo)
        val previa = c.preverSegundaOpiniao(fichaSemLaudo, GPT) as Previa.Pronta
        repo.falharAoListar = true
        val consulta = runBlocking { c.consultarRevisorEmIo(previa.proposta.autorizar(), ControleRevisao(), fichaSemLaudo, 2000L) }.getOrThrow()
        assertTrue(consulta.desfecho is DesfechoRevisao.Recebido)
        assertNull(consulta.auditoria)
        assertTrue(consulta.leituraFalhou)
    }

    @Test fun gravarDuasVezesAMesmaCopiaGravaUmaSoERecusaAOutraComMotivo() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val auditoria = auditoriaComDiferenca(c)
        val primeira = c.gravarCopiaComoRascunho(fichaSemLaudo, auditoria)
        val segunda = c.gravarCopiaComoRascunho(fichaSemLaudo, auditoria)
        assertTrue(primeira is Gravacao.Gravada)
        assertEquals(Gravacao.Recusada(MOTIVO_REVISAO_MAIS_NOVA), segunda)
        assertEquals(2, repo.listar("g").size)
    }

    @Test fun gravacoesSimultaneasDaMesmaCopiaGravamNoMaximoUma() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val auditoria = auditoriaComDiferenca(c)
        val largada = CountDownLatch(1)
        val resultados = ConcurrentLinkedQueue<Gravacao>()
        val threads = List(4) {
            Thread {
                largada.await()
                resultados.add(c.gravarCopiaComoRascunho(fichaSemLaudo, auditoria))
            }
        }
        threads.forEach { it.start() }
        largada.countDown()
        threads.forEach { it.join(5000) }
        assertEquals(4, resultados.size)
        assertEquals(1, resultados.count { it is Gravacao.Gravada })
        assertEquals(2, repo.listar("g").size)
    }

    @Test fun partirDeVersaoAntigaNaoGravaNemRepeteNumeroDeVersao() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val auditoria = auditoriaComDiferenca(c)
        // Outro rascunho nasceu de f1 enquanto a tela estava aberta.
        registrarRevisao(repo, "g", "f9", JSONObject(dados).put("risco", "Risco novo").toString())
        assertEquals(2, repo.listar("g").size)

        assertEquals(Gravacao.Recusada(MOTIVO_REVISAO_MAIS_NOVA), c.gravarCopiaComoRascunho(fichaSemLaudo, auditoria))
        assertEquals(2, repo.listar("g").size)
    }

    @Test fun atualizarAPartirDeVersaoAntigaNaoCriaRascunhoQueRepeteAVersao() {
        val sgs = SgsSimulado(
            mapOf(
                urlUltimo(SerieOficial.SELIC) to """[{"data":"15/12/2026","valor":"14.65"}]""",
                urlSelicDataAntiga to """[{"data":"01/12/2026","valor":"14.90"}]"""
            )
        )
        val repo = repositorio()
        registrarRevisao(repo, "g", "f9", JSONObject(dados).put("risco", "Risco novo").toString())
        val r = coordenador(sgs = sgs, repo = repo).atualizarIndicadores(ficha, DecisaoReabertura.ATUALIZAR)
        assertNull(r.rascunho)
        assertEquals(MOTIVO_VERSAO_ANTIGA, r.aviso)
        // A comparação continua visível: só a criação do rascunho é recusada.
        assertTrue(r.variacoes.isNotEmpty())
    }

    @Test fun explicadorQueMudouDepoisDaAuditoriaRecusaESemDiferencaTambem() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val auditoria = auditoriaComDiferenca(c)
        val editada = fichaSemLaudo.copy(dados = JSONObject(dados).put("calculo", "ajustado depois").toString())
        assertEquals(MOTIVO_BASE_MUDOU, c.recusaDaCopia(editada, auditoria))
        assertEquals(Gravacao.Recusada(MOTIVO_BASE_MUDOU), c.gravarCopiaComoRascunho(editada, auditoria))
        assertNull(c.recusaDaCopia(fichaSemLaudo, auditoria))

        val semMudanca = c.auditar(parecer(AchadoAuditoria("i", Gravidade.INFORMATIVO, "Outra explicação", "Alternativa", "Estilo")), fichaSemLaudo)!!
        assertEquals(Gravacao.Recusada(MOTIVO_COPIA_SEM_DIFERENCA), c.gravarCopiaComoRascunho(fichaSemLaudo, semMudanca))
        assertEquals(1, repo.listar("g").size)
    }

    @Test fun copiaLegadaComNumerosNovosReabreComNumerosEMemoriaConsistentes() {
        val repo = repositorio()
        val c = coordenador(repo = repo)
        val auditoria = c.auditar(
            parecer(
                AchadoAuditoria("v", Gravidade.BAIXO, "Valor", "Conferência", "Contrato", Mudanca("valor", "10000", "12000")),
                AchadoAuditoria("r", Gravidade.BAIXO, "Resultado", "Conferência", "Contrato", Mudanca("resultado", "945.6", "1134.72")),
                AchadoAuditoria("f", Gravidade.BAIXO, "Cálculo", "Clareza", "Contrato", Mudanca("calculo", "original", "12000 ÷ 12 + juros"))
            ),
            fichaSemLaudo
        )!!
        assertEquals(listOf("v", "r", "f"), auditoria.aceitarEmLote())

        val novo = (c.gravarCopiaComoRascunho(fichaSemLaudo, auditoria, novoId = "f2") as Gravacao.Gravada).rascunho
        val registro = registroPlano(novo.dados)
        assertEquals(12000.0, registro.getDouble("valor"), 0.0)
        assertEquals(1134.72, registro.getDouble("resultado"), 0.0)
        // A revisão gravada, a leitura e a memória saem do mesmo registro: nada do número antigo sobra.
        assertEquals(12000.0, c.revisaoDo(novo)!!.conteudo.valores.getValue("valor"), 0.0)
        assertTrue(htmlParaLeitor(novo).contains("12000"))
        assertEquals("1134.72", origensDoExplicador(novo).first { it.campo == "resultado" }.valor)
        val folha = folhaDeFormulas(novo)
        assertTrue(folha.any { it.startsWith("valor = 12000 ·") })
        assertTrue(folha.contains("Cálculo: 12000 ÷ 12 + juros"))
        // O original e o aprovado continuam com o número de antes.
        assertEquals(10000.0, registroPlano(fichaSemLaudo.dados).getDouble("valor"), 0.0)
        assertTrue(fichaSemLaudo.aprovada)
    }

    @Test fun pacoteHibridoDoCasoSinteticoRecusaAGravacaoComMotivoENaoGravaNada() {
        val original = CasoSinteticoEstudo.criar().paraFicha(grupo = "g-caso", id = "caso1", data = 1000L)
        assertNotNull(visualEmbutido(original.dados))
        val repo = RepositorioMemoria().also { registrarRevisao(it, "g-caso", original.id, original.dados) }
        val c = coordenador(repo = repo)
        val parecerCaso = Parecer(
            "g-caso",
            "caso1",
            GEM,
            "Resumo do revisor",
            listOf(AchadoAuditoria("b", Gravidade.BAIXO, "Texto longo", "Clareza", "Estilo", Mudanca("explicacao", "a", "texto mais curto")))
        )
        val auditoria = c.auditar(parecerCaso, original)!!
        assertEquals(listOf("b"), auditoria.aceitarEmLote())
        assertEquals(listOf("explicacao"), auditoria.diferencas().map { it.campo })
        assertTrue(auditoria.validacao().passou)

        // O visual traz HTML, controles e script próprios que a cópia não reescreve: gravar não é demonstrável, então recusa.
        assertEquals(MOTIVO_HIBRIDO, c.recusaDaCopia(original, auditoria))
        assertEquals(Gravacao.Recusada(MOTIVO_HIBRIDO), c.gravarCopiaComoRascunho(original, auditoria, novoId = "caso2"))
        assertEquals("caso1", repo.listar("g-caso").single().id)
    }

    // ---------- M26: origem por número, folha de fórmulas e gráfico ----------

    @Test fun cadaNumeroTemOrigemEAFolhaMostraFormulaEFonte() {
        val origens = origensDoExplicador(ficha)
        assertEquals(OrigemNumero.INFORMADA, origens.first { it.campo == "valor" }.origem)
        assertEquals(OrigemNumero.CALCULADA, origens.first { it.campo == "resultado" }.origem)
        val oficial = origens.single { it.origem == OrigemNumero.OFICIAL }
        assertTrue(oficial.campo.contains("432"))
        assertTrue(oficial.detalhe.contains("não é o valor de hoje"))
        // Índice sem valor não vira número: aparece como não confirmado.
        val semValor = ficha.copy(dados = JSONObject(ficha.dados).put("indices", "Aviso: Selic SGS 432 indisponível. Sem valor.").toString())
        assertTrue(origensDoExplicador(semValor).any { it.origem == OrigemNumero.NAO_CONFIRMADA })
        assertTrue(origensDoExplicador(semValor).none { it.origem == OrigemNumero.OFICIAL })

        val folha = folhaDeFormulas(ficha)
        assertTrue(folha.contains("Fórmula: valor ÷ prazo"))
        assertTrue(folha.contains("Cálculo: original"))
        assertTrue(folha.any { it.startsWith("resultado = ") && it.contains("Calculada pelo app") })
        assertTrue(folha.any { it.startsWith("Conferência: ") })
    }

    @Test fun hipotesesAlteradasNaCopiaFicamRotuladasENaoGravadas() {
        val auditoria = coordenador().auditar(parecer(*cinco), ficha)!!
        auditoria.aceitar("c")
        val hipoteses = origensDaCopia(auditoria)
        assertEquals(listOf("explicacao"), hipoteses.map { it.campo })
        assertEquals(OrigemNumero.HIPOTETICA, hipoteses.single().origem)
        assertTrue(hipoteses.single().detalhe.contains("Não gravado"))
    }

    @Test fun graficoEscalaCadaSerieEMantemRotuloComSerieDataEUnidade() {
        val anterior = selic.copy(valor = BigDecimal("7.45"), dataReferencia = LocalDate.of(2026, 11, 1))
        val ipca = LeituraOficial(BigDecimal("0.50"), SerieOficial.IPCA.orgao, SerieOficial.IPCA, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 2))
        val barras = barrasDoHistorico(listOf(selic, anterior, ipca))
        assertEquals(listOf(0.5f, 1f, 1f), barras.map { it.fracao })
        assertTrue(barras.first().rotulo.contains("Selic") && barras.first().rotulo.contains("01/11/2026") && barras.first().rotulo.contains("% a.a."))
        assertTrue(barras.last().rotulo.contains("IPCA") && barras.last().rotulo.contains("% a.m."))
        assertTrue(barrasDoHistorico(emptyList()).isEmpty())
    }

    @Test fun periodoDaConsultaSoSaiDoSufixoDaExtracao() {
        assertEquals(Intervalo(LocalDate.of(2020, 1, 1), LocalDate.of(2024, 12, 31)), periodoDaConsulta("CDI histórico 2020-2024"))
        assertNull(periodoDaConsulta("CDI histórico"))
        assertNull(periodoDaConsulta("Resolução 4966-2021 sobre CDI"))
    }
}
