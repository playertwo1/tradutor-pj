package br.com.notefael.tradutorpj

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Tipos oferecidos ao seletor do Android. A validação de verdade é de [tipoDeAnexo]. */
internal val TIPOS_SELECIONAVEIS = arrayOf(
    "application/pdf",
    "image/*",
    "text/*",
    "application/csv",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
)

internal const val PASTA_CACHE_CAMERA = "camera"
private val FORMATO_ARQUIVO_CAMERA: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

enum class BloqueioCamera { SEM_APLICATIVO_CAMERA, FALHA_PREPARAR_ARQUIVO }

fun bloqueioParaFotografar(
    cameraDisponivel: Boolean,
    arquivoPreparado: Boolean = true
): BloqueioCamera? = when {
    !cameraDisponivel -> BloqueioCamera.SEM_APLICATIVO_CAMERA
    !arquivoPreparado -> BloqueioCamera.FALHA_PREPARAR_ARQUIVO
    else -> null
}

fun mensagemCamera(bloqueio: BloqueioCamera): String = when (bloqueio) {
    BloqueioCamera.SEM_APLICATIVO_CAMERA ->
        "Este aparelho não tem aplicativo de câmera disponível. Você ainda pode usar Escolher arquivos."
    BloqueioCamera.FALHA_PREPARAR_ARQUIVO ->
        "Não foi possível preparar o arquivo temporário da foto. Tente de novo ou use Escolher arquivos."
}

internal fun cameraDisponivelNoAparelho(contexto: Context): Boolean {
    val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
    return intent.resolveActivity(contexto.packageManager) != null
}

internal fun criarArquivoTemporarioCamera(
    cacheDir: File,
    carimbo: String = LocalDateTime.now().format(FORMATO_ARQUIVO_CAMERA)
): File {
    val pasta = File(cacheDir, PASTA_CACHE_CAMERA)
    if (!pasta.exists() && !pasta.mkdirs()) {
        throw IOException("Não foi possível criar a pasta temporária da câmera")
    }
    return File.createTempFile("foto_cotacao_${carimbo}_", ".jpg", pasta)
}

internal fun uriTemporariaCamera(contexto: Context, arquivo: File): Uri = FileProvider.getUriForFile(contexto, "${contexto.packageName}.files", arquivo)

internal fun apagarArquivoTemporarioCamera(arquivo: File?): Boolean {
    if (arquivo == null) return false
    return runCatching { !arquivo.exists() || arquivo.delete() }.getOrDefault(false)
}

private val iconeCamera: ImageVector by lazy {
    ImageVector.Builder("Camera", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 8f)
            lineTo(7.5f, 8f)
            lineTo(9.2f, 5.5f)
            lineTo(14.8f, 5.5f)
            lineTo(16.5f, 8f)
            lineTo(20f, 8f)
            lineTo(20f, 18.5f)
            lineTo(4f, 18.5f)
            close()
        }
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(12f, 10f)
            arcTo(3.2f, 3.2f, 0f, true, true, 11.99f, 10f)
            close()
        }
    }.build()
}

private val iconeDocumento: ImageVector by lazy {
    ImageVector.Builder("Documento", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(6f, 3.5f)
            lineTo(14f, 3.5f)
            lineTo(18.5f, 8f)
            lineTo(18.5f, 20.5f)
            lineTo(6f, 20.5f)
            close()
            moveTo(14f, 3.5f)
            lineTo(14f, 8f)
            lineTo(18.5f, 8f)
            moveTo(9f, 12.5f)
            lineTo(15.5f, 12.5f)
            moveTo(9f, 16f)
            lineTo(13.5f, 16f)
        }
    }.build()
}

private val iconeRefazer: ImageVector by lazy {
    ImageVector.Builder("Refazer", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(19f, 12f)
            arcTo(7f, 7f, 0f, true, true, 16.9f, 7f)
            moveTo(19f, 4.5f)
            lineTo(19f, 8.5f)
            lineTo(15f, 8.5f)
        }
    }.build()
}

