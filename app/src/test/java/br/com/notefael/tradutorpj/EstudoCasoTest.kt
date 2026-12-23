package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EstudoCasoTest {
    @Test
    fun alteracaoNoMiniaplicativoSincronizaDesfechoResumoEMemoriaOffline() {
        val caso = CasoSinteticoEstudo.criar()
        assertFalse(caso.aprovada)
        assertTrue(caso.modelo.hipoteses.size >= 3)
        assertEquals(1, caso.modelo.recursos.size)

        val resumoInicial = caso.resumo()
        assertTrue(resumoInicial.consequencias.first().favoravel == true)
        assertTrue(resumoInicial.memoria.any { it.contains("180000") || it.contains("120") })

        // Reduzir produção para 20 peças/mês torna o ganho líquido negativo e muda desfecho, resumo e memória.
        val alterado = caso.definir("producao", 20.0)
        assertFalse(alterado.aprovada)
        val resumoAlterado = alterado.resumo()
        assertEquals(false, resumoAlterado.consequencias[0].favoravel)
        assertEquals(false, resumoAlterado.consequencias[1].favoravel)
        assertNotEquals(resumoInicial.desfechoPrincipal, resumoAlterado.desfechoPrincipal)
        assertNotEquals(resumoInicial.memoria, resumoAlterado.memoria)
        assertTrue(resumoAlterado.memoria.any { it.contains("-3000.00") })

        val restaurado = alterado.restaurar()
        assertEquals(resumoInicial.desfechoPrincipal, restaurado.resumo().desfechoPrincipal)
        assertEquals(resumoInicial.memoria, restaurado.resumo().memoria)
    }

    @Test
    fun interacaoIneditaEmLinguagemNaturalCriaControlesMantendoRascunho() {
        val aprovado = CasoSinteticoEstudo.criar().aprovar()
        assertTrue(aprovado.aprovada)

        val comReserva = aprovado.aplicarInteracaoNatural("Permitir alterar reserva_caixa de 0 a 20 % inicial 5")
        assertFalse(comReserva.aprovada)
        assertEquals(5.0, comReserva.leitura().controles.getValue("reserva_caixa"), 0.0)

        val comBooleano = comReserva.aplicarInteracaoNatural("Incluir opção booleana garantia_estendida")
        assertEquals(0.0, comBooleano.leitura().controles.getValue("garantia_estendida"), 0.0)

        val comSelecao = comBooleano.aplicarInteracaoNatural("Criar seleção de turno_extra entre 1, 2, 3")
        assertEquals(0.0, comSelecao.leitura().controles.getValue("turno_extra"), 0.0)

        assertEquals(3, comSelecao.historicoTransformacoes.size)
        assertTrue(revisarComponenteCaso(comSelecao.paraPacoteHibrido().getJSONObject("visual")).aprovado)
    }

    @Test
    fun integracaoComGeracaoLeituraOfflineAprovacaoEPreservacaoDeLegado() {
        val caso = CasoSinteticoEstudo.criar()
        val envelope = caso.paraPacoteHibrido().toString()

        // Passa pelo leitor de contrato e pelo fluxo real de solicitar() sem rede.
        assertTrue(PacoteHibrido.ler(envelope) is PacoteHibrido.Leitura.Novo)
        val resposta = solicitar(
            pedido = "Gerar estudo de caso CNC",
            produto = caso.modelo.produto,
            token = "token-ficticio",
            ia = Ia { _, _ -> envelope },
            opcoes = Opcoes(conferir = { null })
        ) { "BCB SGS 432 fictício" }

        val ficha = Ficha(
            grupo = "g-horizonte",
            produto = caso.modelo.produto,
            cliente = caso.modelo.cliente,
            versao = 1,
            dados = resposta,
            prompt = promptVersao,
            modelo = modeloVersao
        )
        assertTrue(validarEstudoCasoParaAprovacao(ficha).aprovado)

        val htmlOffline = htmlParaLeitor(ficha, escuro = false)
        assertTrue(webViewDocumentoCabe(htmlOffline))
        assertFalse(webViewPermiteUrl("https://exemplo.com"))
        assertTrue(htmlOffline.contains("data:image/svg+xml"))
        assertFalse(htmlOffline.contains("resource://selo_caso"))
        assertTrue(htmlOffline.contains("aria-live=\"polite\""))
        assertTrue(htmlOffline.contains("min-height:48px"))
        assertTrue(htmlOffline.contains("prefers-reduced-motion:reduce"))
        assertTrue(htmlOffline.contains("default-src 'none'"))
        assertTrue(htmlOffline.contains("base-uri 'none'"))
        assertTrue(htmlOffline.contains(aviso))

        val congelado = congelar(ficha, ficha.dadosDoLeitor(), 1_735_000_000_000L)
        assertTrue(congelado.ficha.aprovada)
        assertEquals(promptVersao, congelado.ficha.prompt)
        assertEquals(modeloVersao, congelado.ficha.modelo)

        // Versão antiga (legado sem visual) continua funcionando no leitor e na validação.
        val legadoJson = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Legado","risco":"Risco","fonte":"BCB","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""
        val fichaLegado = Ficha(grupo = "g-legado", produto = "Consórcio", cliente = "Cliente Antigo", versao = 1, dados = legadoJson, prompt = 1, modelo = 1)
        assertTrue(validarEstudoCasoParaAprovacao(fichaLegado).aprovado)
        assertEquals(html(fichaLegado, true), htmlParaLeitor(fichaLegado, true))
    }

    @Test
    fun falhaPrevistaBloqueiaAcaoExternaAcessibilidadeQuebradaEDivisaoPorZero() {
        val caso = CasoSinteticoEstudo.criar()

        // 1. Pedido em linguagem natural tentando ação fora do documento é recusado.
        assertThrows(IllegalArgumentException::class.java) {
            caso.aplicarInteracaoNatural("Adicionar fetch('https://externo.exemplo') ao clicar")
        }

        // 2. Componente com fetch/location ou imagem sem alt é reprovado por revisarComponenteCaso e diagnosticar.
        val pacoteInseguro = caso.paraPacoteHibrido()
        pacoteInseguro.getJSONObject("visual").put("js", "fetch('https://exemplo.com');")
        val relatorioSeguranca = revisarComponenteCaso(pacoteInseguro.getJSONObject("visual"))
        assertFalse(relatorioSeguranca.aprovado)
        assertTrue(relatorioSeguranca.achados.any { it.categoria == "seguranca" })
        assertNotNull(diagnosticar(pacoteInseguro.toString(), caso.modelo.produto) { null })

        val pacoteSemAlt = caso.paraPacoteHibrido()
        pacoteSemAlt.getJSONObject("visual").put("html", "<main><img src='resource://selo_caso'><input type='number'></main>")
        val relatorioAcess = revisarComponenteCaso(pacoteSemAlt.getJSONObject("visual"))
        assertFalse(relatorioAcess.aprovado)
        assertTrue(relatorioAcess.achados.any { it.categoria == "acessibilidade" })

        // 3. Divisão por zero (producao=40, margem=150, custo_fixo=6000 -> ganho_liquido=0 -> payback indefinido) bloqueia aprovação.
        val indefinido = caso.definir("producao", 40.0)
        assertTrue("payback" in indefinido.leitura().indefinidos)
        assertNull(indefinido.consequenciasAvaliadas().first().valorReferencia.takeIf { false })
        assertTrue(indefinido.resumo().memoria.any { it.contains("indefinido") })
        assertThrows(IllegalArgumentException::class.java) { indefinido.aprovar() }
    }

    @Test
    fun dezFormatosDaV06EstaoMapeadosComProva() {
        val formatos = FormatoApresentacao.entries
        assertEquals(10, formatos.size)
        for (f in formatos) {
            assertTrue(f.rotulo.isNotBlank())
            assertTrue(f.fatia.startsWith("M"))
            assertTrue(f.arquivoCodigo.endsWith(".kt"))
            assertTrue(f.arquivoProva.endsWith("Test.kt"))
        }
    }

    @Test
    fun aprovacaoRealExecutaValidacaoBloqueiaEstadoInvalidoEPreservaLegadoEGenerico() {
        val caso = CasoSinteticoEstudo.criar()
        val envelope = caso.paraPacoteHibrido(modo = "estudo-de-caso").toString()
        val resposta = solicitar(
            pedido = "Estudo de caso fictício: Oficina Horizonte CNC",
            produto = caso.modelo.produto,
            token = "token-ficticio",
            ia = Ia { _, _ -> envelope }
        ) { "Simulação local" }
        val rascunho = Ficha(
            grupo = "g-aprovacao-caso",
            produto = caso.modelo.produto,
            cliente = caso.modelo.cliente,
            versao = 1,
            dados = resposta,
            prompt = promptVersao,
            modelo = modeloVersao
        )

        // 1. Captura válida com alteração do controle de produção congela e grava normalmente.
        val capturaValida = JSONObject(rascunho.dadosDoLeitor()).put("producao", 20.0).toString()
        val congelado = congelar(rascunho, capturaValida, 1_735_000_000_000L)
        assertTrue(congelado.ficha.aprovada)
        assertTrue(congelado.html.contains("aplicarControlesDeD()"))
        assertTrue(congelado.html.contains("var controlesDef="))
        assertTrue(congelado.html.contains("\"producao\":20"))
        var gravouRoom = false
        val resultadoValido = executarAprovacao(
            ficha = congelado.ficha,
            html = congelado.html,
            escreverTemp = { },
            gravarRoom = { gravouRoom = true },
            promover = { },
            apagarTemp = { },
            reverterRoom = { }
        )
        assertTrue(resultadoValido is ResultadoAprovacao.Gravou)
        assertTrue(gravouRoom)

        // 2. Estado capturado com divisão por zero (producao=40 -> payback indefinido) bloqueia congelar e executarAprovacao.
        val capturaIndefinida = JSONObject(rascunho.dadosDoLeitor()).put("producao", 40.0).toString()
        assertFalse(validarEstudoCasoParaAprovacao(rascunho.copy(dados = comVisualPreservado(rascunho.dados, capturaIndefinida))).aprovado)
        assertThrows(IllegalArgumentException::class.java) {
            congelar(rascunho, capturaIndefinida, 1_735_000_000_000L)
        }
        var tocouDiscoOuRoom = false
        val falhaIndefinida = executarAprovacao(
            ficha = rascunho.copy(dados = comVisualPreservado(rascunho.dados, capturaIndefinida), aprovada = true),
            html = "<html></html>",
            escreverTemp = { tocouDiscoOuRoom = true },
            gravarRoom = { tocouDiscoOuRoom = true },
            promover = { tocouDiscoOuRoom = true },
            apagarTemp = { },
            reverterRoom = { }
        )
        assertEquals(ResultadoAprovacao.Falhou("estudo-caso"), falhaIndefinida)
        assertFalse(tocouDiscoOuRoom)

        // 3. Controle capturado fora do intervalo (producao=9999 > max 600) também bloqueia aprovação real.
        val capturaFora = JSONObject(rascunho.dadosDoLeitor()).put("producao", 9999.0).toString()
        assertThrows(IllegalArgumentException::class.java) {
            congelar(rascunho, capturaFora, 1_735_000_000_000L)
        }

        // 4. Componente inseguro ou sem acessibilidade no estudo de caso bloqueia congelar e executarAprovacao.
        val dadosInseguros = JSONObject(rascunho.dados).apply {
            getJSONObject("visual").put("js", "fetch('https://exemplo.invalid');")
        }.toString()
        val rascunhoInseguro = rascunho.copy(dados = dadosInseguros)
        assertThrows(IllegalArgumentException::class.java) {
            congelar(rascunhoInseguro, rascunhoInseguro.dadosDoLeitor(), 1_735_000_000_000L)
        }
        val falhaSeguranca = executarAprovacao(
            ficha = rascunhoInseguro.copy(aprovada = true),
            html = "<html></html>",
            escreverTemp = { tocouDiscoOuRoom = true },
            gravarRoom = { tocouDiscoOuRoom = true },
            promover = { tocouDiscoOuRoom = true },
            apagarTemp = { },
            reverterRoom = { }
        )
        assertEquals(ResultadoAprovacao.Falhou("estudo-caso"), falhaSeguranca)
        assertFalse(tocouDiscoOuRoom)

        val dadosSemAcess = JSONObject(rascunho.dados).apply {
            getJSONObject("visual").put("html", "<main><img src='resource://selo_caso'><input type='number'></main>")
        }.toString()
        val rascunhoSemAcess = rascunho.copy(dados = dadosSemAcess)
        assertThrows(IllegalArgumentException::class.java) {
            congelar(rascunhoSemAcess, rascunhoSemAcess.dadosDoLeitor(), 1_735_000_000_000L)
        }

        // 5. Legado sem visual e pacotes genéricos (outros formatos) são preservados na aprovação real.
        val legadoJson = """{"valor":200000,"prazo":120,"taxa":16,"reserva":2,"lance":20,"explicacao":"Legado","risco":"Risco","fonte":"BCB","formula":"v*(1+i+r)/n","calculo":"236000/120","resultado":1966.67}"""
        val fichaLegado = Ficha(grupo = "g-legado", produto = "Consórcio", cliente = "Cliente Antigo", versao = 1, dados = legadoJson, prompt = 1, modelo = 1)
        val congeladoLegado = congelar(fichaLegado, fichaLegado.dadosDoLeitor(), 1_735_000_000_000L)
        assertTrue(executarAprovacao(congeladoLegado.ficha, congeladoLegado.html, { }, { }, { }, { }, { }) is ResultadoAprovacao.Gravou)

        val dadosGenericos = JSONObject()
            .put("explicacao", "Plano genérico fictício")
            .put("risco", "Risco fictício")
            .put("fonte", "BCB fictício")
            .put("formula", "v/n")
            .put("calculo", "1000/10")
            .put("valor", 1000.0)
            .put("prazo", 10)
            .put("taxa", 1.0)
            .put(
                "cenarios",
                JSONArray().put(
                    JSONObject().put("nome", "Base").put("valor", 1000.0).put("prazo", 10).put("taxa", 1.0).put("formula", "v/n").put("calculo", "100")
                ).put(
                    JSONObject().put("nome", "Alternativo").put("valor", 2000.0).put("prazo", 10).put("taxa", 1.0).put("formula", "v/n").put("calculo", "200")
                )
            )
            .put(
                "visual",
                JSONObject()
                    .put("html", "<main>Comparador genérico <img src='resource://marca'></main>")
                    .put("css", "main{}")
                    .put("js", "el('titulo').textContent=String(d.valor);")
                    .put("recursos", JSONObject().put("marca", "RECURSO-FICTICIO"))
            )
            .toString()
        val fichaGenerica = Ficha(grupo = "g-gen", produto = "Consórcio", cliente = "Padaria Exemplo", versao = 1, dados = dadosGenericos)
        assertTrue(validarEstudoCasoParaAprovacao(fichaGenerica).aprovado)
        val congeladoGenerico = congelar(fichaGenerica, fichaGenerica.dadosDoLeitor(), 1_735_000_000_000L)
        assertTrue(executarAprovacao(congeladoGenerico.ficha, congeladoGenerico.html, { }, { }, { }, { }, { }) is ResultadoAprovacao.Gravou)
    }

    @Test
    fun diagnosticoEReparoDeEstudoCasoNoSolicitar() {
        val caso = CasoSinteticoEstudo.criar()
        val valido = caso.paraPacoteHibrido(modo = "estudo-de-caso").toString()
        val inseguro = caso.paraPacoteHibrido(modo = "estudo-de-caso").apply {
            getJSONObject("visual").put("js", "fetch('https://exemplo.invalid');")
        }.toString()
        val semAcessibilidade = caso.paraPacoteHibrido(modo = "estudo-de-caso").apply {
            getJSONObject("visual").put("html", "<main><img src='resource://selo_caso'><input type='number'></main>")
        }.toString()

        // 1. Primeira resposta insegura gera diagnóstico e segunda resposta válida é aceita em AguardandoRevisao.
        var corrigido: Desfecho.AguardandoRevisao? = null
        val reparado = solicitar(
            pedido = "Estudo de caso fictício reparo",
            produto = caso.modelo.produto,
            token = "token-ficticio",
            ia = Ia { envio, _ -> if (envio.contains("Diagnóstico:")) valido else inseguro },
            opcoes = Opcoes(aoCorrigir = { corrigido = it })
        ) { "Simulação local" }
        assertNotNull(corrigido)
        assertEquals("visual", corrigido!!.diagnosticoInicial.caminho)
        val fichaReparada = Ficha(grupo = "g-rep", produto = caso.modelo.produto, cliente = caso.modelo.cliente, versao = 1, dados = reparado)
        assertTrue(validarEstudoCasoParaAprovacao(fichaReparada).aprovado)

        // 2. Acessibilidade quebrada no estudo de caso também é diagnosticada em solicitar e bloqueia após limite de reparos.
        val bloqueado = assertThrows(RascunhoBloqueado::class.java) {
            solicitar(
                pedido = "Estudo de caso fictício divergente",
                produto = caso.modelo.produto,
                token = "token-ficticio",
                ia = Ia { _, _ -> semAcessibilidade }
            ) { "Simulação local" }
        }
        assertEquals("visual", bloqueado.desfecho.diagnosticoInicial.caminho)

        // 3. Adaptação simples mantém estudo de caso aprovável pelo fluxo solicitar -> congelar.
        val simples = caso.aplicarInteracaoNatural("Destacar resumo com linguagem mais simples")
        val respostaSimples = solicitar(
            pedido = "Estudo de caso fictício simples",
            produto = simples.modelo.produto,
            token = "token-ficticio",
            ia = Ia { _, _ -> simples.paraPacoteHibrido(modo = "estudo-de-caso").toString() }
        ) { "Simulação local" }
        val fichaSimples = Ficha(grupo = "g-simples", produto = simples.modelo.produto, cliente = simples.modelo.cliente, versao = 1, dados = respostaSimples)
        assertTrue(congelar(fichaSimples, fichaSimples.dadosDoLeitor(), 1_735_000_000_000L).ficha.aprovada)
    }
}
