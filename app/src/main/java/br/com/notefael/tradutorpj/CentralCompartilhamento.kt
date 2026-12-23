package br.com.notefael.tradutorpj

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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

/**
 * M49.3 · Registro local. `registrarPreparacao` só aceita formatos com `disponivel`; PNG, Cards, PPTX,
 * XLSX e MP4 ainda constam como indisponíveis em Preparacao.kt, então o formato real entra depois.
 */
fun registroDaPreparacao(
    id: String,
    agora: Long,
    material: MaterialPreparado,
    formato: FormatoCentral,
    opcoes: Map<String, String> = emptyMap()
): RegistroPreparacao = registrarPreparacao(id, agora, material, FormatoCentral.HTML, opcoes).copy(formato = formato)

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
        Text(titulo, style = MaterialTheme.typography.titleMedium)
        conteudo()
    }
}

/**
 * Central do cliente. PDF, HTML do explicador e MP4 vêm por callback; HTML do material, PNG, Cards,
 * PPTX, XLSX e Mensagem são preparados aqui. [formatoAtual] é o formato padrão das preferências.
 */
@Composable
fun CentralCompartilhamento(
    ctx: Context,
    f: Ficha,
    formatoAtual: String,
    aoPdf: (Int?) -> Unit,
    aoHtmlExplicador: (Int?) -> Unit,
    painelMp4: @Composable (Int?, (String) -> Unit) -> Unit,
    prepararArquivos: suspend (Context, Ficha, FormatoCentral, List<String>, MaterialPreparado) -> List<File> = ::gerarArquivosCentral,
    gravarHistorico: (Context, RegistroPreparacao) -> Unit = ::acrescentarPreparacao
) {
    val scope = rememberCoroutineScope()
    val listaDeCenarios = remember(f.id, f.versao, f.dados) { runCatching { cenariosDePreparacao(f) } }
    val cenarios = listaDeCenarios.getOrDefault(emptyList())
    val pacote = remember(f.id, f.dados) { cenariosDeExportacao(f.produto, f.dados) }
    var pacoteAtual by remember(f.id) {
        mutableStateOf(pacote.getOrNull(runCatching { JSONObject(f.dadosDoLeitor()).optInt("selecionado", 0) }.getOrDefault(0)) ?: "")
    }
    val indicePacote = pacote.indexOf(pacoteAtual).takeIf { it >= 0 }
    var escolha by remember(f.id) { mutableStateOf(EscolhaCentral(formato = formatoInicial(formatoAtual))) }
    var erro by remember(f.id) { mutableStateOf<String?>(null) }
    var pronto by remember(f.id) { mutableStateOf<Preparado?>(null) }
    var preparandoFormato by remember(f.id) { mutableStateOf<FormatoCentral?>(null) }
    val preparando = preparandoFormato != null
    val guardaPreparar = remember(f.id) { GuardaReentrada() }
    var personalizado by remember(f.id) { mutableStateOf("") }
    var textoMensagem by remember(f.id) { mutableStateOf("") }
    var comparacao by remember(f.id) { mutableStateOf<Pair<String, List<String>>?>(null) }
    var versaoDoHistorico by remember(f.id) { mutableIntStateOf(0) }
    val historico by produceState(emptyList<RegistroPreparacao>(), f.id, versaoDoHistorico) {
        value = withContext(Dispatchers.IO) {
            runCatching { lerPreparacoesOuFalhar(ctx).filter { it.fichaId == f.id }.sortedByDescending { it.data } }.getOrDefault(emptyList())
        }
    }

    fun mudou(nova: EscolhaCentral) {
        escolha = nova
        pronto = null
        erro = null
    }

    val material = remember(f, escolha, cenarios) { runCatching { materialDaEscolha(f, cenarios, escolha) } }
    val mensagemGerada = remember(material, escolha.tom, personalizado) {
        material.mapCatching { textoDaMensagem(it, escolha.tom, personalizado) }
    }
    LaunchedEffect(mensagemGerada) { textoMensagem = mensagemGerada.getOrDefault("") }

    fun historicoFalhou(e: Throwable) {
        erro = "Histórico local indisponível: ${e.message ?: "ilegível"}. Nada foi sobrescrito."
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Central de compartilhamento", style = MaterialTheme.typography.headlineSmall)
        Text("Só o aprovado é enviado. A folha do Android abre apenas quando você toca; não há confirmação de recebimento.", style = MaterialTheme.typography.bodyMedium)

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
            if (pacote.isNotEmpty() && escolha.formato in setOf(FormatoCentral.PDF, FormatoCentral.MP4)) {
                Text("Cenário do pacote para PDF, HTML do explicador e MP4", style = MaterialTheme.typography.labelLarge)
                Opcoes(pacote, { it }, { it == pacoteAtual }) { pacoteAtual = it }
            }
        }

        when (escolha.formato) {
            FormatoCentral.PDF -> {
                Botao("Compartilhar PDF") { aoPdf(indicePacote) }
                Botao("Compartilhar HTML do explicador") { aoHtmlExplicador(indicePacote) }
            }
            FormatoCentral.MP4 -> painelMp4(indicePacote) { rotulo ->
                mudou(escolha.copy(formato = formatoInicial(rotulo)))
            }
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
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text("Texto que será compartilhado") },
                    minLines = 6
                )
                Botao("Abrir folha com a mensagem") {
                    runCatching {
                        val mat = material.getOrThrow()
                        val impedimentos = impedimentosDaCentral(f, escolha, mat)
                        require(impedimentos.isEmpty()) { impedimentos.joinToString(" ") }
                        val pedido = pedidoDaMensagem(mat, textoMensagem, gestoExplicito = true)
                        abrirFolhaTexto(ctx, pedido)
                        val registro = aoAbrirFolha(
                            registroDaPreparacao(UUID.randomUUID().toString(), System.currentTimeMillis(), mat, FormatoCentral.MENSAGEM, mapOf("tom" to escolha.tom.name))
                        )
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { acrescentarPreparacao(ctx, registro) } }
                                .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                        }
                    }.onFailure { erro = it.message ?: "Não foi possível abrir a mensagem." }
                }
            }
            else -> Secao("4. Arquivo") {
                if (escolha.formato == FormatoCentral.PNG || escolha.formato == FormatoCentral.CARDS) {
                    val primeiro = cenarios.firstOrNull { it.id in escolha.ids }?.id?.let(::indiceDoPacote)
                    PreviaDeImagens(f, primeiro, unica = escolha.formato == FormatoCentral.PNG)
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
                                        val mat = material.getOrThrow()
                                        val impedimentos = impedimentosDaCentral(f, escolhaCapturada, mat)
                                        require(impedimentos.isEmpty()) { impedimentos.joinToString(" ") }
                                        val arquivos = prepararArquivos(ctx, f, formato, ids, mat)
                                        withContext(Dispatchers.IO) {
                                            gravarHistorico(ctx, registroDaPreparacao(registroId, System.currentTimeMillis(), mat, formato))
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
                    Text("Pronto: " + atual.arquivos.joinToString(", ") { it.name }, style = MaterialTheme.typography.bodyMedium)
                    Botao("Abrir folha do Android") {
                        runCatching { abrirFolhaArquivos(ctx, atual.arquivos, atual.mime) }
                            .onSuccess {
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { atualizarPreparacao(ctx, atual.registroId, ::aoAbrirFolha) } }
                                        .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                                }
                            }
                            .onFailure { erro = it.message ?: "Não foi possível abrir a folha." }
                    }
                }
            }
        }

        erro?.let { Text("Bloqueado: $it", color = MaterialTheme.colorScheme.error) }

        if (historico.isNotEmpty()) {
            Secao("Histórico de preparações") {
                val data = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR"))
                historico.forEach { r ->
                    Column {
                        Text(
                            "${data.format(Date(r.data))} · ${r.formato.rotulo} · v${r.versao} · ${r.versaoMaterial.rotulo} · ${rotuloDoEstado(r.estado)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(r.cenarios.joinToString { it.nome }, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton({ comparacao = r.id to runCatching { compararComAtual(r, f) }.getOrElse { listOf(it.message ?: "Não foi possível comparar.") } }) {
                                Text("Comparar com atual")
                            }
                            TextButton({
                                runCatching { reproduzirPreparacao(r, f) }
                                    .onSuccess { comparacao = r.id to listOf("Reproduzido com as premissas originais: ${it.cenarios.size} cenário(s). Revise antes de enviar.") }
                                    .onFailure { comparacao = r.id to listOf(it.message ?: "Não foi possível reproduzir.") }
                            }) { Text("Reproduzir") }
                            if (r.estado == EstadoPreparacao.PREPARADO || r.estado == EstadoPreparacao.FOLHA_ABERTA) {
                                TextButton({
                                    scope.launch {
                                        runCatching { withContext(Dispatchers.IO) { atualizarPreparacao(ctx, r.id) { mudarEstado(it, EstadoPreparacao.CANCELADO) } } }
                                            .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                                    }
                                }) { Text("Cancelar") }
                            }
                            if (r.estado == EstadoPreparacao.FOLHA_ABERTA) {
                                TextButton({
                                    scope.launch {
                                        runCatching { withContext(Dispatchers.IO) { atualizarPreparacao(ctx, r.id) { mudarEstado(it, EstadoPreparacao.ENTREGA_DECLARADA) } } }
                                            .onSuccess { versaoDoHistorico++ }.onFailure { historicoFalhou(it) }
                                    }
                                }) { Text("Declarar entrega") }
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
