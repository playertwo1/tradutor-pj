package br.com.notefael.tradutorpj

import android.app.Application
import java.time.LocalDate
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Dados fictícios. Sem Room, rede, arquivo ou login. */
class ColecoesTest {
    private val hoje = LocalDate.of(2026, 12, 12)

    private fun ficha(
        id: String,
        grupo: String = "g-$id",
        produto: String = "Consórcio",
        cliente: String = "Oficina Boreal",
        aprovada: Boolean = true,
        versao: Int = 1,
        data: Long = 1_700_000_000_000,
        dados: String = "{}"
    ) = Ficha(id, grupo, produto, cliente, versao, dados, data, 2, 3, aprovada)

    private fun indices(referencia: String) = "Banco Central do Brasil (Copom) · SGS 432 Selic · 10.5 % a.a. · referência $referencia · obtido $referencia · confirmado"

    @Test
    fun colecoesSobrevivemAoReinicio() {
        val estado = incluirNaColecao(
            incluirNaColecao(
                criarColecao(criarColecao(EstadoColecoes(), "Visitas", id = "c1"), "Mesa", id = "c2"),
                "c1",
                "g-aurora"
            ),
            "c2",
            "g-aurora"
        )
        val json = gravarColecoes(estado)
        val lido = lerColecoes(json)
        assertEquals(estado, lido)
        assertTrue(json.contains("g-aurora"))
        assertFalse(json.contains("Padaria"))
        assertFalse(json.contains("<"))
        assertEquals(EstadoColecoes(), lerColecoes(null))
        assertEquals(EstadoColecoes(), lerColecoes("{"))
        assertEquals(EstadoColecoes(), lerColecoes(""))
        assertEquals(setOf("g1", "g2"), lerFavoritos(gravarFavoritos(setOf("g2", "g1"))))
    }

    @Test
    fun buscaConsorcioIgnoraAcento() {
        val f = ficha("a", produto = "Consórcio", cliente = "Oficina Boreal")
        val com = filtrarBiblioteca(listOf(f), emptySet(), EstadoColecoes(), FiltroColecao(texto = "consórcio"), hoje)
        val sem = filtrarBiblioteca(listOf(f), emptySet(), EstadoColecoes(), FiltroColecao(texto = "consorcio"), hoje)
        assertEquals(listOf(f.id), com.map { it.ficha.id })
        assertEquals(com.map { it.ficha.id }, sem.map { it.ficha.id })
    }

    @Test
    fun favoritoDoInicioApareceNaBiblioteca() {
        val f = ficha("a", grupo = "g-aurora", cliente = "Padaria Norte")
        val lidos = lerFavoritos(gravarFavoritos(setOf("g-aurora")))
        val cartao = secoesInicio(listOf(cartaoDe(f)), lidos).favoritos.single()
        val item = filtrarBiblioteca(
            listOf(f),
            lidos,
            EstadoColecoes(),
            FiltroColecao(somenteFavoritos = true),
            hoje
        ).single()
        assertEquals(cartao.grupo, item.ficha.grupo)
        assertTrue(item.favorito)
        assertTrue(item.ficha.aprovada)
        assertEquals(emptyList<String>(), atalhosDeApresentacao(false))
    }

    @Test
    fun itemEmDuasColecoes() {
        val f = ficha("a", grupo = "g-aurora", cliente = "Padaria Norte")
        val estado = incluirNaColecao(
            incluirNaColecao(
                criarColecao(criarColecao(EstadoColecoes(), "Visitas", id = "c1"), "Mesa", id = "c2"),
                "c1",
                f.grupo
            ),
            "c2",
            f.grupo
        )
        val naVisita = filtrarBiblioteca(listOf(f), emptySet(), estado, FiltroColecao(colecaoId = "c1"), hoje).single()
        val naMesa = filtrarBiblioteca(listOf(f), emptySet(), estado, FiltroColecao(colecaoId = "c2"), hoje).single()
        assertEquals(f.id, naVisita.ficha.id)
        assertEquals(f.id, naMesa.ficha.id)
        assertEquals(listOf("c1", "c2"), naVisita.colecoes)
        assertEquals(1, filtrarBiblioteca(listOf(f), emptySet(), estado, FiltroColecao(texto = "consorcio"), hoje).size)
    }

