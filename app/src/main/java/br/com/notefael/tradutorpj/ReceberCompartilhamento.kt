package br.com.notefael.tradutorpj

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import java.io.File
import java.io.IOException
import java.util.UUID

internal const val PASTA_CACHE_COMPARTILHAMENTO = "compartilhamento"
private const val COLECAO_COMPARTILHADOS = "Compartilhados"
private const val TAMANHO_TITULO_TEXTO = 80

enum class DestinoCompartilhamento {
    RASCUNHO_ATUAL,
    NOVO_EXPLICADOR,
    BASE_CONHECIMENTO
}

data class IntentCompartilhadoPendente(
    val token: Long,
    val bruto: CompartilhamentoBruto
)

data class CompartilhamentoBruto(
    val texto: String?,
    val assunto: String?,
    val uris: List<Uri>,
    val mimeIntent: String?,
    val origemApp: String? = null
)

data class ArquivoCompartilhado(
    val id: String,
    val nome: String,
    val mime: String?,
    val tipo: TipoAnexo?,
    val tamanho: Long?,
    val arquivoTemporario: File?,
    val falha: FalhaAnexo? = null
) {
    val valido: Boolean get() = falha == null && arquivoTemporario != null && tipo != null
}

data class LoteCompartilhado(
    val id: String,
    val texto: String?,
    val assunto: String?,
    val arquivos: List<ArquivoCompartilhado>,
    val origemApp: String? = null,
    val pastaSessao: File? = null
) {
    val arquivosValidos: List<ArquivoCompartilhado> get() = arquivos.filter { it.valido }
    val arquivosRecusados: List<ArquivoCompartilhado> get() = arquivos.filter { !it.valido }

    val textoCompleto: String?
        get() {
            val limpoAssunto = assunto?.trim()?.takeIf { it.isNotEmpty() }
            val limpoTexto = texto?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                limpoAssunto != null && limpoTexto != null ->
                    if (limpoTexto.startsWith(limpoAssunto, ignoreCase = true)) limpoTexto else "$limpoAssunto\n$limpoTexto"
                limpoTexto != null -> limpoTexto
                else -> limpoAssunto
            }
        }

    val temConteudoValido: Boolean get() = !textoCompleto.isNullOrBlank() || arquivosValidos.isNotEmpty()

    val totalItensRecebidos: Int get() = arquivos.size + if (!textoCompleto.isNullOrBlank()) 1 else 0

    fun limpar() {
        val pasta = pastaSessao ?: return
        runCatching { pasta.deleteRecursively() }
    }
}

data class EntregaArquivosCompartilhados(
    val id: String,
    val arquivos: List<ArquivoCompartilhado>,
    val pastaSessao: File?,
    val atendimentoIdAlvo: String? = null
) {
    fun limpar() {
        val pasta = pastaSessao ?: return
        runCatching { pasta.deleteRecursively() }
    }
}

data class ResultadoBaseCompartilhada(
    val salvos: Int,
    val titulosSalvos: List<String>,
    val avisos: List<String>
) {
    val teveErro: Boolean get() = salvos == 0 && avisos.isNotEmpty()

    fun mensagemResumo(): String = when {
        salvos > 0 && avisos.isEmpty() ->
            if (salvos == 1) {
                "Salvo na base de conhecimento: ${titulosSalvos.first()}."
            } else {
                "$salvos itens salvos na base de conhecimento."
            }
        salvos > 0 ->
            "$salvos item(ns) salvo(s) na base de conhecimento. ${avisos.first()}"
        avisos.isNotEmpty() -> avisos.first()
        else -> "Nenhum conteúdo disponível para salvar na base de conhecimento."
    }
}

sealed interface EstadoCompartilhamento {
    data object Ocioso : EstadoCompartilhamento

    data class Preparando(
        val origemApp: String? = null,
        val quantidadePrevista: Int = 0
    ) : EstadoCompartilhamento

    data class Pronto(
        val lote: LoteCompartilhado
    ) : EstadoCompartilhamento

    data class ConfirmandoLimparRascunho(
        val lote: LoteCompartilhado
    ) : EstadoCompartilhamento

    data class Processando(
        val lote: LoteCompartilhado,
        val destino: DestinoCompartilhamento
    ) : EstadoCompartilhamento

    data class Erro(
        val lote: LoteCompartilhado,
        val destino: DestinoCompartilhamento,
        val mensagem: String
    ) : EstadoCompartilhamento

    val loteAtual: LoteCompartilhado?
        get() = when (this) {
            is Ocioso, is Preparando -> null
            is Pronto -> lote
            is ConfirmandoLimparRascunho -> lote
            is Processando -> lote
            is Erro -> lote
        }

    val ocupado: Boolean
        get() = this is Preparando || this is Processando
}

class ReceberCompartilhamentoViewModel : ViewModel() {
    var estado by mutableStateOf<EstadoCompartilhamento>(EstadoCompartilhamento.Ocioso)
        private set
    var entregaArquivos by mutableStateOf<EntregaArquivosCompartilhados?>(null)
        private set
    var ultimoTokenProcessado: Long = 0L

