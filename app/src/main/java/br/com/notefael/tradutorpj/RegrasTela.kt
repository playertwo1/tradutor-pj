package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val AVISO_REGRAS_ILEGIVEIS = "Não consegui ler suas regras. Nada foi apagado, e os pedidos vão sem elas."
private const val EM_TODOS = "Em todos os assuntos"

/**
 * M51 · Regras gravadas nas preferências. Cada mudança parte da anterior, na thread principal, e é gravada na mesma
 * ordem. Enquanto o que está gravado não for lido (ou não puder ser lido), nada é escrito por cima.
 */
class CadernoDeRegras(
    private val escopo: CoroutineScope,
    private val ler: () -> String?,
    private val gravar: (Preferencia) -> Unit
) {
    var estado by mutableStateOf<EstadoRegras?>(null)
        private set
    var ilegivel by mutableStateOf(false)
        private set

    /** Espera as gravações em andamento. Nulo quando o gravado não pode ser lido. */
    suspend fun gravadas(): EstadoRegras? = Biblioteca.emOrdem { runCatching { EstadoRegras.deJson(ler()) }.getOrNull() }

    suspend fun carregar() {
        val lidas = gravadas()
        estado = lidas
        ilegivel = lidas == null
    }

    fun mudar(mudanca: (EstadoRegras) -> EstadoRegras) {
        val atual = estado ?: return
        val novo = mudanca(atual)
        if (novo == atual) return
        estado = novo
        // UNDISPATCHED entra na fila na ordem das chamadas; NonCancellable não perde o que já está na fila.
        escopo.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { Biblioteca.emOrdem { gravar(novo.paraPreferencia()) } }
        }
    }
}

/** O que vai valer no próximo pedido. Só aparece na tela: não entra em arquivo nenhum do cliente. */
@Composable
fun RegrasUsadas(caderno: CadernoDeRegras, produto: String, conversa: String? = null) {
    if (caderno.ilegivel) Text(AVISO_REGRAS_ILEGIVEIS, style = MaterialTheme.typography.bodySmall)
    val usadas = caderno.estado?.regrasAplicaveis(produto, conversa).orEmpty()
    if (usadas.isNotEmpty()) {
        Text("Regras usadas: " + usadas.map { it.texto }.distinct().joinToString("; "), style = MaterialTheme.typography.bodySmall)
    }
}

/** M51 · Seção dos Ajustes. */
@Composable
fun MinhasRegras(caderno: CadernoDeRegras) {
    var texto by rememberSaveable { mutableStateOf("") }
    var onde by rememberSaveable { mutableStateOf(EM_TODOS) }
    var editando by rememberSaveable { mutableStateOf("") }
    var excluindo by rememberSaveable { mutableStateOf("") }
    var recusa by rememberSaveable { mutableStateOf("") }
    fun limpar() {
        texto = ""
        onde = EM_TODOS
        editando = ""
        recusa = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Minhas regras")
        if (caderno.ilegivel) AvisoDeStatus(AVISO_REGRAS_ILEGIVEIS, erro = true)
        if (caderno.estado == null && !caderno.ilegivel) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Carregando suas regras…", style = MaterialTheme.typography.bodySmall)
        }
        val estado = caderno.estado ?: return@Column
        Text("Valem nos próximos pedidos à IA. Nenhuma muda números ou fontes, nem tira avisos, revisão ou aprovação. Ficam fora dos arquivos do cliente e do backup do Android, mas entram no backup portável quando você exportar.")
        estado.sugestoes().forEach { s ->
            HorizontalDivider()
            Text("Sugestão: " + s.texto)
            Text("Onde vale: " + s.destino.descricao())
            Text("Você pediu isto ${s.ocorrencias} vezes:\n" + s.exemplos.joinToString("\n") { "“$it”" })
            Botao("Memorizar") { caderno.mudar { it.memorizar(s.texto, s.destino) } }
            BotaoTerciario("Não sugerir") { caderno.mudar { it.recusar(s) } }
        }
        estado.regras.forEach { r ->
            HorizontalDivider()
            if (editando == r.id) {
                Text("Em edição", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            }
            Text(r.texto)
            Text(r.destino.descricao(), style = MaterialTheme.typography.bodySmall)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(r.ativa, role = Role.Checkbox) { ligar ->
                    caderno.mudar { if (ligar) it.reativar(r.id) else it.desativar(r.id) }
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(if (r.ativa) "Ligada" else "Desligada")
                Checkbox(r.ativa, null)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({
                    editando = r.id
                    texto = r.texto
                    onde = r.destino.assunto ?: EM_TODOS
                    recusa = ""
                }, Modifier.heightIn(min = 48.dp)) { Text("Editar") }
                TextButton({ excluindo = r.id }, Modifier.heightIn(min = 48.dp)) { Text("Excluir") }
            }
        }
        HorizontalDivider()
        Campo(if (editando.isEmpty()) "Nova regra" else "Editar regra", texto, true, erro = recusa.ifEmpty { null }, apoio = "${texto.length} / $LIMITE_REGRA") {
            texto = it
            recusa = ""
        }
        Text("Onde vale")
        Escolha(listOf(EM_TODOS) + produtos, onde) { onde = it }
        Botao(if (editando.isEmpty()) "Criar regra" else "Salvar regra") {
            val impedimento = impedimentoDaRegra(texto)
            if (impedimento != null) {
                recusa = impedimento.mensagem
                return@Botao
            }
            val destino = if (onde == EM_TODOS) Destino.global else Destino.assunto(onde)
            val id = editando
            val novo = texto
            caderno.mudar { if (id.isEmpty()) it.memorizar(novo, destino) else it.editar(id, novo, destino) }
            limpar()
        }
        if (editando.isNotEmpty()) BotaoTerciario("Cancelar edição") { limpar() }
        estado.regras.firstOrNull { it.id == excluindo }?.let { r ->
            AlertDialog(
                onDismissRequest = { excluindo = "" },
                title = { Text("Excluir esta regra?") },
                text = { Text(r.texto) },
                confirmButton = {
                    TextButton({
                        caderno.mudar { it.excluir(r.id, confirmado = true) }
                        if (editando == r.id) limpar()
                        excluindo = ""
                    }, Modifier.heightIn(min = 48.dp)) { Text("Excluir regra") }
                },
                dismissButton = { TextButton({ excluindo = "" }, Modifier.heightIn(min = 48.dp)) { Text("Cancelar") } }
            )
        }
    }
}