    @Test
    fun acaoDiferenciaAprovadoRascunhoEDesatualizado() {
        val aprovado = ficha("a", dados = JSONObject().put("indices", indices("10/12/2026")).toString(), data = 30)
        val rascunho = ficha("r", aprovada = false, dados = JSONObject().put("indices", indices("10/12/2026")).toString(), data = 20)
        val velho = ficha("v", dados = JSONObject().put("indices", indices("10/01/2025")).toString(), data = 10)
        val semSerie = ficha("s", dados = JSONObject().put("fonteData", "01/01/2020").toString(), data = 5)
        val fonteNova = ficha("n", dados = JSONObject().put("fonteData", "01/12/2026").toString(), data = 4)
        val visualVelho = ficha(
            "w",
            dados = JSONObject().put(
                "visual",
                JSONObject().put("fontes", JSONArray().put(JSONObject().put("data", "01/01/2020")))
            ).toString(),
            data = 3
        )
        assertEquals(AcaoContinuidade.ABRIR, acaoDe(situacaoDaFicha(aprovado, hoje)))
        assertEquals("Apresentar", AcaoContinuidade.ABRIR.destino)
        assertEquals(AcaoContinuidade.CONTINUAR, acaoDe(situacaoDaFicha(rascunho, hoje)))
        assertEquals("Revisar", AcaoContinuidade.CONTINUAR.destino)
        assertEquals(emptyList<String>(), atalhosDeApresentacao(rascunho.aprovada))
        assertEquals(AcaoContinuidade.ATUALIZAR, acaoDe(situacaoDaFicha(velho, hoje)))
        assertEquals("Revisar", AcaoContinuidade.ATUALIZAR.destino)
        assertEquals(SituacaoRevisao.DESATUALIZADO, situacaoDaFicha(semSerie, hoje))
        assertEquals(SituacaoRevisao.APROVADO, situacaoDaFicha(fonteNova, hoje))
        assertEquals(SituacaoRevisao.DESATUALIZADO, situacaoDaFicha(visualVelho, hoje))
        val ordem = recentes(listOf(aprovado, rascunho, velho), hoje).map { it.ficha.id to it.acao }
        assertEquals(listOf("a" to AcaoContinuidade.ABRIR, "r" to AcaoContinuidade.CONTINUAR, "v" to AcaoContinuidade.ATUALIZAR), ordem)
    }

    @Test
    fun sugestaoGeralAchaPorNomeOuTrechoERotulaSoProdutoECliente() {
        val f = ficha("p", grupo = "g", cliente = "Oficina Boreal", dados = JSONObject().put("explicacao", "trecho-unico").toString())
        for (busca in listOf("boreal", "trecho-unico")) {
            assertEquals(listOf(SugestaoGeral("g", "${f.produto} · Oficina Boreal")), sugestoesGerais(listOf(f), busca, hoje))
        }
    }