    fun iniciarPreparo(origemApp: String? = null, quantidadePrevista: Int = 0) {
        if (estado !is EstadoCompartilhamento.Processando) {
            estado.loteAtual?.limpar()
        }
        estado = EstadoCompartilhamento.Preparando(
            origemApp = origemApp,
            quantidadePrevista = quantidadePrevista
        )
    }

    fun concluirPreparo(lote: LoteCompartilhado) {
        val anterior = estado.loteAtual
        if (anterior != null && anterior.id != lote.id) {
            anterior.limpar()
        }
        estado = EstadoCompartilhamento.Pronto(lote)
    }

    fun solicitarConfirmacaoLimparRascunho(loteAlvo: LoteCompartilhado? = null): Boolean {
        val lote = when (val atual = estado) {
            is EstadoCompartilhamento.Pronto -> atual.lote
            is EstadoCompartilhamento.Erro -> atual.lote
            is EstadoCompartilhamento.Processando ->
                if (loteAlvo != null && atual.lote.id == loteAlvo.id) atual.lote else return false
            else -> return false
        }
        if (!lote.temConteudoValido) return false
        estado = EstadoCompartilhamento.ConfirmandoLimparRascunho(lote)
        return true
    }

    fun cancelarConfirmacaoLimparRascunho() {
        val atual = estado
        if (atual is EstadoCompartilhamento.ConfirmandoLimparRascunho) {
            estado = EstadoCompartilhamento.Pronto(atual.lote)
        }
    }

    fun iniciarProcessamento(destino: DestinoCompartilhamento): LoteCompartilhado? {
        val lote = when (val atual = estado) {
            is EstadoCompartilhamento.Pronto -> atual.lote
            is EstadoCompartilhamento.ConfirmandoLimparRascunho -> atual.lote
            is EstadoCompartilhamento.Erro -> atual.lote
            is EstadoCompartilhamento.Ocioso,
            is EstadoCompartilhamento.Preparando,
            is EstadoCompartilhamento.Processando -> return null
        }
        if (!lote.temConteudoValido) return null
        estado = EstadoCompartilhamento.Processando(lote, destino)
        return lote
    }

    fun registrarErro(
        lote: LoteCompartilhado,
        destino: DestinoCompartilhamento,
        mensagem: String
    ) {
        val atual = estado
        if (atual.loteAtual == null || atual.loteAtual?.id == lote.id) {
            estado = EstadoCompartilhamento.Erro(lote, destino, mensagem)
        }
    }

    fun concluirComSucesso(loteId: String? = null, limparArquivos: Boolean = true) {
        val atual = estado
        if (loteId != null && atual.loteAtual != null && atual.loteAtual?.id != loteId) {
            return
        }
        if (limparArquivos) {
            atual.loteAtual?.limpar()
        }
        estado = EstadoCompartilhamento.Ocioso
    }

    fun dispensar(): Boolean {
        if (estado.ocupado) return false
        estado.loteAtual?.limpar()
        estado = EstadoCompartilhamento.Ocioso
        return true
    }

    fun entregarArquivos(entrega: EntregaArquivosCompartilhados) {
        if (entregaArquivos?.id != entrega.id) {
            entregaArquivos?.limpar()
        }
        // Os arquivos passam a ser gerenciados por entregaArquivos; não apagar a pasta aqui.
        estado = EstadoCompartilhamento.Ocioso
        entregaArquivos = entrega
    }

    fun consumirEntrega(id: String) {
        if (entregaArquivos?.id == id) {
            entregaArquivos = null
        }
    }

    override fun onCleared() {
        estado.loteAtual?.limpar()
        estado = EstadoCompartilhamento.Ocioso
        entregaArquivos?.limpar()
        entregaArquivos = null
        super.onCleared()
    }
}

@Composable
internal fun obterReceberCompartilhamentoViewModel(): ReceberCompartilhamentoViewModel {
    val owner = encontrarViewModelStoreOwnerCompartilhamento(LocalContext.current)
        ?: error("Contexto sem ViewModelStoreOwner para compartilhamento")
    return ViewModelProvider(owner)[ReceberCompartilhamentoViewModel::class.java]
}

private tailrec fun encontrarViewModelStoreOwnerCompartilhamento(contexto: Context): ViewModelStoreOwner? = when (contexto) {
    is ViewModelStoreOwner -> contexto
    is ContextWrapper -> encontrarViewModelStoreOwnerCompartilhamento(contexto.baseContext)
    else -> null
}

/**
 * Extrai payload de `ACTION_SEND` ou `ACTION_SEND_MULTIPLE` sem abrir nenhum stream.
 * Retorna nulo quando o Intent não é um compartilhamento suportado ou não contém texto nem arquivos.
 */
