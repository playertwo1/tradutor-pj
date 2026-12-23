package br.com.notefael.tradutorpj

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.StatFs
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Surface
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException
import kotlin.math.roundToInt
import org.json.JSONObject

/*
 * M48 · Vídeo MP4 local (Android MediaCodec + MediaMuxer).
 * Parte sempre de `fichaParaCliente` (apenas aprovado, D7).
 * Renderiza fora da tela via Bitmap/Canvas + OpenGL ES em Surface do codificador: nunca captura barras, notificações ou controles privados.
 */

const val VIDEO_LARGURA = 720
const val VIDEO_ALTURA = 1280
const val VIDEO_FPS = 30
const val VIDEO_BITRATE = 2_000_000
const val MARGEM_SEGURANCA_ESPACO_BYTES = 4L * 1024L * 1024L
const val DURACAO_MINIMA_CENA_MS = 3_000L
const val DURACAO_MAXIMA_CENA_MS = 12_000L
const val DURACAO_AVISO_MINIMA_MS = 4_500L
const val DURACAO_TRANSICAO_MS = 300L
const val TIMEOUT_DRENAGEM_EOS_MS = 10_000L
private const val TIMEOUT_DEQUEUE_US = 10_000L
private const val EGL_RECORDABLE_ANDROID = 0x3142

enum class CapituloVideo(val id: String, val rotulo: String) {
    ABERTURA("abertura", "Abertura e resultado"),
    EXPLICACAO("explicacao", "Explicação"),
    PREMISSAS("premissas", "Premissas"),
    GRAFICO("grafico", "Composição e custos"),
    RISCOS("riscos", "Riscos"),
    MEMORIA("memoria", "Como calculei e fontes")
}

enum class TransicaoVideo(val rotulo: String) {
    SURGIR("Surgir suave"),
    DESLIZAR("Deslizar para o lado"),
    DESTAQUE("Destaque de número"),
    NENHUMA("Corte seco")
}

data class CenaVideo(
    val id: String,
    val numero: Int,
    val totalCenas: Int,
    val titulo: String,
    val subtitulo: String,
    val destaque: String,
    val linhas: List<String>,
    val barras: List<Barra> = emptyList(),
    val duracaoMs: Long,
    val transicao: TransicaoVideo,
    val transicaoMs: Long = DURACAO_TRANSICAO_MS,
    val avisoRodape: String = aviso,
    val ehEncerramento: Boolean = false
) {
    val quadros: Int
        get() = ((duracaoMs * VIDEO_FPS) / 1000L).toInt().coerceAtLeast(1)
}

data class RoteiroVideo(
    val produto: String,
    val cliente: String,
    val versao: Int,
    val cenario: String,
    val cenas: List<CenaVideo>,
    val aviso: String,
    val origem: String
) {
    val duracaoTotalMs: Long get() = cenas.sumOf { it.duracaoMs }
    val totalQuadros: Int get() = cenas.sumOf { it.quadros }
    val tamanhoEstimadoBytes: Long
        get() = ((duracaoTotalMs / 1000.0) * (VIDEO_BITRATE / 8.0) * 1.15).toLong().coerceAtLeast(512L * 1024L)
}

data class ProgressoVideo(
    val cenaAtual: Int,
    val totalCenas: Int,
    val tituloCena: String,
    val quadroAtual: Int,
    val totalQuadros: Int
) {
    val fracao: Float
        get() = when {
            totalQuadros <= 0 -> 0f
            quadroAtual >= totalQuadros -> 1f
            else -> (quadroAtual.toFloat() / totalQuadros).coerceIn(0f, 0.99f)
        }
    val percentual: Int
        get() = when {
            totalQuadros <= 0 -> 0
            quadroAtual >= totalQuadros -> 100
            else -> (fracao * 100f).roundToInt().coerceIn(0, 99)
        }
}

sealed class ResultadoVideo {
    data class Sucesso(val arquivo: File, val roteiro: RoteiroVideo, val tamanhoBytes: Long) : ResultadoVideo()
    data class Cancelado(val motivo: String = "Exportação de vídeo cancelada.") : ResultadoVideo()
    data class Falha(val motivo: String, val faltaEspaco: Boolean = false) : ResultadoVideo()
}

fun interface VerificadorEspaco {
    fun bytesDisponiveis(diretorio: File): Long
}

fun interface MotorCodificacaoVideo {
    fun codificar(
        roteiro: RoteiroVideo,
        arquivoTemporario: File,
        cancelado: () -> Boolean,
        onQuadro: (cenaIndice: Int, quadroGlobal: Int) -> Unit
    )
}

object VerificadorEspacoStatFs : VerificadorEspaco {
    override fun bytesDisponiveis(diretorio: File): Long {
        val alvo = if (diretorio.exists()) diretorio else diretorio.parentFile ?: diretorio
        return StatFs(alvo.absolutePath).availableBytes
    }
}

/** Calcula duração de leitura confortável para que números e aviso permaneçam legíveis. */
fun calcularDuracaoLeituraMs(texto: String, ehEncerramento: Boolean = false): Long {
    val palavras = texto.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
    val estimada = 2_200L + palavras * 260L
    val minimo = if (ehEncerramento) DURACAO_AVISO_MINIMA_MS else DURACAO_MINIMA_CENA_MS
    return estimada.coerceIn(minimo, DURACAO_MAXIMA_CENA_MS)
}

