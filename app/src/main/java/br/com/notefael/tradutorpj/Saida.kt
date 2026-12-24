package br.com.notefael.tradutorpj

import android.content.*
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.*
import android.webkit.WebView
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray

private const val LARGURA = 515
private const val ALTURA = 660
private const val ALTURA_BARRA = 34

/** Origem dos valores na exportação do cliente. */
enum class ModoExportacao { APROVADO, EXPLORACAO }

private val CHAVES_CONTROLE = listOf("valor", "prazo", "taxa", "reserva", "lance")

/** Valida o JSON capturado da WebView conforme o modo escolhido. Devolve null para base aprovada ou o JSON explorado validado. */
internal fun validarExportacao(f: Ficha, capturado: String, modo: ModoExportacao): String? {
    require(f.aprovada) { "Aprove o explicador antes de enviar." }
    val base = f.dadosDoLeitor()
    val validado = requireNotNull(estadoDeExploracao(base, capturado, f.controlesDoPacote())) {
        "A exploração contém fórmula ou valores fora dos limites aprovados. Restaure os valores antes de enviar."
    }
    return when (modo) {
        ModoExportacao.APROVADO -> {
            require(webViewJsonEquivalente(validado, base)) {
                "Os valores na tela diferem da versão aprovada. Restaure os valores antes de enviar."
            }
            null
        }
        ModoExportacao.EXPLORACAO -> if (webViewJsonEquivalente(validado, base)) null else validado
    }
}

private fun controlesLimitados(capturado: String, validado: String): Boolean {
    val cap = runCatching { org.json.JSONObject(capturado) }.getOrNull() ?: return true
    val valObj = runCatching { org.json.JSONObject(validado) }.getOrNull() ?: return true
    return CHAVES_CONTROLE.any { k -> cap.has(k) && cap.optDouble(k) != valObj.optDouble(k) }
}

/** Prepara o arquivo do cliente e abre a folha Android. Abrir a folha não registra entrega. */
fun compartilhar(
    ctx: Context,
    f: Ficha,
    web: WebView,
    pdf: Boolean,
    cenario: Int? = null,
    modo: ModoExportacao = ModoExportacao.APROVADO,
    aoAbrir: (exploracao: String?) -> Unit = {},
    aoFalhar: (String) -> Unit = {}
) {
    if (!f.aprovada) {
        aoFalhar("Aprove o explicador antes de enviar.")
        return
    }
    f.verificar()
    web.evaluateJavascript(
        """(()=>{
  const t=id=>el(id).textContent;
  const campos=Array.from(document.querySelectorAll('#campos span'),x=>x.textContent).join('\n');
  return JSON.stringify([JSON.stringify(d),t('rotulo'),t('resultado'),t('extra'),t('memoria'),campos])
 })()"""
    ) { raw ->
        MainScope().launch {
            runCatching {
                val dados = JSONArray(JSONArray("[$raw]").getString(0))
                val capturado = dados.getString(0)
                val exploracao = validarExportacao(f, capturado, modo)
                val tela = if (exploracao != null && controlesLimitados(capturado, exploracao)) {
                    Tela()
                } else {
                    Tela(dados.getString(1), dados.getString(2), dados.getString(3), dados.getString(4), dados.getString(5))
                }
                val arq = prepararArquivo(ctx, f, pdf, cenario, tela, exploracao = exploracao)
                abrirFolhaCompartilhamento(ctx, arq, tipoMime(pdf))
                exploracao
            }.onSuccess(aoAbrir).onFailure {
                val motivo = (it as? IllegalArgumentException)?.message ?: "Não foi possível preparar o arquivo."
                aoFalhar(motivo)
            }
        }
    }
}

/** Abre a folha de compartilhamento do Android para um arquivo já gravado no cache do app. */
internal fun abrirFolhaCompartilhamento(ctx: Context, arq: File, mime: String) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", arq)
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(arq.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "Compartilhar com o cliente"
        )
    )
}

/** Limpa sobras com mais de um dia e cria uma pasta isolada em cache/envios. */
internal fun diretorioEnvios(ctx: Context): File {
    File(ctx.cacheDir, "envios").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.deleteRecursively() }
    return File(ctx.cacheDir, "envios/" + UUID.randomUUID()).apply { mkdirs() }
}

