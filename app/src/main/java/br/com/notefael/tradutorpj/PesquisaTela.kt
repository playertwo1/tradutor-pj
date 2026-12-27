package br.com.notefael.tradutorpj

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Janelas de tela cheia abertas a partir do bloco Revisar/Fontes (M24–M28). */
private enum class Janela { NENHUMA, PESQUISA, AUDITORIA }

internal data class ChaveFichaDialogo(val id: String, val versao: Int)

internal class EstadoPesquisaDialogo {
    var pedido by mutableStateOf("")
    var pesquisa by mutableStateOf<ResultadoPesquisa?>(null)
    var ocupado by mutableStateOf(false)
    var taxa by mutableStateOf("")
    var erroTaxa by mutableStateOf<String?>(null)
    var atualizacao by mutableStateOf<Reabertura?>(null)

    /** Id do rascunho já entregue: o mesmo rascunho não é criado duas vezes. */
    var criadoId by mutableStateOf<String?>(null)
}

internal class EstadoAuditoriaDialogo {
    var origem by mutableStateOf(GPT)
    var previa by mutableStateOf<Previa?>(null)
    var controle by mutableStateOf<ControleRevisao?>(null)
    var desfecho by mutableStateOf<DesfechoRevisao?>(null)

    /** Leitura das revisões, pedido ao revisor ou debate em curso. */
    var ocupado by mutableStateOf(false)

    /** Gravação da cópia em curso. A cópia de trabalho não pode mudar enquanto grava. */
    var gravando by mutableStateOf(false)

    /** Rascunho já gravado desta cópia: o botão some e não há segunda gravação. */
    var gravada by mutableStateOf<Ficha?>(null)
    var auditoria by mutableStateOf<Auditoria?>(null)
    var debate by mutableStateOf<Debate?>(null)
    var versao by mutableStateOf(0)
    var erro by mutableStateOf("")

    fun limparResultados() {
        desfecho = null
        auditoria = null
        debate = null
        gravada = null
    }

    fun cancelarPedido() {
        controle?.cancelar()
    }
}

/** Retém estado e corrotinas de PesquisaTela e AuditoriaTela durante rotações da Activity. */
internal class PesquisaAuditoriaViewModel : ViewModel() {
    val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pesquisas = mutableMapOf<ChaveFichaDialogo, EstadoPesquisaDialogo>()
    private val auditorias = mutableMapOf<ChaveFichaDialogo, EstadoAuditoriaDialogo>()
    private var chaveAuditoriaAtiva: ChaveFichaDialogo? = null
    var rascunhosPendentes by mutableStateOf<List<Ficha>>(emptyList())
        private set

    fun drenarRascunhosPendentes(): List<Ficha> {
        val pendentes = rascunhosPendentes
        if (pendentes.isNotEmpty()) {
            rascunhosPendentes = emptyList()
        }
        return pendentes
    }

    fun pesquisaPara(ficha: Ficha): EstadoPesquisaDialogo = pesquisas.getOrPut(ChaveFichaDialogo(ficha.id, ficha.versao)) { EstadoPesquisaDialogo() }

    fun auditoriaPara(ficha: Ficha): EstadoAuditoriaDialogo {
        val chave = ChaveFichaDialogo(ficha.id, ficha.versao)
        val anterior = chaveAuditoriaAtiva
        if (anterior != null && anterior != chave) {
            auditorias[anterior]?.cancelarPedido()
        }
        chaveAuditoriaAtiva = chave
        return auditorias.getOrPut(chave) { EstadoAuditoriaDialogo() }
    }

    fun cancelarAuditoria(ficha: Ficha) {
        auditorias[ChaveFichaDialogo(ficha.id, ficha.versao)]?.cancelarPedido()
    }

    fun pesquisar(ficha: Ficha, coordenador: CoordenadorPesquisa) {
        val estado = pesquisaPara(ficha)
        if (estado.ocupado) return
        estado.ocupado = true
        val perguntado = estado.pedido
        escopo.launch {
            try {
                estado.pesquisa = coordenador.pesquisarEmIo(perguntado)
            } finally {
                estado.ocupado = false
            }
        }
    }

