package br.com.notefael.tradutorpj

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LeituraPdfOcrTest {
    @get:Rule
    val pasta = TemporaryFolder()

    private class FonteMemoria(
        override val nome: String,
        override val mime: String?,
        private val bytes: ByteArray
    ) : FonteAnexo {
        override val tamanho: Long = bytes.size.toLong()
        override val origem: OrigemAnexo = OrigemAnexo.ARQUIVOS
        override fun abrir(): InputStream = ByteArrayInputStream(bytes)
    }

    @Test
    fun pdfMistoExtraiNativoEAcionaOcrEmPaginaDigitalizada() {
        val pdfFake = object : ExtratorPdf {
            override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(
                PaginaPdf(1, "Proposta de capital de giro\nValor: R$ 150.000,00\nPrazo: 36 meses"),
                PaginaPdf(2, "   "),
                PaginaPdf(3, "Tarifa de cadastro: R$ 950,00\nGarantia: recebíveis")
            )
        }
        val ocrFake = object : ReconhecedorOcr {
            override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado para PDF")

            override fun reconhecerPaginaPdf(
                bytesPdf: ByteArray,
                paginaIndex: Int,
                cancelamento: Cancelamento
            ): ResultadoLeituraMidia {
                assertEquals(1, paginaIndex)
                return ResultadoLeituraMidia(
                    linhas = listOf(
                        LinhaExtraida(1, "Taxa estimada: 1,49% a.m.", "Pág. 2 · OCR", confianca = 0.72, regiao = RegiaoOcr(0.1f, 0.2f, 0.8f, 0.3f, 1))
                    ),
                    paginas = 1,
                    usouOcr = true,
                    confiancaMinima = 0.72
                )
            }
        }

        val leitor = LeitorPdfOcr(pdfFake, ocrFake)
        val res = leitor.lerPdf("%PDF-1.4\nfake".toByteArray(), LimitesAnexo().textoMaximo, Cancelamento())

        assertFalse(res.ilegivel)
        assertTrue(res.usouOcr)
        assertEquals(3, res.paginas)
        assertEquals(6, res.linhas.size)
        assertEquals("Pág. 1", res.linhas[0].origem)
        assertEquals("Pág. 2 · OCR", res.linhas[3].origem)
        assertEquals("Pág. 3", res.linhas[4].origem)

        val pendentes = linhasPendentesRevisaoOcr(res.linhas)
        assertEquals(1, pendentes.size)
        assertTrue(contemNumeroFinanceiro(pendentes.single().texto))
    }

    @Test
    fun fotoComValorDuvidosoBloqueiaInclusaoEBaseAteConfirmacaoInline() {
        val leitor = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = emptyList()
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(
                    linhas = listOf(
                        LinhaExtraida(1, "Orçamento Máquina CNC", "Foto · Região 1", confianca = 0.96),
                        LinhaExtraida(2, "Total: R$ 280.000,00", "Foto · Região 2", confianca = 0.64, regiao = RegiaoOcr(0.1f, 0.4f, 0.9f, 0.5f))
                    ),
                    paginas = 1,
                    usouOcr = true,
                    confiancaMinima = 0.64
                )

                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(ilegivel = true)
            }
        )

        val repo = RepositorioMateriais(File(pasta.root, "materiais"))
        val estado = MateriaisAtendimentoEstado(repo, "at-cnc", leitorMidia = leitor)
        estado.aplicar(estado.carregarDoDisco())

        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val ids = estado.receber(listOf(FonteMemoria("Foto_Orcamento_CNC.jpg", "image/jpeg", jpegHeader)))
        assertEquals(1, ids.size)
        val id = ids.single()
        estado.processar(id)
        estado.atualizar()

        val revisao = estado.revisoesOcr[id]
        assertNotNull(revisao)
        assertTrue(revisao!!.bloqueadoParaEnvio)
        assertEquals(1, revisao.pendentes.size)

        // Bloqueado antes da confirmação: não permite selecionar linha nem salvar na base
        estado.alternarLinha(id, 2)
        assertTrue(estado.linhas[id].orEmpty().isEmpty())
        val anexo = estado.itens.single()
        estado.guardarNaBase(anexo)
        assertTrue(estado.base.materiais(estado.sessao).isEmpty())

        // Prévia de envio também bloqueia com OCR_DUVIDOSO enquanto não confirmado
        val previaBloqueada = previaDoPedido(
            estado.itens,
            mapOf(id to setOf(2)),
            estado.base,
            estado.sessao,
            emptyMap(),
            estado.revisoesOcr.toMap()
        )
        assertFalse(previaBloqueada.podeEnviar)
        assertTrue(previaBloqueada.impedimentos.any { it.causa == BloqueioEnvio.OCR_DUVIDOSO })

        // Corrigir e confirmar desbloqueia seleção, inclusão no pedido e base
        estado.corrigirLinhaOcr(id, 2, "Total: R$ 285.000,00")
        assertFalse(estado.revisoesOcr[id]!!.bloqueadoParaEnvio)
        estado.alternarLinha(id, 2)
        assertTrue(estado.incluirNoPedido())
        assertEquals(1, estado.incluidos.size)
        assertTrue(estado.incluidos.single().texto.contains("R$ 285.000,00"))

        estado.guardarNaBase(anexo)
        assertEquals(1, estado.base.materiais(estado.sessao).size)
    }

    @Test
    fun imagemIlegivelOuOcrIndisponivelBloqueiaEncaminhamento() {
        val leitorIndisponivel = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = emptyList()
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = throw IllegalStateException("Modelo OCR offline indisponível")

                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = throw IllegalStateException("Modelo OCR offline indisponível")
            }
        )

        val resImg = leitorIndisponivel.lerImagem(byteArrayOf(1, 2, 3), LimitesAnexo().textoMaximo, Cancelamento())
        assertTrue(resImg.ilegivel)
        assertNotNull(resImg.motivoIlegivel)
        assertNull(RevisaoOcrAnexo(resImg.linhas, ilegivel = true, motivoIlegivel = resImg.motivoIlegivel).textoFormatado())

        val resPdfVazio = leitorIndisponivel.lerPdf(byteArrayOf(1, 2, 3), LimitesAnexo().textoMaximo, Cancelamento())
        assertTrue(resPdfVazio.ilegivel)
    }

    @Test
    fun cancelamentoELimiteTextoMaximoSaoRespeitados() {
        val cancelamento = Cancelamento().apply { cancelar() }
        val leitor = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(PaginaPdf(1, "Texto grande ".repeat(50)))
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(ilegivel = true)

                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(ilegivel = true)
            }
        )

        assertThrows(LeituraCancelada::class.java) {
            leitor.lerPdf(byteArrayOf(1), LimitesAnexo().textoMaximo, cancelamento)
        }
        assertThrows(TextoGrandeDemais::class.java) {
            leitor.lerPdf(byteArrayOf(1), limite = 30, cancelamento = Cancelamento())
        }
    }

    private fun leitorDeFoto(vararg linhas: LinhaExtraida) = LeitorPdfOcr(
        object : ExtratorPdf {
            override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = emptyList()
        },
        object : ReconhecedorOcr {
            // O último byte escolhe a linha: cada foto tem o seu texto.
            override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia {
                Thread.sleep(5)
                return ResultadoLeituraMidia(linhas = listOf(linhas[bytes.last().toInt()]), paginas = 1, usouOcr = true)
            }

            override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = ResultadoLeituraMidia(ilegivel = true)
        }
    )

    private fun foto(n: Int) = FonteMemoria("foto$n.jpg", "image/jpeg", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, n.toByte()))

    @Test
    fun conferenciaDoOcrContinuaValendoDepoisDeReabrir() {
        val leitor = leitorDeFoto(LinhaExtraida(1, "Total: R$ 280.000,00", "Foto · Região 1", confianca = 0.64, regiao = RegiaoOcr(0.1f, 0.4f, 0.9f, 0.5f)))
        val repo = RepositorioMateriais(File(pasta.root, "materiais"))
        fun abrir() = MateriaisAtendimentoEstado(repo, "at-reabrir", leitorMidia = leitor).also { it.aplicar(it.carregarDoDisco()) }

        val antes = abrir()
        val id = antes.receber(listOf(foto(0))).single()
        antes.processar(id)
        antes.salvarAgora()

        val reaberto = abrir()
        assertEquals(antes.revisoesOcr[id], reaberto.revisoesOcr[id])
        reaberto.alternarLinha(id, 1)
        assertTrue(reaberto.linhas[id].orEmpty().isEmpty())

        reaberto.corrigirLinhaOcr(id, 1, "Total:\nR$ 285.000,00")
        reaberto.salvarAgora()
        val conferido = abrir()
        assertFalse(conferido.revisoesOcr.getValue(id).bloqueadoParaEnvio)
        conferido.alternarLinha(id, 1)
        assertTrue(conferido.incluirNoPedido())
        assertTrue(conferido.incluidos.single().texto.endsWith("Total: R$ 285.000,00"))
    }

    @Test
    fun arquivosLidosAoMesmoTempoNaoTrocamDeConferencia() {
        val linhas = (0..7).map { LinhaExtraida(1, "Documento $it: R$ $it.000,00", "Foto · Região 1", confianca = 0.5) }
        val estado = MateriaisAtendimentoEstado(RepositorioMateriais(File(pasta.root, "materiais")), "at-paralelo", leitorMidia = leitorDeFoto(*linhas.toTypedArray()))
        estado.aplicar(estado.carregarDoDisco())
        val ids = estado.receber(linhas.indices.map { foto(it) })
        ids.map { id -> kotlin.concurrent.thread { estado.processar(id) } }.forEach { it.join() }
        assertEquals(linhas.map { it.texto }, ids.map { estado.revisoesOcr.getValue(it).linhas.single().texto })
    }

    @Test
    fun paginaDigitalizadaQueFalhaEInformada() {
        val leitor = LeitorPdfOcr(
            object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(PaginaPdf(1, "Proposta fictícia com prazo de 36 meses"), PaginaPdf(2, ""))
            },
            object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado para PDF")
                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = error("OCR indisponível")
            }
        )
        val lido = leitor.lerPdf(byteArrayOf(1), LimitesAnexo().textoMaximo, Cancelamento())
        assertFalse(lido.ilegivel)
        assertEquals(listOf(2), lido.paginasNaoLidas)
    }

    @Test
    fun pdfDigitalizadoDeDezPaginasAbreEFechaSessaoOcrUmaUnicaVez() {
        var aberturas = 0
        var fechamentos = 0
        var chamadasPagina = 0
        val leitor = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = (1..10).map { PaginaPdf(it, "") }
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Deve usar abrirSessaoPdf")

                override fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf {
                    aberturas++
                    return object : SessaoOcrPdf {
                        override fun reconhecerPagina(paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia {
                            chamadasPagina++
                            return ResultadoLeituraMidia(
                                linhas = listOf(LinhaExtraida(1, "Linha da página ${paginaIndex + 1}", "OCR", confianca = 0.95)),
                                paginas = 1,
                                usouOcr = true
                            )
                        }

                        override fun close() {
                            fechamentos++
                        }
                    }
                }
            }
        )

        val res = leitor.lerPdf(byteArrayOf(1, 2, 3), LimitesAnexo().textoMaximo, Cancelamento())
        assertFalse(res.ilegivel)
        assertEquals(10, res.linhas.size)
        assertEquals(1, aberturas)
        assertEquals(1, fechamentos)
        assertEquals(10, chamadasPagina)
    }

    @Test
    fun pdfNativoNaoAbreSessaoOcr() {
        var aberturas = 0
        val leitor = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(PaginaPdf(1, "Contrato de capital de giro com valor e prazo definidos."))
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf {
                    aberturas++
                    error("Não deve abrir sessão OCR")
                }
            }
        )

        val res = leitor.lerPdf(byteArrayOf(1), LimitesAnexo().textoMaximo, Cancelamento())
        assertFalse(res.ilegivel)
        assertFalse(res.usouOcr)
        assertEquals(0, aberturas)
    }

    @Test
    fun sessaoOcrFechaEmCancelamentoEIsolaFalhaDePaginaUnica() {
        var fechamentosCancel = 0
        val cancelamento = Cancelamento()
        val leitorCancel = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(PaginaPdf(1, ""), PaginaPdf(2, ""))
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf = object : SessaoOcrPdf {
                    override fun reconhecerPagina(paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia {
                        cancelamento.cancelar()
                        cancelamento.verificar()
                        return ResultadoLeituraMidia()
                    }

                    override fun close() {
                        fechamentosCancel++
                    }
                }
            }
        )
        assertThrows(LeituraCancelada::class.java) {
            leitorCancel.lerPdf(byteArrayOf(1), LimitesAnexo().textoMaximo, cancelamento)
        }
        assertEquals(1, fechamentosCancel)

        var aberturasFalha = 0
        val leitorFalhaPagina = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(PaginaPdf(1, ""), PaginaPdf(2, ""))
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf {
                    aberturasFalha++
                    return object : SessaoOcrPdf {
                        override fun reconhecerPagina(paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia {
                            if (paginaIndex == 0) error("Timeout na página 1")
                            return ResultadoLeituraMidia(
                                linhas = listOf(LinhaExtraida(1, "Página 2 legível", "OCR", confianca = 0.92)),
                                paginas = 1,
                                usouOcr = true
                            )
                        }

                        override fun close() = Unit
                    }
                }
            }
        )
        val resIsolado = leitorFalhaPagina.lerPdf(byteArrayOf(1), LimitesAnexo().textoMaximo, Cancelamento())
        assertEquals(1, aberturasFalha)
        assertFalse(resIsolado.ilegivel)
        assertEquals(listOf(1), resIsolado.paginasNaoLidas)
        assertEquals("Página 2 legível", resIsolado.linhas.single().texto)
    }

    @Test
    fun falhaAoAbrirSessaoNaoRepeteAberturaEPreservaPaginasNativas() {
        var aberturas = 0
        val leitor = LeitorPdfOcr(
            extratorPdf = object : ExtratorPdf {
                override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> = listOf(
                    PaginaPdf(1, "Página nativa com texto suficiente para leitura direta."),
                    PaginaPdf(2, ""),
                    PaginaPdf(3, "")
                )
            },
            reconhecedorOcr = object : ReconhecedorOcr {
                override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = error("Não esperado")
                override fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf {
                    aberturas++
                    error("Falha ao abrir PdfRenderer")
                }
            }
        )

        val res = leitor.lerPdf(byteArrayOf(1), LimitesAnexo().textoMaximo, Cancelamento())
        assertEquals(1, aberturas)
        assertFalse(res.ilegivel)
        assertEquals(listOf(2, 3), res.paginasNaoLidas)
        assertEquals(1, res.linhas.size)
        assertEquals("Pág. 1", res.linhas.single().origem)
    }
}