/** Limpeza, montagem e gravação fora da main. */
internal suspend fun prepararArquivo(
    ctx: Context,
    f: Ficha,
    pdf: Boolean,
    cenario: Int?,
    tela: Tela,
    onde: CoroutineDispatcher = Dispatchers.IO,
    exploracao: String? = null
): File = withContext(onde) {
    val dir = diretorioEnvios(ctx)
    val arq = File(dir, nomeArquivo(f.produto, f.cliente, f.versao, pdf))
    if (!pdf) {
        arq.writeText(htmlDoCliente(f, cenario, exploracao))
    } else {
        gravarPdf(arq, blocosDoPdf(f, cenario, tela, exploracao))
    }
    arq
}

private fun texto(s: String, paint: TextPaint) = StaticLayout.Builder.obtain(s, 0, s.length, paint, LARGURA).build()

private fun gravarPdf(arq: File, blocos: List<Bloco>) {
    val corpo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 31, 56)
        textSize = 13f
    }
    val titulo = TextPaint(corpo).apply {
        color = Color.rgb(13, 59, 122)
        isFakeBoldText = true
    }
    val marca = TextPaint(titulo).apply { textSize = 20f }
    val rotulos = blocos.map { texto(it.rotulo, titulo) }
    val valores = blocos.map { texto(it.valor, corpo) }
    val medidas = blocos.indices.map { i ->
        val v = valores[i]
        Medida(
            rotulos[i].height + 4,
            if (blocos[i].barras.isNotEmpty()) {
                blocos[i].barras.map { ALTURA_BARRA }
            } else {
                (0 until v.lineCount).map { v.getLineBottom(it) - v.getLineTop(it) }
            }
        )
    }
    val paginas = paginar(medidas, ALTURA)
    val doc = PdfDocument()
    try {
        paginas.forEachIndexed { n, trechos ->
            val pag = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, n + 1).create())
            pag.canvas.apply {
                drawText("Tradutor PJ", 40f, 50f, marca)
                drawRect(40f, 64f, 555f, 67f, marca)
                for (t in trechos) {
                    val b = blocos[t.bloco]
                    save()
                    translate(40f, 85f + t.topo)
                    rotulos[t.bloco].draw(this)
                    translate(0f, medidas[t.bloco].rotulo.toFloat())
                    if (b.barras.isNotEmpty()) {
                        val maior = b.barras.maxOf { it.valor }.coerceAtLeast(1.0)
                        val cores = intArrayOf(Color.rgb(25, 84, 166), Color.rgb(217, 119, 6), Color.rgb(14, 165, 233))
                        for (k in t.de until t.ate) {
                            val barra = b.barras[k]
                            drawText(barra.legenda + ": " + reais(barra.valor), 0f, 13f, corpo)
                            drawRect(0f, 19f, (LARGURA * barra.valor.coerceAtLeast(0.0) / maior).toFloat(), 29f, Paint().apply { color = cores[k % cores.size] })
                            translate(0f, ALTURA_BARRA.toFloat())
                        }
                    } else if (t.ate > t.de) {
                        val v = valores[t.bloco]
                        val y = v.getLineTop(t.de)
                        clipRect(0, 0, LARGURA, v.getLineBottom(t.ate - 1) - y)
                        translate(0f, -y.toFloat())
                        v.draw(this)
                    }
                    restore()
                }
                translate(40f, 760f)
                texto(aviso, corpo).draw(this)
                drawText("Página ${n + 1} de ${paginas.size}", 0f, 60f, corpo)
            }
            doc.finishPage(pag)
        }
        arq.outputStream().use { doc.writeTo(it) }
    } finally {
        doc.close()
    }
}

