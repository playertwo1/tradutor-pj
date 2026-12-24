package br.com.notefael.tradutorpj

/*
 * M31 · Leitura local de PDF e fotografia com OCR offline (H8).
 * Lógica pura em Kotlin para testes na JVM; os adaptadores Android (PDFBox, PdfRenderer, ExifInterface e ML Kit)
 * ficam em LeituraPdfOcrAndroid.kt. Imagem e texto ficam no aparelho; o ML Kit envia só métricas de uso.
 */

/** Região normalizada (0..1) na imagem ou página renderizada, para exibir o recorte de origem na revisão. */
data class RegiaoOcr(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val paginaIndex: Int? = null
)

/** Uma linha extraída de PDF nativo, página digitalizada ou foto, com origem e confiança OCR opcional. */
data class LinhaExtraida(
    val numero: Int,
    val texto: String,
    val origem: String,
    val confianca: Double? = null,
    val regiao: RegiaoOcr? = null,
    val editada: Boolean = false
)

/** Uma página lida de PDF nativo. [esparsa] indica página sem texto útil que precisa de OCR local. */
data class PaginaPdf(
    val numero: Int,
    val texto: String,
    val esparsa: Boolean = texto.trim().length < MINIMO_CARACTERES_PAGINA_NATIVA
)

/** Resultado completo da extração de PDF ou imagem, preservando confiança e regiões para revisão inline. */
data class ResultadoLeituraMidia(
    val linhas: List<LinhaExtraida> = emptyList(),
    val paginas: Int = 0,
    val usouOcr: Boolean = false,
    val confiancaMinima: Double? = null,
    val ilegivel: Boolean = false,
    val motivoIlegivel: String? = null,
    /** Páginas digitalizadas que o OCR não leu num PDF em que outras foram lidas. */
    val paginasNaoLidas: List<Int> = emptyList()
)

/** Estado de revisão OCR de um anexo na tela, permitindo correção e confirmação de valores duvidosos. */
data class RevisaoOcrAnexo(
    val linhas: List<LinhaExtraida>,
    val paginas: Int = 0,
    val usouOcr: Boolean = false,
    val ilegivel: Boolean = false,
    val motivoIlegivel: String? = null,
    val paginasNaoLidas: List<Int> = emptyList()
) {
    val pendentes: List<LinhaExtraida>
        get() = linhasPendentesRevisaoOcr(linhas)

    val bloqueadoParaEnvio: Boolean
        get() = ilegivel || pendentes.isNotEmpty()

    val confiancaEfetiva: Double?
        get() = when {
            ilegivel -> 0.0
            !usouOcr -> null
            pendentes.isNotEmpty() -> pendentes.mapNotNull { it.confianca }.minOrNull() ?: 0.0
            else -> 1.0
        }

    fun textoFormatado(limite: Int = LimitesAnexo().textoMaximo): String? = if (ilegivel) null else formatarTextoExtraido(linhas, limite)
}

interface ExtratorPdf {
    fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf>
}

