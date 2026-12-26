package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * M52 · Modelos e reuso limpo. Sugestões justificadas (M52.1), três caminhos (M52.2) e pendências de revalidação (M52.3).
 * A tela só decide o que mostrar: a cópia é feita por [criarCopia] e sempre volta como rascunho independente.
 * Nada é consultado nem gerado aqui; reusa [Campo], [Escolha], [Botao], [BotaoSecundario] e [BotaoTerciario] de MainActivity.kt.
 */
@Composable
fun ModelosTela(
    fichas: List<Ficha>,
    corRascunho: Color,
    carregarMemoriaLigada: suspend () -> Boolean,
    criarCopia: suspend (EscolhaReuso, Ficha, String) -> ResultadoReuso,
    aoCriarDoZero: () -> Unit,
    aoCriarRascunho: (Ficha) -> Unit,
    aoAbrirRascunho: (Ficha) -> Unit
) {
    var aberto by rememberSaveable { mutableStateOf(false) }
    var memoria by remember { mutableStateOf<Boolean?>(null) }
    var produto by rememberSaveable { mutableStateOf("") }
    var campos by rememberSaveable { mutableStateOf("") }
    var cliente by rememberSaveable { mutableStateOf("") }
    var resumoTitulo by rememberSaveable { mutableStateOf<String?>(null) }
    var resumoLinhas by rememberSaveable { mutableStateOf(ArrayList<String>()) }
    var resumoRecusado by rememberSaveable { mutableStateOf(false) }
    var resumoRascunhoId by rememberSaveable { mutableStateOf<String?>(null) }
    var rascunhoEmMemoria by remember { mutableStateOf<Ficha?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun definirResumo(novo: ResumoReuso?) {
        resumoTitulo = novo?.titulo
        resumoLinhas = if (novo == null) ArrayList() else ArrayList(novo.linhas)
        resumoRecusado = novo?.recusado ?: false
        resumoRascunhoId = novo?.rascunho?.id
        rascunhoEmMemoria = novo?.rascunho
    }

    val resumo = resumoTitulo?.let { titulo ->
        val rascunhoResolvido = resumoRascunhoId?.let { id ->
            fichas.firstOrNull { it.id == id } ?: rascunhoEmMemoria?.takeIf { it.id == id }
        }
        ResumoReuso(titulo, resumoLinhas, rascunhoResolvido, resumoRecusado)
    }

    // Falha ao ler a preferência conta como memória desligada: na dúvida, nada de outro atendimento.
    LaunchedEffect(aberto) {
        if (aberto) {
            memoria = try {
                carregarMemoriaLigada()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TituloSecao("Modelos")
            if (!aberto) {
                Text(
                    "Reaproveite a estrutura de um explicador aprovado sem levar valores, cliente nem notas. A cópia nasce rascunho.",
                    style = MaterialTheme.typography.bodySmall
                )
                BotaoSecundario("Ver modelos") { aberto = true }
                return@Column
            }
            val produtos = remember(fichas) { produtosComEstrutura(fichas) }
            val lerMemoria = memoria
            if (lerMemoria == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Conferindo a memória...", style = MaterialTheme.typography.bodySmall)
            } else if (produtos.isEmpty()) {
                Text("Ainda não há explicador aprovado para servir de base.", style = MaterialTheme.typography.bodySmall)
            } else {
                Escolha(produtos, produto) {
                    produto = it
                    definirResumo(null)
                }
                Campo("Campos que o novo precisa (opcional, separe por vírgula)", campos) {
                    campos = it
                    definirResumo(null)
                }
                Campo("Cliente do novo explicador (opcional)", cliente) {
                    cliente = it
                    definirResumo(null)
                }
                val estruturas = remember(fichas, produto, lerMemoria) { indexarEstruturas(fichas, produto, lerMemoria) }
                val painel = remember(estruturas, produto, campos, lerMemoria) {
                    painelDeModelos(estruturas, produto, campos, lerMemoria)
                }
                painel.aviso?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                painel.sugestoes.forEach { s ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val rotuloOrigem = if (ehModeloInicial(s.origem)) {
                                "${s.origem.produto} · ${s.origem.cliente} · $ROTULO_EXEMPLO_ILUSTRATIVO"
                            } else {
                                "${s.origem.produto} · ${s.origem.cliente} · aprovado v${s.origem.versao}"
                            }
                            Text(
                                rotuloOrigem,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Por que esta estrutura",
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.labelMedium
                            )
                            s.porques.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                            listOf(EscolhaReuso.REUTILIZAR, EscolhaReuso.ADAPTAR).forEach { e ->
                                Text(e.explicacao, style = MaterialTheme.typography.bodySmall)
                                val acaoReuso: () -> Unit = {
                                    if (!ocupado) {
                                        scope.launch {
                                            ocupado = true
                                            val r = try {
                                                criarCopia(e, s.origem, cliente)
                                            } catch (x: CancellationException) {
                                                throw x
                                            } catch (x: Exception) {
                                                ResultadoReuso.Recusado("Não foi possível gravar a cópia. Nada foi alterado.")
                                            } finally {
                                                ocupado = false
                                            }
                                            if (r is ResultadoReuso.Criado) aoCriarRascunho(r.ficha)
                                            definirResumo(resumoDoReuso(r))
                                        }
                                    }
                                }
                                if (e == EscolhaReuso.REUTILIZAR) {
                                    Botao(e.rotulo, enabled = !ocupado, acao = acaoReuso)
                                } else {
                                    BotaoSecundario(e.rotulo, enabled = !ocupado, acao = acaoReuso)
                                }
                            }
                        }
                    }
                }
            }
            if (ocupado) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    "Criando rascunho...",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            BotaoTerciario(EscolhaReuso.DO_ZERO.rotulo, enabled = !ocupado) { aoCriarDoZero() }
            Text(EscolhaReuso.DO_ZERO.explicacao, style = MaterialTheme.typography.bodySmall)
            resumo?.let { r ->
                val ehRascunho = r.rascunho != null || resumoRascunhoId != null
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    colors = if (r.recusado) {
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else {
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                    }
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (ehRascunho) "Rascunho · Revisar" else r.titulo,
                            color = when {
                                r.recusado -> MaterialTheme.colorScheme.onErrorContainer
                                ehRascunho -> corRascunho
                                else -> MaterialTheme.colorScheme.primary
                            },
                            fontWeight = FontWeight.Bold
                        )
                        if (ehRascunho) Text(r.titulo, fontWeight = FontWeight.Bold)
                        r.linhas.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        r.rascunho?.let { novo ->
                            Botao("Abrir rascunho para revisar") { aoAbrirRascunho(novo) }
                        }
                    }
                }
            }
            BotaoTerciario("Fechar modelos") {
                aberto = false
                definirResumo(null)
            }
        }
    }
}
