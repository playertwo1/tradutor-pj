package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Base de conhecimento do atendimento (M35): pesquisa e navegação em primeiro plano, cadastro manual e
 * inclusão de memória sob demanda, escolha de trechos para o pedido (quem inclui é o botão "Incluir no pedido"
 * de MateriaisAtendimento), conversa temporária e memória controlável. A base é gravada no aparelho por
 * RepositorioMateriais. Memória geral não é oferecida: ver pendência em docs/reviews/M35.md.
 */
@Composable
fun ConhecimentoTela(
    base: BaseConhecimento,
    sessao: SessaoConhecimento,
    trechosEscolhidos: Map<String, List<TrechoCitavel>>,
    aoAlterarBase: (BaseConhecimento) -> Unit,
    aoAlternarTrecho: (TrechoCitavel) -> Unit,
    aoAlterarSessao: (SessaoConhecimento) -> Unit,
    aoRemoverFonte: (String) -> Unit,
    dispatcherPesquisa: CoroutineDispatcher = Dispatchers.Default,
    atrasoPesquisaMs: Long = 150L
) {
    var titulo by remember { mutableStateOf("") }
    var colecao by remember { mutableStateOf("") }
    var origem by remember { mutableStateOf("") }
    var texto by remember { mutableStateOf("") }
    var validade by remember { mutableStateOf("") }
    var indiceGlobal by remember { mutableStateOf(false) }
    var referencia by remember { mutableStateOf(false) }
    var assunto by remember { mutableStateOf("") }
    var novaMemoria by remember { mutableStateOf("") }
    var aviso by remember { mutableStateOf<String?>(null) }
    var editando by remember { mutableStateOf<String?>(null) }
    var textoEditado by remember { mutableStateOf("") }
    var avisoMemoria by remember { mutableStateOf<String?>(null) }
    var cadastroAberto by rememberSaveable { mutableStateOf(false) }
    var novaMemoriaAberta by rememberSaveable { mutableStateOf(false) }

    Text("Base de conhecimento", style = MaterialTheme.typography.titleMedium)
    Text(base.persistencia(sessao).descricao, style = MaterialTheme.typography.bodyMedium)
    FilterChip(
        selected = sessao.temporaria,
        onClick = { aoAlterarSessao(SessaoConhecimento(sessao.atendimentoId, !sessao.temporaria)) },
        label = { Text("Conversa temporária") }
    )
    FilterChip(
        selected = base.memoriaLigada,
        onClick = { aoAlterarBase(base.ligarMemoria(!base.memoriaLigada)) },
        label = { Text("Memória ligada") }
    )
    if (sessao.temporaria) {
        BotaoSecundario("Encerrar conversa temporária e descartar o que ela cadastrou") {
            aoAlterarBase(base.encerrar(sessao))
            aoAlterarSessao(SessaoConhecimento(sessao.atendimentoId, false))
        }
    }

    Text("Pesquisar", style = MaterialTheme.typography.titleSmall)
    Campo("Assunto", assunto) { assunto = it }
    var assuntoConsulta by remember { mutableStateOf("") }
    LaunchedEffect(assunto, atrasoPesquisaMs) {
        if (assunto.isBlank()) {
            assuntoConsulta = ""
        } else {
            if (atrasoPesquisaMs > 0L) delay(atrasoPesquisaMs)
            assuntoConsulta = assunto
        }
    }
    val consulta by produceState<ConsultaConhecimento?>(null, assuntoConsulta, base, sessao, dispatcherPesquisa) {
        value = if (assuntoConsulta.isBlank()) {
            null
        } else {
            withContext(dispatcherPesquisa) { base.consultar(sessao, assuntoConsulta) }
        }
    }
    val resultadoConsulta = consulta
    if (assunto.isNotBlank() && resultadoConsulta != null) {
        if (resultadoConsulta.trechos.isEmpty()) {
            Text("Nada encontrado neste atendimento nem na base geral.", style = MaterialTheme.typography.bodyMedium)
        }
        resultadoConsulta.trechos.forEach { t ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(rotuloTrecho(t), style = MaterialTheme.typography.bodySmall)
                    Text(t.texto, style = MaterialTheme.typography.bodyMedium)
                    FilterChip(
                        selected = trechosEscolhidos[t.materialId].orEmpty().any { it.posicao == t.posicao && it.texto == t.texto },
                        onClick = { aoAlternarTrecho(t) },
                        label = { Text("Escolher para o pedido") }
                    )
                }
            }
        }
        if (resultadoConsulta.memoriasUsadas.isNotEmpty()) {
            Text("Memórias usadas nesta pesquisa:", style = MaterialTheme.typography.bodySmall)
            resultadoConsulta.memoriasUsadas.forEach { Text("• ${it.texto}", style = MaterialTheme.typography.bodySmall) }
        }
    }

    Text("Materiais que esta conversa enxerga", style = MaterialTheme.typography.titleSmall)
    val materiais = base.materiais(sessao)
    if (materiais.isEmpty()) Text("Nenhum material cadastrado.", style = MaterialTheme.typography.bodyMedium)
    materiais.forEach { m ->
        val onde = if (m.atendimentoId == null) "global" else "deste atendimento"
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(m.titulo, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${m.estado(LocalDate.now()).rotulo} · $onde · ${m.colecao} · ${m.origem}",
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = { aoRemoverFonte(m.id) }) { Text("Remover acesso a esta fonte") }
        }
    }

    BotaoTerciario(if (cadastroAberto) "Fechar cadastro de material" else "Novo material manual") {
        cadastroAberto = !cadastroAberto
    }
    if (cadastroAberto) {
        Text("Cadastrar material", style = MaterialTheme.typography.titleSmall)
        Campo("Título", titulo) { titulo = it }
        Campo("Coleção", colecao) { colecao = it }
        Campo("Origem (órgão, documento, data)", origem) { origem = it }
        Campo("Texto do material", texto, true) { texto = it }
        Campo("Validade dd/mm/aaaa (opcional)", validade) { validade = it }
        FilterChip(
            selected = indiceGlobal,
            onClick = { indiceGlobal = !indiceGlobal },
            enabled = !sessao.temporaria,
            label = { Text("Índice global (vale para todos os atendimentos)") }
        )
        FilterChip(
            selected = referencia,
            onClick = { referencia = !referencia },
            label = { Text("Somente referência") }
        )
        BotaoSecundario("Cadastrar material") {
            if (validadeInvalida(validade)) {
                aviso = "Validade em formato inválido. Use dd/mm/aaaa."
            } else {
                val novo = MaterialNovo(titulo, colecao, origem, texto, validadeDigitada(validade), referencia)
                when (val r = base.cadastrar(sessao, novo, indiceGlobal)) {
                    is ResultadoCadastro.Aceito -> {
                        aoAlterarBase(r.base)
                        titulo = ""
                        colecao = ""
                        origem = ""
                        texto = ""
                        validade = ""
                        aviso = "Material cadastrado: ${r.material.titulo}."
                    }
                    is ResultadoCadastro.Recusado -> aviso = r.causa.mensagem
                }
            }
        }
    }
    aviso?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

    Text("Memória", style = MaterialTheme.typography.titleSmall)
    val memorias = base.memorias(sessao)
    if (memorias.isEmpty()) Text("Nenhuma memória guardada.", style = MaterialTheme.typography.bodyMedium)
    memorias.forEach { m ->
        Column {
            if (editando == m.id) {
                Campo("Texto da memória", textoEditado, true) { textoEditado = it }
                TextButton(onClick = {
                    when (val r = base.editarMemoria(sessao, m.id, textoEditado)) {
                        is ResultadoMemoria.Gravada -> {
                            aoAlterarBase(r.base)
                            editando = null
                            avisoMemoria = "Memória alterada."
                        }
                        is ResultadoMemoria.Recusada -> avisoMemoria = r.causa.mensagem
                    }
                }) { Text("Salvar memória") }
                TextButton(onClick = { editando = null }) { Text("Cancelar edição") }
            } else {
                Text(m.texto, style = MaterialTheme.typography.bodyMedium)
                if (!m.ativa) Text("Desativada: não é usada.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    editando = m.id
                    textoEditado = m.texto
                    avisoMemoria = null
                }) { Text("Editar") }
                TextButton(onClick = { aoAlterarBase(base.ativarMemoria(sessao, m.id, !m.ativa)) }) {
                    Text(if (m.ativa) "Desativar" else "Reativar")
                }
                TextButton(onClick = { aoAlterarBase(base.esquecer(sessao, m.id)) }) { Text("Esquecer") }
            }
        }
    }
    BotaoTerciario(if (novaMemoriaAberta) "Fechar nova memória" else "Adicionar memória") {
        novaMemoriaAberta = !novaMemoriaAberta
    }
    if (novaMemoriaAberta) {
        Campo("Nova memória deste atendimento", novaMemoria, true) { novaMemoria = it }
        BotaoSecundario("Guardar memória") {
            when (val r = base.memorizar(sessao, novaMemoria)) {
                is ResultadoMemoria.Gravada -> {
                    aoAlterarBase(r.base)
                    novaMemoria = ""
                    avisoMemoria = "Memória guardada."
                }
                is ResultadoMemoria.Recusada -> avisoMemoria = r.causa.mensagem
            }
        }
    }
    avisoMemoria?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
}