/** Arquivo escolhido pelo seletor ou capturado pela câmera. Nada é lido até [abrir], que roda em IO dentro de [AnexosAtendimento.processar]. */
class FonteUri private constructor(
    private val contexto: Context,
    private val uri: Uri,
    override val nome: String,
    override val mime: String?,
    override val tamanho: Long?,
    override val origem: OrigemAnexo = OrigemAnexo.ARQUIVOS
) : FonteAnexo {
    /** SecurityException (permissão revogada) sobe como está e vira [FalhaAnexo.PERMISSAO_REVOGADA]. */
    override fun abrir(): InputStream = contexto.contentResolver.openInputStream(uri) ?: throw IOException("Arquivo indisponível")

    companion object {
        /** Lê nome e tamanho declarados. Chame fora da thread principal. Sem metadados, nome genérico. */
        fun de(
            contexto: Context,
            uri: Uri,
            origem: OrigemAnexo = OrigemAnexo.ARQUIVOS,
            nomeInformado: String? = null,
            mimeInformado: String? = null,
            tamanhoInformado: Long? = null
        ): FonteUri {
            var nome = nomeInformado?.takeIf { it.isNotBlank() } ?: "arquivo"
            var tamanho: Long? = tamanhoInformado
            if (nomeInformado.isNullOrBlank() || tamanhoInformado == null) {
                runCatching {
                    contexto.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val iNome = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nomeInformado.isNullOrBlank() && iNome >= 0 && !c.isNull(iNome)) nome = c.getString(iNome)
                            val iTamanho = c.getColumnIndex(OpenableColumns.SIZE)
                            if (tamanhoInformado == null && iTamanho >= 0 && !c.isNull(iTamanho)) tamanho = c.getLong(iTamanho)
                        }
                    }
                }
            }
            val mime = mimeInformado?.takeIf { it.isNotBlank() }
                ?: runCatching { contexto.contentResolver.getType(uri) }.getOrNull()
            return FonteUri(contexto, uri, nome, mime, tamanho, origem)
        }
    }
}

