package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject

/** Tela cheia dos capítulos sobre a apresentação. Fechar devolve a apresentação como estava. */
@Composable
internal fun CapitulosDialogo(f: Ficha, dados: String, escuro: Boolean, posicao: MutableState<String?>, aoMudar: (String) -> Unit, aoFechar: () -> Unit) {
    Dialog(onDismissRequest = aoFechar, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) { CapitulosTela(f, dados, escuro, posicao, aoMudar, aoFechar) }
        }
    }
}

/**
 * M37–M39 · Capítulos do aprovado com os valores que estão na tela ([dados]). Editar não grava nada:
 * [posicaoLida] fica com quem chama para reabrir no mesmo capítulo;
 * [aoMudar] recebe a exploração e quem chama a devolve em [dados], para apresentação e capítulos nunca divergirem.
 */
@Composable
internal fun ColumnScope.CapitulosTela(f: Ficha, dados: String, escuro: Boolean, posicaoLida: MutableState<String?>, aoMudar: (String) -> Unit, aoFechar: () -> Unit) {
    val estado = remember(f.id, dados) { estadoDosCapitulos(f, dados) }
    var posicao by posicaoLida
    var editando by rememberSaveable(f.id) { mutableStateOf(false) }
    var falha by remember(f.id, dados, escuro) { mutableStateOf("") }
    var leitorAtual by remember { mutableStateOf<WebViewIsolada?>(null) }
    val explorando = estado != null && estado.modelo.controles.any { estado.alterado(it.id) }

    // A posição mais recente entra na página nova; sem leitor pronto, vale a última lida.
    fun mudar(novos: String) {
        val leitor = leitorAtual
        if (leitor == null) {
            aoMudar(novos)
        } else {
            leitor.capturar { raw ->
                // O cenário marcado volta a ser o prazo atual, que pode ter mudado.
                posicaoDosCapitulos(raw)?.let { posicao = JSONObject(it).put("cenario", "").toString() }
                aoMudar(novos)
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (explorando) "Cenário: exploração" else "Cenário: valores aprovados",
            Modifier.weight(1f),
            color = if (explorando) corDeRascunho(escuro) else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (estado != null) TextButton({ editando = !editando }, Modifier.heightIn(min = 48.dp)) { Text(if (editando) "Ver capítulos" else "Mudar valores") }
        TextButton(aoFechar, Modifier.heightIn(min = 48.dp)) { Text("Fechar") }
    }
    if (estado == null) {
        Text("Não consegui montar os capítulos com estes valores. A apresentação continua disponível.", Modifier.padding(18.dp))
        return
    }
    if (editando) {
        ValoresDosCapitulos(estado, explorando, aoAplicar = {
            editando = false
            mudar(exploracaoDosCapitulos(f, it))
        }, aoRestaurar = {
            editando = false
            mudar(restaurarValores(f.dadosDoLeitor()))
        }, modifier = Modifier.weight(1f))
        return
    }
    if (falha.isNotEmpty()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(falha)
            Botao("Abrir de novo") { falha = "" }
        }
        return
    }
    val html = remember(f.id, dados, escuro) { runCatching { htmlDosCapitulos(f, estado, posicao, escuro) }.getOrNull() }
    if (html == null) {
        Text("Não consegui montar os capítulos com estes valores. A apresentação continua disponível.", Modifier.padding(18.dp))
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

private fun textoEditavel(c: CampoNumerico) = c.valor.stripTrailingZeros().toPlainString().replace('.', ',')

@Composable
private fun ValoresDosCapitulos(estado: EstadoCapitulos, explorando: Boolean, aoAplicar: (EstadoCapitulos) -> Unit, aoRestaurar: () -> Unit, modifier: Modifier) {
    val campos = remember(estado) { Comparador(listOf(CenarioSimulado("atual", "Atual", estado))).simulador("atual") }
    val textos = remember(estado) { mutableStateMapOf<String, String>().apply { campos.forEach { put(it.id, textoEditavel(it)) } } }
    val erros = remember(estado) { mutableStateMapOf<String, String>() }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("O aprovado não muda. Os novos valores valem para todos os capítulos e para a apresentação.")
        campos.forEach { c ->
            Campo("${c.rotulo} (${c.unidade.simbolo})", textos.getValue(c.id), erro = erros[c.id], apoio = c.limites.takeIf { erros[c.id] == null }) {
                textos[c.id] = it
                erros.remove(c.id)
            }
        }
        Botao("Aplicar") {
            erros.clear()
            val novo = campos.fold(estado) { e, c ->
                if (textos.getValue(c.id) == textoEditavel(c)) return@fold e
                when (val r = e.definirTexto(c.id, textos.getValue(c.id))) {
                    is Edicao.Aplicada -> r.estado
                    is Edicao.Negada -> {
                        erros[c.id] = r.motivo
                        e
                    }
                }
            }
            if (erros.isEmpty()) aoAplicar(novo)
        }
        if (explorando) BotaoTerciario("Voltar aos valores aprovados", acao = aoRestaurar)
    }
}
