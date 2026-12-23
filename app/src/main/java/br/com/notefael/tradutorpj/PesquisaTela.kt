package br.com.notefael.tradutorpj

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/** Janelas de tela cheia abertas a partir do bloco Revisar/Fontes (M24–M28). */
private enum class Janela { NENHUMA, PESQUISA, AUDITORIA }

/** Entrada da revisão: abre a pesquisa e a segunda opinião/auditoria em janelas de tela cheia. */
@Composable
fun AcessoPesquisaAuditoria(ficha: Ficha, repositorio: RepositorioRevisoes, cofre: Cofre, aoCriarRascunho: (Ficha) -> Unit) {
    val coordenador = remember(repositorio, cofre) { CoordenadorPesquisa.nesteAparelho(repositorio, cofre) }
    var janela by remember { mutableStateOf(Janela.NENHUMA) }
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
        Janela.AUDITORIA -> TelaCheia(titulo = "Segunda opinião e auditoria", onFechar = { janela = Janela.NENHUMA }) {
            key(ficha.id, ficha.versao) { AuditoriaTela(ficha, coordenador, aoCriarRascunho) }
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
                        TextButton(onClick = onFechar) { Text("Fechar") }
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

/** Título de seção usado pelas telas de pesquisa e auditoria. */
@Composable
fun TituloSecao(texto: String) {
    Text(
        texto,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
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
    val escopo = rememberCoroutineScope()
    // Leituras do texto gravado: só JSON, sem Room nem rede. Lidas uma vez por versão, não a cada recomposição.
    val historico = remember(ficha.id, ficha.versao) { coordenador.historicoDo(ficha) }
    val barras = remember(historico) { barrasDoHistorico(historico) }
    val origens = remember(ficha.id, ficha.versao, ficha.dados) { origensDoExplicador(ficha) }
    val folha = remember(ficha.id, ficha.versao, ficha.dados) { folhaDeFormulas(ficha) }
    var pedido by remember { mutableStateOf("") }
    var pesquisa by remember { mutableStateOf<ResultadoPesquisa?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    var taxa by remember { mutableStateOf("") }
    var atualizacao by remember { mutableStateOf<Reabertura?>(null) }

    /** Id do rascunho já entregue: o mesmo rascunho não é criado duas vezes. */
    var criadoId by remember { mutableStateOf<String?>(null) }

    fun atualizar(decisao: DecisaoReabertura) {
        if (ocupado) return
        val texto = taxa.trim().replace(',', '.')
        val nova = if (texto.isEmpty()) null else texto.toBigDecimalOrNull()
        if (texto.isNotEmpty() && nova == null) {
            atualizacao = Reabertura(ficha, aviso = "Taxa inválida: use um número, por exemplo 3,5.")
            return
        }
        ocupado = true
        escopo.launch {
            try {
                atualizacao = coordenador.atualizarEmIo(ficha, decisao, nova).getOrElse {
                    Reabertura(ficha, aviso = "Não foi possível atualizar agora. Nada foi substituído nem criado.")
                }
            } finally {
                ocupado = false
            }
        }
    }

    TituloSecao("Pesquisa de fontes")
    Text("A pergunta define o que buscar. A consulta usa só termos do vocabulário público.")
    Campo("Pergunta para pesquisar", pedido) { pedido = it }
    Botao(if (ocupado) "Aguarde…" else "Pesquisar fontes") {
        if (!ocupado) {
            ocupado = true
            val perguntado = pedido
            escopo.launch {
                try {
                    pesquisa = coordenador.pesquisarEmIo(perguntado)
                } finally {
                    ocupado = false
                }
            }
        }
    }

    pesquisa?.let { r ->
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
    origens.forEach { Text("${it.campo}: ${it.valor} · ${it.origem.rotulo} · ${it.detalhe}") }

    TituloSecao("Folha de fórmulas")
    folha.forEach { Text(it) }

    TituloSecao("Atualizar indicadores")
    Text("Atualizar cria um rascunho novo, sem aprovação. O explicador atual e a versão aprovada não mudam.")
    Campo("Nova taxa em % (só se o gerente informar)", taxa) { taxa = it }
    Botao("Manter original") { atualizar(DecisaoReabertura.MANTER) }
    Botao("Comparar com os valores atuais") { atualizar(DecisaoReabertura.COMPARAR) }
    Botao("Atualizar em rascunho novo") { atualizar(DecisaoReabertura.ATUALIZAR) }

    atualizacao?.let { a ->
        Text(a.aviso)
        a.falhas.forEach { Text("Falha: ${it.rotulo} (SGS ${it.codigo}). Nada foi substituído.") }
        a.variacoes.forEach { Text(it.texto()) }
        a.efeitos.forEach { Text(textoEfeito(it)) }
        a.rascunho?.let { novo ->
            if (criadoId == novo.id) {
                Text("Rascunho novo criado (versão ${novo.versao}), não aprovado. O explicador atual e o aprovado não mudaram.")
            } else {
                Botao("Criar rascunho novo (não aprovado)") {
                    if (criadoId != novo.id) {
                        criadoId = novo.id
                        aoCriarRascunho(novo)
                    }
                }
            }
        }
    }
}
