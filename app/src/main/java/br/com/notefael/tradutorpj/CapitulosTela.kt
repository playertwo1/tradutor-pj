package br.com.notefael.tradutorpj

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.math.BigDecimal
import org.json.JSONObject

/** Tela cheia dos capítulos sobre a apresentação. Fechar devolve a apresentação como estava. */
@Composable
internal fun CapitulosDialogo(
    f: Ficha,
    dados: String,
    escuro: Boolean,
    posicao: MutableState<String?>,
    aoMudar: (String) -> Unit,
    aoFechar: () -> Unit,
    edicoesSalvas: MutableState<String> = rememberSaveable(f.id) { mutableStateOf("{}") },
    aoCompartilhar: (() -> Unit)? = null
) {
    Dialog(onDismissRequest = aoFechar, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().keepScreenOn()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                CapitulosTela(f, dados, escuro, posicao, aoMudar, aoFechar, edicoesSalvas, aoCompartilhar)
            }
        }
    }
}

/**
 * M37–M39 · Capítulos do aprovado com os valores que estão na tela ([dados]). Editar não grava nada:
 * [posicaoLida] e [edicoesSalvasEstado] ficam com quem chama para reabrir no mesmo capítulo sem perder edições;
 * [aoMudar] recebe a exploração e quem chama a devolve em [dados], para apresentação e capítulos nunca divergirem.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.CapitulosTela(
    f: Ficha,
    dados: String,
    escuro: Boolean,
    posicaoLida: MutableState<String?>,
    aoMudar: (String) -> Unit,
    aoFechar: () -> Unit,
    edicoesSalvasEstado: MutableState<String> = rememberSaveable(f.id) { mutableStateOf("{}") },
    aoCompartilhar: (() -> Unit)? = null
) {
    val estado = remember(f.id, dados) { estadoDosCapitulos(f, dados) }
    var posicao by posicaoLida
    var painel by rememberSaveable(f.id) { mutableStateOf(PainelDosCapitulos.PAGINA) }
    var cenarioEmEdicao by rememberSaveable(f.id) { mutableStateOf("") }
    var edicoesSalvas by edicoesSalvasEstado
    val edicoes = remember(edicoesSalvas) { lerEdicoes(edicoesSalvas) }
    // Último pedido de formato ("ANTERIOR>NOVO") enquanto a lista do condensado está na tela.
    var conversao by rememberSaveable(f.id) { mutableStateOf("") }
    var recargas by remember { mutableIntStateOf(0) }
    var falha by rememberSaveable(f.id, dados, escuro) { mutableStateOf("") }
    var leitorAtual by remember { mutableStateOf<WebViewIsolada?>(null) }
    val explorando = estado != null && estado.modelo.controles.any { estado.alterado(it.id) }

    // A posição mais recente entra na página nova; sem leitor pronto, vale a última lida.
    fun mudar(novos: String) {
        fun aplicar(lida: String?) {
            // O cenário marcado volta a ser o prazo atual, que pode ter mudado; edições de prazos são resetadas.
            edicoesSalvas = "{}"
            lida?.let { posicao = JSONObject(it).put("cenario", "").toString() }
            aoMudar(novos)
        }
        val leitor = leitorAtual
        if (leitor == null) aplicar(posicao) else leitor.capturar { raw -> aplicar(posicaoDosCapitulos(raw) ?: posicao) }
    }

    // Lê a posição antes de tirar ou refazer a página, para não voltar a um capítulo antigo.
    fun comPosicaoAtual(acao: () -> Unit) {
        val leitor = leitorAtual
        if (leitor == null) {
            acao()
        } else {
            leitor.capturar { raw ->
                posicaoDosCapitulos(raw)?.let { posicao = it }
                acao()
            }
        }
    }

    fun abrirFormato(formato: FormatoNarrativa) {
        val atual = estado ?: return
        val base = posicao ?: PosicaoLeitor.padrao(atual.modelo, atual.valores.getValue("prazo").intValueExact()).paraJson()
        posicao = JSONObject(base).put("formato", formato.name.lowercase()).toString()
        recargas++
    }

    fun voltarPainel() {
        if (painel == PainelDosCapitulos.MAIS && cenarioEmEdicao.isNotEmpty()) {
            cenarioEmEdicao = ""
        } else {
            cenarioEmEdicao = ""
            painel = PainelDosCapitulos.PAGINA
        }
    }

    fun alternar(destino: PainelDosCapitulos) {
        cenarioEmEdicao = ""
        if (painel == destino) painel = PainelDosCapitulos.PAGINA else comPosicaoAtual { painel = destino }
    }

    BackHandler(enabled = painel != PainelDosCapitulos.PAGINA) { voltarPainel() }

    // Com fonte grande os botões descem de linha em vez de sumirem.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            if (explorando) "Cenário: exploração" else "Cenário: valores aprovados",
            Modifier.weight(1f).widthIn(min = 112.dp).align(Alignment.CenterVertically),
            color = if (explorando) corDeRascunho(escuro) else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (estado != null) {
            TextButton({ alternar(PainelDosCapitulos.VALORES) }, Modifier.heightIn(min = 48.dp)) { Text(if (painel == PainelDosCapitulos.VALORES) "Voltar" else "Mudar valores") }
            TextButton(
                { if (painel == PainelDosCapitulos.MAIS) voltarPainel() else alternar(PainelDosCapitulos.MAIS) },
                Modifier.heightIn(min = 48.dp)
            ) { Text(if (painel == PainelDosCapitulos.MAIS) "Voltar" else "Mais") }
            if (aoCompartilhar != null) {
                TextButton({ comPosicaoAtual(aoCompartilhar) }, Modifier.heightIn(min = 48.dp)) { Text("Compartilhar") }
            }
        }
        TextButton({ comPosicaoAtual(aoFechar) }, Modifier.heightIn(min = 48.dp)) { Text("Fechar") }
    }
    if (estado == null) {
        AvisoDeStatus("Não consegui montar os capítulos com estes valores. A apresentação continua disponível.", erro = true, modifier = Modifier.padding(18.dp))
        return
    }
    if (painel == PainelDosCapitulos.VALORES) {
        ValoresDosCapitulos(
            chave = "${f.id}:valores:$dados",
            titulo = "Mudar valores",
            estado = estado,
            explicacao = "O aprovado não muda. Os novos valores valem para todos os capítulos e para a apresentação." +
                if (edicoes.isEmpty()) "" else " Os prazos comparados que você mudou serão desfeitos.",
            aoAplicar = {
                painel = PainelDosCapitulos.PAGINA
                mudar(exploracaoDosCapitulos(f, it))
            },
            rotuloDesfazer = "Voltar aos valores aprovados".takeIf { explorando },
            aoDesfazer = {
                painel = PainelDosCapitulos.PAGINA
                mudar(restaurarValores(f.dadosDoLeitor()))
            },
            modifier = Modifier.weight(1f)
        )
        return
    }
    if (painel == PainelDosCapitulos.MAIS) {
        val cenarios = cenariosDaComparacao(estado, edicoes)
        val escolhido = cenarios.cenarios.firstOrNull { it.id == cenarioEmEdicao }
        if (escolhido == null) {
            MaisOpcoes(
                cenarios,
                aoPedir = { pedido ->
                    val salvo = posicao
                    val anterior = PosicaoLeitor.reabrir(salvo, estado.modelo).formato.uppercase()
                    when (val r = pedirConversao(narrativaDosCapitulos(f, estado, FormatoNarrativa.valueOf(anterior)), pedido)) {
                        is PedidoNarrativa.Negada -> r.motivo
                        is PedidoNarrativa.Convertida -> {
                            val novo = r.conversao.derivada.formato
                            conversao = "$anterior>${novo.name}"
                            abrirFormato(novo)
                            painel = PainelDosCapitulos.PAGINA
                            null
                        }
                    }
                },
                aoEscolher = { cenarioEmEdicao = it },
                modifier = Modifier.weight(1f)
            )
        } else {
            val original = cenariosDaComparacao(estado).cenario(escolhido.id).estado
            fun concluir(mudados: Map<String, String>) {
                edicoesSalvas = gravarEdicoes(if (mudados.isEmpty()) edicoes - escolhido.id else edicoes + (escolhido.id to mudados))
                posicao?.let { posicao = JSONObject(it).put("cenario", escolhido.id).toString() }
                cenarioEmEdicao = ""
                painel = PainelDosCapitulos.PAGINA
            }
            val prazoEscolhido = escolhido.estado.leitura.valores.getValue("prazo").texto
            ValoresDosCapitulos(
                chave = "${f.id}:cenario:${escolhido.id}:$dados:$edicoesSalvas",
                titulo = "Mudar $prazoEscolhido",
                estado = escolhido.estado,
                explicacao = "Mudando só o cenário de $prazoEscolhido da comparação. " +
                    "Os outros prazos, a apresentação e o aprovado não mudam.",
                aoAplicar = { novo ->
                    concluir(
                        novo.modelo.controles
                            .filter { novo.valores.getValue(it.id).compareTo(original.valores.getValue(it.id)) != 0 }
                            .associate { it.id to textoEditavel(novo.valores.getValue(it.id)) }
                    )
                },
                rotuloDesfazer = "Desfazer mudanças deste prazo".takeIf { escolhido.editado },
                aoDesfazer = { concluir(emptyMap()) },
                modifier = Modifier.weight(1f)
            )
        }
        return
    }
    if (conversao.isNotEmpty()) {
        val (anterior, novo) = conversao.split('>').map { FormatoNarrativa.valueOf(it) }
        CondensadoDialogo(
            converterNarrativa(narrativaDosCapitulos(f, estado, anterior), novo),
            aoVoltar = {
                conversao = ""
                comPosicaoAtual { abrirFormato(anterior) }
            },
            aoFechar = { conversao = "" }
        )
    }
    if (falha.isNotEmpty()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AvisoDeStatus(falha, erro = true)
            Botao("Abrir de novo") { falha = "" }
        }
        return
    }
    val html = remember(f.id, dados, escuro, recargas, edicoesSalvas) { runCatching { htmlDosCapitulos(f, estado, posicao, escuro, edicoes) }.getOrNull() }
    if (html == null) {
        AvisoDeStatus("Não consegui montar os capítulos com estes valores. A apresentação continua disponível.", erro = true, modifier = Modifier.padding(18.dp))
        return
    }
    key(html) {
        AndroidView(factory = { c ->
            WebViewIsolada(c).also { leitor ->
                leitorAtual = leitor
                leitor.abrir(html, aoReceberSnapshot = { raw -> posicaoDosCapitulos(raw)?.let { posicao = it } }, aoFalhar = { falha = it })
            }
        }, modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(), onReset = null, onRelease = { leitor ->
            if (leitorAtual === leitor) leitorAtual = null
            leitor.encerrar()
        })
    }
}

private enum class PainelDosCapitulos { PAGINA, VALORES, MAIS }

internal fun lerEdicoes(json: String): EdicoesDeCenario = runCatching {
    JSONObject(json).let { o ->
        o.keys().asSequence().associateWith { id -> o.getJSONObject(id).let { c -> c.keys().asSequence().associateWith(c::getString) } }
    }
}.getOrDefault(emptyMap())

internal fun gravarEdicoes(edicoes: EdicoesDeCenario) = JSONObject(edicoes.mapValues { JSONObject(it.value) }).toString()

private fun textoEditavel(valor: BigDecimal) = valor.stripTrailingZeros().toPlainString().replace('.', ',')

/** M38.3 e M39.4 · Pedido de outro formato e escolha do prazo comparado a mudar. [aoPedir] devolve o motivo da recusa. */
@Composable
private fun MaisOpcoes(cenarios: Comparador, aoPedir: (String) -> String?, aoEscolher: (String) -> Unit, modifier: Modifier) {
    var pedido by rememberSaveable { mutableStateOf("") }
    var recusa by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TituloSecao("Outro formato")
        Campo("Peça outro formato", pedido, erro = recusa, apoio = "Ex.: transforme em resumo".takeIf { recusa == null }) {
            pedido = it
            recusa = null
        }
        Botao("Abrir neste formato") { recusa = aoPedir(pedido) }
        HorizontalDivider()
        TituloSecao("Mudar só um prazo da comparação")
        cenarios.cenarios.forEach { c ->
            val prazo = c.estado.leitura.valores.getValue("prazo").texto
            BotaoSecundario("Mudar $prazo${if (c.editado) " (editado)" else ""}") { aoEscolher(c.id) }
        }
    }
}

