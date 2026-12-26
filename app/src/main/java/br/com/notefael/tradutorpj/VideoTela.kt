package br.com.notefael.tradutorpj

import android.content.Context
import android.webkit.WebView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/*
 * M48 · Painel de exportação de vídeo MP4 na tela de compartilhamento (somente aprovado).
 * Preserva seleção de capítulos e cenário mesmo quando o codificador falha ou falta espaço.
 */

internal val capitulosVideoSaver: Saver<Set<CapituloVideo>, Any> = listSaver(
    save = { selecionados -> selecionados.map { it.name }.sorted() },
    restore = { nomes ->
        nomes.mapNotNull { nome -> runCatching { CapituloVideo.valueOf(nome) }.getOrNull() }.toSet()
    }
)

@Composable
fun PainelVideoExport(
    ctx: Context,
    ficha: Ficha,
    web: WebView?,
    cenario: Int?,
    selecionados: Set<CapituloVideo>,
    aoAlterarSelecionados: (Set<CapituloVideo>) -> Unit,
    envio: EnvioMp4? = null,
    aoTrocarFormato: (String) -> Unit
) {
    if (!ficha.aprovada) return

    val disponiveis = remember(ficha.id, ficha.dados, cenario) {
        runCatching { capitulosDisponiveis(ficha, cenario) }.getOrDefault(CapituloVideo.entries)
    }
    val scope = rememberCoroutineScope()
    var emAndamento by remember { mutableStateOf(false) }
    var cancelando by remember { mutableStateOf(false) }
    var progresso by remember { mutableStateOf<ProgressoVideo?>(null) }
    var erro by remember { mutableStateOf<String?>(null) }
    var jobAtivo by remember { mutableStateOf<Job?>(null) }
    var sinalCancelamento by remember { mutableStateOf<AtomicBoolean?>(null) }

    val previaRoteiro = remember(ficha.id, ficha.dados, cenario, selecionados) {
        runCatching { roteiroDoVideo(ficha, cenario, selecionados) }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Capítulos do vídeo",
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            disponiveis.forEach { cap ->
                val ativo = cap in selecionados
                FilterChip(
                    selected = ativo,
                    onClick = {
                        if (!emAndamento) {
                            erro = null
                            val proximo = if (ativo) selecionados - cap else selecionados + cap
                            aoAlterarSelecionados(proximo)
                        }
                    },
                    label = { Text(cap.rotulo) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        previaRoteiro.onSuccess { r ->
            val segundos = (r.duracaoTotalMs / 1000L).coerceAtLeast(1L)
            val mb = String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f MB", r.tamanhoEstimadoBytes / (1024.0 * 1024.0))
            Text(
                text = "${r.cenas.size} cenas (inclui aviso obrigatório no fim) · ~${segundos}s · ~$mb",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }.onFailure { falha ->
            Text(
                text = falha.message ?: "Selecione ao menos um capítulo válido.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (emAndamento) {
            val atual = progresso
            LinearProgressIndicator(
                progress = { atual?.fracao ?: 0f },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = when {
                    cancelando -> "Cancelando exportação..."
                    atual != null -> "${atual.percentual}% · Cena ${atual.cenaAtual} de ${atual.totalCenas}: ${atual.tituloCena}"
                    else -> "Preparando roteiro do vídeo..."
                },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(
                enabled = !cancelando,
                onClick = {
                    cancelando = true
                    sinalCancelamento?.set(true)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(if (cancelando) "Cancelando..." else "Cancelar exportação")
            }
        } else {
            erro?.let { motivo ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Não foi possível gerar o vídeo",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = motivo,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                            style = MaterialTheme.typography.bodySmall
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = { aoTrocarFormato("PDF") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Compartilhar em PDF")
                            }
                            TextButton(
                                onClick = { aoTrocarFormato("HTML") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Compartilhar em HTML")
                            }
                        }
                    }
                }
            }

            Botao("Gerar e compartilhar MP4") {
                if (selecionados.isEmpty()) {
                    erro = "Selecione ao menos um capítulo para gerar o vídeo."
                    return@Botao
                }
                erro = null
                progresso = null
                cancelando = false
                val flagCancelado = AtomicBoolean(false)
                sinalCancelamento = flagCancelado
                emAndamento = true

                fun iniciarComTela(telaCapturada: Tela) {
                    jobAtivo = scope.launch {
                        try {
                            val recusa = envio?.revalidar?.invoke()
                            val resultado = if (recusa != null) {
                                ResultadoVideo.Falha(recusa)
                            } else {
                                try {
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            val roteiro = roteiroDoVideo(ficha, cenario, selecionados, telaCapturada)
                                            val destino = File(diretorioEnvios(ctx), nomeVideo(ficha))
                                            exportarVideoLocal(
                                                roteiro = roteiro,
                                                destinoFinal = destino,
                                                cancelado = { flagCancelado.get() || !isActive },
                                                onProgresso = { p ->
                                                    if (p.percentual < 100) {
                                                        scope.launch(Dispatchers.Main) {
                                                            if (emAndamento && !flagCancelado.get()) progresso = p
                                                        }
                                                    }
                                                }
                                            )
                                        }.getOrElse { e ->
                                            if (e is CancellationException) throw e
                                            ResultadoVideo.Falha(e.message ?: "Não foi possível preparar o roteiro do vídeo.")
                                        }
                                    }
                                } catch (_: CancellationException) {
                                    ResultadoVideo.Cancelado()
                                }
                            }

                            when (resultado) {
                                is ResultadoVideo.Sucesso -> {
                                    progresso = ProgressoVideo(
                                        cenaAtual = resultado.roteiro.cenas.size,
                                        totalCenas = resultado.roteiro.cenas.size,
                                        tituloCena = resultado.roteiro.cenas.lastOrNull()?.titulo.orEmpty(),
                                        quadroAtual = resultado.roteiro.totalQuadros,
                                        totalQuadros = resultado.roteiro.totalQuadros
                                    )
                                    val mudou = envio?.revalidar?.invoke()
                                    if (mudou != null) {
                                        erro = mudou
                                    } else {
                                        runCatching { abrirFolhaCompartilhamento(ctx, resultado.arquivo, MIME_VIDEO_MP4) }
                                            .onSuccess { envio?.folhaAberta?.invoke() }
                                            .onFailure { erro = "Vídeo pronto, mas não foi possível abrir o compartilhamento." }
                                    }
                                }
                                is ResultadoVideo.Cancelado -> {
                                    erro = resultado.motivo
                                }
                                is ResultadoVideo.Falha -> {
                                    erro = resultado.motivo
                                }
                            }
                        } finally {
                            emAndamento = false
                            cancelando = false
                            progresso = null
                            jobAtivo = null
                            sinalCancelamento = null
                        }
                    }
                }

                if (web == null) {
                    if (flagCancelado.get()) {
                        emAndamento = false
                        cancelando = false
                        progresso = null
                        sinalCancelamento = null
                        erro = "Exportação de vídeo cancelada."
                    } else {
                        iniciarComTela(Tela())
                    }
                } else {
                    web.evaluateJavascript(
                        """(()=>{
                          const t=id=>el(id).textContent;
                          const campos=Array.from(document.querySelectorAll('#campos span'),x=>x.textContent).join('\n');
                          return JSON.stringify([JSON.stringify(d),t('rotulo'),t('resultado'),t('extra'),t('memoria'),campos])
                        })()"""
                    ) { raw ->
                        if (flagCancelado.get()) {
                            emAndamento = false
                            cancelando = false
                            progresso = null
                            sinalCancelamento = null
                            erro = "Exportação de vídeo cancelada."
                            return@evaluateJavascript
                        }
                        val tela = runCatching {
                            val dados = JSONArray(JSONArray("[$raw]").getString(0))
                            require(webViewJsonEquivalente(dados.getString(0), ficha.dadosDoLeitor())) {
                                "Aprove as alterações antes de enviar."
                            }
                            Tela(
                                dados.getString(1),
                                dados.getString(2),
                                dados.getString(3),
                                dados.getString(4),
                                dados.getString(5)
                            )
                        }.getOrElse { e ->
                            emAndamento = false
                            cancelando = false
                            progresso = null
                            sinalCancelamento = null
                            erro = (e as? IllegalArgumentException)?.message ?: "Aguarde o carregamento do explicador."
                            return@evaluateJavascript
                        }
                        iniciarComTela(tela)
                    }
                }
            }
        }
    }
}