    @Test
    fun filtroSeparaProdutoDataESituacao() {
        val aprovado = ficha("a", produto = "Consórcio", data = 100, dados = JSONObject().put("indices", indices("10/12/2026")).toString())
        val giro = ficha("g", produto = "Capital de giro", data = 200, dados = JSONObject().put("indices", indices("10/12/2026")).toString())
        val rascunho = ficha("r", aprovada = false, data = 300)
        val velho = ficha("v", data = 50, dados = JSONObject().put("indices", indices("10/01/2025")).toString())
        val fichas = listOf(aprovado, giro, rascunho, velho)
        assertEquals(listOf("a"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(produto = "Consórcio", situacao = SituacaoRevisao.APROVADO), hoje).map { it.ficha.id })
        assertEquals(listOf("g"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(desde = 150, ate = 250), hoje).map { it.ficha.id })
        assertEquals(listOf("r"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.RASCUNHO), hoje).map { it.ficha.id })
        assertEquals(listOf("v"), filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.DESATUALIZADO), hoje).map { it.ficha.id })
        assertEquals(AcaoContinuidade.ATUALIZAR, filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.DESATUALIZADO), hoje).single().acao)
    }

    @Test
    fun limparFiltrosPreservaBuscaEAtualizaContagem() {
        val estado = criarColecao(EstadoColecoes(), "Máquinas", id = "c-maq")
        val ativo = FiltrosBiblioteca(
            produto = "Consórcio",
            desdeTexto = "12/12/2026",
            somenteFavoritos = true,
            colecaoId = "c-maq"
        )
        assertEquals(4, ativo.ativosCount(estado))
        assertEquals(3, ativo.ativosCount(EstadoColecoes()))

        val limpo = ativo.limpar()
        assertEquals(0, limpo.ativosCount(estado))
        val filtro = limpo.paraFiltroColecao(busca = "aurora", situacao = AbaBiblioteca.APROVADOS.situacao, colecoes = estado)
        assertEquals("aurora", filtro.texto)
        assertEquals(null, filtro.produto)
        assertEquals(null, filtro.desde)
        assertEquals(false, filtro.somenteFavoritos)
        assertEquals(null, filtro.colecaoId)
        assertEquals(SituacaoRevisao.APROVADO, filtro.situacao)
    }

    @Test
    fun abasBibliotecaMapeiamSituacoesEDataDoDatePickerConverteSemDesvio() {
        assertEquals(SituacaoRevisao.APROVADO, AbaBiblioteca.porRotulo("Aprovados").situacao)
        assertEquals(SituacaoRevisao.RASCUNHO, AbaBiblioteca.porRotulo("Rascunhos").situacao)
        assertEquals(SituacaoRevisao.DESATUALIZADO, AbaBiblioteca.porRotulo("Rever").situacao)

        val utc = millisUtcDoTexto("15/12/2026")!!
        val formatada = formatarDataFiltroUtc(utc)
        assertEquals("15/12/2026", formatada)
        assertTrue(millisDoDia(formatada) != null)
        assertEquals(null, millisUtcDoTexto("invalida"))
    }

    private fun pacoteHibridoJson(
        indicesTexto: String = "",
        fonteDataVisual: String? = null,
        explicacao: String = "Explicação híbrida fictícia",
        htmlExtra: String = ""
    ): String {
        val dadosIniciais = JSONObject()
            .put("explicacao", explicacao)
            .put("risco", "Sem garantia")
            .put("fonte", "Exemplo fictício")
            .put("formula", "v/n")
            .put("calculo", "1000/10")
            .put("valor", 1000)
            .put("prazo", 10)
            .put("taxa", 1)
        if (indicesTexto.isNotEmpty()) dadosIniciais.put("indices", indicesTexto)
        val fontes = JSONArray()
        if (fonteDataVisual != null) {
            fontes.put(JSONObject().put("nome", "Banco fictício").put("data", fonteDataVisual))
        }
        val visual = JSONObject()
            .put("html", "<section>Resumo$htmlExtra</section>")
            .put("css", "body{color:#111}")
            .put("js", "el('resultado').textContent='ok';")
            .put("recursos", JSONObject())
            .put("dadosIniciais", dadosIniciais)
            .put("controles", JSONArray())
            .put("resultados", JSONArray())
            .put("fontes", fontes)
            .put("limites", JSONArray())
        return JSONObject()
            .put("formato", PacoteHibrido.VERSAO)
            .put("pedido", JSONObject().put("atendimentoId", "g").put("revisaoOrigem", "r").put("idioma", "pt-BR").put("modo", "padrao"))
            .put("resposta", JSONObject().put("provedor", "teste").put("conteudo", "ok"))
            .put("visual", visual)
            .toString()
    }

    private fun envelope010Json(indicesTexto: String, explicacao: String = "Explicação envelope fictícia"): String = JSONObject()
        .put("formato", "0.1.0")
        .put(
            "dados",
            JSONObject()
                .put("explicacao", explicacao)
                .put("indices", indicesTexto)
        )
        .toString()

    @Test
    fun fonteDefasadaEIndiceCobremPacoteHibridoEnvelope010ELegadoComVisual() {
        val hibridoNovo = ficha("h-novo", cliente = "Cliente Híbrido Novo", dados = pacoteHibridoJson(indicesTexto = indices("10/12/2026"), explicacao = "chave-hibrida-nova"))
        val hibridoVelho = ficha("h-velho", cliente = "Cliente Híbrido Velho", dados = pacoteHibridoJson(indicesTexto = indices("10/01/2025")))
        val hibridoFonteVelha = ficha("h-fonte-velha", dados = pacoteHibridoJson(fonteDataVisual = "01/01/2020"))
        val hibridoFonteNova = ficha("h-fonte-nova", dados = pacoteHibridoJson(fonteDataVisual = "01/12/2026"))
        val envNovo = ficha("e-novo", cliente = "Cliente Envelope Novo", dados = envelope010Json(indices("10/12/2026"), explicacao = "chave-envelope-novo"))
        val envVelho = ficha("e-velho", dados = envelope010Json(indices("10/01/2025")))
        val legadoVisualVelho = ficha(
            "l-visual",
            dados = JSONObject()
                .put("explicacao", "Legado com visual")
                .put("visual", JSONObject().put("fontes", JSONArray().put(JSONObject().put("data", "01/01/2020"))))
                .toString()
        )

        assertFalse(fonteDefasada(hibridoNovo, hoje))
        assertTrue(fonteDefasada(hibridoVelho, hoje))
        assertTrue(fonteDefasada(hibridoFonteVelha, hoje))
        assertFalse(fonteDefasada(hibridoFonteNova, hoje))
        assertFalse(fonteDefasada(envNovo, hoje))
        assertTrue(fonteDefasada(envVelho, hoje))
        assertTrue(fonteDefasada(legadoVisualVelho, hoje))

        val todas = listOf(hibridoNovo, hibridoVelho, hibridoFonteVelha, hibridoFonteNova, envNovo, envVelho, legadoVisualVelho)
        val indice = indexarBiblioteca(todas, hoje)
        for (f in todas) {
            assertEquals(situacaoDaFicha(f, hoje), indice.situacaoDe(f, hoje))
        }
        assertEquals(SituacaoRevisao.APROVADO, indice.situacaoDe(hibridoNovo, hoje))
        assertEquals(SituacaoRevisao.DESATUALIZADO, indice.situacaoDe(hibridoVelho, hoje))
        assertEquals(SituacaoRevisao.DESATUALIZADO, indice.situacaoDe(hibridoFonteVelha, hoje))
        assertEquals(SituacaoRevisao.APROVADO, indice.situacaoDe(hibridoFonteNova, hoje))
        assertEquals(SituacaoRevisao.APROVADO, indice.situacaoDe(envNovo, hoje))
        assertEquals(SituacaoRevisao.DESATUALIZADO, indice.situacaoDe(envVelho, hoje))
        assertEquals(SituacaoRevisao.DESATUALIZADO, indice.situacaoDe(legadoVisualVelho, hoje))

        assertEquals(
            sugestoesGerais(todas, "chave-hibrida-nova", hoje),
            sugestoesGerais(todas, "chave-hibrida-nova", hoje, indice)
        )
        assertEquals(listOf("g-h-novo"), sugestoesGerais(todas, "chave-hibrida-nova", hoje, indice).map { it.grupo })
        assertEquals(listOf("g-e-novo"), sugestoesGerais(todas, "chave-envelope-novo", hoje, indice).map { it.grupo })
    }

    @Test
    fun indicePorFichaIdRespeitaVersaoAprovadaAnteriorQuandoExisteRascunhoMaisNovo() {
        val v1AprovadaVelha = ficha(
            id = "v1",
            grupo = "g-multi",
            versao = 1,
            aprovada = true,
            data = 100L,
            dados = pacoteHibridoJson(indicesTexto = indices("10/01/2025"))
        )
        val v2RascunhoNovo = ficha(
            id = "v2",
            grupo = "g-multi",
            versao = 2,
            aprovada = false,
            data = 200L,
            dados = pacoteHibridoJson(indicesTexto = indices("10/12/2026"))
        )
        val fichas = listOf(v1AprovadaVelha, v2RascunhoNovo)
        val indice = indexarBiblioteca(fichas, hoje)

        val semIndice = filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.DESATUALIZADO), hoje)
        val comIndice = filtrarBiblioteca(fichas, emptySet(), EstadoColecoes(), FiltroColecao(situacao = SituacaoRevisao.DESATUALIZADO), hoje, indice)
        assertEquals(semIndice, comIndice)
        assertEquals(listOf("v1"), comIndice.map { it.ficha.id })
        assertEquals(AcaoContinuidade.ATUALIZAR, comIndice.single().acao)

        val recentesSem = recentes(fichas, hoje)
        val recentesCom = recentes(fichas, hoje, indice = indice)
        assertEquals(recentesSem, recentesCom)
        assertEquals(listOf("v2" to AcaoContinuidade.CONTINUAR), recentesCom.map { it.ficha.id to it.acao })
    }

    private fun cenario500Explicadores(): Triple<List<Ficha>, Set<String>, List<FiltroColecao>> {
        val padding = "x".repeat(20_000)
        val fichas = (1..500).map { i ->
            val produto = produtos[i % produtos.size]
            val aprovada = i % 5 != 0
            val dataRef = if (i % 4 == 0) "10/01/2025" else "10/12/2026"
            ficha(
                id = "f-$i",
                grupo = "g-$i",
                produto = produto,
                cliente = "Empresa Fictícia $i",
                aprovada = aprovada,
                versao = 1,
                data = 1_700_000_000_000L + i * 1_000L,
                dados = pacoteHibridoJson(
                    indicesTexto = indices(dataRef),
                    explicacao = "Resumo técnico do atendimento $i",
                    htmlExtra = padding
                )
            )
        }
        val favoritos = setOf("g-1", "g-10", "g-25")
        val filtros = listOf(
            FiltroColecao(texto = "", situacao = SituacaoRevisao.APROVADO),
            FiltroColecao(texto = "empresa", situacao = SituacaoRevisao.DESATUALIZADO),
            FiltroColecao(texto = "consorcio", produto = "Consórcio")
        )
        return Triple(fichas, favoritos, filtros)
    }

    @Test
    fun indiceReutilizadoMantemEquivalenciaEm500Explicadores() {
        val (fichas, favoritos, filtros) = cenario500Explicadores()
        val estado = EstadoColecoes()

        val baselineFiltrados = filtros.map { filtrarBiblioteca(fichas, favoritos, estado, it, hoje) }
        val baselineRecentes = recentes(fichas, hoje)
        val baselineSugestoes = sugestoesGerais(fichas, "atendimento 250", hoje)

        val indice = indexarBiblioteca(fichas, hoje)
        val otimizadoFiltrados = filtros.map { filtrarBiblioteca(fichas, favoritos, estado, it, hoje, indice) }
        val otimizadoRecentes = recentes(fichas, hoje, indice = indice)
        val otimizadoSugestoes = sugestoesGerais(fichas, "atendimento 250", hoje, indice)

        assertEquals(baselineFiltrados, otimizadoFiltrados)
        assertEquals(baselineRecentes, otimizadoRecentes)
        assertEquals(baselineSugestoes, otimizadoSugestoes)
        assertEquals(listOf("g-250"), otimizadoSugestoes.map { it.grupo })
    }

    @Category(BenchmarkLocal::class)
    @Test
    fun benchmarkIndiceReutilizadoAceleraConsultasEm500Explicadores() {
        val (fichas, favoritos, filtros) = cenario500Explicadores()
        val estado = EstadoColecoes()

        val inicioBaseline = System.nanoTime()
        val baselineFiltrados = filtros.map { filtrarBiblioteca(fichas, favoritos, estado, it, hoje) }
        val baselineRecentes = recentes(fichas, hoje)
        val baselineSugestoes = sugestoesGerais(fichas, "atendimento 250", hoje)
        val tempoBaselineNs = System.nanoTime() - inicioBaseline

        val inicioIndex = System.nanoTime()
        val indice = indexarBiblioteca(fichas, hoje)
        val tempoIndexNs = System.nanoTime() - inicioIndex

        val inicioConsultas = System.nanoTime()
        val otimizadoFiltrados = filtros.map { filtrarBiblioteca(fichas, favoritos, estado, it, hoje, indice) }
        val otimizadoRecentes = recentes(fichas, hoje, indice = indice)
        val otimizadoSugestoes = sugestoesGerais(fichas, "atendimento 250", hoje, indice)
        val tempoConsultasNs = System.nanoTime() - inicioConsultas

        println(
            "BENCHMARK_COLECOES_500: baseline=${tempoBaselineNs / 1_000_000.0}ms, " +
                "indexacao=${tempoIndexNs / 1_000_000.0}ms, consultas=${tempoConsultasNs / 1_000_000.0}ms"
        )
        assertEquals(baselineFiltrados, otimizadoFiltrados)
        assertEquals(baselineRecentes, otimizadoRecentes)
        assertEquals(baselineSugestoes, otimizadoSugestoes)
        assertEquals(listOf("g-250"), otimizadoSugestoes.map { it.grupo })
        assertTrue(
            "Consultas com índice (${tempoConsultasNs / 1_000_000}ms) deveriam ser mais rápidas que sem índice (${tempoBaselineNs / 1_000_000}ms; indexação=${tempoIndexNs / 1_000_000}ms)",
            tempoConsultasNs < tempoBaselineNs
        )
    }

    @Test
    fun validarNomeColecaoCobreTodosOsErrosDeCriacaoERenomeacao() {
        val estado = criarColecao(EstadoColecoes(), "Máquinas", id = "c1")

        assertEquals(ErroNomeColecao.VAZIO, validarNomeColecao(estado, ""))
        assertEquals(ErroNomeColecao.VAZIO, validarNomeColecao(estado, "   "))
        assertEquals(ErroNomeColecao.MUITO_LONGO, validarNomeColecao(estado, "a".repeat(81)))
        assertEquals(ErroNomeColecao.CARACTERE_PROIBIDO, validarNomeColecao(estado, "Proposta <A>"))
        assertEquals(ErroNomeColecao.CARACTERE_PROIBIDO, validarNomeColecao(estado, "Proposta \"B\""))
        assertEquals(ErroNomeColecao.CARACTERE_PROIBIDO, validarNomeColecao(estado, "Linha1\nLinha2"))
        assertEquals(ErroNomeColecao.CARACTERE_PROIBIDO, validarNomeColecao(estado, "Pasta\\Cliente"))
        assertEquals(ErroNomeColecao.DUPLICADO, validarNomeColecao(estado, "maquinas"))
        assertEquals(ErroNomeColecao.DUPLICADO, validarNomeColecao(estado, "  MÁQUINAS  "))
        assertEquals(null, validarNomeColecao(estado, "Capital de giro"))

        // Renomeação: mesmo nome exato retorna SEM_ALTERACAO; mudar caixa/acento da própria coleção é permitido.
        assertEquals(ErroNomeColecao.SEM_ALTERACAO, validarNomeColecao(estado, "Máquinas", ignorarId = "c1"))
        assertEquals(null, validarNomeColecao(estado, "Maquinas", ignorarId = "c1"))
        val comSegunda = criarColecao(estado, "Agro", id = "c2")
        assertEquals(ErroNomeColecao.DUPLICADO, validarNomeColecao(comSegunda, "agro", ignorarId = "c1"))
    }

    @Test
    fun ordenacaoBibliotecaCobreTodosOsCriteriosDirecoesAcentosEDesempatePorData() {
        val almeidaAntigo = ficha("a1", grupo = "g-a1", cliente = "Almeida Distribuidora", produto = "Consórcio", data = 100L)
        val avilaRecente = ficha("a2", grupo = "g-a2", cliente = "Ávila Comércio", produto = "Antecipação", data = 300L)
        val avilaAntigo = ficha("a3", grupo = "g-a3", cliente = "Avila Comercio", produto = "Antecipação", data = 200L)
        val boreal = ficha("b1", grupo = "g-b1", cliente = "Boreal Metalúrgica", produto = "Capital de giro", data = 400L)
        val fichas = listOf(almeidaAntigo, avilaRecente, avilaAntigo, boreal)
        val favs = setOf("g-a1", "g-a3")

        // DATA decrescente (padrão) e crescente
        assertEquals(
            listOf("b1", "a2", "a3", "a1"),
            filtrarBiblioteca(fichas, favs, EstadoColecoes(), FiltroColecao(), hoje).map { it.ficha.id }
        )
        assertEquals(
            listOf("a1", "a3", "a2", "b1"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.DATA, crescente = true)),
                hoje
            ).map { it.ficha.id }
        )

        // CLIENTE A-Z e Z-A sem acento, com desempate por data decrescente ("Ávila Comércio" e "Avila Comercio")
        assertEquals(
            listOf("a1", "a2", "a3", "b1"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = true)),
                hoje
            ).map { it.ficha.id }
        )
        assertEquals(
            listOf("b1", "a2", "a3", "a1"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = false)),
                hoje
            ).map { it.ficha.id }
        )

        // PRODUTO A-Z e Z-A sem acento, com desempate por data decrescente ("Antecipação" x2)
        assertEquals(
            listOf("a2", "a3", "b1", "a1"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.PRODUTO, crescente = true)),
                hoje
            ).map { it.ficha.id }
        )
        assertEquals(
            listOf("a1", "b1", "a2", "a3"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.PRODUTO, crescente = false)),
                hoje
            ).map { it.ficha.id }
        )

        // FAVORITOS: favoritos primeiro (decrescente) e não favoritos primeiro (crescente), desempate por data decrescente
        assertEquals(
            listOf("a3", "a1", "b1", "a2"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.FAVORITOS, crescente = false)),
                hoje
            ).map { it.ficha.id }
        )
        assertEquals(
            listOf("b1", "a2", "a3", "a1"),
            filtrarBiblioteca(
                fichas,
                favs,
                EstadoColecoes(),
                FiltroColecao(ordenacao = OrdenacaoBiblioteca(CriterioOrdenacao.FAVORITOS, crescente = true)),
                hoje
            ).map { it.ficha.id }
        )
    }

    @Test
    fun gravarELerOrdenacaoSobrevivemECaemNoPadraoParaValoresCorrompidos() {
        for (criterio in CriterioOrdenacao.entries) {
            for (crescente in listOf(true, false)) {
                val original = OrdenacaoBiblioteca(criterio, crescente)
                assertEquals(original, lerOrdenacao(gravarOrdenacao(original)))
            }
        }
        val padrao = OrdenacaoBiblioteca(CriterioOrdenacao.DATA, crescente = false)
        for (invalido in listOf(null, "", "   ", "INVALIDO", "CLIENTE", "CLIENTE:MEIO", "OUTRO:ASC", "{}")) {
            assertEquals("Entrada inválida '$invalido' deve voltar ao padrão", padrao, lerOrdenacao(invalido))
        }
    }
}