    fun atualizar(ficha: Ficha, coordenador: CoordenadorPesquisa, decisao: DecisaoReabertura) {
        val estado = pesquisaPara(ficha)
        if (estado.ocupado) return
        val texto = estado.taxa.trim().replace(',', '.')
        val nova = if (texto.isEmpty()) null else texto.toBigDecimalOrNull()
        if (texto.isNotEmpty() && nova == null) {
            estado.erroTaxa = "Taxa inválida: use um número, por exemplo 3,5."
            return
        }
        estado.erroTaxa = null
        estado.ocupado = true
        escopo.launch {
            try {
                estado.atualizacao = coordenador.atualizarEmIo(ficha, decisao, nova).getOrElse {
                    Reabertura(ficha, aviso = "Não foi possível atualizar agora. Nada foi substituído nem criado.")
                }
            } finally {
                estado.ocupado = false
            }
        }
    }

    fun preverAuditoria(ficha: Ficha, coordenador: CoordenadorPesquisa, falhaAoLer: String) {
        val estado = auditoriaPara(ficha)
        if (estado.ocupado || estado.gravando) return
        estado.ocupado = true
        estado.previa = null
        estado.limparResultados()
        estado.erro = ""
        val origemAtual = estado.origem
        escopo.launch {
            try {
                coordenador.preverEmIo(ficha, origemAtual)
                    .onSuccess { estado.previa = it }
                    .onFailure { estado.erro = falhaAoLer }
            } finally {
                estado.ocupado = false
            }
        }
    }

    fun consultarRevisor(ficha: Ficha, coordenador: CoordenadorPesquisa, proposta: PropostaRevisao, falhaAoLer: String) {
        val estado = auditoriaPara(ficha)
        if (estado.ocupado || estado.gravando) return
        val c = ControleRevisao()
        estado.controle = c
        estado.limparResultados()
        estado.erro = ""
        estado.ocupado = true
        val autorizacao = proposta.autorizar()
        escopo.launch {
            try {
                coordenador.consultarRevisorEmIo(autorizacao, c, ficha)
                    .onSuccess { r ->
                        estado.desfecho = r.desfecho
                        estado.auditoria = r.auditoria
                        if (r.leituraFalhou) {
                            estado.erro = "O parecer chegou, mas não foi possível conferir a revisão no aparelho. Nada foi alterado; peça de novo."
                        } else if (r.desfecho is DesfechoRevisao.Recebido && r.auditoria == null) {
                            estado.erro = "O parecer não corresponde à revisão atual e foi descartado."
                        }
                    }
                    .onFailure { estado.erro = falhaAoLer }
                estado.versao++
            } finally {
                estado.ocupado = false
                if (estado.controle === c) estado.controle = null
            }
        }
    }

    fun debaterPonto(
        ficha: Ficha,
        coordenador: CoordenadorPesquisa,
        proposta: PropostaRevisao,
        ponto: AchadoAuditoria,
        falhaNoDebate: String
    ) {
        val estado = auditoriaPara(ficha)
        if (estado.ocupado || estado.gravando) return
        val c = ControleRevisao()
        estado.controle = c
        estado.debate = null
        estado.erro = ""
        estado.ocupado = true
        val autorizacao = proporDebate(proposta, ponto).autorizar()
        escopo.launch {
            try {
                coordenador.debaterEmIo(autorizacao, c)
                    .onSuccess { estado.debate = it }
                    .onFailure { estado.erro = falhaNoDebate }
                estado.versao++
            } finally {
                estado.ocupado = false
                if (estado.controle === c) estado.controle = null
            }
        }
    }