/** Arquivos do atendimento: seletor múltiplo, câmera do aparelho, estado por arquivo, prévia e escolha de linhas (M30, M32). */
@Composable
fun AnexosTela(
    itens: List<Anexo>,
    linhasEscolhidas: Map<String, Set<Int>>,
    aoEscolher: (List<Uri>) -> Unit,
    aoLer: (String) -> Unit,
    aoCancelar: (String) -> Unit,
    aoRepetir: (String) -> Unit,
    aoRemover: (String) -> Unit,
    aoAlternarLinha: (String, Int) -> Unit,
    aoGuardar: (Anexo) -> Unit,
    revisoesOcr: Map<String, RevisaoOcrAnexo> = emptyMap(),
    aoCorrigirLinhaOcr: (String, Int, String) -> Unit = { _, _, _ -> },
    aoConfirmarLinhaOcr: (String, Int) -> Unit = { _, _ -> },
    carregarRecorte: (suspend (Anexo, RegiaoOcr) -> Bitmap?)? = null,
    aoFotografar: (Uri, File, String?) -> Unit = { _, arquivo, _ -> apagarArquivoTemporarioCamera(arquivo) },
    verificarCameraDisponivel: (Context) -> Boolean = ::cameraDisponivelNoAparelho
) {
    val contexto = LocalContext.current
    var caminhoFotoPendente by rememberSaveable { mutableStateOf<String?>(null) }
    var idRefazerPendente by rememberSaveable { mutableStateOf<String?>(null) }
    var avisoCamera by rememberSaveable { mutableStateOf<String?>(null) }

    val seletor = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) aoEscolher(uris)
    }
    val capturaCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { sucesso ->
        val caminho = caminhoFotoPendente
        val idRefazer = idRefazerPendente
        caminhoFotoPendente = null
        idRefazerPendente = null
        if (caminho == null) return@rememberLauncherForActivityResult
        val arquivo = File(caminho)
        if (sucesso && arquivo.exists() && arquivo.length() > 0L) {
            val uri = runCatching { uriTemporariaCamera(contexto, arquivo) }.getOrNull()
            if (uri != null) {
                avisoCamera = null
                aoFotografar(uri, arquivo, idRefazer)
            } else {
                apagarArquivoTemporarioCamera(arquivo)
                avisoCamera = mensagemCamera(BloqueioCamera.FALHA_PREPARAR_ARQUIVO)
            }
        } else {
            apagarArquivoTemporarioCamera(arquivo)
            if (sucesso) {
                avisoCamera = "Nenhuma foto foi gravada. Tente de novo ou use Escolher arquivos."
            }
        }
    }

    fun iniciarCapturaCamera(substituirId: String?) {
        avisoCamera = null
        val bloqueio = bloqueioParaFotografar(cameraDisponivel = verificarCameraDisponivel(contexto))
        if (bloqueio != null) {
            avisoCamera = mensagemCamera(bloqueio)
            return
        }
        var arquivoTemp: File? = null
        try {
            arquivoTemp = criarArquivoTemporarioCamera(contexto.cacheDir)
            val uri = uriTemporariaCamera(contexto, arquivoTemp)
            caminhoFotoPendente = arquivoTemp.absolutePath
            idRefazerPendente = substituirId
            capturaCamera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            apagarArquivoTemporarioCamera(arquivoTemp)
            caminhoFotoPendente = null
            idRefazerPendente = null
            avisoCamera = mensagemCamera(BloqueioCamera.SEM_APLICATIVO_CAMERA)
        } catch (_: Exception) {
            apagarArquivoTemporarioCamera(arquivoTemp)
            caminhoFotoPendente = null
            idRefazerPendente = null
            avisoCamera = mensagemCamera(BloqueioCamera.FALHA_PREPARAR_ARQUIVO)
        }
    }

    TituloSecao("Arquivos do atendimento")
    Text(
        "PDF, foto, texto, planilha ou Word. Cada arquivo fica só neste atendimento, volta ao reabrir e nada vai para a base geral.",
        style = MaterialTheme.typography.bodyMedium
    )
    val escalaFonte = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val empilharBotoes = maxWidth < 340.dp || escalaFonte >= 1.5f
        val botaoFotografar: @Composable (Modifier) -> Unit = { mod ->
            FilledTonalButton(
                onClick = { iniciarCapturaCamera(substituirId = null) },
                modifier = mod.heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = iconeCamera,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Fotografar", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val botaoEscolher: @Composable (Modifier) -> Unit = { mod ->
            OutlinedButton(
                onClick = { seletor.launch(TIPOS_SELECIONAVEIS) },
                modifier = mod.heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = iconeDocumento,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Escolher arquivos", maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (empilharBotoes) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                botaoFotografar(Modifier.fillMaxWidth())
                botaoEscolher(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                botaoFotografar(Modifier.weight(1f))
                botaoEscolher(Modifier.weight(1f))
            }
        }
    }
    avisoCamera?.let { aviso ->
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = aviso,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                TextButton(
                    onClick = { avisoCamera = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Text("Dispensar")
                }
            }
        }
    }
    val visiveis = itens.filter { it.estado != EstadoAnexo.Removido }
    if (visiveis.isEmpty()) Text("Nenhum arquivo neste atendimento.", style = MaterialTheme.typography.bodyMedium)
    visiveis.forEach { anexo ->
        CartaoAnexo(
            anexo = anexo,
            escolhidas = linhasEscolhidas[anexo.id].orEmpty(),
            revisaoOcr = revisoesOcr[anexo.id],
            aoLer = aoLer,
            aoCancelar = aoCancelar,
            aoRepetir = aoRepetir,
            aoRemover = aoRemover,
            aoRefazerFoto = { id -> iniciarCapturaCamera(substituirId = id) },
            aoAlternarLinha = aoAlternarLinha,
            aoGuardar = aoGuardar,
            aoCorrigirLinhaOcr = aoCorrigirLinhaOcr,
            aoConfirmarLinhaOcr = aoConfirmarLinhaOcr,
            carregarRecorte = carregarRecorte
        )
    }
}

