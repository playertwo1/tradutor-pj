package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Resultado da validação e aplicação de edição manual de texto em [abaDeRevisao]. */
internal sealed class ResultadoEdicaoTexto {
    data class Sucesso(val ficha: Ficha, val novaVersao: Boolean) : ResultadoEdicaoTexto()
    data class Invalido(
        val erroExplicacao: String? = null,
        val erroRisco: String? = null,
        val erroFonte: String? = null
    ) : ResultadoEdicaoTexto()
}

/**
 * Aplica edição manual offline de `explicacao`, `risco` e `fonte` preservando todos os campos numéricos,
 * fórmulas, cenários e payload visual de pacote híbrido. Em explicador aprovado, cria um novo rascunho
 * via [rascunhoDaAlteracao] sem alterar a versão aprovada.
 */
internal fun aplicarEdicaoDeTexto(
    origem: Ficha,
    explicacao: String,
    risco: String,
    fonte: String,
    agora: Long = System.currentTimeMillis(),
    novoId: () -> String = { UUID.randomUUID().toString() }
): ResultadoEdicaoTexto {
    val exp = explicacao.trim()
    val rsc = risco.trim()
    val fnt = fonte.trim()
    val erroExp = if (exp.isBlank()) "Preencha a explicação antes de salvar." else null
    val erroRsc = if (rsc.isBlank()) "Preencha o risco antes de salvar." else null
    val erroFnt = if (fnt.isBlank()) "Preencha as fontes antes de salvar." else null
    if (erroExp != null || erroRsc != null || erroFnt != null) {
        return ResultadoEdicaoTexto.Invalido(erroExp, erroRsc, erroFnt)
    }
    val plano = registroPlano(origem.dados)
        .put("explicacao", exp)
        .put("risco", rsc)
        .put("fonte", fnt)
    validar(plano)
    val dadosAtualizados = comVisualPreservado(origem.dados, plano.toString())
    if (origem.aprovada) {
        val ramo = rascunhoDaAlteracao(origem, plano.toString(), agora, novoId())
        if (ramo != null) return ResultadoEdicaoTexto.Sucesso(ramo, novaVersao = true)
        return ResultadoEdicaoTexto.Sucesso(origem, novaVersao = false)
    }
    return ResultadoEdicaoTexto.Sucesso(origem.copy(dados = dadosAtualizados), novaVersao = false)
}

/** Editor inline offline para `explicacao`, `risco` e `fonte` dentro da aba Revisão. */
@Composable
internal fun EditorTextoRevisao(
    explicacao: String,
    risco: String,
    fonte: String,
    erroExplicacao: String?,
    erroRisco: String?,
    erroFonte: String?,
    onExplicacao: (String) -> Unit,
    onRisco: (String) -> Unit,
    onFonte: (String) -> Unit,
    onSalvar: () -> Unit,
    onCancelar: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Editar texto (offline)", fontWeight = FontWeight.Bold)
        Text("Os números, fórmulas e cenários continuam travados. Só o texto muda.")
        Campo("Explicação", explicacao, multi = true, erro = erroExplicacao, f = onExplicacao)
        Campo("Risco", risco, multi = true, erro = erroRisco, f = onRisco)
        Campo("Fontes", fonte, multi = true, erro = erroFonte, f = onFonte)
        Botao("Salvar texto", acao = onSalvar)
        BotaoTerciario("Cancelar", acao = onCancelar)
    }
}

/** M65 · Aviso da aba Revisão. Sem [aoReescrever] (fila de importação), só mostra os trechos. */
@Composable
fun AvisoDeEscrita(
    apontamentos: List<ApontamentoEscrita>,
    cor: Color,
    aoReescrever: (() -> Unit)?,
    aoEditarTexto: (() -> Unit)? = null
) {
    if (apontamentos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Este texto está com cara de IA", color = cor, fontWeight = FontWeight.Bold)
        apontamentos.forEach { Text("${it.campo}: “${it.trecho}”\nMotivo: ${it.motivos.joinToString()}") }
        Text("Você pode aprovar assim mesmo.")
        if (aoEditarTexto != null || aoReescrever != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (aoEditarTexto != null) {
                    TextButton(aoEditarTexto, Modifier.heightIn(min = 48.dp)) { Text("Editar texto") }
                }
                if (aoReescrever != null) {
                    TextButton(aoReescrever, Modifier.heightIn(min = 48.dp)) { Text("Reescrever só o texto") }
                }
            }
        }
    }
}