    fun gravarCopia(
        ficha: Ficha,
        coordenador: CoordenadorPesquisa,
        auditoria: Auditoria,
        falhaAoGravar: String,
        falhaAoEntregar: String,
        persistirRascunho: suspend (Ficha) -> Unit = {}
    ) {
        val estado = auditoriaPara(ficha)
        if (estado.gravando || estado.ocupado) return
        estado.gravando = true
        estado.erro = ""
        escopo.launch {
            try {
                // A revisão é registrada na gravação: se a tela fechar no meio, o rascunho ainda tem de ser persistido.
                withContext(NonCancellable) {
                    coordenador.gravarCopiaEmIo(ficha, auditoria)
                        .onSuccess { r ->
                            if (r is Gravacao.Gravada) {
                                runCatching { persistirRascunho(r.rascunho) }
                                    .onSuccess {
                                        estado.gravada = r.rascunho
                                        rascunhosPendentes = rascunhosPendentes + r.rascunho
                                    }
                                    .onFailure { estado.erro = falhaAoEntregar }
                            } else if (r is Gravacao.Recusada) {
                                estado.erro = r.motivo
                            }
                        }
                        .onFailure { estado.erro = falhaAoGravar }
                }
            } finally {
                estado.gravando = false
                estado.versao++
            }
        }
    }

    override fun onCleared() {
        auditorias.values.forEach { it.cancelarPedido() }
        pesquisas.clear()
        auditorias.clear()
        chaveAuditoriaAtiva = null
        rascunhosPendentes = emptyList()
        escopo.cancel()
        super.onCleared()
    }
}

private tailrec fun Context.viewModelStoreOwner(): ViewModelStoreOwner? = when (this) {
    is ViewModelStoreOwner -> this
    is ContextWrapper -> baseContext.viewModelStoreOwner()
    else -> null
}

@Composable
internal fun obterPesquisaAuditoriaViewModel(): PesquisaAuditoriaViewModel {
    val owner = LocalContext.current.viewModelStoreOwner()
    return remember(owner) {
        if (owner != null) {
            ViewModelProvider(owner)[PesquisaAuditoriaViewModel::class.java]
        } else {
            PesquisaAuditoriaViewModel()
        }
    }
}

@Composable
internal fun DrenarRascunhosPendentes(vm: PesquisaAuditoriaViewModel, aoCriarRascunho: (Ficha) -> Unit) {
    val entregarAtual by rememberUpdatedState(aoCriarRascunho)
    val pendentes = vm.rascunhosPendentes
    LaunchedEffect(vm, pendentes) {
        if (pendentes.isNotEmpty()) {
            vm.drenarRascunhosPendentes().forEach { entregarAtual(it) }
        }
    }
}

/** Entrada da revisão: abre a pesquisa e a segunda opinião/auditoria em janelas de tela cheia. */
@Composable
fun AcessoPesquisaAuditoria(
    ficha: Ficha,
    repositorio: RepositorioRevisoes,
    cofre: Cofre,
    coordenadorPersonalizado: CoordenadorPesquisa? = null,
    persistirRascunho: suspend (Ficha) -> Unit = {},
    aoCriarRascunho: (Ficha) -> Unit
) {
    val coordenador = remember(repositorio, cofre, coordenadorPersonalizado) {
        coordenadorPersonalizado ?: CoordenadorPesquisa.nesteAparelho(repositorio, cofre)
    }
    val vm = obterPesquisaAuditoriaViewModel()
    DrenarRascunhosPendentes(vm, aoCriarRascunho)
    var janela by rememberSaveable { mutableStateOf(Janela.NENHUMA) }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TextButton(onClick = { janela = Janela.PESQUISA }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Pesquisar fontes")
        }
        TextButton(onClick = { janela = Janela.AUDITORIA }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Segunda opinião e auditoria")
        }
    }
    when (janela) {
        Janela.NENHUMA -> Unit
        Janela.PESQUISA -> TelaCheia(titulo = "Pesquisa de fontes", onFechar = { janela = Janela.NENHUMA }) {
            key(ficha.id, ficha.versao) { PesquisaTela(ficha, coordenador, aoCriarRascunho) }
        }
        Janela.AUDITORIA -> TelaCheia(
            titulo = "Segunda opinião e auditoria",
            onFechar = {
                vm.cancelarAuditoria(ficha)
                janela = Janela.NENHUMA
            }
        ) {
            key(ficha.id, ficha.versao) { AuditoriaTela(ficha, coordenador, persistirRascunho, aoCriarRascunho) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TelaCheia(titulo: String, onFechar: () -> Unit, conteudo: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onFechar,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text(titulo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    actions = {
                        TextButton(onClick = onFechar, modifier = Modifier.heightIn(min = 48.dp)) { Text("Fechar") }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                conteudo()
            }
        }
    }
}

/** Título de seção acessível com semântica de cabeçalho para TalkBack. */
@Composable
fun TituloSecao(
    texto: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    fontWeight: FontWeight? = FontWeight.Bold
) {
    Text(
        texto,
        modifier = modifier.then(Modifier.semantics { heading() }),
        style = style,
        fontWeight = fontWeight
    )
}

private fun simNao(valor: Boolean) = if (valor) "sim" else "não"

/** Barras rotuladas em Compose puro: sem rede, sem WebView. Cada barra traz série, data de referência, valor e unidade. */
@Composable
private fun GraficoHistorico(barras: List<BarraGrafico>) {
    if (barras.isEmpty()) {
        Text("Sem histórico observado para desenhar.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Histórico observado (dado oficial, não é projeção)", fontWeight = FontWeight.Bold)
        barras.forEach { b ->
            Text(b.rotulo)
            Barra(b.fracao)
        }
    }
}

@Composable
private fun Barra(fracao: Float) {
    Box(Modifier.fillMaxWidth().height(12.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fracao).height(12.dp).background(MaterialTheme.colorScheme.primary))
    }
}

/** M25: histórico lido nesta pesquisa. Vive só na tela. */
@Composable
private fun HistoricoPesquisado(h: HistoricoPeriodo) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(h.titulo, fontWeight = FontWeight.Bold)
        Text(h.resumo)
        h.linhas.forEach {
            Text(it.texto)
            it.fracao?.let { f -> Barra(f) }
        }
    }
}

