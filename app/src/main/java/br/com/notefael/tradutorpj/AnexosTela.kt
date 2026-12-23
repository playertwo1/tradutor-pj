package br.com.notefael.tradutorpj

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.io.InputStream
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

/** Arquivo escolhido pelo seletor. Nada é lido até [abrir], que roda em IO dentro de [AnexosAtendimento.processar]. */
class FonteUri private constructor(
    private val contexto: Context,
    private val uri: Uri,
    override val nome: String,
    override val mime: String?,
    override val tamanho: Long?
) : FonteAnexo {
    override val origem: OrigemAnexo = OrigemAnexo.ARQUIVOS

    /** SecurityException (permissão revogada) sobe como está e vira [FalhaAnexo.PERMISSAO_REVOGADA]. */
    override fun abrir(): InputStream = contexto.contentResolver.openInputStream(uri) ?: throw IOException("Arquivo indisponível")

    companion object {
        /** Lê nome e tamanho declarados. Chame fora da thread principal. Sem metadados, nome genérico. */
        fun de(contexto: Context, uri: Uri): FonteUri {
            var nome = "arquivo"
            var tamanho: Long? = null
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
                        if (iNome >= 0 && !c.isNull(iNome)) nome = c.getString(iNome)
                        val iTamanho = c.getColumnIndex(OpenableColumns.SIZE)
                        if (iTamanho >= 0 && !c.isNull(iTamanho)) tamanho = c.getLong(iTamanho)
                    }
                }
            }
            val mime = runCatching { contexto.contentResolver.getType(uri) }.getOrNull()
            return FonteUri(contexto, uri, nome, mime, tamanho)
        }
    }
}

/** Arquivos do atendimento: seletor múltiplo, estado por arquivo, prévia e escolha de linhas (M30, M32). */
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
    carregarRecorte: (suspend (Anexo, RegiaoOcr) -> Bitmap?)? = null
) {
    val seletor = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) aoEscolher(uris)
    }
    Text("Arquivos do atendimento", style = MaterialTheme.typography.titleMedium)
    Text(
        "PDF, foto, texto, planilha ou Word. Cada arquivo fica só neste atendimento, volta ao reabrir e nada vai para a base geral.",
        style = MaterialTheme.typography.bodyMedium
    )
    BotaoSecundario("Escolher arquivos") { seletor.launch(TIPOS_SELECIONAVEIS) }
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
    aoAlternarLinha: (String, Int) -> Unit,
    aoGuardar: (Anexo) -> Unit,
    aoCorrigirLinhaOcr: (String, Int, String) -> Unit,
    aoConfirmarLinhaOcr: (String, Int) -> Unit,
    carregarRecorte: (suspend (Anexo, RegiaoOcr) -> Bitmap?)?
) {
    val estado = anexo.estado
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(anexo.nome, style = MaterialTheme.typography.titleSmall)
            Text(descricaoAnexo(anexo), style = MaterialTheme.typography.bodySmall)
            Text(rotuloEstado(anexo), style = MaterialTheme.typography.bodyMedium)
            if (revisaoOcr?.ilegivel == true) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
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
                Text(
                    "Sem texto lido em: ${naoLidas.joinToString { "pág. $it" }}. Confira no arquivo original antes de usar.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (estado == EstadoAnexo.Recebido) BotaoSecundario("Ler arquivo") { aoLer(anexo.id) }
            if (estado == EstadoAnexo.Recebido || estado == EstadoAnexo.Processando) {
                TextButton(onClick = { aoCancelar(anexo.id) }) { Text("Cancelar leitura") }
            }
            if (estado is EstadoAnexo.Falha && estado.motivo.podeRepetir) {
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
            TextButton(onClick = { aoRemover(anexo.id) }) { Text("Remover do atendimento") }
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
    var recorteAberto by remember(anexo.id) { mutableStateOf<EstadoRecorte?>(null) }
    var trabalhoRecorte by remember(anexo.id) { mutableStateOf<Job?>(null) }
    var versaoRequisicao by remember(anexo.id) { mutableIntStateOf(0) }

    fun liberarBitmap(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    fun fecharRecorte() {
        versaoRequisicao += 1
        trabalhoRecorte?.cancel()
        trabalhoRecorte = null
        val bitmapAnterior = (recorteAberto as? EstadoRecorte.Pronto)?.bitmap
        recorteAberto = null
        liberarBitmap(bitmapAnterior)
    }

    fun abrirRecorte(linha: LinhaExtraida, regiao: RegiaoOcr) {
        val loader = carregarRecorte ?: return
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

    DisposableEffect(anexo.id) {
        onDispose {
            fecharRecorte()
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
                    var textoEditado by remember(anexo.id, linha.numero, linha.texto) { mutableStateOf(linha.texto) }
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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
            Surface(
                onClick = { if (!bloqueadoOcr) aoAlternarLinha(anexo.id, numero) },
                enabled = !bloqueadoOcr,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = numero in escolhidas, onCheckedChange = null, enabled = !bloqueadoOcr)
                    Text("$numero · ${linha.take(TAMANHO_LINHA_NA_TELA)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (linhas.size > LINHAS_NA_TELA) {
            Text("Mostrando as primeiras $LINHAS_NA_TELA de ${linhas.size} linhas.", style = MaterialTheme.typography.bodySmall)
        }
    }
    TextButton(onClick = { aoGuardar(anexo) }, enabled = !bloqueadoOcr) {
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
                                modifier = Modifier.fillMaxWidth(),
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