/** M66 · Campo dos Ajustes. Carrega e grava fora da thread principal; o próximo pedido já usa o que está na tela. */
@Composable
fun MeuJeitoDeEscrever(
    pasta: File,
    dispatcherIo: CoroutineDispatcher = Dispatchers.IO,
    atrasoGravacaoMs: Long = 350L,
    aoAlterar: () -> Unit = {}
) {
    var carregando by remember(pasta) { mutableStateOf(true) }
    var jeito by remember(pasta) { mutableStateOf(MeuJeito()) }
    var erroGravacao by remember(pasta) { mutableStateOf<String?>(null) }
    var confirmandoApagar by remember(pasta) { mutableStateOf(false) }
    var pendente by remember(pasta) { mutableStateOf<MeuJeito?>(null) }
    var versaoTexto by remember(pasta) { mutableStateOf(0) }
    val escopo = rememberCoroutineScope()
    val pendenteAtual by rememberUpdatedState(pendente)
    val aoAlterarAtual by rememberUpdatedState(aoAlterar)

    suspend fun persistir(alvo: MeuJeito) {
        val resultado = withContext(NonCancellable + dispatcherIo) { gravarMeuJeito(pasta, alvo) }
        if (pendente == alvo) pendente = null
        if (resultado.isSuccess) {
            erroGravacao = null
            aoAlterarAtual()
        } else {
            erroGravacao = "Não foi possível salvar sua amostra agora."
        }
    }

    LaunchedEffect(pasta) {
        carregando = true
        erroGravacao = null
        pendente = null
        jeito = withContext(dispatcherIo) { lerMeuJeito(pasta) }
        carregando = false
    }

    LaunchedEffect(pasta, versaoTexto) {
        val alvo = pendente ?: return@LaunchedEffect
        if (atrasoGravacaoMs > 0L) delay(atrasoGravacaoMs)
        persistir(alvo)
    }

    LaunchedEffect(pasta) {
        try {
            awaitCancellation()
        } finally {
            val alvo = pendenteAtual
            if (alvo != null) {
                val resultado = withContext(NonCancellable + dispatcherIo) { gravarMeuJeito(pasta, alvo) }
                if (resultado.isSuccess) aoAlterarAtual()
            }
        }
    }

    fun guardarAgora(novo: MeuJeito) {
        jeito = novo
        pendente = null
        escopo.launch { persistir(novo) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Meu jeito de escrever")
        if (carregando) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Carregando sua amostra…", style = MaterialTheme.typography.bodySmall)
        } else {
            Campo("Dois ou três parágrafos seus", jeito.amostra, true, apoio = "${jeito.amostra.length} / $MAXIMO_AMOSTRA") {
                val texto = it.take(MAXIMO_AMOSTRA)
                val novo = MeuJeito(texto, jeito.ligado && texto.isNotEmpty())
                jeito = novo
                pendente = novo
                versaoTexto++
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(jeito.ligado, enabled = jeito.amostra.isNotBlank(), role = Role.Checkbox) {
                    guardarAgora(jeito.copy(ligado = it))
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Usar nos próximos pedidos")
                Checkbox(jeito.ligado, null, enabled = jeito.amostra.isNotBlank())
            }
            Text("Ligado, esta amostra é enviada ao ChatGPT ou ao Gemini junto com o pedido. Ela fica fora do backup do Android e dos arquivos do cliente, mas entra no backup portável quando você exportar.")
            erroGravacao?.let { AvisoDeStatus(it, erro = true) }
            if (jeito.amostra.isNotEmpty()) {
                TextButton({ confirmandoApagar = true }, Modifier.heightIn(min = 48.dp)) { Text("Apagar amostra") }
            }
        }
    }

    if (confirmandoApagar) {
        AlertDialog(
            onDismissRequest = { confirmandoApagar = false },
            title = { Text("Apagar amostra de escrita?") },
            text = { Text("A amostra será removida deste aparelho e não será usada nos próximos pedidos.") },
            confirmButton = {
                TextButton(
                    {
                        confirmandoApagar = false
                        guardarAgora(MeuJeito())
                    },
                    Modifier.heightIn(min = 48.dp)
                ) { Text("Apagar amostra") }
            },
            dismissButton = {
                TextButton({ confirmandoApagar = false }, Modifier.heightIn(min = 48.dp)) { Text("Cancelar") }
            }
        )
    }
}
