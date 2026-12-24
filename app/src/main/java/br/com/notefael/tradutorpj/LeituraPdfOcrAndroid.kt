package br.com.notefael.tradutorpj

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/*
 * M31 · Adaptadores Android para extração local de PDF (PDFBox-Android), renderização de página (PdfRenderer),
 * correção de orientação EXIF (ExifInterface) e OCR offline embutido (ML Kit Latin).
 */

private const val MAX_DIMENSAO_OCR = 2048
private const val TIMEOUT_OCR_SEGUNDOS = 25L

class ExtratorPdfBoxAndroid(private val contexto: Context) : ExtratorPdf {
    override fun extrairPaginas(bytes: ByteArray, cancelamento: Cancelamento): List<PaginaPdf> {
        cancelamento.verificar()
        PDFBoxResourceLoader.init(contexto.applicationContext)
        PDDocument.load(ByteArrayInputStream(bytes)).use { doc ->
            val total = doc.numberOfPages
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            return (1..total).map { pagina ->
                cancelamento.verificar()
                stripper.startPage = pagina
                stripper.endPage = pagina
                val texto = stripper.getText(doc).orEmpty()
                PaginaPdf(numero = pagina, texto = texto)
            }
        }
    }
}

class ReconhecedorMlKitAndroid(private val contexto: Context) : ReconhecedorOcr {
    override fun reconhecerImagem(bytes: ByteArray, cancelamento: Cancelamento): ResultadoLeituraMidia {
        cancelamento.verificar()
        val bitmap = decodificarComOrientacaoExif(bytes)
            ?: return ResultadoLeituraMidia(
                usouOcr = true,
                ilegivel = true,
                motivoIlegivel = "Imagem corrompida ou ilegível. Digite os dados manualmente."
            )
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            reconhecerBitmap(
                recognizer = recognizer,
                bitmap = bitmap,
                prefixoOrigem = "Foto · Região",
                paginaIndex = null,
                cancelamento = cancelamento
            )
        } finally {
            runCatching { recognizer.close() }
            bitmap.recycle()
        }
    }

    override fun abrirSessaoPdf(bytesPdf: ByteArray, cancelamento: Cancelamento): SessaoOcrPdf {
        cancelamento.verificar()
        val temp = File.createTempFile("pdf_ocr_", ".pdf", contexto.cacheDir)
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var recognizer: TextRecognizer? = null
        try {
            temp.writeBytes(bytesPdf)
            pfd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val pfdAberto = pfd
            val rendererAberto = renderer
            val recognizerAberto = recognizer
            return object : SessaoOcrPdf {
                override fun reconhecerPagina(paginaIndex: Int, cancelamento: Cancelamento): ResultadoLeituraMidia {
                    cancelamento.verificar()
                    if (paginaIndex !in 0 until rendererAberto.pageCount) {
                        return ResultadoLeituraMidia(usouOcr = true, ilegivel = true)
                    }
                    return rendererAberto.openPage(paginaIndex).use { page ->
                        cancelamento.verificar()
                        val escala = min(
                            2.0f,
                            MAX_DIMENSAO_OCR.toFloat() / max(page.width, page.height).coerceAtLeast(1)
                        ).coerceAtLeast(1.0f)
                        val w = (page.width * escala).roundToInt().coerceAtLeast(1)
                        val h = (page.height * escala).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            reconhecerBitmap(
                                recognizer = recognizerAberto,
                                bitmap = bitmap,
                                prefixoOrigem = "Pág. ${paginaIndex + 1} · OCR",
                                paginaIndex = paginaIndex,
                                cancelamento = cancelamento
                            )
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }

                override fun close() {
                    runCatching { recognizerAberto.close() }
                    runCatching { rendererAberto.close() }
                    runCatching { pfdAberto.close() }
                    runCatching { temp.delete() }
                }
            }
        } catch (t: Throwable) {
            runCatching { recognizer?.close() }
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            runCatching { temp.delete() }
            throw t
        }
    }

    override fun reconhecerPaginaPdf(
        bytesPdf: ByteArray,
        paginaIndex: Int,
        cancelamento: Cancelamento
    ): ResultadoLeituraMidia = abrirSessaoPdf(bytesPdf, cancelamento).use { sessao ->
        sessao.reconhecerPagina(paginaIndex, cancelamento)
    }

    private fun reconhecerBitmap(
        recognizer: TextRecognizer,
        bitmap: Bitmap,
        prefixoOrigem: String,
        paginaIndex: Int?,
        cancelamento: Cancelamento
    ): ResultadoLeituraMidia {
        cancelamento.verificar()
        val imagem = InputImage.fromBitmap(bitmap, 0)
        val resultado = Tasks.await(recognizer.process(imagem), TIMEOUT_OCR_SEGUNDOS, TimeUnit.SECONDS)
        cancelamento.verificar()
        val w = bitmap.width.coerceAtLeast(1).toFloat()
        val h = bitmap.height.coerceAtLeast(1).toFloat()
        val linhas = mutableListOf<LinhaExtraida>()
        var indice = 1
        for (bloco in resultado.textBlocks) {
            for (linha in bloco.lines) {
                val texto = linha.text.trim()
                if (texto.isEmpty()) continue
                val confiancaLinha = linha.confidence?.toDouble()
                    ?: linha.elements.mapNotNull { it.confidence?.toDouble() }.takeIf { it.isNotEmpty() }?.average()
                    ?: 0.75
                val box = linha.boundingBox
                val regiao = box?.let {
                    RegiaoOcr(
                        left = (it.left / w).coerceIn(0f, 1f),
                        top = (it.top / h).coerceIn(0f, 1f),
                        right = (it.right / w).coerceIn(0f, 1f),
                        bottom = (it.bottom / h).coerceIn(0f, 1f),
                        paginaIndex = paginaIndex
                    )
                }
                val origem = if (paginaIndex != null) prefixoOrigem else "$prefixoOrigem $indice"
                linhas += LinhaExtraida(
                    numero = indice++,
                    texto = texto,
                    origem = origem,
                    confianca = confiancaLinha,
                    regiao = regiao
                )
            }
        }
        return if (linhas.isEmpty()) {
            ResultadoLeituraMidia(
                usouOcr = true,
                ilegivel = true,
                motivoIlegivel = "Nenhum texto legível reconhecido na imagem. Digite os dados manualmente."
            )
        } else {
            ResultadoLeituraMidia(
                linhas = linhas,
                paginas = 1,
                usouOcr = true,
                confiancaMinima = linhas.mapNotNull { it.confianca }.minOrNull(),
                ilegivel = false
            )
        }
    }
}