/** Quebra o texto em linhas curtas para leitura em vídeo 720×1280 sem cortes. */
fun quebrarTextoVideo(texto: String, maximoCaracteresPorLinha: Int = 38): List<String> {
    if (texto.isBlank()) return emptyList()
    val saida = mutableListOf<String>()
    for (paragrafo in texto.trim().split('\n')) {
        var resto = paragrafo.trim()
        if (resto.isEmpty()) continue
        while (resto.length > maximoCaracteresPorLinha) {
            var corte = resto.lastIndexOf(' ', maximoCaracteresPorLinha)
            if (corte <= 0) corte = maximoCaracteresPorLinha
            saida += resto.substring(0, corte).trimEnd()
            resto = resto.substring(corte).trimStart()
        }
        if (resto.isNotEmpty()) saida += resto
    }
    return saida
}

private const val LINHAS_ORIGEM_POR_CENA = 12

/** O que cabe no cartão abaixo do título e do destaque; além disso o desenho cortaria o fim do texto. */
internal const val LINHAS_POR_CENA = 14

/** Palavras que ainda cabem no tempo máximo de uma cena, já descontado o título (ver [calcularDuracaoLeituraMs]). */
private const val PALAVRAS_ORIGEM_POR_CENA = 32

/** Reparte as origens em cenas, sem passar da altura do cartão nem do tempo de leitura. */
private fun cenasDeOrigem(textos: List<String>): List<List<String>> {
    fun palavras(linhas: List<String>) = linhas.sumOf { l -> l.split(Regex("\\s+")).count { it.isNotEmpty() } }
    val cenas = mutableListOf<List<String>>()
    var atual = emptyList<String>()
    for (parte in textos.flatMap { quebrarTextoVideo(it).chunked(LINHAS_ORIGEM_POR_CENA) }) {
        val junto = atual + parte
        if (atual.isNotEmpty() && (junto.size > LINHAS_ORIGEM_POR_CENA || palavras(junto) > PALAVRAS_ORIGEM_POR_CENA)) {
            cenas += atual
            atual = parte
        } else {
            atual = junto
        }
    }
    if (atual.isNotEmpty()) cenas += atual
    return cenas
}

/** Capítulos disponíveis para seleção na ficha aprovada. */
fun capitulosDisponiveis(f: Ficha, cenario: Int? = null): List<CapituloVideo> {
    val o = JSONObject(fichaParaCliente(f, cenario).dados)
    val barras = barrasDoGrafico(o)
    return CapituloVideo.entries.filter { cap ->
        cap != CapituloVideo.GRAFICO || barras.isNotEmpty()
    }
}

/**
 * Monta o roteiro do vídeo a partir da ficha aprovada e dos capítulos selecionados.
 * O encerramento com o aviso obrigatório (D15) é sempre incluído no final.
 */