/** Mesma regra, contra o armazenamento real: Room e o arquivo do explicador aprovado. Dados fictícios. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ColecoesArmazenamentoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val fundo = Executors.newSingleThreadExecutor()
    private val bib by lazy { Biblioteca(app) }

    @After fun fechar() {
        noFundo { bib.db.close() }
        fundo.shutdown()
    }

    // O Room recusa acesso na thread principal.
    private fun <T> noFundo(acao: () -> T): T = fundo.submit(Callable { acao() }).get()

    @Test
    fun renomearERemoverNaoApagamNemAlteramAprovacao() {
        val html = "<html><body>Explicador congelado fictício</body></html>"
        val aprovada = Ficha(
            "a",
            "g-aurora",
            "Consórcio",
            "Oficina Boreal",
            1,
            JSONObject().put("explicacao", "Plano fictício").put("risco", "Sem garantia").put("fonte", "Exemplo fictício")
                .put("formula", "v/n").put("calculo", "1000/10").put("valor", 1000).put("prazo", 10).put("taxa", 1).toString(),
            1_700_000_000_000,
            2,
            3,
            true
        )
        noFundo { bib.aprovarCongelado(Congelamento(aprovada, html)) }
        val bytesAntes = bib.arquivo(aprovada).readBytes()
        assertArrayEquals(html.toByteArray(Charsets.UTF_8), bytesAntes)

        val comGrupo = incluirNaColecao(criarColecao(EstadoColecoes(), "Visitas", id = "c1"), "c1", aprovada.grupo)
        noFundo { bib.dao.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(comGrupo))) }

        val renomeada = renomearColecao(comGrupo, "c1", "Reuniões")
        val semGrupo = removerDaColecao(renomeada, "c1", aprovada.grupo)
        noFundo { bib.dao.definir(Preferencia(CHAVE_COLECOES, gravarColecoes(semGrupo))) }

        val fichasLidas = noFundo { bib.dao.todas() }
        val preferencias = noFundo { bib.dao.preferencias() }
        val lida = fichasLidas.single()
        assertEquals(aprovada, lida)
        assertTrue(lida.aprovada)
        assertArrayEquals(bytesAntes, bib.arquivo(lida).readBytes())

        val estadoLido = lerColecoes(preferencias.single { it.chave == CHAVE_COLECOES }.valor)
        assertEquals(semGrupo, estadoLido)
        assertEquals("c1", estadoLido.colecoes.single().id)
        assertEquals("Reuniões", estadoLido.colecoes.single().nome)
        assertTrue(estadoLido.colecoes.single().grupos.isEmpty())
    }

    @Test
    fun ordenacaoPersisteNasPreferenciasDoRoom() {
        val escolhida = OrdenacaoBiblioteca(CriterioOrdenacao.CLIENTE, crescente = true)
        noFundo { bib.dao.definir(Preferencia(CHAVE_ORDENACAO_BIBLIOTECA, gravarOrdenacao(escolhida))) }

        val preferencias = noFundo { bib.dao.preferencias() }
        val lida = lerOrdenacao(preferencias.single { it.chave == CHAVE_ORDENACAO_BIBLIOTECA }.valor)
        assertEquals(escolhida, lida)
    }
}
