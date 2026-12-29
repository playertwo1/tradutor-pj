package br.com.notefael.tradutorpj

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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
    atrasoPesquisaMs: Long = 150L,
    avisoExterno: String? = null,
    avisoExternoErro: Boolean = false
) {
    var titulo by rememberSaveable { mutableStateOf("") }
    var colecao by rememberSaveable { mutableStateOf("") }
    var origem by rememberSaveable { mutableStateOf("") }
    var texto by rememberSaveable { mutableStateOf("") }
    var validade by rememberSaveable { mutableStateOf("") }
    var indiceGlobal by rememberSaveable { mutableStateOf(false) }
    var referencia by rememberSaveable { mutableStateOf(false) }
    var assunto by rememberSaveable { mutableStateOf("") }
    var novaMemoria by rememberSaveable { mutableStateOf("") }
    var aviso by rememberSaveable { mutableStateOf<String?>(null) }
    var avisoErro by rememberSaveable { mutableStateOf(false) }
    var editando by rememberSaveable { mutableStateOf<String?>(null) }
    var textoEditado by rememberSaveable { mutableStateOf("") }
    var avisoMemoria by rememberSaveable { mutableStateOf<String?>(null) }
    var avisoMemoriaErro by rememberSaveable { mutableStateOf(false) }
    var cadastroAberto by rememberSaveable { mutableStateOf(false) }
    var novaMemoriaAberta by rememberSaveable { mutableStateOf(false) }
    var removendoFonteId by rememberSaveable { mutableStateOf<String?>(null) }
    var esquecendoMemoriaId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmandoEncerrarTemporaria by rememberSaveable { mutableStateOf(false) }

    val materiais = base.materiais(sessao)
    val memorias = base.memorias(sessao)

    LaunchedEffect(sessao.temporaria) {
        if (!sessao.temporaria) confirmandoEncerrarTemporaria = false
    }
    LaunchedEffect(materiais, removendoFonteId) {
        if (removendoFonteId != null && materiais.none { it.id == removendoFonteId }) {
            removendoFonteId = null
        }
    }
    LaunchedEffect(memorias, esquecendoMemoriaId) {
        if (esquecendoMemoriaId != null && memorias.none { it.id == esquecendoMemoriaId }) {
            esquecendoMemoriaId = null
        }
    }

    TituloSecao("Base de conhecimento")
    avisoExterno?.let { AvisoDeStatus(it, erro = avisoExternoErro) }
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
            confirmandoEncerrarTemporaria = true
        }
    }

    TituloSecao("Pesquisar", style = MaterialTheme.typography.titleSmall)
    Campo("Assunto", assunto) { assunto = it }
    var assuntoConsulta by rememberSaveable { mutableStateOf("") }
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

    TituloSecao("Materiais que esta conversa enxerga", style = MaterialTheme.typography.titleSmall)
    if (materiais.isEmpty()) Text("Nenhum material cadastrado.", style = MaterialTheme.typography.bodyMedium)
    materiais.forEach { m ->
        val onde = if (m.atendimentoId == null) "global" else "deste atendimento"
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(m.titulo, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${m.estado(LocalDate.now()).rotulo} · $onde · ${m.colecao} · ${m.origem}",
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(
                onClick = { removendoFonteId = m.id },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Remover acesso a esta fonte") }
        }
    }

    BotaoTerciario(if (cadastroAberto) "Fechar cadastro de material" else "Novo material manual") {
        cadastroAberto = !cadastroAberto
    }
    if (cadastroAberto) {
        TituloSecao("Cadastrar material", style = MaterialTheme.typography.titleSmall)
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
                avisoErro = true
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
                        avisoErro = false
                    }
                    is ResultadoCadastro.Recusado -> {
                        aviso = r.causa.mensagem
                        avisoErro = true
                    }
                }
            }
        }
    }
    aviso?.let { AvisoDeStatus(it, erro = avisoErro) }

    TituloSecao("Memória", style = MaterialTheme.typography.titleSmall)
    if (memorias.isEmpty()) Text("Nenhuma memória guardada.", style = MaterialTheme.typography.bodyMedium)
    memorias.forEach { m ->
        Column {
            if (editando == m.id) {
                Campo("Texto da memória", textoEditado, true) { textoEditado = it }
                BarraAcoesCartao {
                    TextButton(
                        onClick = {
                            when (val r = base.editarMemoria(sessao, m.id, textoEditado)) {
                                is ResultadoMemoria.Gravada -> {
                                    aoAlterarBase(r.base)
                                    editando = null
                                    textoEditado = ""
                                    avisoMemoria = "Memória alterada."
                                    avisoMemoriaErro = false
                                }
                                is ResultadoMemoria.Recusada -> {
                                    avisoMemoria = r.causa.mensagem
                                    avisoMemoriaErro = true
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Salvar memória") }
                    TextButton(
                        onClick = {
                            editando = null
                            textoEditado = ""
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Cancelar edição") }
                }
            } else {
                Text(m.texto, style = MaterialTheme.typography.bodyMedium)
                if (!m.ativa) Text("Desativada: não é usada.", style = MaterialTheme.typography.bodySmall)
                BarraAcoesCartao {
                    TextButton(
                        onClick = {
                            editando = m.id
                            textoEditado = m.texto
                            avisoMemoria = null
                            avisoMemoriaErro = false
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Editar") }
                    TextButton(
                        onClick = { aoAlterarBase(base.ativarMemoria(sessao, m.id, !m.ativa)) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(if (m.ativa) "Desativar" else "Reativar")
                    }
                    TextButton(
                        onClick = { esquecendoMemoriaId = m.id },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("Esquecer") }
                }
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
                    avisoMemoriaErro = false
                }
                is ResultadoMemoria.Recusada -> {
                    avisoMemoria = r.causa.mensagem
                    avisoMemoriaErro = true
                }
            }
        }
    }
    avisoMemoria?.let { AvisoDeStatus(it, erro = avisoMemoriaErro) }

    if (confirmandoEncerrarTemporaria && sessao.temporaria) {
        AlertDialog(
            onDismissRequest = { confirmandoEncerrarTemporaria = false },
            title = { Text("Encerrar conversa temporária?") },
            text = {
                Text("Os materiais cadastrados e os trechos escolhidos nesta conversa temporária serão descartados.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmandoEncerrarTemporaria = false
                        aoAlterarBase(base.encerrar(sessao))
                        aoAlterarSessao(SessaoConhecimento(sessao.atendimentoId, false))
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Encerrar e descartar") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmandoEncerrarTemporaria = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancelar") }
            }
        )
    }

    materiais.firstOrNull { it.id == removendoFonteId }?.let { fonte ->
        AlertDialog(
            onDismissRequest = { removendoFonteId = null },
            title = { Text("Remover acesso a esta fonte?") },
            text = { Text("${fonte.titulo} será removido desta conversa junto com os trechos escolhidos.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        aoRemoverFonte(fonte.id)
                        removendoFonteId = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Remover fonte") }
            },
            dismissButton = {
                TextButton(
                    onClick = { removendoFonteId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancelar") }
            }
        )
    }

    memorias.firstOrNull { it.id == esquecendoMemoriaId }?.let { memoria ->
        AlertDialog(
            onDismissRequest = { esquecendoMemoriaId = null },
            title = { Text("Esquecer esta memória?") },
            text = { Text("“${memoria.texto}” será apagada e deixará de ser usada neste atendimento.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        aoAlterarBase(base.esquecer(sessao, memoria.id))
                        if (editando == memoria.id) {
                            editando = null
                            textoEditado = ""
                        }
                        esquecendoMemoriaId = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Esquecer memória") }
            },
            dismissButton = {
                TextButton(
                    onClick = { esquecendoMemoriaId = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancelar") }
            }
        )
    }
}