fun roteiroDoVideo(
    f: Ficha,
    cenario: Int? = null,
    capitulosSelecionados: Set<CapituloVideo> = CapituloVideo.entries.toSet(),
    tela: Tela = Tela()
): RoteiroVideo {
    require(capitulosSelecionados.isNotEmpty()) { "Selecione ao menos um capítulo para o vídeo." }

    val expl = extrairExplicador(
        f = f,
        cenario = cenario,
        cenarioPadrao = "Valores aprovados",
        incluirTaxaVazia = false,
        erroValorPrazo = "Faltam valor e prazo válidos no explicador."
    )
    if (expl.base) {
        val o = expl.dados
        fun dec(chave: String, padrao: BigDecimal? = null): BigDecimal = if (!o.has(chave)) {
            requireNotNull(padrao) { "Falta o número \"$chave\" no explicador." }
        } else {
            requireNotNull(o.get(chave).toString().toBigDecimalOrNull()) { "O campo \"$chave\" não é um número." }
        }

        val laudo = laudoDosNumeros(
            f.produto,
            dec("valor"),
            expl.prazo,
            dec("taxa"),
            dec("reserva", BigDecimal.ZERO),
            dec("lance", BigDecimal.ZERO),
            if (o.has("resultado")) dec("resultado") else null
        )
        require(laudo.classificacao != ClassificacaoConferencia.Inconsistencia) {
            "Exportação interrompida. " + textoLaudo(laudo)
        }
    }

    val rotuloPrincipal = tela.rotulo.takeIf { expl.base && it.isNotBlank() } ?: expl.rotuloPrincipal
    val textoPrincipal = tela.resultado.takeIf { expl.base && it.isNotBlank() } ?: reais(expl.valorPrincipal)
    val memoriaLinhas = buildList {
        val calc = if (expl.base && tela.memoria.isNotBlank()) {
            tela.memoria
        } else {
            listOf(expl.formula, expl.calculo).filter { it.isNotEmpty() }.joinToString("\n")
        }
        if (calc.isNotEmpty()) addAll(quebrarTextoVideo(calc))
        addAll(quebrarTextoVideo("Fonte: ${expl.fonte}"))
        if (expl.indices.isNotEmpty()) addAll(quebrarTextoVideo("Índices: ${expl.indices}"))
    }
    val origem = "Tradutor PJ · Versão ${f.versao} · Aprovado"

    data class RascunhoCena(
        val id: String,
        val titulo: String,
        val subtitulo: String,
        val destaque: String,
        val linhas: List<String>,
        val barras: List<Barra>,
        val transicao: TransicaoVideo,
        val ehEncerramento: Boolean = false
    )

    val rascunhos = mutableListOf<RascunhoCena>()
    if (CapituloVideo.ABERTURA in capitulosSelecionados) {
        rascunhos += RascunhoCena(
            id = CapituloVideo.ABERTURA.id,
            titulo = "${f.produto} · ${f.cliente}",
            subtitulo = "${expl.nomeCenario} · Dados ilustrativos",
            destaque = "$rotuloPrincipal: $textoPrincipal",
            linhas = listOf(origem) + tela.extra.takeIf { expl.base && it.isNotBlank() }?.let(::quebrarTextoVideo).orEmpty(),
            barras = emptyList(),
            transicao = TransicaoVideo.SURGIR
        )
    }
    if (CapituloVideo.EXPLICACAO in capitulosSelecionados) {
        rascunhos += RascunhoCena(
            id = CapituloVideo.EXPLICACAO.id,
            titulo = "O que está na simulação",
            subtitulo = expl.nomeCenario,
            destaque = textoPrincipal,
            linhas = quebrarTextoVideo(expl.explicacao),
            barras = emptyList(),
            transicao = TransicaoVideo.DESLIZAR
        )
    }
    if (CapituloVideo.PREMISSAS in capitulosSelecionados) {
        rascunhos += RascunhoCena(
            id = CapituloVideo.PREMISSAS.id,
            titulo = "Premissas do cenário",
            subtitulo = expl.nomeCenario,
            destaque = reais(expl.valor) + " · ${expl.prazo} meses",
            linhas = expl.premissas,
            barras = emptyList(),
            transicao = TransicaoVideo.DESTAQUE
        )
    }
    if (CapituloVideo.GRAFICO in capitulosSelecionados && expl.barras.isNotEmpty()) {
        rascunhos += RascunhoCena(
            id = CapituloVideo.GRAFICO.id,
            titulo = "Composição e custos",
            subtitulo = expl.nomeCenario,
            destaque = expl.barras.firstOrNull()?.let { "${it.legenda}: ${reais(it.valor)}" }.orEmpty(),
            linhas = expl.barras.map { "${it.legenda}: ${reais(it.valor)}" },
            barras = expl.barras,
            transicao = TransicaoVideo.DESLIZAR
        )
    }
    if (CapituloVideo.RISCOS in capitulosSelecionados) {
        rascunhos += RascunhoCena(
            id = CapituloVideo.RISCOS.id,
            titulo = "Riscos e pontos de atenção",
            subtitulo = expl.nomeCenario,
            destaque = "Atenção antes de decidir",
            linhas = quebrarTextoVideo(expl.risco),
            barras = emptyList(),
            transicao = TransicaoVideo.SURGIR
        )
    }
    if (CapituloVideo.MEMORIA in capitulosSelecionados) {
        rascunhos += RascunhoCena(
            id = CapituloVideo.MEMORIA.id,
            titulo = "Como calculei e fontes",
            subtitulo = expl.nomeCenario,
            destaque = "$rotuloPrincipal: $textoPrincipal",
            linhas = memoriaLinhas,
            barras = emptyList(),
            transicao = TransicaoVideo.DESLIZAR
        )
        // Só o formato curto: o vídeo é lido no tempo. A origem compara o aprovado original com o que vai no vídeo.
        val origens = linhasDeOrigem(f, fichaParaCliente(f, cenario))
        val nota = listOfNotNull(NOTA_DADO_OFICIAL.takeIf { origens.any { it.rotulo == OrigemNumero.OFICIAL.rotulo } })
        rascunhos += cenasDeOrigem(origens.map { it.curta } + nota).map { linhas ->
            RascunhoCena(
                id = CapituloVideo.MEMORIA.id,
                titulo = TITULO_ORIGENS,
                subtitulo = expl.nomeCenario,
                destaque = "",
                linhas = linhas,
                barras = emptyList(),
                transicao = TransicaoVideo.DESLIZAR
            )
        }
    }

    // Caso o usuário tenha escolhido apenas GRAFICO num tema sem barras, garante falha explícita.
    require(rascunhos.isNotEmpty()) { "Nenhum capítulo selecionado possui conteúdo disponível." }

    rascunhos += RascunhoCena(
        id = "encerramento",
        titulo = "Aviso importante",
        subtitulo = origem,
        destaque = "Dados ilustrativos",
        linhas = quebrarTextoVideo(aviso, maximoCaracteresPorLinha = 34),
        barras = emptyList(),
        transicao = TransicaoVideo.SURGIR,
        ehEncerramento = true
    )

    // Texto longo continua em outra cena, em vez de perder as últimas linhas (muitas vezes, a fonte).
    val inteiras = rascunhos.flatMap { r ->
        if (r.barras.isNotEmpty() || r.linhas.size <= LINHAS_POR_CENA) {
            listOf(r)
        } else {
            r.linhas.chunked(LINHAS_POR_CENA).mapIndexed { i, linhas ->
                if (i == 0) r.copy(linhas = linhas) else r.copy(titulo = "${r.titulo} (continuação)", destaque = "", linhas = linhas)
            }
        }
    }
    val total = inteiras.size
    val cenas = inteiras.mapIndexed { i, r ->
        val textoLeitura = listOf(r.titulo, r.destaque).plus(r.linhas).joinToString(" ")
        CenaVideo(
            id = r.id,
            numero = i + 1,
            totalCenas = total,
            titulo = r.titulo,
            subtitulo = r.subtitulo,
            destaque = r.destaque,
            linhas = r.linhas,
            barras = r.barras,
            duracaoMs = calcularDuracaoLeituraMs(textoLeitura, r.ehEncerramento),
            transicao = r.transicao,
            transicaoMs = if (r.transicao == TransicaoVideo.NENHUMA) 0L else DURACAO_TRANSICAO_MS,
            avisoRodape = aviso,
            ehEncerramento = r.ehEncerramento
        )
    }

    return RoteiroVideo(
        produto = f.produto,
        cliente = f.cliente,
        versao = f.versao,
        cenario = expl.nomeCenario,
        cenas = cenas,
        aviso = aviso,
        origem = origem
    )
}

private fun formatarMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f MB", mb)
}

/**
 * Executa a exportação local para [destinoFinal] usando um arquivo temporário exclusivo no mesmo diretório
 * e publicação atômica. Em cancelamento ou falha (incluindo falta de espaço), apaga o temporário,
 * preserva qualquer arquivo anterior no destino e não emite progresso final (100%).
 */