fun extrairCompartilhamento(intent: Intent?, origemApp: String? = null): CompartilhamentoBruto? {
    if (intent == null) return null
    val action = intent.action
    if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null

    val textoDireto = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        ?: intent.getStringExtra(Intent.EXTRA_TEXT)
    val textosMultiplos = if (action == Intent.ACTION_SEND_MULTIPLE && textoDireto.isNullOrBlank()) {
        intent.getStringArrayListExtra(Intent.EXTRA_TEXT)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.joinToString("\n")
            ?.takeIf { it.isNotEmpty() }
    } else {
        null
    }
    val texto = (textoDireto ?: textosMultiplos)?.trim()?.takeIf { it.isNotEmpty() }
    val assunto = (
        intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
            ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
        )?.trim()?.takeIf { it.isNotEmpty() }

    val uris = LinkedHashSet<Uri>()
    if (action == Intent.ACTION_SEND) {
        extrairUriUnica(intent)?.let { uris.add(it) }
    } else {
        extrairUrisMultiplas(intent).forEach { uris.add(it) }
    }
    if (uris.isEmpty()) {
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
    }

    // A Activity é exportada: um URI file:// de outro app poderia apontar para arquivos privados deste.
    uris.removeAll { it.scheme != ContentResolver.SCHEME_CONTENT }

    if (texto == null && assunto == null && uris.isEmpty()) return null
    return CompartilhamentoBruto(
        texto = texto,
        assunto = assunto,
        uris = uris.toList(),
        mimeIntent = intent.type,
        origemApp = origemApp?.trim()?.takeIf { it.isNotEmpty() }
    )
}

@Suppress("DEPRECATION")
private fun extrairUriUnica(intent: Intent): Uri? = if (Build.VERSION.SDK_INT >= 33) {
    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
} else {
    intent.getParcelableExtra(Intent.EXTRA_STREAM)
}

@Suppress("DEPRECATION")
private fun extrairUrisMultiplas(intent: Intent): List<Uri> = if (Build.VERSION.SDK_INT >= 33) {
    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
} else {
    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
}