/** Blocos estruturados dos capítulos no formato ativo para paginação A4 em [PdfDocument]. */
internal fun blocosPdfDosCapitulos(
    f: Ficha,
    dados: String,
    formato: FormatoNarrativa,
    edicoes: EdicoesDeCenario = emptyMap(),
    explorando: Boolean = false
): List<Bloco> {
    require(f.aprovada) { "Aprove o explicador antes de enviar." }
    val estado = requireNotNull(estadoDosCapitulos(f, dados)) { "Explicador sem capítulos disponíveis." }
    val narrativa = narrativaDosCapitulos(f, estado, formato)
    val comparador = cenariosDaComparacao(estado, edicoes)
    val emExploracao = explorando || edicoes.isNotEmpty() || estado.modelo.controles.any { estado.alterado(it.id) }
    val blocos = mutableListOf<Bloco>()
    blocos += Bloco(
        "${f.produto} · ${f.cliente} · ${formato.rotulo}",
        if (emExploracao) rotuloExploracao(f.versao) else "Valores aprovados · v${f.versao}"
    )
    narrativa.secoes.forEachIndexed { idx, secao ->
        val linhas = buildList {
            add(secao.pergunta)
            add("${secao.destaque.rotulo}: ${secao.destaque.texto}")
            if (secao.legenda.isNotBlank()) add(secao.legenda)
            secao.texto?.takeIf { it.isNotBlank() }?.let(::add)
            secao.indicadores.forEach { add("• ${it.rotulo}: ${it.texto}") }
        }
        blocos += Bloco("${narrativa.posicao(idx)} — ${secao.titulo}", linhas.joinToString("\n"))
    }
    val linhasComparacao = comparador.cenarios.map { c ->
        val prazo = c.estado.leitura.valores.getValue("prazo").texto
        val sufixo = if (c.editado) " (editado)" else ""
        val resumoValores = c.estado.leitura.valores.values.joinToString(" · ") { "${it.rotulo}: ${it.texto}" }
        "$prazo$sufixo — $resumoValores"
    }
    if (linhasComparacao.isNotEmpty()) {
        blocos += Bloco("Comparação de prazos", linhasComparacao.joinToString("\n"))
    }
    if (narrativa.custos.isNotEmpty()) {
        blocos += Bloco("Custos", narrativa.custos.joinToString("\n") { "${it.rotulo}: ${it.texto}" })
    }
    if (narrativa.riscos.isNotEmpty()) {
        blocos += Bloco("Riscos", narrativa.riscos.joinToString("\n"))
    }
    if (narrativa.limitacoes.isNotEmpty()) {
        blocos += Bloco("Limitações e fontes", (narrativa.limitacoes + narrativa.referencias).distinct().joinToString("\n"))
    }
    return blocos
}

/** Grava o HTML offline dos capítulos no formato ativo e com edições de prazo preservadas. */
internal suspend fun gravarHtmlCapitulos(
    ctx: Context,
    f: Ficha,
    dados: String,
    posicao: String?,
    formato: FormatoNarrativa,
    edicoes: EdicoesDeCenario = emptyMap(),
    escuro: Boolean = false,
    onde: CoroutineDispatcher = Dispatchers.IO
): File = withContext(onde) {
    require(f.aprovada) { "Aprove o explicador antes de enviar." }
    val estado = requireNotNull(estadoDosCapitulos(f, dados)) { "Explicador sem capítulos disponíveis." }
    val basePos = PosicaoLeitor.reabrir(posicao, estado.modelo, prazosVizinhos(estado), estado.valores.getValue("prazo").intValueExact())
    val posComFormato = basePos.copy(formato = formato.name.lowercase()).paraJson()
    val html = htmlDosCapitulos(f, estado, posComFormato, escuro, edicoes)
    val dir = diretorioEnvios(ctx)
    val baseNome = nomeArquivo(f.produto, f.cliente, f.versao, false).removeSuffix(".html")
    val arq = File(dir, "$baseNome-capitulos-${formato.name.lowercase()}.html")
    arq.writeText(html)
    arq
}

/** Grava o PDF paginado em A4 dos capítulos no formato ativo e com edições de prazo preservadas. */
internal suspend fun gravarPdfCapitulos(
    ctx: Context,
    f: Ficha,
    dados: String,
    formato: FormatoNarrativa,
    edicoes: EdicoesDeCenario = emptyMap(),
    explorando: Boolean = false,
    onde: CoroutineDispatcher = Dispatchers.IO
): File = withContext(onde) {
    require(f.aprovada) { "Aprove o explicador antes de enviar." }
    val blocos = blocosPdfDosCapitulos(f, dados, formato, edicoes, explorando)
    val dir = diretorioEnvios(ctx)
    val baseNome = nomeArquivo(f.produto, f.cliente, f.versao, true).removeSuffix(".pdf")
    val arq = File(dir, "$baseNome-capitulos-${formato.name.lowercase()}.pdf")
    gravarPdf(arq, blocos)
    arq
}