fun exportarVideoLocal(
    roteiro: RoteiroVideo,
    destinoFinal: File,
    verificadorEspaco: VerificadorEspaco = VerificadorEspacoStatFs,
    motor: MotorCodificacaoVideo = CodificadorMediaCodec,
    cancelado: () -> Boolean = { false },
    onProgresso: (ProgressoVideo) -> Unit = {}
): ResultadoVideo {
    if (cancelado()) return ResultadoVideo.Cancelado()

    val diretorio = destinoFinal.parentFile ?: File(".")
    if (!diretorio.exists() && !diretorio.mkdirs()) {
        return ResultadoVideo.Falha("Não foi possível criar a pasta de saída do vídeo.")
    }

    val disponivel = runCatching { verificadorEspaco.bytesDisponiveis(diretorio) }.getOrDefault(-1L)
    val necessario = roteiro.tamanhoEstimadoBytes + MARGEM_SEGURANCA_ESPACO_BYTES
    if (disponivel in 0 until necessario) {
        return ResultadoVideo.Falha(
            "Espaço insuficiente no aparelho. Necessário cerca de ${formatarMb(necessario)}, disponível ${formatarMb(disponivel)}.",
            faltaEspaco = true
        )
    }

    var temporario: File? = null
    return try {
        val prefixo = "${destinoFinal.name}.".let { if (it.length < 3) "tmp_$it" else it }
        val arquivoTmp = Files.createTempFile(diretorio.toPath(), prefixo, ".tmp").toFile()
        temporario = arquivoTmp

        val totalQuadros = roteiro.totalQuadros
        val totalCenas = roteiro.cenas.size
        motor.codificar(roteiro, arquivoTmp, cancelado) { cenaIndice, quadroGlobal ->
            val cena = roteiro.cenas[cenaIndice.coerceIn(0, totalCenas - 1)]
            val quadroEmCurso = quadroGlobal.coerceIn(0, (totalQuadros - 1).coerceAtLeast(0))
            onProgresso(
                ProgressoVideo(
                    cenaAtual = cena.numero,
                    totalCenas = totalCenas,
                    tituloCena = cena.titulo,
                    quadroAtual = quadroEmCurso,
                    totalQuadros = totalQuadros
                )
            )
        }

        if (cancelado()) {
            return ResultadoVideo.Cancelado()
        }

        if (!arquivoTmp.exists() || arquivoTmp.length() <= 0L) {
            return ResultadoVideo.Falha("O arquivo MP4 gerado ficou vazio.")
        }

        publicarVideoAtomicamente(arquivoTmp, destinoFinal)

        roteiro.cenas.lastOrNull()?.let { ultimaCena ->
            onProgresso(
                ProgressoVideo(
                    cenaAtual = ultimaCena.numero,
                    totalCenas = totalCenas,
                    tituloCena = ultimaCena.titulo,
                    quadroAtual = totalQuadros,
                    totalQuadros = totalQuadros
                )
            )
        }
        ResultadoVideo.Sucesso(destinoFinal, roteiro, destinoFinal.length())
    } catch (_: CancellationException) {
        ResultadoVideo.Cancelado()
    } catch (e: IOException) {
        val msg = e.message.orEmpty()
        val semEspaco = msg.contains("ENOSPC", ignoreCase = true) || msg.contains("No space", ignoreCase = true)
        val motivo = if (semEspaco) {
            "Espaço insuficiente durante a gravação do vídeo."
        } else {
            "Falha ao gravar o arquivo MP4: ${msg.ifBlank { "erro de escrita" }}."
        }
        ResultadoVideo.Falha(motivo, faltaEspaco = semEspaco)
    } catch (e: Exception) {
        ResultadoVideo.Falha("Não foi possível codificar o vídeo MP4: ${e.message ?: "erro no codificador"}.")
    } finally {
        temporario?.let { runCatching { if (it.exists()) it.delete() } }
    }
}

private val travaPublicacaoVideo = Any()