/** Tenta resolver o nome amigável do app remetente a partir do referrer da Activity. */
internal fun origemAppDoCompartilhamento(contexto: Context, referrer: Uri?): String? {
    if (referrer == null || referrer.scheme != "android-app") return null
    val pacote = referrer.host?.takeIf { it.isNotBlank() && it != contexto.packageName } ?: return null
    return runCatching {
        val pm = contexto.packageManager
        val appInfo = pm.getApplicationInfo(pacote, 0)
        pm.getApplicationLabel(appInfo).toString().trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
}

/** Remove diretórios temporários antigos de compartilhamentos anteriores. */
internal fun limparCacheCompartilhamentoAntigo(cacheDir: File) {
    val raiz = File(cacheDir, PASTA_CACHE_COMPARTILHAMENTO)
    if (raiz.exists()) {
        runCatching { raiz.deleteRecursively() }
    }
}

/**
 * Copia os streams `content://` recebidos para um diretório privado de curta duração em `cacheDir/compartilhamento/`
 * antes de exibir o seletor de destino, evitando expiração de permissões temporárias de URI.
 * Enforça [LimitesAnexo] (10 MB por arquivo, 40 MB por sessão, 10 arquivos no máximo) e [tipoDeAnexo].
 */
fun prepararCompartilhamento(
    contexto: Context,
    bruto: CompartilhamentoBruto,
    limites: LimitesAnexo = LimitesAnexo(),
    sessaoId: String = UUID.randomUUID().toString()
): LoteCompartilhado {
    val pastaSessao = if (bruto.uris.isNotEmpty()) {
        File(File(contexto.cacheDir, PASTA_CACHE_COMPARTILHAMENTO), sessaoId).apply { mkdirs() }
    } else {
        null
    }

    val arquivos = ArrayList<ArquivoCompartilhado>(bruto.uris.size)
    var validosCount = 0
    var bytesSessao = 0L

    bruto.uris.forEachIndexed { indice, uri ->
        val itemId = "item_${indice + 1}_${UUID.randomUUID().toString().take(8)}"
        var nome = extrairNomeInicial(contexto, uri)
        var tamanhoDeclarado: Long? = null
        runCatching {
            contexto.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idxNome = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idxNome >= 0 && !cursor.isNull(idxNome)) {
                        cursor.getString(idxNome)?.trim()?.takeIf { it.isNotEmpty() }?.let { nome = it }
                    }
                    val idxTam = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idxTam >= 0 && !cursor.isNull(idxTam)) {
                        tamanhoDeclarado = cursor.getLong(idxTam).takeIf { it >= 0L }
                    }
                }
            }
        }

        val mimeResolvido = runCatching { contexto.contentResolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: bruto.mimeIntent?.takeIf { it.isNotBlank() && !it.endsWith("/*") }

        val tipo = tipoDeAnexo(nome, mimeResolvido)
        val falhaPrevia = when {
            tipo == null -> FalhaAnexo.TIPO_INCOMPATIVEL
            validosCount >= limites.quantidade -> FalhaAnexo.QUANTIDADE_EXCEDIDA
            tamanhoDeclarado != null && tamanhoDeclarado!! > limites.porArquivo -> FalhaAnexo.GRANDE_DEMAIS
            tamanhoDeclarado != null && bytesSessao + tamanhoDeclarado!! > limites.porAtendimento -> FalhaAnexo.TOTAL_EXCEDIDO
            else -> null
        }

        if (falhaPrevia != null) {
            arquivos.add(
                ArquivoCompartilhado(
                    id = itemId,
                    nome = nome,
                    mime = mimeResolvido,
                    tipo = tipo,
                    tamanho = tamanhoDeclarado,
                    arquivoTemporario = null,
                    falha = falhaPrevia
                )
            )
            return@forEachIndexed
        }

        val destino = File(pastaSessao!!, "$itemId.bin")
        var totalLido = 0L
        var falhaCopia: FalhaAnexo? = null
        try {
            val entrada = contexto.contentResolver.openInputStream(uri) ?: throw IOException("Stream indisponível")
            entrada.use { input ->
                destino.outputStream().use { output ->
                    val buffer = ByteArray(limites.bloco)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        totalLido += n
                        if (totalLido > limites.porArquivo) {
                            falhaCopia = FalhaAnexo.GRANDE_DEMAIS
                            break
                        }
                        if (bytesSessao + totalLido > limites.porAtendimento) {
                            falhaCopia = FalhaAnexo.TOTAL_EXCEDIDO
                            break
                        }
                        output.write(buffer, 0, n)
                    }
                    output.flush()
                }
            }
            if (falhaCopia == null && totalLido == 0L) {
                falhaCopia = FalhaAnexo.ARQUIVO_VAZIO
            }
        } catch (_: SecurityException) {
            falhaCopia = FalhaAnexo.PERMISSAO_REVOGADA
        } catch (_: Exception) {
            falhaCopia = FalhaAnexo.LEITURA
        }

        if (falhaCopia != null) {
            runCatching { destino.delete() }
            arquivos.add(
                ArquivoCompartilhado(
                    id = itemId,
                    nome = nome,
                    mime = mimeResolvido,
                    tipo = tipo,
                    tamanho = tamanhoDeclarado ?: totalLido.takeIf { it > 0L },
                    arquivoTemporario = null,
                    falha = falhaCopia
                )
            )
        } else {
            validosCount++
            bytesSessao += totalLido
            arquivos.add(
                ArquivoCompartilhado(
                    id = itemId,
                    nome = nome,
                    mime = mimeResolvido,
                    tipo = tipo,
                    tamanho = totalLido,
                    arquivoTemporario = destino,
                    falha = null
                )
            )
        }
    }

    if (pastaSessao != null && arquivos.none { it.valido }) {
        runCatching { pastaSessao.deleteRecursively() }
    }

    return LoteCompartilhado(
        id = sessaoId,
        texto = bruto.texto,
        assunto = bruto.assunto,
        arquivos = arquivos,
        origemApp = bruto.origemApp,
        pastaSessao = pastaSessao?.takeIf { it.exists() }
    )
}

private fun extrairNomeInicial(contexto: Context, uri: Uri): String {
    val segmento = uri.lastPathSegment
        ?.substringAfterLast('/')
        ?.substringAfterLast(':')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
    return segmento ?: runCatching {
        when (contexto.contentResolver.getType(uri)) {
            "application/pdf" -> "documento.pdf"
            "image/png" -> "imagem.png"
            "image/jpeg" -> "imagem.jpg"
            "text/plain" -> "texto.txt"
            "text/csv" -> "planilha.csv"
            else -> "arquivo"
        }
    }.getOrDefault("arquivo")
}

/** Preserva o rascunho atual do pedido e acrescenta o texto compartilhado em uma nova linha. */
fun anexarTextoAoPedido(pedidoAtual: String, textoCompartilhado: String?): String {
    val novo = textoCompartilhado?.trim().orEmpty()
    if (novo.isEmpty()) return pedidoAtual
    if (pedidoAtual.isBlank()) return novo
    return "${pedidoAtual.trimEnd()}\n$novo"
}

/**
 * Extrai texto dos arquivos compartilhados localmente (sem rede) e/ou usa o texto recebido via `EXTRA_TEXT`,
 * salvando tudo no índice global da [BaseConhecimento] sem alterar o rascunho ativo.
 * Apaga os arquivos temporários somente após concluir a persistência, mantendo-os em caso de falha para nova tentativa.
 */
