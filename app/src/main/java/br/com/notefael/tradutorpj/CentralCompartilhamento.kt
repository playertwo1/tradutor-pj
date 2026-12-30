package br.com.notefael.tradutorpj

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/*
 * M44–M49 · Central de compartilhamento (H11, D7). A primeira parte é lógica pura, coberta por
 * CentralCompartilhamentoTest; a tela só liga os motores existentes (Preparacao, CardsExport,
 * PowerPointExport, ExcelExport, Mensagem). PDF, HTML do explicador e MP4 seguem por callbacks,
 * como antes. Só aprovado chega aqui (D7). Nada sai do aparelho sem um toque na folha Android.
 */

/** Escolha da central. É só estado de tela: nada é gravado até "Preparar". */
data class EscolhaCentral(
    val ids: Set<String> = setOf("original"),
    val versao: VersaoMaterial = VersaoMaterial.RESUMIDA,
    val alcance: AlcanceHtml = AlcanceHtml.CONGELADO,
    val parametros: Set<String> = emptySet(),
    val formato: FormatoCentral = FormatoCentral.PDF,
    val tom: TomMensagem = TomMensagem.PROFISSIONAL
)

/** Formato guardado nas preferências ("PDF", "HTML", "MP4"). Desconhecido volta para PDF. */
fun formatoInicial(rotulo: String): FormatoCentral = FormatoCentral.entries.firstOrNull { it.rotulo == rotulo } ?: FormatoCentral.PDF

/** Índice do pacote (`cenariosDeExportacao`) de um cenário da central. Original e explorado não têm. */
fun indiceDoPacote(id: String): Int? = if (id.startsWith("c")) id.drop(1).toIntOrNull()?.minus(1)?.takeIf { it >= 0 } else null

/** M44.2/44.3 · Material com as escolhas. Lança com a razão quando a escolha não cabe no aprovado. */
fun materialDaEscolha(f: Ficha, cenarios: List<CenarioPreparacao>, escolha: EscolhaCentral): MaterialPreparado = prepararHtml(f, selecionarCenarios(cenarios, escolha.ids), escolha.versao, escolha.alcance, escolha.parametros)

/** Bloqueios antes de gerar qualquer arquivo. Vazio libera a preparação, não o envio. */
fun bloqueiosDaEscolha(f: Ficha, escolha: EscolhaCentral): List<String> = buildList {
    if (!f.aprovada) add("Aprove o explicador antes de enviar.")
    if (escolha.ids.isEmpty()) add("Escolha ao menos um cenário.")
    if (escolha.alcance != AlcanceHtml.CONGELADO && !escolha.versao.controles) add("Controles só na versão interativa.")
    if (escolha.alcance == AlcanceHtml.PARAMETROS_SELECIONADOS && escolha.parametros.isEmpty()) add("Escolha ao menos um parâmetro liberado.")
}

/** M44.4 · Bloqueios da escolha mais a conferência prévia × documento. Lista vazia libera a geração. */
fun impedimentosDaCentral(f: Ficha, escolha: EscolhaCentral, material: MaterialPreparado): List<String> = bloqueiosDaEscolha(f, escolha) + impedimentosDoMaterial(material, f, material.html)

/** M49.1 · Texto exibido antes de abrir a folha. O autor pode editá-lo. */
fun textoDaMensagem(material: MaterialPreparado, tom: TomMensagem, personalizado: String): String = mensagemDeEnvio(material, tom, personalizado)

/** M49.2 · Pedido só com toque explícito, texto revisado e o mesmo arquivo. */
fun pedidoDaMensagem(material: MaterialPreparado, textoExibido: String, gestoExplicito: Boolean): PedidoDeEnvio = pedirEnvio(vincular(textoExibido, material), material, textoExibido, gestoExplicito)

/** M44.4 · null libera. [atual] é a ficha [exibida] lida de novo do acervo. */
fun impedimentoDaReleitura(exibida: Ficha, atual: Ficha?): String? = when {
    atual == null -> "O explicador não está mais na biblioteca."
    !atual.aprovada -> "O explicador voltou a rascunho. Aprove antes de enviar."
    atual.versao != exibida.versao ||
        atual.dados != exibida.dados ||
        atual.cliente != exibida.cliente ||
        atual.produto != exibida.produto -> "O aprovado mudou. Abra de novo e prepare outra vez."
    else -> null
}