/** Troca o destino só quando o temporário está completo. Publicações simultâneas no mesmo destino são serializadas. */
internal fun publicarVideoAtomicamente(temporario: File, destinoFinal: File) {
    val origem = temporario.toPath()
    val destino = destinoFinal.toPath()
    synchronized(travaPublicacaoVideo) {
        try {
            Files.move(origem, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(origem, destino, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

internal sealed class SaidaEncoder {
    data object TentarDepois : SaidaEncoder()
    data object FormatoAlterado : SaidaEncoder()
    data class Buffer(
        val indice: Int,
        val size: Int,
        val ehCodecConfig: Boolean,
        val ehFimFluxo: Boolean
    ) : SaidaEncoder()
}

internal interface SessaoCodificacaoVideo {
    fun renderizarQuadro(
        roteiro: RoteiroVideo,
        cena: CenaVideo,
        progressoTransicao: Float,
        quadroGlobal: Int,
        redesenhar: Boolean
    )

    fun sinalizarFimDoFluxo()
    fun desenfileirarSaida(timeoutUs: Long): SaidaEncoder
    fun iniciarMuxer()
    fun gravarAmostra(indice: Int, presentationTimeUs: Long)
    fun liberarBufferSaida(indice: Int)
    fun pararMuxer()
    fun liberarRecursos()
}

internal fun executarCicloCodificacao(
    roteiro: RoteiroVideo,
    sessao: SessaoCodificacaoVideo,
    cancelado: () -> Boolean,
    onQuadro: (cenaIndice: Int, quadroGlobal: Int) -> Unit,
    prazoDrenagemEosMs: Long = TIMEOUT_DRENAGEM_EOS_MS,
    relogioMs: () -> Long = System::currentTimeMillis
) {
    var muxerIniciado = false
    var quadrosGravados = 0L
    var eosRecebido = false

    fun drenar(fimDoFluxo: Boolean) {
        if (fimDoFluxo) {
            if (cancelado()) throw CancellationException("Exportação cancelada")
            sessao.sinalizarFimDoFluxo()
        }
        val limiteMs = relogioMs() + prazoDrenagemEosMs.coerceAtLeast(1L)
        while (true) {
            if (cancelado()) throw CancellationException("Exportação cancelada")
            if (fimDoFluxo && relogioMs() >= limiteMs) {
                throw IOException("Tempo esgotado ao finalizar a codificação do vídeo (EOS).")
            }
            when (val saida = sessao.desenfileirarSaida(if (fimDoFluxo) TIMEOUT_DEQUEUE_US else 0L)) {
                is SaidaEncoder.TentarDepois -> {
                    if (!fimDoFluxo) break
                    if (cancelado()) throw CancellationException("Exportação cancelada")
                    if (relogioMs() >= limiteMs) {
                        throw IOException("Tempo esgotado ao finalizar a codificação do vídeo (EOS).")
                    }
                }
                is SaidaEncoder.FormatoAlterado -> {
                    if (muxerIniciado) error("Formato de saída do codificador alterado após início do MP4.")
                    sessao.iniciarMuxer()
                    muxerIniciado = true
                }
                is SaidaEncoder.Buffer -> {
                    if (saida.size > 0 && !saida.ehCodecConfig) {
                        check(muxerIniciado) { "Dados de vídeo recebidos antes da definição do formato MP4." }
                        val ptsUs = (quadrosGravados * 1_000_000L) / VIDEO_FPS
                        sessao.gravarAmostra(saida.indice, ptsUs)
                        quadrosGravados++
                    }
                    sessao.liberarBufferSaida(saida.indice)
                    if (saida.ehFimFluxo) {
                        eosRecebido = true
                        break
                    }
                }
            }
        }
    }

    try {
        var quadroGlobal = 0
        roteiro.cenas.forEachIndexed { cenaIndice, cena ->
            val quadrosCena = cena.quadros
            val quadrosTransicao = ((cena.transicaoMs * VIDEO_FPS) / 1000L).toInt().coerceAtLeast(0)
            for (q in 0 until quadrosCena) {
                if (cancelado()) throw CancellationException("Exportação cancelada")
                val progressoTransicao = if (quadrosTransicao <= 0 || q >= quadrosTransicao) {
                    1f
                } else {
                    (q + 1).toFloat() / quadrosTransicao.toFloat()
                }
                val redesenhar = (q == 0) || (q <= quadrosTransicao)

                sessao.renderizarQuadro(roteiro, cena, progressoTransicao, quadroGlobal, redesenhar)
                drenar(fimDoFluxo = false)
                quadroGlobal++
                onQuadro(cenaIndice, quadroGlobal)
            }
        }
        drenar(fimDoFluxo = true)
        if (cancelado()) throw CancellationException("Exportação cancelada")
        check(eosRecebido) { "O codificador encerrou sem confirmar o fim do fluxo (EOS)." }
        check(muxerIniciado) { "O arquivo MP4 não iniciou a trilha de vídeo." }
        check(quadrosGravados > 0L) { "Nenhum quadro foi gravado no arquivo MP4." }
        sessao.pararMuxer()
    } finally {
        sessao.liberarRecursos()
    }
}

/**
 * Codificador H.264/MP4 usando exclusivamente APIs nativas do Android
 * (MediaCodec + MediaMuxer + Surface via EGL14/GLES20 com Bitmap/Canvas).
 */
object CodificadorMediaCodec : MotorCodificacaoVideo {
    override fun codificar(
        roteiro: RoteiroVideo,
        arquivoTemporario: File,
        cancelado: () -> Boolean,
        onQuadro: (cenaIndice: Int, quadroGlobal: Int) -> Unit
    ) {
        val sessao = SessaoMediaCodec(arquivoTemporario)
        sessao.preparar()
        executarCicloCodificacao(
            roteiro = roteiro,
            sessao = sessao,
            cancelado = cancelado,
            onQuadro = onQuadro
        )
    }
}

private class SessaoMediaCodec(private val arquivoTemporario: File) : SessaoCodificacaoVideo {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private val info = MediaCodec.BufferInfo()

    private var surface: Surface? = null
    private var codecIniciado = false
    private var faixaVideo = -1

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var programaGl = 0
    private var textureId = 0
    private var texturaInicializada = false
    private var aPosLoc = -1
    private var aTexLoc = -1
    private var uTexLoc = -1
    private var bufferPosicao: FloatBuffer? = null
    private var bufferTextura: FloatBuffer? = null
    private var bitmap: Bitmap? = null
    private var canvas: Canvas? = null

    fun preparar() {
        try {
            verificarSuporteAvc()
            val encoder = try {
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            } catch (e: IOException) {
                throw IllegalStateException("Este aparelho não conseguiu abrir o codificador H.264.", e)
            }
            codec = encoder
            muxer = MediaMuxer(arquivoTemporario.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val formato = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_LARGURA, VIDEO_ALTURA).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder.configure(formato, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            surface = inputSurface
            inicializarEglEGl(inputSurface)
            bitmap = Bitmap.createBitmap(VIDEO_LARGURA, VIDEO_ALTURA, Bitmap.Config.ARGB_8888)
            canvas = Canvas(bitmap!!)
            encoder.start()
            codecIniciado = true
        } catch (t: Throwable) {
            liberarRecursos()
            throw t
        }
    }

    /** Falha cedo, com motivo legível, se o aparelho não codifica H.264 no tamanho, taxa e bitrate do vídeo. */
    private fun verificarSuporteAvc() {
        val tipo = MediaFormat.MIMETYPE_VIDEO_AVC
        val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && tipo in it.supportedTypes }
        check(encoders.isNotEmpty()) { "Este aparelho não tem codificador H.264 para gerar o vídeo." }
        val compativel = encoders.any { info ->
            runCatching {
                val video = info.getCapabilitiesForType(tipo).videoCapabilities
                video != null &&
                    video.areSizeAndRateSupported(VIDEO_LARGURA, VIDEO_ALTURA, VIDEO_FPS.toDouble()) &&
                    video.bitrateRange.contains(VIDEO_BITRATE)
            }.getOrDefault(false)
        }
        check(compativel) {
            "Este aparelho não codifica H.264 em ${VIDEO_LARGURA}×$VIDEO_ALTURA a $VIDEO_FPS quadros por segundo."
        }
    }

    private fun inicializarEglEGl(inputSurface: Surface) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "Falha ao abrir display EGL." }
        val versao = IntArray(2)
        check(EGL14.eglInitialize(display, versao, 0, versao, 1)) { "Falha ao inicializar EGL." }
        eglDisplay = display

        val config = escolherConfigEgl(display)
        val contexto = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0
        )
        check(contexto != null && contexto != EGL14.EGL_NO_CONTEXT) { "Falha ao criar contexto OpenGL ES 2.0." }
        eglContext = contexto

        val janela = EGL14.eglCreateWindowSurface(
            display,
            config,
            inputSurface,
            intArrayOf(EGL14.EGL_NONE),
            0
        )
        check(janela != null && janela != EGL14.EGL_NO_SURFACE) { "Falha ao criar EGLSurface para o codificador." }
        eglSurface = janela

        check(EGL14.eglMakeCurrent(display, janela, janela, contexto)) { "Falha ao ativar contexto EGL." }

        val programa = criarProgramaTextura()
        programaGl = programa
        aPosLoc = GLES20.glGetAttribLocation(programa, "aPos")
        aTexLoc = GLES20.glGetAttribLocation(programa, "aTex")
        uTexLoc = GLES20.glGetUniformLocation(programa, "uTex")
        bufferPosicao = floatBufferDe(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        bufferTextura = floatBufferDe(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        textureId = texIds[0]
        check(textureId != 0) { "Falha ao alocar textura OpenGL." }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun escolherConfigEgl(display: EGLDisplay): EGLConfig {
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val atributosPreferidos = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        if (EGL14.eglChooseConfig(display, atributosPreferidos, 0, configs, 0, 1, numConfigs, 0) &&
            numConfigs[0] > 0 &&
            configs[0] != null
        ) {
            return configs[0]!!
        }
        val atributosBasicos = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        check(
            EGL14.eglChooseConfig(display, atributosBasicos, 0, configs, 0, 1, numConfigs, 0) &&
                numConfigs[0] > 0 &&
                configs[0] != null
        ) {
            "Nenhuma configuração EGL compatível encontrada."
        }
        return configs[0]!!
    }

    override fun renderizarQuadro(
        roteiro: RoteiroVideo,
        cena: CenaVideo,
        progressoTransicao: Float,
        quadroGlobal: Int,
        redesenhar: Boolean
    ) {
        val bmp = checkNotNull(bitmap)
        val cnv = checkNotNull(canvas)
        if (redesenhar || !texturaInicializada) {
            desenharQuadroVideo(cnv, roteiro, cena, progressoTransicao)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            if (!texturaInicializada) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                texturaInicializada = true
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
            }
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        }

        GLES20.glViewport(0, 0, VIDEO_LARGURA, VIDEO_ALTURA)
        GLES20.glUseProgram(programaGl)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glUniform1i(uTexLoc, 0)
        GLES20.glEnableVertexAttribArray(aPosLoc)
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, bufferPosicao)
        GLES20.glEnableVertexAttribArray(aTexLoc)
        GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 0, bufferTextura)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPosLoc)
        GLES20.glDisableVertexAttribArray(aTexLoc)

        val ptsNs = (quadroGlobal.toLong() * 1_000_000_000L) / VIDEO_FPS
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs)
        check(EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
            "Falha ao publicar quadro no codificador (EGL 0x${Integer.toHexString(EGL14.eglGetError())})."
        }
    }

    override fun sinalizarFimDoFluxo() {
        checkNotNull(codec).signalEndOfInputStream()
    }

    override fun desenfileirarSaida(timeoutUs: Long): SaidaEncoder {
        val status = checkNotNull(codec).dequeueOutputBuffer(info, timeoutUs)
        return when {
            status == MediaCodec.INFO_TRY_AGAIN_LATER -> SaidaEncoder.TentarDepois
            status == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> SaidaEncoder.TentarDepois
            status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> SaidaEncoder.FormatoAlterado
            status >= 0 -> SaidaEncoder.Buffer(
                indice = status,
                size = info.size,
                ehCodecConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0,
                ehFimFluxo = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
            )
            else -> error("Estado inesperado do codificador: $status")
        }
    }

    override fun iniciarMuxer() {
        val encoder = checkNotNull(codec)
        val mp4Muxer = checkNotNull(muxer)
        faixaVideo = mp4Muxer.addTrack(encoder.outputFormat)
        mp4Muxer.start()
    }

    override fun gravarAmostra(indice: Int, presentationTimeUs: Long) {
        val encoder = checkNotNull(codec)
        val mp4Muxer = checkNotNull(muxer)
        val buffer = encoder.getOutputBuffer(indice) ?: return
        if (info.size > 0) {
            buffer.position(info.offset)
            buffer.limit(info.offset + info.size)
            info.presentationTimeUs = presentationTimeUs
            mp4Muxer.writeSampleData(faixaVideo, buffer, info)
        }
    }

    override fun liberarBufferSaida(indice: Int) {
        checkNotNull(codec).releaseOutputBuffer(indice, false)
    }

    override fun pararMuxer() {
        val mp4Muxer = checkNotNull(muxer)
        try {
            mp4Muxer.stop()
        } catch (e: RuntimeException) {
            // stop() falha se o MP4 não pôde ser fechado; o temporário é descartado e nada é publicado.
            throw IOException("o MP4 não pôde ser finalizado (${e.message ?: "muxer.stop"})", e)
        }
    }

    override fun liberarRecursos() {
        if (textureId != 0) {
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(textureId), 0) }
            textureId = 0
        }
        if (programaGl != 0) {
            runCatching { GLES20.glDeleteProgram(programaGl) }
            programaGl = 0
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            runCatching {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                runCatching { EGL14.eglDestroySurface(eglDisplay, eglSurface) }
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                runCatching { EGL14.eglDestroyContext(eglDisplay, eglContext) }
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            runCatching { EGL14.eglReleaseThread() }
            runCatching { EGL14.eglTerminate(eglDisplay) }
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
        runCatching { bitmap?.recycle() }
        bitmap = null
        canvas = null
        runCatching { surface?.release() }
        surface = null
        if (codecIniciado) {
            runCatching { codec?.stop() }
            codecIniciado = false
        }
        runCatching { codec?.release() }
        codec = null
        runCatching { muxer?.release() }
        muxer = null
    }
}