fun salvarCompartilhamentoNaBase(
    contexto: Context,
    lote: LoteCompartilhado,
    repositorio: RepositorioMateriais = repositorioDeMateriais(contexto),
    extrator: ExtratorAnexo? = null,
    limites: LimitesAnexo = LimitesAnexo()
): ResultadoBaseCompartilhada {
    val atendimentoId = repositorio.rascunhoAtual()
    val dados = repositorio.carregar(atendimentoId)
    val sessao = SessaoConhecimento(atendimentoId)
    var base = dados.base
    val titulosSalvos = mutableListOf<String>()
    val avisos = mutableListOf<String>()
    val origemTexto = lote.origemApp?.let { "Compartilhado de $it" } ?: "Compartilhado"

    val textoDireto = lote.textoCompleto
    if (!textoDireto.isNullOrBlank()) {
        if (textoDireto.length > limites.textoMaximo) {
            avisos.add("O texto compartilhado ultrapassa o limite permitido e não foi salvo.")
        } else {
            val titulo = lote.assunto?.trim()?.takeIf { it.isNotEmpty() }?.take(TAMANHO_TITULO_TEXTO)
                ?: textoDireto.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
                    ?.take(TAMANHO_TITULO_TEXTO)
                ?: "Texto compartilhado"
            val novo = MaterialNovo(
                titulo = titulo,
                colecao = COLECAO_COMPARTILHADOS,
                origem = origemTexto,
                texto = textoDireto,
                somenteReferencia = true
            )
            when (val r = base.cadastrar(sessao, novo, noIndiceGlobal = true)) {
                is ResultadoCadastro.Aceito -> {
                    base = r.base
                    titulosSalvos.add(r.material.titulo)
                }
                is ResultadoCadastro.Recusado -> avisos.add(r.causa.mensagem)
            }
        }
    }

    val extratorEfetivo = extrator ?: ExtratorDeMateriais(leitorMidia = leitorPdfOcrAndroid(contexto))
    lote.arquivosValidos.forEach { item ->
        val arquivo = item.arquivoTemporario ?: return@forEach
        val tipo = item.tipo ?: return@forEach
        val textoExtraido = try {
            arquivo.inputStream().use { input ->
                extratorEfetivo.extrair(tipo, input, limites.textoMaximo, Cancelamento())
            }
        } catch (_: TextoGrandeDemais) {
            avisos.add("“${item.nome}”: ${rotuloFalha(FalhaAnexo.TEXTO_GRANDE)}")
            return@forEach
        } catch (_: DocumentoProtegido) {
            avisos.add("“${item.nome}”: ${rotuloFalha(FalhaAnexo.PROTEGIDO)}")
            return@forEach
        } catch (_: Exception) {
            avisos.add("“${item.nome}”: ${rotuloFalha(FalhaAnexo.EXTRACAO)}")
            return@forEach
        }

        if (textoExtraido.isNullOrBlank()) {
            avisos.add("“${item.nome}” não possui texto extraível para a base de conhecimento.")
            return@forEach
        }
        if (textoExtraido.length > limites.textoMaximo) {
            avisos.add("“${item.nome}”: ${rotuloFalha(FalhaAnexo.TEXTO_GRANDE)}")
            return@forEach
        }

        val novo = MaterialNovo(
            titulo = item.nome.take(TAMANHO_TITULO_TEXTO),
            colecao = COLECAO_COMPARTILHADOS,
            origem = origemTexto,
            texto = textoExtraido,
            somenteReferencia = true
        )
        when (val r = base.cadastrar(sessao, novo, noIndiceGlobal = true)) {
            is ResultadoCadastro.Aceito -> {
                base = r.base
                titulosSalvos.add(r.material.titulo)
            }
            is ResultadoCadastro.Recusado -> avisos.add("“${item.nome}”: ${r.causa.mensagem}")
        }
    }

    lote.arquivosRecusados.forEach { recusado ->
        recusado.falha?.let { falha ->
            avisos.add("“${recusado.nome}”: ${rotuloFalha(falha)}")
        }
    }

    if (titulosSalvos.isNotEmpty()) {
        repositorio.gravar(dados.copy(base = base))
    }
    lote.limpar()
    return ResultadoBaseCompartilhada(
        salvos = titulosSalvos.size,
        titulosSalvos = titulosSalvos,
        avisos = avisos
    )
}

internal fun rascunhoTemConteudoAtivo(
    pedido: String,
    produto: String = "",
    produtoManual: String = "",
    cliente: String = "",
    valor: String = "",
    prazo: String = "",
    taxa: String = "",
    reserva: String = "2",
    ajuste: String = "",
    materiaisNoPedido: String = "",
    temManuais: Boolean = false,
    temAnexos: Boolean = false
): Boolean = pedido.isNotBlank() ||
    produto.isNotBlank() ||
    produtoManual.isNotBlank() ||
    cliente.isNotBlank() ||
    valor.isNotBlank() ||
    prazo.isNotBlank() ||
    taxa.isNotBlank() ||
    (reserva.trim().isNotEmpty() && reserva.trim() != "2") ||
    ajuste.isNotBlank() ||
    materiaisNoPedido.isNotBlank() ||
    temManuais ||
    temAnexos