/** O vídeo é gerado no painel próprio: ele confere antes e avisa quando a folha abre. */
class EnvioMp4(val revalidar: suspend () -> String?, val folhaAberta: () -> Unit)

/** Abrir a folha só marca "folha aberta". Entrega é declarada depois, pelo autor. */
fun aoAbrirFolha(registro: RegistroPreparacao): RegistroPreparacao = if (registro.estado == EstadoPreparacao.PREPARADO) mudarEstado(registro, EstadoPreparacao.FOLHA_ABERTA) else registro

fun rotuloDoEstado(estado: EstadoPreparacao): String = when (estado) {
    EstadoPreparacao.PREPARADO -> "Preparado"
    EstadoPreparacao.FOLHA_ABERTA -> "Folha aberta · entrega não confirmada"
    EstadoPreparacao.CANCELADO -> "Cancelado"
    EstadoPreparacao.ENTREGA_DECLARADA -> "Entrega declarada pelo autor"
}

private fun rotuloDoParametro(chave: String) = when (chave) {
    "valor" -> "Valor"
    "prazo" -> "Meses"
    "taxa" -> "Taxa (%)"
    "reserva" -> "Reserva (%)"
    "lance" -> "Lance (%)"
    else -> chave
}

/* ---------- tela ---------- */

private data class Preparado(val registroId: String, val arquivos: List<File>, val mime: String)

private val escolhaCentralSaver: Saver<EscolhaCentral, Any> = listSaver(
    save = {
        listOf(
            ArrayList(it.ids.sorted()),
            it.versao.name,
            it.alcance.name,
            ArrayList(it.parametros.sorted()),
            it.formato.name,
            it.tom.name
        )
    },
    restore = { salvo ->
        @Suppress("UNCHECKED_CAST")
        EscolhaCentral(
            ids = (salvo[0] as? List<String>)?.toSet() ?: setOf("original"),
            versao = runCatching { VersaoMaterial.valueOf(salvo[1] as String) }.getOrDefault(VersaoMaterial.RESUMIDA),
            alcance = runCatching { AlcanceHtml.valueOf(salvo[2] as String) }.getOrDefault(AlcanceHtml.CONGELADO),
            parametros = (salvo[3] as? List<String>)?.toSet() ?: emptySet(),
            formato = runCatching { FormatoCentral.valueOf(salvo[4] as String) }.getOrDefault(FormatoCentral.PDF),
            tom = runCatching { TomMensagem.valueOf(salvo[5] as String) }.getOrDefault(TomMensagem.PROFISSIONAL)
        )
    }
)

private val comparacaoSaver: Saver<Pair<String, List<String>>?, Any> = listSaver(
    save = { par -> if (par == null) emptyList() else listOf(par.first) + par.second },
    restore = { salvo -> if (salvo.isEmpty()) null else salvo.first() to salvo.drop(1) }
)

@Composable
private fun <T> Opcoes(itens: List<T>, rotulo: (T) -> String, marcado: (T) -> Boolean, aoToque: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itens.forEach {
            FilterChip(marcado(it), { aoToque(it) }, { Text(rotulo(it)) }, Modifier.heightIn(min = 48.dp))
        }
    }
}

@Composable
private fun Secao(titulo: String, conteudo: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(titulo, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        conteudo()
    }
}

/**
 * Central do cliente. PDF, HTML do explicador e MP4 vêm por callback; HTML do material, PNG, Cards,
 * PPTX, XLSX e Mensagem são preparados aqui. [formatoAtual] é o formato padrão das preferências.
 * [aoPdf] e [aoHtmlExplicador] só chamam o segundo parâmetro com a folha aberta, informando a exploração
 * exportada (null = aprovado). Com [explorando], PDF e HTML levam o cenário da tela e não oferecem outro. [reler] confere a ficha gravada antes de preparar e de abrir a folha.
 */