private fun floatBufferDe(dados: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(dados.size * 4)
    .order(ByteOrder.nativeOrder())
    .asFloatBuffer()
    .apply {
        put(dados)
        position(0)
    }

private fun compilarShader(tipo: Int, codigo: String): Int {
    val shader = GLES20.glCreateShader(tipo)
    check(shader != 0) { "Falha ao criar shader OpenGL." }
    GLES20.glShaderSource(shader, codigo)
    GLES20.glCompileShader(shader)
    val compilado = IntArray(1)
    GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compilado, 0)
    if (compilado[0] == 0) {
        val log = GLES20.glGetShaderInfoLog(shader)
        GLES20.glDeleteShader(shader)
        error("Falha ao compilar shader OpenGL: $log")
    }
    return shader
}

private fun criarProgramaTextura(): Int {
    val vs = compilarShader(
        GLES20.GL_VERTEX_SHADER,
        """
        attribute vec2 aPos;
        attribute vec2 aTex;
        varying vec2 vTex;
        void main() {
            gl_Position = vec4(aPos, 0.0, 1.0);
            vTex = aTex;
        }
        """.trimIndent()
    )
    val fs = compilarShader(
        GLES20.GL_FRAGMENT_SHADER,
        """
        precision mediump float;
        varying vec2 vTex;
        uniform sampler2D uTex;
        void main() {
            gl_FragColor = texture2D(uTex, vTex);
        }
        """.trimIndent()
    )
    val programa = GLES20.glCreateProgram()
    check(programa != 0) { "Falha ao criar programa OpenGL." }
    GLES20.glAttachShader(programa, vs)
    GLES20.glAttachShader(programa, fs)
    GLES20.glLinkProgram(programa)
    val linkado = IntArray(1)
    GLES20.glGetProgramiv(programa, GLES20.GL_LINK_STATUS, linkado, 0)
    GLES20.glDeleteShader(vs)
    GLES20.glDeleteShader(fs)
    if (linkado[0] == 0) {
        val log = GLES20.glGetProgramInfoLog(programa)
        GLES20.glDeleteProgram(programa)
        error("Falha ao vincular programa OpenGL: $log")
    }
    return programa
}