internal fun resumoLoteMistoParaRascunho(lote: LoteCompartilhado): String? {
    val recusados = lote.arquivosRecusados.size
    if (recusados == 0) return null
    val aceitos = lote.arquivosValidos.size + if (!lote.textoCompleto.isNullOrBlank()) 1 else 0
    if (aceitos == 0) return null
    val parteAceitos = if (aceitos == 1) {
        "1 item incluído no rascunho"
    } else {
        "$aceitos itens incluídos no rascunho"
    }
    val parteRecusados = if (recusados == 1) {
        "1 arquivo recusado"
    } else {
        "$recusados arquivos recusados"
    }
    return "$parteAceitos · $parteRecusados."
}

internal fun mensagemErroCompartilhamento(destino: DestinoCompartilhamento): String = when (destino) {
    DestinoCompartilhamento.RASCUNHO_ATUAL ->
        "Não foi possível anexar ao rascunho atual. Os arquivos foram mantidos para tentar novamente."
    DestinoCompartilhamento.NOVO_EXPLICADOR ->
        "Não foi possível iniciar um novo explicador. Seu rascunho e os arquivos compartilhados foram mantidos."
    DestinoCompartilhamento.BASE_CONHECIMENTO ->
        "Não foi possível salvar na base de conhecimento. Os arquivos foram mantidos para tentar novamente."
}

internal fun subtituloPreparoCompartilhamento(origemApp: String?, quantidadePrevista: Int): String {
    val origem = origemApp?.let { " de $it" }.orEmpty()
    return when {
        quantidadePrevista <= 0 -> "Recebendo compartilhamento$origem"
        quantidadePrevista == 1 -> "Preparando 1 item$origem"
        else -> "Preparando $quantidadePrevista itens$origem"
    }
}

internal fun mensagemProcessamentoCompartilhamento(destino: DestinoCompartilhamento): String = when (destino) {
    DestinoCompartilhamento.RASCUNHO_ATUAL -> "Anexando ao rascunho atual…"
    DestinoCompartilhamento.NOVO_EXPLICADOR -> "Iniciando novo explicador…"
    DestinoCompartilhamento.BASE_CONHECIMENTO -> "Salvando na base de conhecimento…"
}

internal data class CoresCartaoDestino(
    val fundo: Color,
    val borda: Color,
    val larguraBorda: Dp,
    val fundoIcone: Color,
    val corIcone: Color,
    val corTitulo: Color,
    val corDescricao: Color
)

internal fun coresCartaoDestino(
    cores: ColorScheme,
    destaque: Boolean,
    habilitado: Boolean
): CoresCartaoDestino = if (habilitado) {
    CoresCartaoDestino(
        fundo = if (destaque) cores.surfaceVariant else cores.surface,
        borda = if (destaque) cores.primary else cores.outlineVariant,
        larguraBorda = if (destaque) 2.dp else 1.dp,
        fundoIcone = if (destaque) cores.primary else cores.surfaceVariant,
        corIcone = if (destaque) cores.onPrimary else cores.primary,
        corTitulo = if (destaque) cores.primary else cores.onSurface,
        corDescricao = cores.onSurfaceVariant
    )
} else {
    CoresCartaoDestino(
        fundo = cores.onSurface.copy(alpha = 0.04f),
        borda = cores.onSurface.copy(alpha = 0.12f),
        larguraBorda = 1.dp,
        fundoIcone = cores.onSurface.copy(alpha = 0.12f),
        corIcone = cores.onSurface.copy(alpha = 0.38f),
        corTitulo = cores.onSurface.copy(alpha = 0.38f),
        corDescricao = cores.onSurface.copy(alpha = 0.38f)
    )
}

internal fun subtituloCompartilhamento(lote: LoteCompartilhado): String {
    val origem = lote.origemApp?.let { " de $it" }.orEmpty()
    val qtd = lote.totalItensRecebidos
    return when {
        lote.arquivos.isEmpty() && !lote.textoCompleto.isNullOrBlank() -> "Texto recebido$origem"
        qtd == 1 -> "1 item recebido$origem"
        else -> "$qtd itens recebidos$origem"
    }
}

private val iconeArquivoDocumento: ImageVector by lazy {
    ImageVector.Builder("ArquivoDocumento", 24.dp, 24.dp, 24f, 24f).apply {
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

private val iconeArquivoImagem: ImageVector by lazy {
    ImageVector.Builder("ArquivoImagem", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 5f)
            lineTo(20f, 5f)
            lineTo(20f, 19f)
            lineTo(4f, 19f)
            close()
            moveTo(5.5f, 16.5f)
            lineTo(10f, 12f)
            lineTo(13.5f, 15.5f)
            lineTo(16f, 13f)
            lineTo(18.5f, 16.5f)
        }
        path(
            fill = SolidColor(Color.Black),
            stroke = null
        ) {
            moveTo(9f, 8.5f)
            arcTo(1.2f, 1.2f, 0f, true, true, 8.99f, 8.5f)
            close()
        }
    }.build()
}