@Composable
private fun CartaoAnexo(
    anexo: Anexo,
    escolhidas: Set<Int>,
    revisaoOcr: RevisaoOcrAnexo?,
    aoLer: (String) -> Unit,
    aoCancelar: (String) -> Unit,
    aoRepetir: (String) -> Unit,
    aoRemover: (String) -> Unit,
    aoRefazerFoto: (String) -> Unit,
    aoAlternarLinha: (String, Int) -> Unit,
    aoGuardar: (Anexo) -> Unit,
    aoCorrigirLinhaOcr: (String, Int, String) -> Unit,
    aoConfirmarLinhaOcr: (String, Int) -> Unit,
    carregarRecorte: (suspend (Anexo, RegiaoOcr) -> Bitmap?)?
) {
    val estado = anexo.estado
    val podeRefazerFoto = anexo.origem == OrigemAnexo.CAMERA &&
        (
            estado is EstadoAnexo.Falha ||
                revisaoOcr?.ilegivel == true ||
                (estado is EstadoAnexo.PreviaPronta && estado.texto.isNullOrBlank())
            )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(anexo.nome, style = MaterialTheme.typography.titleSmall)
            Text(descricaoAnexo(anexo), style = MaterialTheme.typography.bodySmall)
            Text(rotuloEstado(anexo), style = MaterialTheme.typography.bodyMedium)
            if (revisaoOcr?.ilegivel == true) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Leitura bloqueada para envio",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            revisaoOcr.motivoIlegivel
                                ?: "Não foi possível ler este arquivo com segurança. Digite os valores manualmente no pedido.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
            val naoLidas = revisaoOcr?.paginasNaoLidas.orEmpty()
            if (naoLidas.isNotEmpty()) {
                AvisoDeStatus(
                    texto = "Sem texto lido em: ${naoLidas.joinToString { "pág. $it" }}. Confira no arquivo original antes de usar.",
                    erro = true
                )
            }
            if (estado == EstadoAnexo.Recebido) BotaoSecundario("Ler arquivo") { aoLer(anexo.id) }
            if (estado == EstadoAnexo.Recebido || estado == EstadoAnexo.Processando) {
                TextButton(
                    onClick = { aoCancelar(anexo.id) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancelar leitura") }
            }
            if (estado is EstadoAnexo.Falha && estado.motivo.podeRepetir && anexo.origem != OrigemAnexo.CAMERA) {
                BotaoSecundario("Tentar de novo") { aoRepetir(anexo.id) }
            }
            if (estado is EstadoAnexo.PreviaPronta) {
                PreviaAnexo(
                    anexo = anexo,
                    texto = revisaoOcr?.textoFormatado() ?: estado.texto,
                    escolhidas = escolhidas,
                    revisaoOcr = revisaoOcr,
                    aoAlternarLinha = aoAlternarLinha,
                    aoGuardar = aoGuardar,
                    aoCorrigirLinhaOcr = aoCorrigirLinhaOcr,
                    aoConfirmarLinhaOcr = aoConfirmarLinhaOcr,
                    carregarRecorte = carregarRecorte
                )
            }
            if (podeRefazerFoto) {
                BarraAcoesCartao {
                    FilledTonalButton(
                        onClick = { aoRefazerFoto(anexo.id) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = iconeRefazer,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Refazer foto")
                    }
                    TextButton(
                        onClick = { aoRemover(anexo.id) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Remover do atendimento")
                    }
                }
            } else {
                TextButton(
                    onClick = { aoRemover(anexo.id) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Remover do atendimento") }
            }
        }
    }
}

private sealed interface EstadoRecorte {
    val linha: LinhaExtraida
    val regiao: RegiaoOcr

    data class Carregando(
        override val linha: LinhaExtraida,
        override val regiao: RegiaoOcr,
        val requisicaoId: Int
    ) : EstadoRecorte

    data class Pronto(
        override val linha: LinhaExtraida,
        override val regiao: RegiaoOcr,
        val bitmap: Bitmap
    ) : EstadoRecorte

    data class Erro(
        override val linha: LinhaExtraida,
        override val regiao: RegiaoOcr
    ) : EstadoRecorte
}

@Composable
private fun PreviaAnexo(
    anexo: Anexo,
    texto: String?,
    escolhidas: Set<Int>,
    revisaoOcr: RevisaoOcrAnexo?,
    aoAlternarLinha: (String, Int) -> Unit,
    aoGuardar: (Anexo) -> Unit,
    aoCorrigirLinhaOcr: (String, Int, String) -> Unit,
    aoConfirmarLinhaOcr: (String, Int) -> Unit,
    carregarRecorte: (suspend (Anexo, RegiaoOcr) -> Bitmap?)?
) {
    if (texto.isNullOrBlank()) return
    val bloqueadoOcr = revisaoOcr?.bloqueadoParaEnvio == true
    val escopo = rememberCoroutineScope()
    var numeroLinhaRecorteAberto by rememberSaveable(anexo.id) { mutableStateOf<Int?>(null) }
    var recorteAberto by remember(anexo.id) { mutableStateOf<EstadoRecorte?>(null) }
    var trabalhoRecorte by remember(anexo.id) { mutableStateOf<Job?>(null) }
    var versaoRequisicao by remember(anexo.id) { mutableIntStateOf(0) }

    fun liberarBitmap(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    fun limparRecorteEmMemoria() {
        versaoRequisicao += 1
        trabalhoRecorte?.cancel()
        trabalhoRecorte = null
        val bitmapAnterior = (recorteAberto as? EstadoRecorte.Pronto)?.bitmap
        recorteAberto = null
        liberarBitmap(bitmapAnterior)
    }

    fun fecharRecorte() {
        numeroLinhaRecorteAberto = null
        limparRecorteEmMemoria()
    }

    fun abrirRecorte(linha: LinhaExtraida, regiao: RegiaoOcr) {
        val loader = carregarRecorte ?: return
        numeroLinhaRecorteAberto = linha.numero
        val requisicaoId = ++versaoRequisicao
        trabalhoRecorte?.cancel()
        val bitmapAnterior = (recorteAberto as? EstadoRecorte.Pronto)?.bitmap
        recorteAberto = EstadoRecorte.Carregando(linha, regiao, requisicaoId)
        liberarBitmap(bitmapAnterior)
        trabalhoRecorte = escopo.launch {
            var bitmapCarregado: Bitmap? = null
            try {
                bitmapCarregado = loader(anexo, regiao)
                if (!isActive || versaoRequisicao != requisicaoId) {
                    liberarBitmap(bitmapCarregado)
                    return@launch
                }
                if (bitmapCarregado != null && !bitmapCarregado.isRecycled) {
                    val anterior = (recorteAberto as? EstadoRecorte.Pronto)?.bitmap
                    recorteAberto = EstadoRecorte.Pronto(linha, regiao, bitmapCarregado)
                    if (anterior !== bitmapCarregado) liberarBitmap(anterior)
                } else {
                    recorteAberto = EstadoRecorte.Erro(linha, regiao)
                }
            } catch (e: CancellationException) {
                liberarBitmap(bitmapCarregado)
                throw e
            } catch (_: Throwable) {
                liberarBitmap(bitmapCarregado)
                if (isActive && versaoRequisicao == requisicaoId) {
                    recorteAberto = EstadoRecorte.Erro(linha, regiao)
                }
            }
        }
    }

    LaunchedEffect(anexo.id, numeroLinhaRecorteAberto, revisaoOcr, carregarRecorte) {
        val numeroSalvo = numeroLinhaRecorteAberto ?: return@LaunchedEffect
        if (recorteAberto?.linha?.numero == numeroSalvo) return@LaunchedEffect
        val linhaSalva = revisaoOcr?.pendentes?.firstOrNull { it.numero == numeroSalvo }
            ?: revisaoOcr?.linhas?.firstOrNull { it.numero == numeroSalvo }
        val regiaoSalva = linhaSalva?.regiao
        if (linhaSalva != null && regiaoSalva != null && carregarRecorte != null) {
            abrirRecorte(linhaSalva, regiaoSalva)
        } else {
            numeroLinhaRecorteAberto = null
            limparRecorteEmMemoria()
        }
    }

    DisposableEffect(anexo.id) {
        onDispose {
            limparRecorteEmMemoria()
        }
    }

    if (revisaoOcr != null && revisaoOcr.pendentes.isNotEmpty()) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Conferência OCR (${revisaoOcr.pendentes.size} pendente(s))",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    "Trechos com confiança abaixo de ${(CONFIANCA_MINIMA_OCR * 100).toInt()}% precisam ser conferidos e confirmados antes de selecionar ou salvar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                revisaoOcr.pendentes.forEach { linha ->
                    var textoEditado by rememberSaveable(anexo.id, linha.numero, linha.texto) { mutableStateOf(linha.texto) }
                    val pct = ((linha.confianca ?: 0.0) * 100).toInt()
                    val destaqueNumero = if (contemNumeroFinanceiro(linha.texto)) " · Confira valor numérico" else ""
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${linha.origem} · confiança $pct%$destaqueNumero",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        OutlinedTextField(
                            value = textoEditado,
                            onValueChange = { textoEditado = it },
                            label = { Text("Corrigir texto da linha ${linha.numero}") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = false
                        )
                        BarraAcoesCartao {
                            if (linha.regiao != null && carregarRecorte != null) {
                                OutlinedButton(
                                    onClick = { abrirRecorte(linha, linha.regiao) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Ver recorte")
                                }
                            }
                            TextButton(
                                onClick = {
                                    if (textoEditado.trim() == linha.texto) {
                                        aoConfirmarLinhaOcr(anexo.id, linha.numero)
                                    } else {
                                        aoCorrigirLinhaOcr(anexo.id, linha.numero, textoEditado)
                                    }
                                },
                                enabled = textoEditado.isNotBlank(),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Confirmar valor")
                            }
                        }
                    }
                }
            }
        }
    }

    val linhas = texto.lines()
    var linhasAbertas by rememberSaveable(anexo.id) { mutableStateOf(false) }
    Text(
        "Linhas escolhidas: ${escolhidas.size} de ${linhas.size}. Só elas entram no pedido, ao tocar em Incluir no pedido.",
        style = MaterialTheme.typography.bodySmall
    )
    BotaoTerciario(if (linhasAbertas) "Ocultar linhas" else "Selecionar linhas (${linhas.size})") {
        linhasAbertas = !linhasAbertas
    }
    if (linhasAbertas) {
        linhas.take(LINHAS_NA_TELA).forEachIndexed { indice, linha ->
            val numero = indice + 1
            val marcada = numero in escolhidas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = marcada,
                        enabled = !bloqueadoOcr,
                        role = Role.Checkbox,
                        onValueChange = { if (!bloqueadoOcr) aoAlternarLinha(anexo.id, numero) }
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(checked = marcada, onCheckedChange = null, enabled = !bloqueadoOcr)
                Text("$numero · ${linha.take(TAMANHO_LINHA_NA_TELA)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (linhas.size > LINHAS_NA_TELA) {
            Text("Mostrando as primeiras $LINHAS_NA_TELA de ${linhas.size} linhas.", style = MaterialTheme.typography.bodySmall)
        }
    }
    TextButton(
        onClick = { aoGuardar(anexo) },
        enabled = !bloqueadoOcr,
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Text("Guardar na base deste atendimento")
    }

    recorteAberto?.let { estadoRecorte ->
        AlertDialog(
            onDismissRequest = { fecharRecorte() },
            title = { Text("Recorte · ${estadoRecorte.linha.origem}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (estadoRecorte) {
                        is EstadoRecorte.Carregando -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator()
                                    Text(
                                        "Carregando recorte…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is EstadoRecorte.Pronto -> {
                            if (!estadoRecorte.bitmap.isRecycled) {
                                Image(
                                    bitmap = estadoRecorte.bitmap.asImageBitmap(),
                                    contentDescription = "Recorte original de ${estadoRecorte.linha.origem}",
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        is EstadoRecorte.Erro -> {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Surface(
                                        modifier = Modifier.size(22.dp),
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                "!",
                                                modifier = Modifier.clearAndSetSemantics {},
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                    Text(
                                        "Não foi possível carregar o recorte deste trecho. Confira o arquivo original ou tente novamente.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        estadoRecorte.linha.texto,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            dismissButton = if (estadoRecorte is EstadoRecorte.Erro) {
                {
                    TextButton(
                        onClick = { fecharRecorte() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Fechar")
                    }
                }
            } else {
                null
            },
            confirmButton = {
                if (estadoRecorte is EstadoRecorte.Erro) {
                    Button(
                        onClick = { abrirRecorte(estadoRecorte.linha, estadoRecorte.regiao) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Tentar de novo")
                    }
                } else {
                    TextButton(
                        onClick = { fecharRecorte() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Fechar")
                    }
                }
            }
        )
    }
}