/* ---------- Desenho do quadro (DESIGN.md: azul profundo, âmbar para custo/atenção, contraste AA, sem verde) ---------- */

private const val COR_FUNDO = 0xFFF5F8FC.toInt() // #F5F8FC
private const val COR_SUPERFICIE = 0xFFFFFFFF.toInt() // #FFFFFF
private const val COR_SUPERFICIE_AZUL = 0xFFEAF0FA.toInt() // #EAF0FA
private const val COR_BORDA = 0xFFCBD7E8.toInt() // #CBD7E8
private const val COR_TINTA = 0xFF0F1F38.toInt() // #0F1F38
private const val COR_SUAVE = 0xFF475B78.toInt() // #475B78
private const val COR_PRIMARIA = 0xFF0D3B7A.toInt() // #0D3B7A
private const val COR_SECUNDARIA = 0xFF1954A6.toInt() // #1954A6
private const val COR_AMBAR = 0xFFD97706.toInt() // #D97706
private const val COR_AMBAR_FUNDO = 0xFFFEF3C7.toInt() // #FEF3C7
private const val COR_CIANO = 0xFF0EA5E9.toInt() // #0EA5E9

private fun desenharQuadroVideo(canvas: Canvas, roteiro: RoteiroVideo, cena: CenaVideo, progressoTransicao: Float) {
    val w = VIDEO_LARGURA.toFloat()
    val h = VIDEO_ALTURA.toFloat()
    val margem = 44f

    canvas.drawColor(COR_FUNDO)

    // Cabeçalho institucional (sem barras do sistema ou controles do gerente)
    val paintCabecalho = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COR_PRIMARIA }
    canvas.drawRect(0f, 0f, w, 136f, paintCabecalho)

    val paintMarca = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 30f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    canvas.drawText("Tradutor PJ", margem, 62f, paintMarca)

    val paintSubCabecalho = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(220, 232, 251)
        textSize = 22f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    canvas.drawText("${roteiro.produto} · ${roteiro.cliente}", margem, 102f, paintSubCabecalho)

    val paintContador = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        textAlign = Paint.Align.RIGHT
        fontFeatureSettings = "tnum"
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    canvas.drawText("${cena.numero} de ${cena.totalCenas}", w - margem, 62f, paintContador)

    // Aplicação da transição sem alterar valores ou premissas
    val alphaConteudo = if (cena.transicao == TransicaoVideo.SURGIR) (progressoTransicao * 255).toInt().coerceIn(40, 255) else 255
    val deslocamentoX = if (cena.transicao == TransicaoVideo.DESLIZAR) (1f - progressoTransicao) * 72f else 0f

    canvas.save()
    canvas.translate(deslocamentoX, 0f)

    // Cartão principal
    val topoCartao = 168f
    val fundoCartao = h - 180f
    val rectCartao = RectF(margem, topoCartao, w - margem, fundoCartao)
    val paintCartao = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COR_SUPERFICIE
        alpha = alphaConteudo
    }
    val paintBorda = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COR_BORDA
        style = Paint.Style.STROKE
        strokeWidth = 2f
        alpha = alphaConteudo
    }
    canvas.drawRoundRect(rectCartao, 24f, 24f, paintCartao)
    canvas.drawRoundRect(rectCartao, 24f, 24f, paintBorda)

    val larguraInterna = (w - margem * 2f - 56f).toInt()
    var y = topoCartao + 48f
    val xTexto = margem + 28f

    // Subtítulo do cenário
    val paintSubtitulo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COR_SUAVE
        textSize = 22f
        alpha = alphaConteudo
    }
    canvas.drawText(cena.subtitulo, xTexto, y, paintSubtitulo)
    y += 38f

    // Título do capítulo
    val paintTitulo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COR_PRIMARIA
        textSize = 36f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        alpha = alphaConteudo
    }
    val layoutTitulo = StaticLayout.Builder.obtain(cena.titulo, 0, cena.titulo.length, paintTitulo, larguraInterna).build()
    canvas.save()
    canvas.translate(xTexto, y)
    layoutTitulo.draw(canvas)
    canvas.restore()
    y += layoutTitulo.height + 24f

    // Bloco de destaque numérico / mensagem-chave
    if (cena.destaque.isNotBlank()) {
        val ehAlerta = cena.id == CapituloVideo.RISCOS.id || cena.ehEncerramento
        val paintCaixa = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ehAlerta) COR_AMBAR_FUNDO else COR_SUPERFICIE_AZUL
            alpha = alphaConteudo
        }
        val paintDestaque = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ehAlerta) Color.rgb(146, 64, 14) else COR_PRIMARIA
            textSize = if (cena.transicao == TransicaoVideo.DESTAQUE) 32f + 2f * progressoTransicao else 32f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            alpha = alphaConteudo
        }
        val layoutDestaque = StaticLayout.Builder.obtain(
            cena.destaque,
            0,
            cena.destaque.length,
            paintDestaque,
            larguraInterna - 32
        ).build()
        val alturaCaixa = layoutDestaque.height + 32f
        canvas.drawRoundRect(RectF(xTexto, y, w - margem - 28f, y + alturaCaixa), 16f, 16f, paintCaixa)
        canvas.save()
        canvas.translate(xTexto + 16f, y + 16f)
        layoutDestaque.draw(canvas)
        canvas.restore()
        y += alturaCaixa + 28f
    }

    // Barras de gráfico (quando capítulo de composição)
    if (cena.barras.isNotEmpty()) {
        val maior = cena.barras.maxOf { it.valor }.coerceAtLeast(1.0)
        val cores = intArrayOf(COR_SECUNDARIA, COR_AMBAR, COR_CIANO)
        val paintLegenda = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COR_TINTA
            textSize = 24f
            fontFeatureSettings = "tnum"
            alpha = alphaConteudo
        }
        val paintBarra = Paint(Paint.ANTI_ALIAS_FLAG).apply { alpha = alphaConteudo }
        cena.barras.forEachIndexed { indice, barra ->
            if (y + 64f < fundoCartao - 24f) {
                canvas.drawText("${barra.legenda}: ${reais(barra.valor)}", xTexto, y + 22f, paintLegenda)
                val larguraBarra = ((larguraInterna) * (barra.valor.coerceAtLeast(0.0) / maior)).toFloat().coerceAtLeast(12f)
                paintBarra.color = cores[indice % cores.size]
                canvas.drawRoundRect(RectF(xTexto, y + 32f, xTexto + larguraBarra, y + 54f), 8f, 8f, paintBarra)
                y += 72f
            }
        }
    } else {
        // Linhas legíveis do capítulo
        val paintCorpo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COR_TINTA
            textSize = if (cena.ehEncerramento) 28f else 26f
            fontFeatureSettings = "tnum"
            typeface = Typeface.create(Typeface.SANS_SERIF, if (cena.ehEncerramento) Typeface.BOLD else Typeface.NORMAL)
            alpha = alphaConteudo
        }
        val textoCorpo = cena.linhas.joinToString("\n")
        if (textoCorpo.isNotEmpty()) {
            val layoutCorpo = StaticLayout.Builder.obtain(
                textoCorpo,
                0,
                textoCorpo.length,
                paintCorpo,
                larguraInterna
            ).setLineSpacing(6f, 1f).build()
            canvas.save()
            canvas.clipRect(xTexto, y, w - margem - 28f, fundoCartao - 20f)
            canvas.translate(xTexto, y)
            layoutCorpo.draw(canvas)
            canvas.restore()
        }
    }

    canvas.restore()

    // Rodapé fixo com aviso obrigatório legível (D15)
    val paintAviso = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = COR_SUAVE
        textSize = 20f
    }
    val layoutAviso = StaticLayout.Builder.obtain(
        cena.avisoRodape,
        0,
        cena.avisoRodape.length,
        paintAviso,
        (w - margem * 2f).toInt()
    ).build()
    canvas.save()
    canvas.translate(margem, h - 148f)
    layoutAviso.draw(canvas)
    canvas.restore()
}