@Composable
private fun CondensadoDialogo(c: ConversaoNarrativa, aoVoltar: () -> Unit, aoFechar: () -> Unit) {
    val mudou = c.original.formato != c.derivada.formato
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text("Formato: ${c.derivada.formato.rotulo}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (c.condensado.isEmpty()) "Nada foi condensado." else "O que foi condensado:")
                c.condensado.forEach { Text(it) }
                Text("Custos, riscos, limitações, fontes e aviso continuam na página.")
            }
        },
        confirmButton = { TextButton(aoFechar, Modifier.heightIn(min = 48.dp)) { Text("Ver a página") } },
        dismissButton = {
            if (mudou) TextButton(aoVoltar, Modifier.heightIn(min = 48.dp)) { Text("Voltar para ${c.original.formato.rotulo}") }
        }
    )
}

private val mapaDeTextoSaver = mapSaver<SnapshotStateMap<String, String>>(
    save = { it.toMap() },
    restore = { salvo ->
        mutableStateMapOf<String, String>().apply {
            salvo.forEach { (k, v) -> if (v is String) put(k, v) }
        }
    }
)

/** Formulário dos controles de [estado]. Valor fora do limite fica no campo, com o motivo, e nada é aplicado. */
@Composable
private fun ValoresDosCapitulos(
    chave: String,
    titulo: String,
    estado: EstadoCapitulos,
    explicacao: String,
    aoAplicar: (EstadoCapitulos) -> Unit,
    rotuloDesfazer: String?,
    aoDesfazer: () -> Unit,
    modifier: Modifier
) {
    val campos = remember(estado) { Comparador(listOf(CenarioSimulado("atual", "Atual", estado))).simulador("atual") }
    val textos = rememberSaveable(chave, saver = mapaDeTextoSaver) {
        mutableStateMapOf<String, String>().apply { campos.forEach { put(it.id, textoEditavel(it.valor)) } }
    }
    val erros = rememberSaveable(chave, saver = mapaDeTextoSaver) { mutableStateMapOf() }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TituloSecao(titulo)
        Text(explicacao)
        campos.forEach { c ->
            val valorAtual = textos[c.id] ?: textoEditavel(c.valor)
            Campo("${c.rotulo} (${c.unidade.simbolo})", valorAtual, erro = erros[c.id], apoio = c.limites.takeIf { erros[c.id] == null }) {
                textos[c.id] = it
                erros.remove(c.id)
            }
        }
        Botao("Aplicar") {
            erros.clear()
            val novo = campos.fold(estado) { e, c ->
                val digitado = textos[c.id] ?: textoEditavel(c.valor)
                if (digitado == textoEditavel(c.valor)) return@fold e
                when (val r = e.definirTexto(c.id, digitado)) {
                    is Edicao.Aplicada -> r.estado
                    is Edicao.Negada -> {
                        erros[c.id] = r.motivo
                        e
                    }
                }
            }
            if (erros.isEmpty()) aoAplicar(novo)
        }
        rotuloDesfazer?.let { BotaoTerciario(it, acao = aoDesfazer) }
    }
}
