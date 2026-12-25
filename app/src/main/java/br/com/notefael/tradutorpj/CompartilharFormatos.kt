package br.com.notefael.tradutorpj

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * M44–M49 · IO da central de compartilhamento. Grava só em cache/envios (diretorioEnvios, de Saida.kt)
 * e abre a folha Android quando a tela chama. Nada é enviado, confirmado ou apagado aqui.
 * O histórico fica em filesDir/preparacoes.json (M49.3).
 */

const val MIME_PNG = "image/png"
const val MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
const val MIME_TEXTO = "text/plain"

internal const val ARQUIVO_PREPARACOES = "preparacoes.json"

/** Sufixo do nome: o original fica sem sufixo; cada cenário escolhido tem a sua pasta/arquivo. */
private fun sufixoDoCenario(id: String) = if (id == "original") "" else "-$id"

/**
 * Grava os arquivos dos formatos que a central gera (HTML do material, PNG, Cards, PPTX, XLSX).
 * PDF, HTML do explicador e MP4 não passam aqui: têm callbacks próprios em Saida.kt e VideoExport.kt.
 */
suspend fun gerarArquivosCentral(
    ctx: Context,
    f: Ficha,
    formato: FormatoCentral,
    ids: List<String>,
    material: MaterialPreparado
): List<File> = withContext(Dispatchers.IO) {
    val dir = diretorioEnvios(ctx)
    when (formato) {
        FormatoCentral.HTML -> listOf(File(dir, material.arquivo).apply { writeText(material.html) })
        FormatoCentral.PNG, FormatoCentral.CARDS -> ids.flatMap { id ->
            val cards = cardsDoCentral(f, indiceDoPacote(id), unica = formato == FormatoCentral.PNG)
            gravarPngs(File(dir, id).apply { mkdirs() }, f, cards)
        }
        FormatoCentral.PPTX -> ids.map { id ->
            val nome = nomePowerPoint(f).removeSuffix(".pptx") + sufixoDoCenario(id) + ".pptx"
            File(dir, nome).apply { writeBytes(gerarPowerPoint(f, indiceDoPacote(id))) }
        }
        FormatoCentral.XLSX -> listOf(File(dir, nomeExcel(f)).apply { writeBytes(gerarExcel(f)) })
        FormatoCentral.PDF, FormatoCentral.MP4, FormatoCentral.MENSAGEM ->
            error("${formato.rotulo} não gera arquivo nesta central.")
    }
}

/** MIME do arquivo entregue à folha. Mensagem não tem arquivo. */
fun mimeDoFormato(formato: FormatoCentral): String = when (formato) {
    FormatoCentral.HTML -> "text/html"
    FormatoCentral.PNG, FormatoCentral.CARDS -> MIME_PNG
    FormatoCentral.PPTX -> MIME_PPTX
    FormatoCentral.XLSX -> MIME_EXCEL
    FormatoCentral.PDF -> "application/pdf"
    FormatoCentral.MP4 -> MIME_VIDEO_MP4
    FormatoCentral.MENSAGEM -> MIME_TEXTO
}

/** Folha Android com um ou vários arquivos. Só é chamada por toque do autor. */
fun abrirFolhaArquivos(ctx: Context, arquivos: List<File>, mime: String) {
    require(arquivos.isNotEmpty()) { "Nada para enviar." }
    if (arquivos.size == 1) return abrirFolhaCompartilhamento(ctx, arquivos[0], mime)
    val uris = arquivos.map { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", it) }
    val clip = ClipData.newRawUri(arquivos[0].name, uris[0])
    uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "Compartilhar com o cliente"
        )
    )
}

/** Folha Android só com o texto revisado (M49.2). Sem destinatário. */
fun abrirFolhaTexto(ctx: Context, pedido: PedidoDeEnvio) {
    ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = MIME_TEXTO
                putExtra(Intent.EXTRA_TEXT, pedido.texto)
            },
            "Compartilhar com o cliente"
        )
    )
}

/** M49.1 · Copia o texto revisado. Copiar não é enviar. */
fun copiarTexto(ctx: Context, pedido: PedidoDeEnvio) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Mensagem para o cliente", pedido.texto))
}

/** M44.4 · A ficha como está gravada agora. Fora da thread principal, depois das gravações pendentes. */
suspend fun relerDoAcervo(ctx: Context, id: String): Ficha? = relerDoAcervo(id) { Biblioteca.doProcesso(ctx) }

internal suspend fun relerDoAcervo(id: String, biblioteca: () -> Biblioteca): Ficha? = Biblioteca.emOrdem { biblioteca().dao.porId(id) }

/** Lê o histórico. Arquivo ilegível lança erro: quem chama não sobrescreve o que não conseguiu ler. */
fun lerPreparacoesOuFalhar(ctx: Context): List<RegistroPreparacao> {
    val arq = File(ctx.filesDir, ARQUIVO_PREPARACOES)
    return if (arq.exists()) preparacoesDeJson(arq.readText()) else emptyList()
}

/** Troca por arquivo temporário para não deixar o histórico pela metade. */
private fun gravarPreparacoes(ctx: Context, registros: List<RegistroPreparacao>) {
    val arq = File(ctx.filesDir, ARQUIVO_PREPARACOES)
    val temp = File(ctx.filesDir, "$ARQUIVO_PREPARACOES.tmp")
    temp.writeText(preparacoesParaJson(registros))
    require(temp.renameTo(arq) || (arq.delete() && temp.renameTo(arq))) { "Não foi possível gravar o histórico." }
}

/** M49.3 · Registro novo no fim da lista. */
fun acrescentarPreparacao(ctx: Context, registro: RegistroPreparacao) {
    gravarPreparacoes(ctx, lerPreparacoesOuFalhar(ctx) + registro)
}

/** Muda um registro pelo id. A troca de estado passa por `mudarEstado`, que recusa saídas inválidas. */
fun atualizarPreparacao(ctx: Context, id: String, mudar: (RegistroPreparacao) -> RegistroPreparacao) {
    gravarPreparacoes(ctx, lerPreparacoesOuFalhar(ctx).map { if (it.id == id) mudar(it) else it })
}