interface SessaoOcrPdf : AutoCloseable {
    fun reconhecerPagina(paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia
}

interface ReconhecedorOcr {
    fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia
    fun reconhecerPaginaPdf(bytesPdf: ByteArray, paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia
    fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf = object : SessaoOcrPdf {
        override fun reconhecerPagina(paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia = reconhecerPaginaPdf(bytesPdf, paginaIndex, cancelamento)

        override fun close() = Unit
    }
}

internal const val MINIMO_CARACTERES_PAGINA_NATIVA = 20

private val REGEX_NUMERO_FINANCEIRO = Regex(
    """(?:R\$\s*\d[\d.,]*|\d+(?:[.,]\d+)?\s*%|\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+,\d+)"""
)

/** Detecta valores monetários, percentuais ou decimais relevantes para conferência financeira. */
fun contemNumeroFinanceiro(texto: String): Boolean = REGEX_NUMERO_FINANCEIRO.containsMatchIn(texto)

/** Linhas obtidas por OCR abaixo de [CONFIANCA_MINIMA_OCR] que ainda não foram confirmadas ou editadas pelo gerente. */
fun linhasPendentesRevisaoOcr(
    linhas: List<LinhaExtraida>,
    minimo: Double = CONFIANCA_MINIMA_OCR
): List<LinhaExtraida> = linhas.filter { linha ->
    !linha.editada && linha.confianca != null && linha.confianca < minimo
}

/** Formata as linhas com rótulo de página ou região, respeitando o teto de caracteres de [LimitesAnexo.textoMaximo]. */
fun formatarTextoExtraido(linhas: List<LinhaExtraida>, limite: Int): String? {
    if (linhas.isEmpty()) return null
    val saida = StringBuilder()
    for (linha in linhas) {
        val corpo = linha.texto.trim()
        if (corpo.isEmpty()) continue
        val rotulo = if (linha.origem.isNotBlank()) "[${linha.origem}] $corpo" else corpo
        val adicional = if (saida.isEmpty()) rotulo.length else rotulo.length + 1
        if (saida.length + adicional > limite) {
            throw TextoGrandeDemais()
        }
        if (saida.isNotEmpty()) saida.append('\n')
        saida.append(rotulo)
    }
    return saida.toString().takeIf { it.isNotBlank() }
}

/**
 * Orquestrador puro de PDF e OCR offline.
 * - PDF nativo: extrai página por página na ordem de leitura.
 * - Páginas digitalizadas/esparsas de PDF: aciona OCR local por página.
 * - Imagens/fotos: aciona OCR local; se ilegível ou sem texto confiável, marca [ResultadoLeituraMidia.ilegivel].
 */
class LeitorPdfOcr(
    private val extratorPdf: ExtratorPdf,
    private val reconhecedorOcr: ReconhecedorOcr
) {
    fun lerPdf(bytes: ByteArray, limite: Int, cancelamento: Cancelamento): ResultadoLeituraMidia {
        cancelamento.verificar()
        val paginas = extratorPdf.extrairPaginas(bytes, cancelamento)
        if (paginas.isEmpty()) {
            return ResultadoLeituraMidia(
                ilegivel = true,
                motivoIlegivel = "Não foi possível ler páginas deste PDF. Digite os dados manualmente."
            )
        }
        val linhasSaida = mutableListOf<LinhaExtraida>()
        var usouOcr = false
        var proximoNumero = 1
        var erroOcr: String? = null
        val paginasNaoLidas = mutableListOf<Int>()

        var sessaoOcr: SessaoOcrPdf? = null
        var falhaAbrirSessao = false
        try {
            for (pagina in paginas) {
                cancelamento.verificar()
                if (!pagina.esparsa) {
                    val linhasPagina = pagina.texto.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    for (textoLinha in linhasPagina) {
                        linhasSaida += LinhaExtraida(
                            numero = proximoNumero++,
                            texto = textoLinha,
                            origem = "Pág. ${pagina.numero}"
                        )
                    }
                } else {
                    usouOcr = true
                    if (sessaoOcr == null && !falhaAbrirSessao) {
                        sessaoOcr = runCatching {
                            reconhecedorOcr.abrirSessaoPdf(bytes, cancelamento)
                        }.getOrElse { e ->
                            if (e is LeituraCancelada) throw e
                            falhaAbrirSessao = true
                            erroOcr = "OCR offline indisponível para página digitalizada."
                            null
                        }
                    }
                    val sessaoAtual = sessaoOcr
                    val ocr = if (sessaoAtual == null) {
                        ResultadoLeituraMidia(ilegivel = true, motivoIlegivel = erroOcr)
                    } else {
                        runCatching {
                            sessaoAtual.reconhecerPagina(pagina.numero - 1, cancelamento)
                        }.getOrElse { e ->
                            if (e is LeituraCancelada) throw e
                            erroOcr = "OCR offline indisponível para página digitalizada."
                            ResultadoLeituraMidia(ilegivel = true, motivoIlegivel = erroOcr)
                        }
                    }
                    if (ocr.ilegivel || ocr.linhas.all { it.texto.isBlank() }) paginasNaoLidas += pagina.numero
                    if (!ocr.ilegivel) {
                        for (linha in ocr.linhas) {
                            val textoLimpo = linha.texto.trim()
                            if (textoLimpo.isEmpty()) continue
                            linhasSaida += LinhaExtraida(
                                numero = proximoNumero++,
                                texto = textoLimpo,
                                origem = "Pág. ${pagina.numero} · OCR",
                                confianca = linha.confianca,
                                regiao = linha.regiao?.copy(paginaIndex = pagina.numero - 1)
                            )
                        }
                    } else if (ocr.motivoIlegivel != null && erroOcr == null) {
                        erroOcr = ocr.motivoIlegivel
                    }
                }
            }
        } finally {
            runCatching { sessaoOcr?.close() }
        }

        if (linhasSaida.isEmpty()) {
            return ResultadoLeituraMidia(
                paginas = paginas.size,
                usouOcr = usouOcr,
                ilegivel = true,
                motivoIlegivel = erroOcr
                    ?: "Nenhum texto legível encontrado neste PDF. Digite os valores manualmente."
            )
        }

        // Valida limite de texto antecipadamente.
        formatarTextoExtraido(linhasSaida, limite)
        val confiancaMinima = linhasSaida.mapNotNull { it.confianca }.minOrNull()
        return ResultadoLeituraMidia(
            linhas = linhasSaida,
            paginas = paginas.size,
            usouOcr = usouOcr,
            confiancaMinima = confiancaMinima,
            ilegivel = false,
            paginasNaoLidas = paginasNaoLidas
        )
    }

    fun lerImagem(bytes: ByteArray, limite: Int, cancelamento: Cancelamento): ResultadoLeituraMidia {
        cancelamento.verificar()
        val ocr = runCatching {
            reconhecedorOcr.reconhecerImagem(bytes, cancelamento)
        }.getOrElse { e ->
            if (e is LeituraCancelada) throw e
            return ResultadoLeituraMidia(
                usouOcr = true,
                ilegivel = true,
                motivoIlegivel = "OCR offline indisponível neste aparelho. Digite os dados manualmente."
            )
        }
        if (ocr.ilegivel || ocr.linhas.isEmpty()) {
            return ResultadoLeituraMidia(
                usouOcr = true,
                ilegivel = true,
                motivoIlegivel = ocr.motivoIlegivel
                    ?: "Não foi possível ler texto confiável nesta imagem. Digite os dados manualmente."
            )
        }
        val numeradas = ocr.linhas.mapIndexedNotNull { idx, linha ->
            val limpo = linha.texto.trim()
            if (limpo.isEmpty()) {
                null
            } else {
                linha.copy(
                    numero = idx + 1,
                    texto = limpo,
                    origem = linha.origem.ifBlank { "Foto · Região ${idx + 1}" }
                )
            }
        }
        if (numeradas.isEmpty()) {
            return ResultadoLeituraMidia(
                usouOcr = true,
                ilegivel = true,
                motivoIlegivel = "Imagem sem texto legível. Digite os dados manualmente."
            )
        }
        formatarTextoExtraido(numeradas, limite)
        return ResultadoLeituraMidia(
            linhas = numeradas,
            paginas = 1,
            usouOcr = true,
            confiancaMinima = numeradas.mapNotNull { it.confianca }.minOrNull(),
            ilegivel = false
        )
    }
}