/** Decodifica imagem aplicando a rotação/espelhamento EXIF e reduzindo se exceder [MAX_DIMENSAO_OCR]. */
internal fun decodificarComOrientacaoExif(bytes: ByteArray): Bitmap? {
    val orientacao = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (bounds.outWidth / sample > MAX_DIMENSAO_OCR || bounds.outHeight / sample > MAX_DIMENSAO_OCR) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    val matriz = Matrix()
    when (orientacao) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matriz.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matriz.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matriz.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matriz.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matriz.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matriz.postRotate(90f)
            matriz.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matriz.postRotate(270f)
            matriz.postScale(-1f, 1f)
        }
        else -> return original
    }
    val rotacionado = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matriz, true)
    if (rotacionado !== original) original.recycle()
    return rotacionado
}

/** Gera recorte da imagem ou página PDF para exibição lado a lado na conferência de OCR. */
internal fun recortarRegiaoDoAnexo(
    contexto: Context,
    arquivo: File,
    tipo: TipoAnexo?,
    regiao: RegiaoOcr
): Bitmap? = try {
    val base: Bitmap = when (tipo) {
        TipoAnexo.IMAGEM -> decodificarComOrientacaoExif(arquivo.readBytes()) ?: return null
        TipoAnexo.PDF -> {
            val paginaIdx = regiao.paginaIndex ?: 0
            ParcelFileDescriptor.open(arquivo, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (paginaIdx !in 0 until renderer.pageCount) return null
                    renderer.openPage(paginaIdx).use { page ->
                        val bmp = Bitmap.createBitmap(page.width.coerceAtLeast(1), page.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }
        else -> return null
    }
    var recorte: Bitmap? = null
    try {
        val margem = 0.04f
        val x = ((regiao.left - margem).coerceIn(0f, 0.95f) * base.width).roundToInt()
        val y = ((regiao.top - margem).coerceIn(0f, 0.95f) * base.height).roundToInt()
        val right = ((regiao.right + margem).coerceIn(0.05f, 1f) * base.width).roundToInt()
        val bottom = ((regiao.bottom + margem).coerceIn(0.05f, 1f) * base.height).roundToInt()
        val w = (right - x).coerceIn(1, base.width - x)
        val h = (bottom - y).coerceIn(1, base.height - y)
        recorte = Bitmap.createBitmap(base, x, y, w, h)
        recorte
    } finally {
        if (recorte !== base) base.recycle()
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

fun leitorPdfOcrAndroid(contexto: Context): LeitorPdfOcr = LeitorPdfOcr(
    extratorPdf = ExtratorPdfBoxAndroid(contexto.applicationContext),
    reconhecedorOcr = ReconhecedorMlKitAndroid(contexto.applicationContext)
)
