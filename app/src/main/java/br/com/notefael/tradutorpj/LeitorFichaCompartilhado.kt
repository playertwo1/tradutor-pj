package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class AcoesHistoricoRevisoes(
    val aoEscolher: (String) -> Unit,
    val aoReabrir: (String) -> Unit,
    val aoRestaurar: (String) -> Unit
)

fun criarAcoesHistoricoRevisoes(
    f: Ficha,
    revisoes: RepositorioRevisoes,
    scope: CoroutineScope,
    lerEscolhas: () -> List<String>,
    definirEscolhas: (List<String>) -> Unit,
    definirDiferencas: (List<ValorAlterado>?) -> Unit,
    aoAbrirRevisao: (String, String) -> Unit,
    aoRestaurarRevisao: (Ficha, String) -> Unit,
    dispatcherIo: CoroutineDispatcher = Dispatchers.IO
): AcoesHistoricoRevisoes = AcoesHistoricoRevisoes(
    aoEscolher = { id ->
        val proxima = alternarEscolhaHistorico(lerEscolhas(), id)
        definirEscolhas(proxima)
        definirDiferencas(null)
        if (proxima.size == 2) {
            scope.launch {
                val diff = runCatching {
                    withContext(dispatcherIo) {
                        val h = Historico(revisoes, f.grupo)
                        val a = h.reabrir(proxima[0])
                        val b = h.reabrir(proxima[1])
                        val par = if (a.numero <= b.numero) a to b else b to a
                        valoresAlterados(h.comparar(par.first, par.second))
                    }
                }.getOrElse { emptyList() }
                if (lerEscolhas() == proxima) definirDiferencas(diff)
            }
        }
    },
    aoReabrir = { id ->
        aoAbrirRevisao(id, telaDeAcesso(OrigemAcesso.HISTORICO, f.aprovada, "Apresentar"))
    },
    aoRestaurar = { id ->
        aoRestaurarRevisao(f, id)
    }
)

fun transitarComCaptura(
    f: Ficha,
    destino: String,
    web: WebViewIsolada?,
    aoNavegar: (String) -> Unit,
    aoSalvarRascunho: (Ficha) -> Unit,
    aoAvisar: (String) -> Unit,
    aoTratarAoVivo: ((String) -> Boolean)? = null
) {
    if (!podeExportarOuApresentar(f.aprovada, destino)) {
        aoNavegar("Revisar")
        return
    }
    f.verificar()
    val leitor = web ?: run {
        aoAvisar("Aguarde o carregamento do explicador.")
        return
    }
    leitor.capturar { raw ->
        runCatching {
            val dados = JSONArray("[${raw ?: throw IllegalStateException()}]").getString(0)
            validar(JSONObject(dados))
            if (aoTratarAoVivo?.invoke(dados) == true) {
                return@capturar
            }
            if (webViewJsonEquivalente(dados, f.dadosDoLeitor())) {
                aoNavegar(destino)
            } else {
                val copia = rascunhoDaAlteracao(f, dados, System.currentTimeMillis(), UUID.randomUUID().toString())
                if (copia != null) {
                    aoSalvarRascunho(copia)
                }
                aoNavegar("Revisar")
            }
        }.onFailure { aoAvisar("Aguarde o carregamento do explicador.") }
    }
}