private val iconeTextoNota: ImageVector by lazy {
    ImageVector.Builder("TextoNota", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4.5f, 6.5f)
            lineTo(19.5f, 6.5f)
            moveTo(4.5f, 12f)
            lineTo(19.5f, 12f)
            moveTo(4.5f, 17.5f)
            lineTo(14f, 17.5f)
        }
    }.build()
}

private val iconeAnexar: ImageVector by lazy {
    ImageVector.Builder("Anexar", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(16.5f, 6.5f)
            lineTo(16.5f, 16f)
            arcTo(4.5f, 4.5f, 0f, false, true, 7.5f, 16f)
            lineTo(7.5f, 7.5f)
            arcTo(3f, 3f, 0f, false, true, 13.5f, 7.5f)
            lineTo(13.5f, 15.5f)
            arcTo(1.5f, 1.5f, 0f, false, true, 10.5f, 15.5f)
            lineTo(10.5f, 8.5f)
        }
    }.build()
}

private val iconeNovoExplicador: ImageVector by lazy {
    ImageVector.Builder("NovoExplicador", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(12f, 4f)
            arcTo(8f, 8f, 0f, true, true, 11.99f, 4f)
            close()
            moveTo(12f, 8.5f)
            lineTo(12f, 15.5f)
            moveTo(8.5f, 12f)
            lineTo(15.5f, 12f)
        }
    }.build()
}

private val iconeSalvarBase: ImageVector by lazy {
    ImageVector.Builder("SalvarBase", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(6.5f, 4.5f)
            lineTo(17.5f, 4.5f)
            lineTo(17.5f, 20f)
            lineTo(12f, 16.5f)
            lineTo(6.5f, 20f)
            close()
            moveTo(12f, 8f)
            lineTo(12f, 13f)
            moveTo(9.5f, 10.5f)
            lineTo(14.5f, 10.5f)
        }
    }.build()
}

