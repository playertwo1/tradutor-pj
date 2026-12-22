package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * M52 · Modelos e reuso limpo. Sugestões justificadas (M52.1), três caminhos (M52.2) e pendências de revalidação (M52.3).
 * A tela só decide o que mostrar: a cópia é feita por [criarCopia] e sempre volta como rascunho independente.
 * Nada é consultado nem gerado aqui; reusa [Campo], [Escolha] e [Botao] de MainActivity.kt.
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
    var aberto by remember { mutableStateOf(false) }
    var memoria by remember { mutableStateOf<Boolean?>(null) }
    var produto by remember { mutableStateOf("") }
    var campos by remember { mutableStateOf("") }
    var cliente by remember { mutableStateOf("") }
    var resumo by remember { mutableStateOf<ResumoReuso?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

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

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Modelos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (!aberto) {
                Text(
                    "Reaproveite a estrutura de um explicador aprovado sem levar valores, cliente nem notas. A cópia nasce rascunho.",
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton({ aberto = true }) { Text("Ver modelos") }
                return@Column
            }
            val produtos = produtosComEstrutura(fichas)
            val lerMemoria = memoria
            if (lerMemoria == null) {
                Text("Conferindo a memória...", style = MaterialTheme.typography.bodySmall)
            } else if (produtos.isEmpty()) {
                Text("Ainda não há explicador aprovado para servir de base.", style = MaterialTheme.typography.bodySmall)
            } else {
                Escolha(produtos, produto) {
                    produto = it
                    resumo = null
                }
                Campo("Campos que o novo precisa (opcional, separe por vírgula)", campos) {
                    campos = it
                    resumo = null
                }
                Campo("Cliente do novo explicador (opcional)", cliente) {
                    cliente = it
                    resumo = null
                }
                val painel = painelDeModelos(fichas, produto, campos, lerMemoria)
                painel.aviso?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                painel.sugestoes.forEach { s ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val rotuloOrigem = if (ehModeloInicial(s.origem)) {
                                "${s.origem.produto} · ${s.origem.cliente} · $ROTULO_EXEMPLO_ILUSTRATIVO"
                            } else {
                                "${s.origem.produto} · ${s.origem.cliente} · aprovado v${s.origem.versao}"
                            }
                            Text(
                                rotuloOrigem,
                                fontWeight = FontWeight.Bold
                            )
                            Text("Por que esta estrutura", style = MaterialTheme.typography.labelMedium)
                            s.porques.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                            listOf(EscolhaReuso.REUTILIZAR, EscolhaReuso.ADAPTAR).forEach { e ->
                                Text(e.explicacao, style = MaterialTheme.typography.bodySmall)
                                TextButton({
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
                                            resumo = resumoDoReuso(r)
                                        }
                                    }
                                }) { Text(e.rotulo) }
                            }
                        }
                    }
                }
            }
            TextButton({ aoCriarDoZero() }) { Text(EscolhaReuso.DO_ZERO.rotulo) }
            Text(EscolhaReuso.DO_ZERO.explicacao, style = MaterialTheme.typography.bodySmall)
            resumo?.let { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (r.rascunho != null) "Rascunho · Revisar" else r.titulo,
                            color = when {
                                r.recusado -> MaterialTheme.colorScheme.error
                                r.rascunho != null -> corRascunho
                                else -> MaterialTheme.colorScheme.primary
                            },
                            fontWeight = FontWeight.Bold
                        )
                        if (r.rascunho != null) Text(r.titulo, fontWeight = FontWeight.Bold)
                        r.linhas.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        r.rascunho?.let { novo -> TextButton({ aoAbrirRascunho(novo) }) { Text("Abrir rascunho para revisar") } }
                    }
                }
            }
            TextButton({
                aberto = false
                resumo = null
            }) { Text("Fechar modelos") }
        }
    }
}