/**
 * M24 + M25 + M26: critérios, histórico versus projeções, fontes com motivo e atualização em rascunho novo.
 * Rede e Room rodam em IO pelo coordenador (`…EmIo`); um pedido por vez, e o resultado só volta para esta tela.
 * Nada daqui grava revisão: o rascunho novo só é entregue a quem salva a ficha no toque do gerente.
 */
@Composable
fun PesquisaTela(ficha: Ficha, coordenador: CoordenadorPesquisa, aoCriarRascunho: (Ficha) -> Unit) {
    val vm = obterPesquisaAuditoriaViewModel()
    val estado = remember(vm, ficha.id, ficha.versao) { vm.pesquisaPara(ficha) }
    // Leituras do texto gravado: só JSON, sem Room nem rede. Lidas uma vez por versão, não a cada recomposição.
    val historico = remember(ficha.id, ficha.versao) { coordenador.historicoDo(ficha) }
    val barras = remember(historico) { barrasDoHistorico(historico) }
    val origens = remember(ficha.id, ficha.versao, ficha.dados) { linhasDeOrigem(ficha, ficha) }
    val folha = remember(ficha.id, ficha.versao, ficha.dados) { folhaDeFormulas(ficha) }

    TituloSecao("Pesquisa de fontes")
    Text("A pergunta define o que buscar. A consulta usa só termos do vocabulário público.")
    Campo("Pergunta para pesquisar", estado.pedido) { estado.pedido = it }
    Botao(if (estado.ocupado) "Aguarde…" else "Pesquisar fontes", enabled = !estado.ocupado) {
        vm.pesquisar(ficha, coordenador)
    }
    if (estado.ocupado) LinearProgressIndicator(Modifier.fillMaxWidth())

    estado.pesquisa?.let { r ->
        TituloSecao("Critérios de busca")
        if (r.aviso.isNotEmpty()) Text(r.aviso)
        r.questoes.forEach { Text("• ${it.questao.texto}") }
        Text(
            "Só fontes oficiais: ${simNao(r.restricoes.soOficiais)} · Sem projeções: ${simNao(r.restricoes.semProjecoes)} · " +
                "Período: ${r.restricoes.periodo?.let { "${it.inicio.year} a ${it.fim.year}" } ?: "não informado"}"
        )
        val separacao = separarHistoricoEProjecoes(r.questoes)
        val naoConsultadas = r.questoes.flatMap { it.naoConsultadas }.distinct()
        if (naoConsultadas.isNotEmpty()) {
            Text("Resultado parcial. Não consultadas: ${naoConsultadas.joinToString { nomeDaSerie(it) }}.", fontWeight = FontWeight.Bold)
        }
        TituloSecao("Histórico encontrado (fontes oficiais)")
        if (separacao.historico.isEmpty()) Text("Nenhum dado histórico incluído.")
        separacao.historico.forEach { Text(textoFonte(it)) }
        val series = separacao.historico.mapNotNull { historicoDoPeriodo(it.achado, r.restricoes.periodo) }
        if (series.isNotEmpty()) {
            TituloSecao("Histórico do período pesquisado")
            Text("Lido agora no SGS e não gravado no explicador. Só dado observado, sem meses futuros. Lacunas aparecem por mês.")
            series.forEach { HistoricoPesquisado(it) }
        }
        TituloSecao("Projeções e expectativas (não são dado observado)")
        if (separacao.projecoes.isEmpty()) Text("Nenhuma projeção incluída.")
        separacao.projecoes.forEach { Text(textoFonte(it)) }
        TituloSecao("Fontes e motivos")
        r.questoes.flatMap { it.decisoes }.forEach { Text("${it.motivo}\n${textoFonte(it.fonte)}") }
        r.questoes.forEach { q ->
            if (q.questao.normativa) {
                Text(
                    "Vigência: " + if (q.vigenciaConfirmada) {
                        "confirmada por fonte oficial."
                    } else {
                        "não confirmada. Não afirmar que a norma está em vigor."
                    }
                )
            }
            q.avisos.forEach { Text("Aviso: $it") }
            q.consultasSgs.forEach { Text("Consulta: $it") }
        }
    }

    TituloSecao("Histórico oficial gravado no explicador")
    Text("Dados observados e datados. Não são o valor de hoje.")
    if (historico.isEmpty()) Text("Nenhum indicador oficial gravado neste explicador.")
    historico.forEach { Text(textoHistorico(it)) }

    // M26 · metodologia: gráfico offline rotulado, origem de cada número e folha de fórmulas. Tudo do registro gravado.
    TituloSecao("Gráfico do histórico observado (funciona offline)")
    Text("Só dado oficial gravado, por série e data de referência. A escala de cada série é a dela. Projeção não entra neste gráfico: aparece só na pesquisa, em seção própria.")
    GraficoHistorico(barras)

    TituloSecao("Origem de cada número")
    if (origens.isEmpty()) Text("Nenhum número registrado neste explicador.")
    origens.forEach { Text(it.completa) }

    TituloSecao("Folha de fórmulas")
    folha.forEach { Text(it) }

    TituloSecao("Atualizar indicadores")
    Text("Atualizar cria um rascunho novo, sem aprovação. O explicador atual e a versão aprovada não mudam.")
    Campo("Nova taxa em % (só se o gerente informar)", estado.taxa, erro = estado.erroTaxa) {
        estado.taxa = it
        estado.erroTaxa = null
    }
    BotaoTerciario("Manter original", enabled = !estado.ocupado) { vm.atualizar(ficha, coordenador, DecisaoReabertura.MANTER) }
    BotaoSecundario("Comparar com os valores atuais", enabled = !estado.ocupado) { vm.atualizar(ficha, coordenador, DecisaoReabertura.COMPARAR) }
    Botao("Atualizar em rascunho novo", enabled = !estado.ocupado) { vm.atualizar(ficha, coordenador, DecisaoReabertura.ATUALIZAR) }

    estado.atualizacao?.let { a ->
        Text(a.aviso)
        a.falhas.forEach { Text("Falha: ${it.rotulo} (SGS ${it.codigo}). Nada foi substituído.") }
        a.variacoes.forEach { Text(it.texto()) }
        a.efeitos.forEach { Text(textoEfeito(it)) }
        a.rascunho?.let { novo ->
            if (estado.criadoId == novo.id) {
                Text("Rascunho novo criado (versão ${novo.versao}), não aprovado. O explicador atual e o aprovado não mudaram.")
            } else {
                Botao("Criar rascunho novo (não aprovado)", enabled = !estado.ocupado) {
                    if (estado.criadoId != novo.id) {
                        estado.criadoId = novo.id
                        aoCriarRascunho(novo)
                    }
                }
            }
        }
    }
}
