package br.com.notefael.tradutorpj

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoExportTest {

    private fun dadosConsorcio() = JSONObject()
        .put("valor", 100000)
        .put("prazo", 80)
        .put("taxa", 18)
        .put("reserva", 2)
        .put("lance", 10)
        .put("explicacao", "Simulação educativa de consórcio empresarial com crédito de R$ 100.000,00.")
        .put("risco", "Contemplação depende de sorteio ou lance; parcelas podem sofrer reajuste.")
        .put("fonte", "Banco Central, série 4390 (10/12/2026)")
        .put("indices", "SGS 4390 · CDI")
        .put("formula", "parcela = credito * (1 + adm + reserva) / prazo")
        .put("calculo", "100000 * 1,20 / 80 = 1500,00")
        .put("comentarioInterno", "segredo do gerente")
        .put("historico", "rascunho anterior")

    private fun ficha(
        o: JSONObject = dadosConsorcio(),
        aprovada: Boolean = true,
        produto: String = "Consórcio",
        cliente: String = "Padaria Exemplo",
    ) = Ficha(
        grupo = "g1",
        produto = produto,
        cliente = cliente,
        versao = 3,
        dados = o.toString(),
        aprovada = aprovada,
    )

    private fun assertSemTemporarios(dir: File) {
        val sobras = dir.listFiles().orEmpty().filter { it.name.endsWith(".tmp") }
        assertTrue("Sobraram arquivos temporários: ${sobras.map { it.name }}", sobras.isEmpty())
    }

    @Test
    fun roteiroRespeitaCapitulosSelecionadosEIncluiAvisoLegivel() {
        val f = ficha()
        val selecionados = setOf(CapituloVideo.ABERTURA, CapituloVideo.PREMISSAS, CapituloVideo.RISCOS)
        val roteiro = roteiroDoVideo(f, capitulosSelecionados = selecionados)

        // 3 selecionados + encerramento obrigatório com aviso
        assertEquals(4, roteiro.cenas.size)
        assertEquals(listOf("abertura", "premissas", "riscos", "encerramento"), roteiro.cenas.map { it.id })

        roteiro.cenas.forEachIndexed { i, cena ->
            assertEquals(i + 1, cena.numero)
            assertEquals(4, cena.totalCenas)
            assertEquals(aviso, cena.avisoRodape)
            assertTrue(cena.duracaoMs in DURACAO_MINIMA_CENA_MS..DURACAO_MAXIMA_CENA_MS)
        }

        val ultima = roteiro.cenas.last()
        assertTrue(ultima.ehEncerramento)
        assertTrue(ultima.duracaoMs >= DURACAO_AVISO_MINIMA_MS)
        assertTrue(ultima.linhas.joinToString(" ").contains("Simulação educativa"))

        val todoTexto = roteiro.cenas.joinToString(" ") { it.titulo + " " + it.destaque + " " + it.linhas.joinToString(" ") }
        assertFalse(todoTexto.contains("segredo do gerente"))
        assertFalse(todoTexto.contains("rascunho anterior"))
        assertTrue(todoTexto.replace('\u00A0', ' ').contains("R$ 1.500,00"))
    }

    @Test
    fun cenarioEscolhidoAlteraPremissasSemInventarValores() {
        val cenarioBase = JSONObject().put("nome", "Curto").put("valor", 50000).put("prazo", 12).put("taxa", 1.5)
            .put("formula", "f curto").put("calculo", "c curto").put("comentario", "segredo cenario")
        val cenarioLongo = JSONObject().put("nome", "Longo").put("valor", 80000).put("prazo", 48).put("taxa", 1.8)
            .put("formula", "f longo").put("calculo", "c longo")
        val o = JSONObject()
            .put("valor", 50000).put("prazo", 12).put("taxa", 1.5)
            .put("explicacao", "Comparativo de investimento fictício.")
            .put("risco", "Oscilação de mercado.")
            .put("fonte", "Dados fictícios")
            .put("cenarios", JSONArray().put(cenarioBase).put(cenarioLongo))

        val roteiro = roteiroDoVideo(ficha(o = o, produto = "Investimento"), cenario = 1)
        assertEquals("Longo", roteiro.cenario)
        val premissas = roteiro.cenas.first { it.id == CapituloVideo.PREMISSAS.id }
        assertTrue(premissas.linhas.any { it.contains("80.000,00") })
        assertTrue(premissas.linhas.any { it.contains("48 meses") })
        assertFalse(roteiro.cenas.joinToString { it.linhas.joinToString() }.contains("segredo cenario"))
    }

    @Test
    fun recusaRascunhoSelecaoVaziaCamposFaltandoEDivergencia() {
        assertThrows(IllegalArgumentException::class.java) {
            roteiroDoVideo(ficha(aprovada = false))
        }
        assertThrows(IllegalArgumentException::class.java) {
            roteiroDoVideo(ficha(), capitulosSelecionados = emptySet())
        }
        for (campo in listOf("explicacao", "risco", "fonte")) {
            assertThrows(campo, IllegalArgumentException::class.java) {
                roteiroDoVideo(ficha(dadosConsorcio().put(campo, " ")))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            roteiroDoVideo(ficha(dadosConsorcio().put("prazo", 0)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            roteiroDoVideo(ficha(dadosConsorcio().put("resultado", 1.0)))
        }
    }

    @Test
    fun quebraDeTextoPreservaConteudoENomeEhAscii() {
        val linhas = quebrarTextoVideo("Texto longo de teste financeiro para conferir que nenhuma palavra é cortada no vídeo.", 24)
        assertTrue(linhas.all { it.length <= 24 })
        assertEquals(
            "Texto longo de teste financeiro para conferir que nenhuma palavra é cortada no vídeo.",
            linhas.joinToString(" "),
        )
        assertEquals("Tradutor-PJ-Consorcio-Acai-Cia-v3.mp4", nomeVideo(ficha(cliente = "Açaí & Cia")))
    }

    @Test
    fun faltaDeEspacoPrevistaNaoCriaArquivoFinal() {
        val dir = Files.createTempDirectory("m48-espaco").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            var motorChamado = false

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 1024L },
                motor = { _, _, _, _ -> motorChamado = true },
            )

            assertFalse(motorChamado)
            assertTrue(res is ResultadoVideo.Falha)
            val falha = res as ResultadoVideo.Falha
            assertTrue(falha.faltaEspaco)
            assertTrue(falha.motivo.contains("Espaço insuficiente"))
            assertFalse(destino.exists())
            assertSemTemporarios(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancelamentoDuranteCodificacaoLimpaTemporarioENaoDeixaFinalIncompleto() {
        val dir = Files.createTempDirectory("m48-cancel").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            var cancelar = false

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = MotorCodificacaoVideo { _, temp, isCancelado, onQuadro ->
                    temp.writeBytes(byteArrayOf(1, 2, 3))
                    onQuadro(0, 1)
                    cancelar = true
                    if (isCancelado()) return@MotorCodificacaoVideo
                },
                cancelado = { cancelar },
            )

            assertTrue(res is ResultadoVideo.Cancelado)
            assertFalse(destino.exists())
            assertSemTemporarios(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun falhaDeCodificacaoOuDiscoCheioInformaMotivoELimpaTemporario() {
        val dir = Files.createTempDirectory("m48-falha").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")

            val resEnospc = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { _, temp, _, _ ->
                    temp.writeBytes(byteArrayOf(1, 2, 3))
                    throw IOException("write failed: ENOSPC (No space left on device)")
                },
            )
            assertTrue(resEnospc is ResultadoVideo.Falha)
            assertTrue((resEnospc as ResultadoVideo.Falha).faltaEspaco)
            assertFalse(destino.exists())
            assertSemTemporarios(dir)

            val resCodec = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { _, temp, _, _ ->
                    temp.writeBytes(byteArrayOf(1, 2, 3))
                    throw IllegalStateException("Codificador AVC indisponível")
                },
            )
            assertTrue(resCodec is ResultadoVideo.Falha)
            assertFalse((resCodec as ResultadoVideo.Falha).faltaEspaco)
            assertTrue(resCodec.motivo.contains("Codificador AVC indisponível"))
            assertFalse(destino.exists())
            assertSemTemporarios(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun exportacaoCompletaReportaProgressoEGravaArquivoFinal() {
        val dir = Files.createTempDirectory("m48-ok").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            val progressos = mutableListOf<ProgressoVideo>()

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { r, temp, _, onQuadro ->
                    temp.writeBytes(byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112))
                    onQuadro(0, 1)
                    onQuadro(r.cenas.lastIndex, r.totalQuadros)
                },
                onProgresso = { progressos += it },
            )

            assertTrue(res is ResultadoVideo.Sucesso)
            assertTrue(destino.exists())
            assertSemTemporarios(dir)
            assertTrue(progressos.size >= 2)
            assertTrue(progressos.dropLast(1).all { it.percentual < 100 && it.quadroAtual < it.totalQuadros })
            assertEquals(100, progressos.last().percentual)
            assertEquals(roteiro.totalQuadros, progressos.last().quadroAtual)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun falhaTardiaEmMuxerStopNaoPublicaArquivoNemEmiteProgressoFinal() {
        val dir = Files.createTempDirectory("m48-tardia").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            val progressos = mutableListOf<ProgressoVideo>()
            var recursosLiberados = false

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { r, temp, isCancelado, onQuadro ->
                    temp.writeBytes(byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112))
                    var enviouFormato = false
                    var fimSinalizado = false
                    var emitiuEos = false
                    val sessao = object : SessaoCodificacaoVideo {
                        override fun renderizarQuadro(
                            roteiro: RoteiroVideo,
                            cena: CenaVideo,
                            progressoTransicao: Float,
                            quadroGlobal: Int,
                            redesenhar: Boolean,
                        ) = Unit

                        override fun sinalizarFimDoFluxo() {
                            fimSinalizado = true
                        }

                        override fun desenfileirarSaida(timeoutUs: Long): SaidaEncoder {
                            if (!enviouFormato) {
                                enviouFormato = true
                                return SaidaEncoder.FormatoAlterado
                            }
                            if (fimSinalizado && !emitiuEos) {
                                emitiuEos = true
                                return SaidaEncoder.Buffer(indice = 0, size = 16, ehCodecConfig = false, ehFimFluxo = true)
                            }
                            return SaidaEncoder.TentarDepois
                        }

                        override fun iniciarMuxer() = Unit
                        override fun gravarAmostra(indice: Int, presentationTimeUs: Long) = Unit
                        override fun liberarBufferSaida(indice: Int) = Unit
                        override fun pararMuxer() {
                            throw IllegalStateException("Falha tardia ao gravar moov no muxer.stop")
                        }

                        override fun liberarRecursos() {
                            recursosLiberados = true
                        }
                    }
                    executarCicloCodificacao(r, sessao, isCancelado, onQuadro)
                },
                onProgresso = { progressos += it },
            )

            assertTrue(res is ResultadoVideo.Falha)
            assertTrue((res as ResultadoVideo.Falha).motivo.contains("muxer.stop"))
            assertTrue(recursosLiberados)
            assertFalse(destino.exists())
            assertSemTemporarios(dir)
            assertTrue(progressos.isNotEmpty())
            assertTrue(progressos.none { it.percentual == 100 || it.quadroAtual >= it.totalQuadros })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun falhaSeguraQuandoNenhumQuadroEhGravado() {
        val dir = Files.createTempDirectory("m48-sem-quadros").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            var muxerParado = false

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { r, temp, isCancelado, onQuadro ->
                    temp.writeBytes(byteArrayOf(1, 2, 3))
                    var enviouFormato = false
                    var fimSinalizado = false
                    val sessao = object : SessaoCodificacaoVideo {
                        override fun renderizarQuadro(
                            roteiro: RoteiroVideo,
                            cena: CenaVideo,
                            progressoTransicao: Float,
                            quadroGlobal: Int,
                            redesenhar: Boolean,
                        ) = Unit

                        override fun sinalizarFimDoFluxo() {
                            fimSinalizado = true
                        }

                        override fun desenfileirarSaida(timeoutUs: Long): SaidaEncoder {
                            if (!enviouFormato) {
                                enviouFormato = true
                                return SaidaEncoder.FormatoAlterado
                            }
                            if (fimSinalizado) {
                                return SaidaEncoder.Buffer(indice = 0, size = 0, ehCodecConfig = false, ehFimFluxo = true)
                            }
                            return SaidaEncoder.TentarDepois
                        }

                        override fun iniciarMuxer() = Unit
                        override fun gravarAmostra(indice: Int, presentationTimeUs: Long) = Unit
                        override fun liberarBufferSaida(indice: Int) = Unit
                        override fun pararMuxer() {
                            muxerParado = true
                        }

                        override fun liberarRecursos() = Unit
                    }
                    executarCicloCodificacao(r, sessao, isCancelado, onQuadro)
                },
            )

            assertTrue(res is ResultadoVideo.Falha)
            assertFalse(muxerParado)
            assertFalse(destino.exists())
            assertSemTemporarios(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun falhaOuCancelamentoPreservaArquivoAnteriorIntacto() {
        val dir = Files.createTempDirectory("m48-anterior").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            val conteudoAnterior = "MP4_ANTERIOR_INTEGRO".toByteArray()
            destino.writeBytes(conteudoAnterior)

            val falha = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { _, temp, _, _ ->
                    temp.writeBytes("PARCIAL_NOVO".toByteArray())
                    throw IOException("Erro antes de publicar")
                },
            )
            assertTrue(falha is ResultadoVideo.Falha)
            assertArrayEquals(conteudoAnterior, destino.readBytes())
            assertSemTemporarios(dir)

            val vazio = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { _, temp, _, _ ->
                    temp.writeBytes(ByteArray(0))
                },
            )
            assertTrue(vazio is ResultadoVideo.Falha)
            assertArrayEquals(conteudoAnterior, destino.readBytes())
            assertSemTemporarios(dir)

            val conteudoNovo = "MP4_NOVO_COMPLETO".toByteArray()
            val sucesso = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { _, temp, _, _ ->
                    temp.writeBytes(conteudoNovo)
                },
            )
            assertTrue(sucesso is ResultadoVideo.Sucesso)
            assertArrayEquals(conteudoNovo, destino.readBytes())
            assertSemTemporarios(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun exportacoesSimultaneasUsamTemporariosExclusivosSemColisao() {
        val dir = Files.createTempDirectory("m48-colisao").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            val ambosCriados = CountDownLatch(2)
            val temp1 = AtomicReference<File>()
            val temp2 = AtomicReference<File>()
            val res1 = AtomicReference<ResultadoVideo>()
            val res2 = AtomicReference<ResultadoVideo>()

            val conteudo1 = "VIDEO_COMPLETO_1".toByteArray()
            val conteudo2 = "VIDEO_COMPLETO_2".toByteArray()

            fun rodar(slotTemp: AtomicReference<File>, bytes: ByteArray, saida: AtomicReference<ResultadoVideo>) = Thread {
                val r = exportarVideoLocal(
                    roteiro = roteiro,
                    destinoFinal = destino,
                    verificadorEspaco = { 500L * 1024L * 1024L },
                    motor = { _, temp, _, _ ->
                        slotTemp.set(temp)
                        ambosCriados.countDown()
                        assertTrue("Timeout aguardando temporário concorrente", ambosCriados.await(5, TimeUnit.SECONDS))
                        temp.writeBytes(bytes)
                    },
                )
                saida.set(r)
            }

            val t1 = rodar(temp1, conteudo1, res1)
            val t2 = rodar(temp2, conteudo2, res2)
            t1.start()
            t2.start()
            t1.join(5_000)
            t2.join(5_000)

            assertTrue("res1=${res1.get()}", res1.get() is ResultadoVideo.Sucesso)
            assertTrue("res2=${res2.get()}", res2.get() is ResultadoVideo.Sucesso)
            assertNotNull(temp1.get())
            assertNotNull(temp2.get())
            assertNotEquals(temp1.get().name, temp2.get().name)
            assertEquals(dir.canonicalPath, temp1.get().parentFile!!.canonicalPath)
            assertEquals(dir.canonicalPath, temp2.get().parentFile!!.canonicalPath)
            assertTrue(destino.exists())
            val finalBytes = destino.readBytes()
            assertTrue(finalBytes.contentEquals(conteudo1) || finalBytes.contentEquals(conteudo2))
            assertSemTemporarios(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun timeoutNaDrenagemEosFalhaComSegurancaELimpaTemporario() {
        val dir = Files.createTempDirectory("m48-timeout").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            val anterior = "MP4_ANTERIOR_TIMEOUT".toByteArray()
            destino.writeBytes(anterior)

            val progressos = mutableListOf<ProgressoVideo>()
            var muxerParado = false
            var recursosLiberados = false
            var relogioMs = 1_000L

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { r, temp, isCancelado, onQuadro ->
                    temp.writeBytes(byteArrayOf(1, 2, 3, 4))
                    var enviouFormato = false
                    var gravouAmostra = false
                    var fimSinalizado = false
                    val sessao = object : SessaoCodificacaoVideo {
                        override fun renderizarQuadro(
                            roteiro: RoteiroVideo,
                            cena: CenaVideo,
                            progressoTransicao: Float,
                            quadroGlobal: Int,
                            redesenhar: Boolean,
                        ) = Unit

                        override fun sinalizarFimDoFluxo() {
                            fimSinalizado = true
                        }

                        override fun desenfileirarSaida(timeoutUs: Long): SaidaEncoder {
                            if (!enviouFormato) {
                                enviouFormato = true
                                return SaidaEncoder.FormatoAlterado
                            }
                            if (!gravouAmostra) {
                                gravouAmostra = true
                                return SaidaEncoder.Buffer(indice = 0, size = 32, ehCodecConfig = false, ehFimFluxo = false)
                            }
                            if (fimSinalizado) {
                                relogioMs += 250L
                            }
                            return SaidaEncoder.TentarDepois
                        }

                        override fun iniciarMuxer() = Unit
                        override fun gravarAmostra(indice: Int, presentationTimeUs: Long) = Unit
                        override fun liberarBufferSaida(indice: Int) = Unit
                        override fun pararMuxer() {
                            muxerParado = true
                        }

                        override fun liberarRecursos() {
                            recursosLiberados = true
                        }
                    }
                    executarCicloCodificacao(
                        roteiro = r,
                        sessao = sessao,
                        cancelado = isCancelado,
                        onQuadro = onQuadro,
                        prazoDrenagemEosMs = 500L,
                        relogioMs = { relogioMs },
                    )
                },
                onProgresso = { progressos += it },
            )

            assertTrue(res is ResultadoVideo.Falha)
            assertTrue((res as ResultadoVideo.Falha).motivo.contains("Tempo esgotado"))
            assertFalse(muxerParado)
            assertTrue(recursosLiberados)
            assertArrayEquals(anterior, destino.readBytes())
            assertSemTemporarios(dir)
            assertTrue(progressos.none { it.percentual == 100 })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancelamentoDuranteDrenagemEosInterrompeLimpaTemporarioEPreservaAnterior() {
        val dir = Files.createTempDirectory("m48-cancel-eos").toFile()
        try {
            val roteiro = roteiroDoVideo(ficha(), capitulosSelecionados = setOf(CapituloVideo.ABERTURA))
            val destino = File(dir, "saida.mp4")
            val anterior = "MP4_ANTERIOR_CANCEL".toByteArray()
            destino.writeBytes(anterior)

            val cancelar = AtomicBoolean(false)
            val progressos = mutableListOf<ProgressoVideo>()
            var muxerParado = false
            var recursosLiberados = false

            val res = exportarVideoLocal(
                roteiro = roteiro,
                destinoFinal = destino,
                verificadorEspaco = { 500L * 1024L * 1024L },
                motor = { r, temp, isCancelado, onQuadro ->
                    temp.writeBytes(byteArrayOf(1, 2, 3, 4))
                    var enviouFormato = false
                    var gravouAmostra = false
                    var fimSinalizado = false
                    var tentativasEos = 0
                    val sessao = object : SessaoCodificacaoVideo {
                        override fun renderizarQuadro(
                            roteiro: RoteiroVideo,
                            cena: CenaVideo,
                            progressoTransicao: Float,
                            quadroGlobal: Int,
                            redesenhar: Boolean,
                        ) = Unit

                        override fun sinalizarFimDoFluxo() {
                            fimSinalizado = true
                        }

                        override fun desenfileirarSaida(timeoutUs: Long): SaidaEncoder {
                            if (!enviouFormato) {
                                enviouFormato = true
                                return SaidaEncoder.FormatoAlterado
                            }
                            if (!gravouAmostra) {
                                gravouAmostra = true
                                return SaidaEncoder.Buffer(indice = 0, size = 32, ehCodecConfig = false, ehFimFluxo = false)
                            }
                            if (fimSinalizado) {
                                tentativasEos++
                                if (tentativasEos >= 2) cancelar.set(true)
                            }
                            return SaidaEncoder.TentarDepois
                        }

                        override fun iniciarMuxer() = Unit
                        override fun gravarAmostra(indice: Int, presentationTimeUs: Long) = Unit
                        override fun liberarBufferSaida(indice: Int) = Unit
                        override fun pararMuxer() {
                            muxerParado = true
                        }

                        override fun liberarRecursos() {
                            recursosLiberados = true
                        }
                    }
                    executarCicloCodificacao(
                        roteiro = r,
                        sessao = sessao,
                        cancelado = isCancelado,
                        onQuadro = onQuadro,
                        prazoDrenagemEosMs = 5_000L,
                    )
                },
                cancelado = { cancelar.get() },
                onProgresso = { progressos += it },
            )

            assertTrue(res is ResultadoVideo.Cancelado)
            assertFalse(muxerParado)
            assertTrue(recursosLiberados)
            assertArrayEquals(anterior, destino.readBytes())
            assertSemTemporarios(dir)
            assertTrue(progressos.none { it.percentual == 100 })
        } finally {
            dir.deleteRecursively()
        }
    }
}