@Composable
fun CentralCompartilhamento(
    ctx: Context,
    f: Ficha,
    formatoAtual: String,
    aoPdf: (Int?, (String?) -> Unit) -> Unit,
    aoHtmlExplicador: (Int?, (String?) -> Unit) -> Unit,
    painelMp4: @Composable (Int?, (String) -> Unit, EnvioMp4) -> Unit,
    prepararArquivos: suspend (Context, Ficha, FormatoCentral, List<String>, MaterialPreparado) -> List<File> = ::gerarArquivosCentral,
    gravarHistorico: (Context, RegistroPreparacao) -> Unit = ::acrescentarPreparacao,
    reler: suspend (String) -> Ficha? = { relerDoAcervo(ctx, it) },
    explorando: Boolean = false,
    dadosCapitulos: String = f.dadosDoLeitor(),
    posicaoCapitulos: String? = null,
    edicoesCapitulos: EdicoesDeCenario = emptyMap(),
    iniciarEmCapitulos: Boolean = false,
    escuro: Boolean = false,
    abrirFolhaArquivo: (Context, File, String) -> Unit = ::abrirFolhaCompartilhamento,
    emSegundoPlano: CoroutineDispatcher = Dispatchers.IO
) {
    val scope = rememberCoroutineScope()
    val listaDeCenarios = remember(f.id, f.versao, f.dados) { runCatching { cenariosDePreparacao(f) } }
    val cenarios = listaDeCenarios.getOrDefault(emptyList())
    val pacote = remember(f.id, f.dados) { cenariosDeExportacao(f.produto, f.dados) }
    var pacoteAtual by rememberSaveable(f.id) {
        mutableStateOf(pacote.getOrNull(runCatching { JSONObject(f.dadosDoLeitor()).optInt("selecionado", 0) }.getOrDefault(0)) ?: "")
    }
    val indicePacote = pacote.indexOf(pacoteAtual).takeIf { it >= 0 }
    var escolha by rememberSaveable(f.id, stateSaver = escolhaCentralSaver) {
        mutableStateOf(EscolhaCentral(formato = formatoInicial(formatoAtual)))
    }
    var erro by remember(f.id) { mutableStateOf<String?>(null) }
    var pronto by remember(f.id) { mutableStateOf<Preparado?>(null) }
    var preparandoFormato by remember(f.id) { mutableStateOf<FormatoCentral?>(null) }
    val preparando = preparandoFormato != null
    val guardaPreparar = remember(f.id) { GuardaReentrada() }
    val guardaFolha = remember(f.id) { GuardaReentrada() }
    var copiado by remember(f.id) { mutableStateOf(false) }
    var personalizado by rememberSaveable(f.id) { mutableStateOf("") }
    var textoMensagem by rememberSaveable(f.id) { mutableStateOf("") }
    var ultimaMensagemGerada by rememberSaveable(f.id) { mutableStateOf<String?>(null) }
    var comparacao by rememberSaveable(f.id, stateSaver = comparacaoSaver) { mutableStateOf<Pair<String, List<String>>?>(null) }
    var versaoDoHistorico by remember(f.id) { mutableIntStateOf(0) }
    val historico by produceState(emptyList<RegistroPreparacao>(), f.id, versaoDoHistorico, emSegundoPlano) {
        value = withContext(emSegundoPlano) {
            runCatching { lerPreparacoesOuFalhar(ctx).filter { it.fichaId == f.id }.sortedByDescending { it.data } }.getOrDefault(emptyList())
        }
    }

    fun mudou(nova: EscolhaCentral) {
        escolha = nova
        pronto = null
        erro = null
        copiado = false
    }

    val material = remember(f, escolha, cenarios) { runCatching { materialDaEscolha(f, cenarios, escolha) } }
    val mensagemGerada = remember(material, escolha.tom, personalizado) {
        material.mapCatching { textoDaMensagem(it, escolha.tom, personalizado) }
    }
    LaunchedEffect(mensagemGerada) {
        val gerada = mensagemGerada.getOrDefault("")
        if (gerada != ultimaMensagemGerada) {
            textoMensagem = gerada
            ultimaMensagemGerada = gerada
            copiado = false
        }
    }

    fun historicoFalhou(e: Throwable) {
        erro = "Histórico local indisponível: ${e.message ?: "ilegível"}. Nada foi sobrescrito."
    }

    suspend fun conferir(): String? = try {
        impedimentoDaReleitura(f, withContext(emSegundoPlano) { reler(f.id) })
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        "Não foi possível conferir o explicador na biblioteca."
    }

    fun depoisDeConferir(acao: () -> Unit) {
        if (!guardaFolha.entrar()) return
        scope.launch {
            try {
                val motivo = conferir()
                erro = motivo
                if (motivo == null) acao() else pronto = null
            } finally {
                guardaFolha.liberar()
            }
        }
    }

    /* Escopo próprio: a folha do explicador pode abrir depois que a tela saiu, e o registro não pode se perder. */
    fun guardar(registro: () -> RegistroPreparacao) {
        MainScope().launch {
            runCatching { withContext(emSegundoPlano) { gravarHistorico(ctx, registro()) } }
                .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
        }
    }

    val estadoCapitulos = remember(f.id, dadosCapitulos) { if (temCapitulos(f)) estadoDosCapitulos(f, dadosCapitulos) else null }
    var formatoCapitulos by rememberSaveable(f.id, posicaoCapitulos) {
        mutableStateOf(estadoCapitulos?.let { formatoAtivoDosCapitulos(it, posicaoCapitulos) } ?: FormatoNarrativa.INFOGRAFICO)
    }
    var preparandoCapitulos by remember(f.id) { mutableStateOf(false) }

    fun guardarExplicador(formato: FormatoCentral, cenario: Int?, exploracao: String?) = guardar {
        registroDoExplicador(UUID.randomUUID().toString(), System.currentTimeMillis(), f, formato, cenario, exploracao)
    }

    fun compartilharCapitulos(pdf: Boolean) {
        val estadoAtual = estadoCapitulos ?: return
        if (preparandoCapitulos) return
        depoisDeConferir {
            preparandoCapitulos = true
            val formatoSelecionado = formatoCapitulos
            val formatoCentral = if (pdf) FormatoCentral.PDF else FormatoCentral.HTML
            val temEdicao = explorando || edicoesCapitulos.isNotEmpty() || estadoAtual.modelo.controles.any { estadoAtual.alterado(it.id) }
            scope.launch {
                try {
                    val arq = if (pdf) {
                        gravarPdfCapitulos(ctx, f, dadosCapitulos, formatoSelecionado, edicoesCapitulos, temEdicao)
                    } else {
                        gravarHtmlCapitulos(ctx, f, dadosCapitulos, posicaoCapitulos, formatoSelecionado, edicoesCapitulos, escuro)
                    }
                    abrirFolhaArquivo(ctx, arq, tipoMime(pdf))
                    val opcoes = buildMap {
                        put("origem", "capitulos")
                        put("formatoCapitulos", formatoSelecionado.name)
                        if (edicoesCapitulos.isNotEmpty()) {
                            put("prazosEditados", edicoesCapitulos.keys.sorted().joinToString(","))
                        }
                    }
                    guardar {
                        registroDoExplicador(
                            UUID.randomUUID().toString(),
                            System.currentTimeMillis(),
                            f,
                            formatoCentral,
                            cenario = null,
                            exploracao = dadosCapitulos.takeIf { temEdicao }
                        ).copy(opcoes = opcoes)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    erro = e.message ?: "Não foi possível preparar o arquivo dos capítulos."
                } finally {
                    preparandoCapitulos = false
                }
            }
        }
    }

    fun comMensagemConferida(acao: (PedidoDeEnvio, RegistroPreparacao) -> Unit) {
        val texto = textoMensagem
        val tom = escolha.tom
        val escolhaCapturada = escolha
        val materialCapturado = material
        copiado = false
        depoisDeConferir {
            runCatching {
                val mat = materialCapturado.getOrThrow()
                val impedimentos = impedimentosDaCentral(f, escolhaCapturada, mat)
                require(impedimentos.isEmpty()) { impedimentos.joinToString(" ") }
                val registro = registrarPreparacao(
                    UUID.randomUUID().toString(),
                    System.currentTimeMillis(),
                    mat,
                    FormatoCentral.MENSAGEM,
                    mapOf("tom" to tom.name)
                )
                acao(pedidoDaMensagem(mat, texto, gestoExplicito = true), registro)
            }.onFailure { erro = it.message ?: "Não foi possível abrir a mensagem." }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Central de compartilhamento", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text("Só o aprovado é enviado. A folha do Android abre apenas quando você toca; não há confirmação de recebimento.", style = MaterialTheme.typography.bodyMedium)

        if (estadoCapitulos != null) {
            val comparadorCap = remember(estadoCapitulos, edicoesCapitulos) { cenariosDaComparacao(estadoCapitulos, edicoesCapitulos) }
            val emExploracaoCap = explorando || edicoesCapitulos.isNotEmpty() || estadoCapitulos.modelo.controles.any { estadoCapitulos.alterado(it.id) }
            val corDestaque = corDeRascunho(escuro)
            val fundoDestaque = if (escuro) Color(0xff3b2408) else Color(0xfffff3e0)
            val resumoPrazos = comparadorCap.cenarios.joinToString(", ") { c ->
                val prazo = c.estado.leitura.valores.getValue("prazo").texto
                if (c.editado) "$prazo (editado)" else prazo
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = if (emExploracaoCap) fundoDestaque else MaterialTheme.colorScheme.surfaceVariant,
                border = if (emExploracaoCap) BorderStroke(1.dp, corDestaque) else null
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (emExploracaoCap) "Cenário: exploração · salvo dos capítulos" else "Cenário: valores aprovados · capítulos",
                        color = if (emExploracaoCap) corDestaque else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Formato ativo: ${formatoCapitulos.rotulo}",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = {
                                val todos = FormatoNarrativa.entries
                                formatoCapitulos = todos[(todos.indexOf(formatoCapitulos) + 1) % todos.size]
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Alternar") }
                    }
                    Text("Prazos comparados: $resumoPrazos", style = MaterialTheme.typography.bodyMedium)
                    Botao(
                        if (preparandoCapitulos) "Preparando capítulos…" else "Compartilhar PDF dos capítulos",
                        enabled = !preparandoCapitulos
                    ) { compartilharCapitulos(pdf = true) }
                    BotaoSecundario(
                        "Compartilhar HTML dos capítulos",
                        enabled = !preparandoCapitulos
                    ) { compartilharCapitulos(pdf = false) }
                    if (iniciarEmCapitulos) {
                        Text(
                            "Aberto direto dos capítulos com o formato e os prazos comparados preservados.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Secao("1. Cenários e prévia") {
            listaDeCenarios.exceptionOrNull()?.let { Text("Bloqueado: ${it.message ?: "não foi possível listar"}", color = MaterialTheme.colorScheme.error) }
            Opcoes(cenarios, { it.nome }, { it.id in escolha.ids }) { c ->
                mudou(escolha.copy(ids = if (c.id in escolha.ids) escolha.ids - c.id else escolha.ids + c.id))
            }
            cenarios.forEach { c ->
                Column {
                    Text("${c.nome} · ${c.origem}", style = MaterialTheme.typography.titleSmall)
                    Text(c.previa.joinToString(" · ") { "${it.rotulo} ${it.texto}" }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Secao("2. Versão do material") {
            Opcoes(VersaoMaterial.entries, { it.rotulo }, { escolha.versao == it }) { mudou(escolha.copy(versao = it)) }
            Text("HTML do material", style = MaterialTheme.typography.labelLarge)
            Opcoes(AlcanceHtml.entries, { it.rotulo }, { escolha.alcance == it }) { mudou(escolha.copy(alcance = it, parametros = emptySet())) }
            if (escolha.alcance == AlcanceHtml.PARAMETROS_SELECIONADOS) {
                Opcoes(parametrosAutorizados(f.produto), { rotuloDoParametro(it) }, { it in escolha.parametros }) { k ->
                    mudou(escolha.copy(parametros = if (k in escolha.parametros) escolha.parametros - k else escolha.parametros + k))
                }
            }
        }

        Secao("3. Formato") {
            Opcoes(FormatoCentral.entries, { it.rotulo }, { escolha.formato == it }) { mudou(escolha.copy(formato = it)) }
            if (explorando && escolha.formato == FormatoCentral.PDF) {
                Text("PDF e HTML do explicador saem com os valores da exploração ao vivo.", style = MaterialTheme.typography.bodyMedium)
            } else if (pacote.isNotEmpty() && escolha.formato in setOf(FormatoCentral.PDF, FormatoCentral.MP4)) {
                Text("Cenário do pacote para PDF, HTML do explicador e MP4", style = MaterialTheme.typography.labelLarge)
                Opcoes(pacote, { it }, { it == pacoteAtual }) { pacoteAtual = it }
            }
        }

        when (escolha.formato) {
            FormatoCentral.PDF -> {
                Botao("Compartilhar PDF") {
                    depoisDeConferir { aoPdf(indicePacote) { guardarExplicador(FormatoCentral.PDF, indicePacote, it) } }
                }
                Botao("Compartilhar HTML do explicador") {
                    depoisDeConferir { aoHtmlExplicador(indicePacote) { guardarExplicador(FormatoCentral.HTML, indicePacote, it) } }
                }
            }
            FormatoCentral.MP4 -> painelMp4(
                indicePacote,
                { rotulo -> mudou(escolha.copy(formato = formatoInicial(rotulo))) },
                EnvioMp4({ conferir() }) { guardarExplicador(FormatoCentral.MP4, indicePacote, null) }
            )
            FormatoCentral.MENSAGEM -> Secao("4. Mensagem") {
                Opcoes(TomMensagem.entries, { it.rotulo }, { escolha.tom == it }) { mudou(escolha.copy(tom = it)) }
                if (escolha.tom == TomMensagem.PERSONALIZADO) {
                    OutlinedTextField(personalizado, { personalizado = it }, Modifier.fillMaxWidth(), label = { Text("Abertura personalizada") })
                }
                mensagemGerada.exceptionOrNull()?.let { Text("Bloqueado: ${it.message ?: "mensagem indisponível"}", color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(
                    textoMensagem,
                    {
                        textoMensagem = it
                        erro = null
                        copiado = false
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text("Texto que será compartilhado") },
                    minLines = 6
                )
                Botao("Abrir folha com a mensagem") {
                    comMensagemConferida { pedido, registro ->
                        abrirFolhaTexto(ctx, pedido)
                        guardar { aoAbrirFolha(registro) }
                    }
                }
                BotaoSecundario("Copiar texto") {
                    comMensagemConferida { pedido, registro ->
                        copiarTexto(ctx, pedido)
                        copiado = true
                        guardar { registro }
                    }
                }
                if (copiado) {
                    Text(
                        "Texto copiado. Nada foi enviado.",
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            else -> Secao("4. Arquivo") {
                if (escolha.formato == FormatoCentral.PNG || escolha.formato == FormatoCentral.CARDS) {
                    val primeiro = cenarios.firstOrNull { it.id in escolha.ids }?.id?.let(::indiceDoPacote)
                    PreviaDeImagens(f, primeiro, unica = escolha.formato == FormatoCentral.PNG, emSegundoPlano = emSegundoPlano)
                }
                val atual = pronto
                if (atual == null) {
                    Button(
                        onClick = {
                            if (!guardaPreparar.entrar()) return@Button
                            val escolhaCapturada = escolha
                            val formato = escolhaCapturada.formato
                            preparandoFormato = formato
                            val ids = cenarios.filter { it.id in escolhaCapturada.ids }.map { it.id }
                            val registroId = UUID.randomUUID().toString()
                            val job = scope.launch {
                                try {
                                    val resultado = runCatching {
                                        conferir()?.let { error(it) }
                                        val mat = material.getOrThrow()
                                        val impedimentos = impedimentosDaCentral(f, escolhaCapturada, mat)
                                        require(impedimentos.isEmpty()) { impedimentos.joinToString(" ") }
                                        val arquivos = prepararArquivos(ctx, f, formato, ids, mat)
                                        withContext(emSegundoPlano) {
                                            gravarHistorico(ctx, registrarPreparacao(registroId, System.currentTimeMillis(), mat, formato))
                                        }
                                        Preparado(registroId, arquivos, mimeDoFormato(formato))
                                    }
                                    resultado.onSuccess {
                                        if (escolha == escolhaCapturada) {
                                            pronto = it
                                            erro = null
                                        }
                                        versaoDoHistorico++
                                    }.onFailure { falha ->
                                        if (falha is CancellationException) throw falha
                                        erro = falha.message ?: "Não foi possível preparar o arquivo."
                                    }
                                } finally {
                                    preparandoFormato = null
                                    guardaPreparar.liberar()
                                }
                            }
                            if (!job.isActive && job.isCancelled) {
                                preparandoFormato = null
                                guardaPreparar.liberar()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        enabled = !preparando,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (preparando) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = LocalContentColor.current
                                )
                                Text("Preparando ${(preparandoFormato ?: escolha.formato).rotulo}...")
                            }
                        } else {
                            Text("Preparar ${escolha.formato.rotulo}")
                        }
                    }
                } else {
                    Text(
                        "Pronto: " + atual.arquivos.joinToString(", ") { it.name },
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Botao("Abrir folha do Android") {
                        depoisDeConferir {
                            runCatching { abrirFolhaArquivos(ctx, atual.arquivos, atual.mime) }
                                .onSuccess {
                                    scope.launch {
                                        runCatching { withContext(emSegundoPlano) { atualizarPreparacao(ctx, atual.registroId, ::aoAbrirFolha) } }
                                            .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                                    }
                                }
                                .onFailure { erro = it.message ?: "Não foi possível abrir a folha." }
                        }
                    }
                }
            }
        }

        erro?.let {
            Text(
                "Bloqueado: $it",
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                color = MaterialTheme.colorScheme.error
            )
        }

        if (historico.isNotEmpty()) {
            Secao("Histórico de preparações") {
                val data = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR"))
                historico.forEach { r ->
                    Column {
                        Text(
                            "${data.format(Date(r.data))} · ${r.formato.rotulo} · v${r.versao} · ${r.versaoMaterial?.rotulo ?: "Explicador"} · ${rotuloDoEstado(r.estado)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(r.cenarios.joinToString { it.nome }, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(
                                onClick = { comparacao = r.id to runCatching { compararComAtual(r, f) }.getOrElse { listOf(it.message ?: "Não foi possível comparar.") } },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Comparar com atual")
                            }
                            if (r.versaoMaterial != null) {
                                TextButton(
                                    onClick = {
                                        runCatching { reproduzirPreparacao(r, f) }
                                            .onSuccess { comparacao = r.id to listOf("Reproduzido com as premissas originais: ${it.cenarios.size} cenário(s). Revise antes de enviar.") }
                                            .onFailure { comparacao = r.id to listOf(it.message ?: "Não foi possível reproduzir.") }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Reproduzir") }
                            }
                            if (r.estado == EstadoPreparacao.PREPARADO || r.estado == EstadoPreparacao.FOLHA_ABERTA) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching { withContext(emSegundoPlano) { atualizarPreparacao(ctx, r.id) { mudarEstado(it, EstadoPreparacao.CANCELADO) } } }
                                                .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Cancelar") }
                            }
                            if (r.estado == EstadoPreparacao.FOLHA_ABERTA) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching { withContext(emSegundoPlano) { atualizarPreparacao(ctx, r.id) { mudarEstado(it, EstadoPreparacao.ENTREGA_DECLARADA) } } }
                                                .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) { Text("Declarar entrega") }
                            }
                        }
                        comparacao?.takeIf { it.first == r.id }?.let { (_, linhas) ->
                            if (linhas.isEmpty()) Text("Sem diferenças em relação ao aprovado atual.", style = MaterialTheme.typography.bodySmall)
                            linhas.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}