@Composable
fun FolhaImportarCompartilhamento(
    lote: LoteCompartilhado,
    ocupado: Boolean = false,
    aoEscolherDestino: (DestinoCompartilhamento) -> Unit,
    aoDispensar: () -> Unit
) {
    val estado = if (ocupado) {
        EstadoCompartilhamento.Processando(lote, DestinoCompartilhamento.BASE_CONHECIMENTO)
    } else {
        EstadoCompartilhamento.Pronto(lote)
    }
    FolhaImportarCompartilhamento(
        estado = estado,
        aoEscolherDestino = aoEscolherDestino,
        aoDispensar = aoDispensar
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaImportarCompartilhamento(
    estado: EstadoCompartilhamento,
    aoEscolherDestino: (DestinoCompartilhamento) -> Unit,
    aoConfirmarLimparRascunho: () -> Unit = {},
    aoCancelarConfirmacao: () -> Unit = {},
    aoTentarNovamente: () -> Unit = {},
    aoDispensar: () -> Unit
) {
    if (estado is EstadoCompartilhamento.Ocioso) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cores = MaterialTheme.colorScheme
    val ocupado = estado.ocupado
    val lote = estado.loteAtual
    val acoesHabilitadas = lote != null &&
        lote.temConteudoValido &&
        !ocupado &&
        estado !is EstadoCompartilhamento.ConfirmandoLimparRascunho

    ModalBottomSheet(
        onDismissRequest = { if (!ocupado) aoDispensar() },
        sheetState = sheetState,
        containerColor = cores.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Importar compartilhamento",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = cores.onSurface
                )
                Text(
                    text = when (estado) {
                        is EstadoCompartilhamento.Preparando ->
                            subtituloPreparoCompartilhamento(estado.origemApp, estado.quantidadePrevista)
                        else -> subtituloCompartilhamento(lote!!)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant
                )
            }

            if (estado is EstadoCompartilhamento.Preparando) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Preparando arquivos compartilhados…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cores.onSurfaceVariant
                    )
                }
            } else if (lote != null) {
                // Prévia dos itens recebidos
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = cores.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        var precisaDivisor = false
                        lote.arquivos.forEach { arquivo ->
                            if (precisaDivisor) {
                                HorizontalDivider(color = cores.outlineVariant.copy(alpha = 0.5f))
                            }
                            precisaDivisor = true
                            LinhaItemCompartilhado(
                                icone = if (arquivo.tipo == TipoAnexo.IMAGEM) iconeArquivoImagem else iconeArquivoDocumento,
                                titulo = arquivo.nome,
                                subtitulo = listOf(rotuloTipo(arquivo.tipo), tamanhoLegivel(arquivo.tamanho)).joinToString(" · "),
                                erro = arquivo.falha?.let { rotuloFalha(it) }
                            )
                        }
                        lote.textoCompleto?.let { texto ->
                            if (precisaDivisor) {
                                HorizontalDivider(color = cores.outlineVariant.copy(alpha = 0.5f))
                            }
                            val tituloTexto = lote.assunto?.takeIf { it.isNotBlank() } ?: "Texto compartilhado"
                            LinhaItemCompartilhado(
                                icone = iconeTextoNota,
                                titulo = tituloTexto,
                                subtitulo = texto.replace('\n', ' ').trim(),
                                erro = null,
                                maxLinhasSubtitulo = 2
                            )
                        }
                    }
                }

                if (!lote.temConteudoValido) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                        colors = CardDefaults.cardColors(containerColor = cores.errorContainer),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Nenhum arquivo aceito para importar. Confira os avisos acima e tente compartilhar novamente.",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = cores.onErrorContainer
                        )
                    }
                }

                if (estado is EstadoCompartilhamento.Processando) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = mensagemProcessamentoCompartilhamento(estado.destino),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cores.onSurfaceVariant
                        )
                    }
                }

                if (estado is EstadoCompartilhamento.Erro) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = cores.errorContainer),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.semantics(mergeDescendants = true) {
                                    liveRegion = LiveRegionMode.Polite
                                },
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Não foi possível concluir a importação",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cores.onErrorContainer
                                )
                                Text(
                                    text = estado.mensagem,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cores.onErrorContainer
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = aoTentarNovamente,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Tentar novamente")
                                }
                                TextButton(
                                    onClick = aoDispensar,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Dispensar", color = cores.onErrorContainer)
                                }
                            }
                        }
                    }
                }

                if (estado is EstadoCompartilhamento.ConfirmandoLimparRascunho) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = cores.secondaryContainer),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.semantics(mergeDescendants = true) {
                                    liveRegion = LiveRegionMode.Polite
                                },
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Substituir rascunho atual?",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cores.onSecondaryContainer
                                )
                                Text(
                                    text = "O atendimento em andamento tem conteúdo preenchido. Iniciar um novo explicador limpa os campos atuais para começar com os itens compartilhados.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cores.onSecondaryContainer
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = aoCancelarConfirmacao,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Voltar")
                                }
                                Button(
                                    onClick = aoConfirmarLimparRascunho,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Limpar e iniciar novo")
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Escolha onde incluir",
                    style = MaterialTheme.typography.labelLarge,
                    color = cores.onSurfaceVariant
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CartaoDestinoCompartilhamento(
                        icone = iconeAnexar,
                        titulo = "Anexar ao rascunho atual",
                        descricao = "Adiciona aos materiais do atendimento em andamento",
                        destaque = true,
                        habilitado = acoesHabilitadas,
                        aoClicar = { aoEscolherDestino(DestinoCompartilhamento.RASCUNHO_ATUAL) }
                    )
                    CartaoDestinoCompartilhamento(
                        icone = iconeNovoExplicador,
                        titulo = "Iniciar novo explicador",
                        descricao = "Abre um pedido limpo com estes itens anexados",
                        destaque = false,
                        habilitado = acoesHabilitadas,
                        aoClicar = { aoEscolherDestino(DestinoCompartilhamento.NOVO_EXPLICADOR) }
                    )
                    CartaoDestinoCompartilhamento(
                        icone = iconeSalvarBase,
                        titulo = "Salvar na base de conhecimento",
                        descricao = "Guarda como referência para futuros atendimentos",
                        destaque = false,
                        habilitado = acoesHabilitadas,
                        aoClicar = { aoEscolherDestino(DestinoCompartilhamento.BASE_CONHECIMENTO) }
                    )
                }
            }

            TextButton(
                onClick = aoDispensar,
                enabled = !ocupado,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(24.dp)
            ) {
                Text(
                    text = "Cancelar",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun LinhaItemCompartilhado(
    icone: ImageVector,
    titulo: String,
    subtitulo: String,
    erro: String?,
    maxLinhasSubtitulo: Int = 1
) {
    val cores = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(cores.surface, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icone,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = if (erro != null) cores.error else cores.primary
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = titulo,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = cores.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitulo,
                style = MaterialTheme.typography.bodySmall,
                color = cores.onSurfaceVariant,
                maxLines = maxLinhasSubtitulo,
                overflow = TextOverflow.Ellipsis
            )
            if (erro != null) {
                Text(
                    text = erro,
                    style = MaterialTheme.typography.bodySmall,
                    color = cores.error
                )
            }
        }
    }
}

@Composable
private fun CartaoDestinoCompartilhamento(
    icone: ImageVector,
    titulo: String,
    descricao: String,
    destaque: Boolean,
    habilitado: Boolean,
    aoClicar: () -> Unit
) {
    val estilo = coresCartaoDestino(MaterialTheme.colorScheme, destaque, habilitado)
    Surface(
        onClick = aoClicar,
        enabled = habilitado,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        shape = RoundedCornerShape(16.dp),
        color = estilo.fundo,
        border = BorderStroke(estilo.larguraBorda, estilo.borda)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        color = estilo.fundoIcone,
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icone,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = estilo.corIcone
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = estilo.corTitulo
                )
                Text(
                    text = descricao,
                    style = MaterialTheme.typography.bodyMedium,
                    color = estilo.corDescricao
                )
            }
        }
    }
}