@Composable
fun LeitorFichaWebView(
    f: Ficha,
    bib: Biblioteca,
    escuro: Boolean,
    falhaLeitor: String,
    definirFalhaLeitor: (String) -> Unit,
    reabertura: Int,
    aoIncrementarReabertura: () -> Unit,
    webAtual: () -> WebViewIsolada?,
    definirWeb: (WebViewIsolada?) -> Unit,
    lerDadosEstaveis: () -> String,
    atualizarDadosEstaveis: (String) -> Unit,
    fichaAtual: () -> Ficha?,
    deixouFicha: () -> Boolean,
    atualizarFicha: (Ficha, Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    carregandoModifier: Modifier = Modifier.fillMaxSize(),
    envolverErro: @Composable (@Composable () -> Unit) -> Unit = { it() },
    aoAtualizarView: (WebViewIsolada) -> Unit = {},
    aoSnapshotAoVivo: ((WebViewIsolada, String) -> Boolean)? = null,
    aoPrepararLeitor: ((WebViewIsolada) -> Unit)? = null
) {
    val definirFalhaAtual by rememberUpdatedState(definirFalhaLeitor)
    val webAtualRef by rememberUpdatedState(webAtual)
    val definirWebAtual by rememberUpdatedState(definirWeb)
    val lerDadosEstaveisAtual by rememberUpdatedState(lerDadosEstaveis)
    val atualizarDadosEstaveisAtual by rememberUpdatedState(atualizarDadosEstaveis)
    val fichaAtualRef by rememberUpdatedState(fichaAtual)
    val deixouFichaAtual by rememberUpdatedState(deixouFicha)
    val atualizarFichaAtual by rememberUpdatedState(atualizarFicha)
    val aoSnapshotAoVivoAtual by rememberUpdatedState(aoSnapshotAoVivo)
    val aoPrepararLeitorAtual by rememberUpdatedState(aoPrepararLeitor)

    if (falhaLeitor.isNotEmpty()) {
        envolverErro {
            Text(falhaLeitor)
            Botao(if (f.aprovada) "Reabrir versão aprovada" else "Reabrir último rascunho estável") {
                definirFalhaLeitor("")
                definirWeb(null)
                aoIncrementarReabertura()
            }
        }
    } else {
        key(reabertura, escuro) {
            var htmlAberto by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(escuro) {
                val item = f
                val lido = runCatching {
                    withContext(Dispatchers.IO) {
                        bib.recuperarPendencia(item)
                        bib.reabrir(item, escuro)
                    }
                }.getOrElse {
                    definirFalhaAtual("Não foi possível abrir o explicador.")
                    return@LaunchedEffect
                }
                val atual = fichaAtualRef()
                if (atual?.id != item.id || atual.aprovada != item.aprovada) return@LaunchedEffect
                val html = documentoDeAbertura(lido)
                if (html == null) {
                    definirFalhaAtual("O arquivo aprovado não está no aparelho. Nada foi regenerado.")
                } else {
                    htmlAberto = html
                }
            }
            val html = htmlAberto
            if (html == null) {
                Box(carregandoModifier) { Text("Abrindo explicador…") }
            } else {
                AndroidView(
                    factory = { c ->
                        WebViewIsolada(c).also { leitor ->
                            definirWebAtual(leitor)
                            leitor.abrir(
                                html,
                                aoReceberSnapshot = { raw ->
                                    runCatching { JSONArray("[$raw]").getString(0).also { validar(JSONObject(it)) } }
                                        .onSuccess { dados ->
                                            if (!webViewJsonEquivalente(dados, lerDadosEstaveisAtual())) {
                                                atualizarDadosEstaveisAtual(dados)
                                                val tratadoAoVivo = aoSnapshotAoVivoAtual?.invoke(leitor, dados) == true
                                                if (!tratadoAoVivo && !deixouFichaAtual()) {
                                                    val copia = rascunhoDaAlteracao(f, dados, System.currentTimeMillis(), UUID.randomUUID().toString())
                                                    if (copia != null) {
                                                        atualizarFichaAtual(copia, true)
                                                    } else if (!f.aprovada) {
                                                        val atualizada = f.copy(dados = comVisualPreservado(f.dados, dados))
                                                        atualizarFichaAtual(atualizada, true)
                                                    }
                                                }
                                            }
                                        }
                                },
                                aoFalhar = { motivo ->
                                    val atual = fichaAtualRef() ?: f
                                    val recuperado = webViewDadosAposFalha(atual.aprovada, atual.dados, lerDadosEstaveisAtual())
                                    val seguinte = atual.copy(dados = if (atual.aprovada) recuperado else comVisualPreservado(atual.dados, recuperado))
                                    if (!deixouFichaAtual()) {
                                        atualizarFichaAtual(seguinte, !seguinte.aprovada)
                                    }
                                    definirFalhaAtual(motivo)
                                }
                            )
                            aoPrepararLeitorAtual?.invoke(leitor)
                        }
                    },
                    update = aoAtualizarView,
                    modifier = modifier.clipToBounds(),
                    onReset = null,
                    onRelease = { leitor ->
                        leitor.encerrar()
                        if (webAtualRef() === leitor) definirWebAtual(null)
                    }
                )
            }
        }
    }
}
