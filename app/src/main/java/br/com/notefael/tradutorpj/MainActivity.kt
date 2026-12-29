package br.com.notefael.tradutorpj

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.*
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.webkit.*
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.api.Scope
import java.text.*
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    internal var compartilhamentoIntentPendente by mutableStateOf<IntentCompartilhadoPendente?>(null)
        private set
    private var tokenCompartilhamento = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            registrarIntentCompartilhamento(intent)
        }
        setContent { Aplicativo() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        registrarIntentCompartilhamento(intent)
    }

    private fun registrarIntentCompartilhamento(intent: Intent?) {
        val origem = origemAppDoCompartilhamento(this, referrer)
        val bruto = extrairCompartilhamento(intent, origemApp = origem) ?: return
        compartilhamentoIntentPendente = IntentCompartilhadoPendente(++tokenCompartilhamento, bruto)
    }

    internal fun limparIntentCompartilhamento(token: Long) {
        if (compartilhamentoIntentPendente?.token == token) {
            compartilhamentoIntentPendente = null
        }
    }
}

@Composable internal fun EfeitoManterTelaAcesa(window: Window, manterAcesa: Boolean) {
    DisposableEffect(window, manterAcesa) {
        if (manterAcesa) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

@Composable fun Botao(t: String, enabled: Boolean = true, acao: () -> Unit) {
    Button(acao, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) { Text(t) }
}

@Composable fun BotaoSecundario(t: String, enabled: Boolean = true, acao: () -> Unit) {
    OutlinedButton(acao, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) { Text(t) }
}

@Composable fun BotaoTerciario(
    t: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
    acao: () -> Unit
) {
    TextButton(acao, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) { Text(t) }
}

@Composable fun LinhaComPrefixoDecorativo(
    prefixo: String,
    texto: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    espacamento: Dp = 10.dp
) {
    Row(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(espacamento),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(prefixo, style = style, modifier = Modifier.clearAndSetSemantics {})
        Text(texto, style = style)
    }
}

@Composable fun BarraAcoesCartao(
    modifier: Modifier = Modifier,
    conteudo: @Composable FlowRowScope.() -> Unit
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = conteudo
    )
}

@Composable
internal fun TelaBoasVindas(
    aoEntrarChatGpt: () -> Unit,
    aoEntrarGemini: () -> Unit,
    aoContinuarOffline: () -> Unit,
    aoAbrirBibliotecaOffline: () -> Unit
) {
    Spacer(Modifier.height(20.dp))
    Surface(color = Color(0xff0d3b7a), contentColor = Color.White, shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.fillMaxWidth().padding(26.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            LinhaComPrefixoDecorativo("▂ ▅ ▇", "Tradutor PJ", style = MaterialTheme.typography.titleLarge)
            TituloSecao(
                "Explique números com clareza na frente do cliente",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
    listOf(
        "Peça por voz ou texto",
        "Contas com memória de cálculo e fonte oficial",
        "Biblioteca offline para reusar"
    ).forEach { item ->
        LinhaComPrefixoDecorativo("✓", item, Modifier.padding(6.dp))
    }
    Botao("Entrar com ChatGPT", acao = aoEntrarChatGpt)
    BotaoSecundario("Entrar com Gemini", acao = aoEntrarGemini)
    BotaoSecundario("Continuar offline", acao = aoContinuarOffline)
    BotaoTerciario("Abrir biblioteca offline", acao = aoAbrirBibliotecaOffline)
}

@Composable
internal fun CompositorInicio(
    pedido: String,
    ouvir: Boolean,
    modo: String,
    aoMudarPedido: (String) -> Unit,
    aoTentarDitar: () -> Unit,
    aoCancelarDitado: () -> Unit,
    aoEscolherModo: (String) -> Unit,
    aoConferir: () -> Unit
) {
    TituloSecao("Início", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Campo(if (ouvir) "Transcrição ao vivo" else "Peça um explicador por voz ou texto", pedido, true, f = aoMudarPedido)
    BotaoSecundario(if (ouvir) "Microfone ativo · Parar" else "Ditar pedido", acao = aoTentarDitar)
    if (ouvir) BotaoTerciario("Cancelar ditado", acao = aoCancelarDitado)
    Text("Modo preferido para novos pedidos")
    Escolha(listOf(SELECAO_AUTOMATICA) + MODOS_PEDIDO, modo, aoEscolherModo)
    Text("Automático escolhe pelo pedido. A preferência não é o modo desta conversa.", style = MaterialTheme.typography.bodySmall)
    Botao("Conferir pedido", acao = aoConferir)
}

@Composable fun Campo(
    t: String,
    v: String,
    multi: Boolean = false,
    erro: String? = null,
    apoio: String? = null,
    f: (String) -> Unit
) {
    OutlinedTextField(
        v,
        f,
        Modifier.fillMaxWidth(),
        label = { Text(t) },
        isError = erro != null,
        supportingText = if (erro != null || apoio != null) {
            {
                when {
                    erro != null && apoio != null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(erro, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(apoio)
                    }
                    erro != null -> Text(erro)
                    else -> Text(apoio!!)
                }
            }
        } else {
            null
        },
        minLines = if (multi)4 else 1,
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable fun Escolha(lista: List<String>, atual: String, f: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lista.forEach { FilterChip(it == atual, { f(it) }, { Text(it) }, Modifier.heightIn(min = 48.dp)) }
    }
}
fun String.busca() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

/** O ajuste parte da ficha anterior: só o pedido novo precisa de produto e texto. */
internal fun faltaParaGerar(ajustando: Boolean, produto: String, pedido: String) = !ajustando && (produto.isBlank() || pedido.isBlank())
internal fun textoInicialProduto(produto: String) = "Explique $produto para "

/** Só preenche o modelo inicial se o campo estiver vazio ou igual a um modelo automático, e nunca durante ditado ativo. */
internal fun pedidoAposEscolherProduto(
    pedidoAtual: String,
    produtoEscolhido: String,
    ouvindo: Boolean,
    catalogo: List<String> = produtos
): String? {
    if (ouvindo)return null
    val limpo = pedidoAtual.trim()
    val podePreencher = limpo.isEmpty() || catalogo.any { limpo == textoInicialProduto(it).trim() }
    return if (podePreencher)textoInicialProduto(produtoEscolhido) else null
}
internal data class ValidacaoConferencia(
    val erroPedido: String? = null,
    val erroProduto: String? = null,
    val erroReserva: String? = null,
    val fundoReserva: Double? = 0.0
) {
    val valido: Boolean get() = erroPedido == null && erroProduto == null && erroReserva == null
}

internal fun validarAjustePedido(ajuste: String): String? = if (ajuste.isBlank()) {
    "Descreva o que mudar ou escolha uma sugestão antes de gerar."
} else {
    null
}

internal fun validarTrocaCliente(clienteAtual: String, novoCliente: String): String? {
    val novo = Normalizer.normalize(novoCliente.trim(), Normalizer.Form.NFC).replace('\'', '’')
    if (novo.isEmpty()) return "Informe o nome do novo cliente."
    if (novo.length > 120) return "O nome do cliente deve ter no máximo 120 caracteres."
    if (novo.any { it in "<>\"\\`\n" }) return "Evite os caracteres <, >, \", \\, ` ou quebras de linha."
    val anterior = clienteAtual.trim()
    if (anterior.busca() == novo.busca()) return "Informe um cliente diferente do atual."
    return null
}

internal fun aplicarConteudoNaFicha(atual: Ficha, conteudo: Conteudo): String {
    val base = runCatching { JSONObject(atual.dadosDoLeitor()) }.getOrElse { JSONObject() }
    base.put("explicacao", conteudo.texto)
    conteudo.valores.forEach { (k, v) -> base.put(k, v) }
    return comVisualPreservado(atual.dados, base.toString())
}

/** Valida todos os campos de Confira antes de gerar de uma vez para exibir erros inline. */
internal fun validarConferencia(
    produto: String,
    pedido: String,
    reserva: String,
    tamanhoTotal: Int,
    ajustando: Boolean = false,
    maximo: Int = ComposicaoPedido.MAXIMO_PEDIDO
): ValidacaoConferencia {
    if (ajustando)return ValidacaoConferencia(fundoReserva = 0.0)
    val erroPedido = when {
        pedido.isBlank() -> "Descreva o pedido antes de gerar."
        tamanhoTotal > maximo -> "Pedido longo demais ($tamanhoTotal / $maximo). Resuma o texto."
        else -> null
    }
    val erroProduto = if (produto.isBlank())"Informe o produto." else null
    val fundo = if (produto == "Consórcio")reserva.replace(',', '.').trim().toDoubleOrNull() else 0.0
    val erroReserva = if (produto == "Consórcio" && (fundo == null || fundo !in 0.0..20.0))"Informe um valor entre 0% e 20%." else null
    return ValidacaoConferencia(erroPedido, erroProduto, erroReserva, fundo)
}
internal enum class AcaoErro { TENTAR_NOVAMENTE, ENTRAR, OUTRO_PROVEDOR, USAR_SALVO }

/** Garante no máximo um botão primário preenchido na tela de erro. */
internal fun acaoPrincipalErro(erro: ErroGeracao, provDesligado: Boolean, outroDesligado: Boolean): AcaoErro = when {
    (erro == ErroGeracao.LOGIN || erro == ErroGeracao.CONTA_EXCLUIDA) && !provDesligado -> AcaoErro.ENTRAR
    erro.tentarNovamente && !provDesligado -> AcaoErro.TENTAR_NOVAMENTE
    !outroDesligado -> AcaoErro.OUTRO_PROVEDOR
    !provDesligado -> AcaoErro.ENTRAR
    else -> AcaoErro.USAR_SALVO
}
internal fun rotuloVersaoApp(versionName: String?, textoAviso: String = aviso): String {
    val versao = versionName?.trim().orEmpty()
    val prefixo = if (versao.isNotEmpty())"Tradutor PJ $versao" else "Tradutor PJ"
    return "$prefixo · $textoAviso"
}
internal fun versaoInstalada(context: android.content.Context): String? = runCatching {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= 33) {
        pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, 0)
    }
    info.versionName
}.getOrNull()
internal fun reservaConfere(dados: String, fundo: Double) = kotlin.math.abs(JSONObject(dados).optDouble("reserva", 0.0) - fundo) < 1e-6
internal fun clienteDoPedido(pedido: String) = interpretarDitado(pedido).cliente.orEmpty()
internal class CamposDaFicha(val valor: String, val prazo: String, val taxa: String, val reserva: String)
internal fun camposDaFicha(f: Ficha): CamposDaFicha {
    val o = runCatching { JSONObject(f.dadosDoLeitor()) }.getOrElse { JSONObject() }
    return CamposDaFicha(o.optString("valor"), o.optString("prazo"), o.optString("taxa"), o.optString("reserva", "0"))
}

/** Atualiza ou insere uma ficha na lista em memória preservando `ORDER BY data DESC`. */
internal fun atualizarListaComFicha(lista: List<Ficha>, item: Ficha): List<Ficha> = (lista.filterNot { it.id == item.id } + item).sortedByDescending { it.data }

/** Remove todas as fichas do grupo preservando a ordem relativa restante. */
internal fun removerGrupoDaLista(lista: List<Ficha>, grupo: String): List<Ficha> = lista.filterNot { it.grupo == grupo }
internal val ALTURA_PREVIA_COMPARTILHAMENTO = 300.dp

/** Revisar e Apresentar mantêm o leitor fixo ocupando a tela; Compartilhar rola verticalmente. */
internal fun telaComLeitorFixo(tela: String, temFicha: Boolean): Boolean = temFicha && tela in listOf("Revisar", "Apresentar")
internal fun telaCompartilharRolavel(tela: String, temFicha: Boolean): Boolean = temFicha && tela == "Compartilhar com o cliente"

/** Persiste rascunho novo no Room do processo, sem reter a Activity nem o escopo de Compose. */
private fun persistidorDeRascunho(bib: Biblioteca): suspend (Ficha) -> Unit = { item ->
    if (!item.aprovada) Biblioteca.emOrdem { bib.dao.gravar(item) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainActivity.Aplicativo() {
    val ctx = this
    val bib = remember { Biblioteca.doProcesso(ctx) }
    val persistirRascunho = remember(bib) { persistidorDeRascunho(bib) }
    val cofre = remember { Cofre(ctx) }
    val scope = rememberCoroutineScope()
    var tela by rememberSaveable { mutableStateOf(TELA_BOAS_VINDAS) }
    var prov by remember { mutableStateOf(GPT) }
    var tema by remember { mutableStateOf("Sistema") }
    var formato by remember { mutableStateOf("PDF") }
    var lista by remember { mutableStateOf(listOf<Ficha>()) }
    var lixeira by remember { mutableStateOf(listOf<Ficha>()) }
    var operandoLixeira by remember { mutableStateOf(false) }
    val guardaLixeira = remember { GuardaReentrada { operandoLixeira = it } }
    val snackbarHostState = remember { SnackbarHostState() }
    var fila by remember { mutableStateOf(listOf<Ficha>()) }
    var ficha by remember { mutableStateOf<Ficha?>(null) }
    val pedidoEstado = rememberSaveable { mutableStateOf("") }
    var pedido by pedidoEstado
    var produto by rememberSaveable { mutableStateOf("") }
    var produtoManual by rememberSaveable { mutableStateOf("") } // só seleção ou edição do usuário; o que o texto sugere não entra aqui
    var cliente by rememberSaveable { mutableStateOf("") }
    var valor by rememberSaveable { mutableStateOf("") }
    var prazo by rememberSaveable { mutableStateOf("") }
    var taxa by rememberSaveable { mutableStateOf("") }
    var reserva by rememberSaveable { mutableStateOf("2") }
    var materiaisNoPedido by rememberSaveable { mutableStateOf("") } // só o que o gerente incluiu em Materiais; ver blocoDoPedido
    var ajuste by rememberSaveable { mutableStateOf("") }
    var avisoAjuste by rememberSaveable { mutableStateOf("") } // o que falta informar em "Ajustar pedido"
    var reescrita by rememberSaveable { mutableStateOf("") } // pedido fixo de "Reescrever só o texto"; ajuste igual a ele não muda número
    var busca by rememberSaveable { mutableStateOf("") }
    var filtro by rememberSaveable { mutableStateOf("Todos") }
    var modo by rememberSaveable { mutableStateOf(modoPersistido(null)) }
    var modoManual by rememberSaveable { mutableStateOf("") }
    var trocaPendente by rememberSaveable { mutableStateOf("") }
    var instrucaoTravada by rememberSaveable { mutableStateOf("") }
    var textoTravado by rememberSaveable { mutableStateOf("") }
    var fichaId by rememberSaveable { mutableStateOf("") }
    var sessaoFicha by rememberSaveable { mutableStateOf("") }
    var sessaoControles by rememberSaveable { mutableStateOf("") }
    var sessaoBase by rememberSaveable { mutableStateOf("") }
    val posicaoCapitulos = rememberSaveable(fichaId) { mutableStateOf<String?>(null) }
    val edicoesCapitulos = rememberSaveable(fichaId) { mutableStateOf("{}") }
    var abrirCompartilharCapitulos by rememberSaveable(fichaId) { mutableStateOf(false) }
    var revisaoId by rememberSaveable { mutableStateOf("") }
    var origem by rememberSaveable { mutableStateOf(TELA_BIBLIOTECA) }
    var jaRestaurou by rememberSaveable { mutableStateOf(false) }
    var favoritos by remember { mutableStateOf(setOf<String>()) }
    var colecoes by remember { mutableStateOf(EstadoColecoes()) }
    var colecoesIlegiveis by remember { mutableStateOf(false) } // valor salvo não se lê: a tela não grava por cima
    var ordenacaoBiblioteca by remember { mutableStateOf(OrdenacaoBiblioteca()) }
    var situacaoFiltro by rememberSaveable { mutableStateOf("Aprovados") }
    var colecaoFiltroId by rememberSaveable { mutableStateOf<String?>(null) }
    var desdeFiltro by rememberSaveable { mutableStateOf("") }
    var somenteFavoritosFiltro by rememberSaveable { mutableStateOf(false) }
    var folhaFiltrosAberta by rememberSaveable { mutableStateOf(false) }
    var criarColecaoAberto by rememberSaveable { mutableStateOf(false) }
    var navegou by remember { mutableStateOf(false) }
    val saindo = remember { mutableStateOf(false) }
    var erro by remember { mutableStateOf(ErroGeracao.MONTAGEM) }
    var detalhe by remember { mutableStateOf("") }
    var erroMateriais by remember { mutableStateOf(false) } // a ficha não ficou ligada aos materiais; a tela de erro diz isso
    var correcao by remember { mutableStateOf<Pair<String, String>?>(null) }
    val pedidos = remember { Pedidos() }
    var trabalho by remember { mutableStateOf<Job?>(null) }
    val ouvirEstado = remember { mutableStateOf(false) }
    var ouvir by ouvirEstado
    val sessaoEstado = remember { mutableStateOf(SessaoDitado()) }
    var painelDitado by remember { mutableStateOf(PainelDitado("", "", "", "", "", emptyList(), emptyList())) }
    var manuais by rememberSaveable { mutableStateOf(emptyList<CampoConferido>()) } // campos editados à mão nesta conferência; sobrevivem à rotação e zeram ao conferir
    var confirmar by rememberSaveable { mutableStateOf(false) }
    var retomar by remember { mutableStateOf(false) }
    var conectado by remember { mutableStateOf(false) }
    var gemDesligado by remember { mutableStateOf(false) }
    var gptDesligado by remember { mutableStateOf(false) }
    var historicoAberto by rememberSaveable { mutableStateOf(false) }
    var linhasHistorico by remember { mutableStateOf<List<LinhaHistorico>?>(null) }
    var escolhasHistorico by remember { mutableStateOf(listOf<String>()) }
    var diferencasHistorico by remember { mutableStateOf<List<ValorAlterado>?>(null) }
    var vistaHistorico by remember { mutableStateOf<RevisaoVista?>(null) }
    fun fecharHistorico() {
        historicoAberto = false
        revisaoId = ""
        escolhasHistorico = emptyList()
        diferencasHistorico = null
        vistaHistorico = null
    }
    var painelRevisao by remember { mutableStateOf<PainelRevisao?>(null) }
    var conferenciaExplicita by remember(ficha?.id, ficha?.dados) { mutableStateOf(false) }
    var validacaoConferencia by remember { mutableStateOf(ValidacaoConferencia()) }
    fun desligado(nome: String) = if (nome == GEM)gemDesligado else gptDesligado
    val fala = remember { if (android.os.Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx))SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else null }
    DisposableEffect(Unit) { onDispose { fala?.destroy() } }
    fun avisoCurto(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()
    fun preferir(k: String, v: String) {
        scope.launch(Dispatchers.IO) { bib.dao.definir(Preferencia(k, v)) }
    }
    val regras = remember {
        CadernoDeRegras(scope, { bib.dao.preferencias().firstOrNull { it.chave == CHAVE_REGRAS }?.valor }, bib.dao::definir)
    }
    LaunchedEffect(Unit) { regras.carregar() }
    fun guardarLocal(item: Ficha) {
        if (item.aprovada)return
        // UNDISPATCHED entra na fila na ordem das chamadas; NonCancellable não perde o que já está na fila.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { Biblioteca.emOrdem { bib.dao.gravar(item) } }
            lista = atualizarListaComFicha(lista, item)
        }
    }
    fun abrirFicha(item: Ficha, destino: String, de: String) {
        if (item.id != fichaId) {
            fecharHistorico()
        }
        origem = de
        saindo.value = false
        navegou = true
        ficha = item
        fichaId = item.id
        cliente = item.cliente
        val entrada = if (de == TELA_INICIO)OrigemAcesso.INICIO else OrigemAcesso.BIBLIOTECA
        tela = telaDeAcesso(entrada, item.aprovada, destino)
    }
    var duplicandoModelo by remember { mutableStateOf(false) }
    var erroClienteDetalhe by remember(ficha?.id) { mutableStateOf<String?>(null) }
    var trocandoCliente by remember { mutableStateOf(false) }
    var apagandoDetalhe by remember { mutableStateOf(false) }
    var restaurandoRevisao by remember { mutableStateOf(false) }
    val guardaTrocarCliente = remember { GuardaReentrada { trocandoCliente = it } }
    val guardaApagarDetalhe = remember { GuardaReentrada { apagandoDetalhe = it } }
    val guardaRestaurarRevisao = remember { GuardaReentrada { restaurandoRevisao = it } }
    fun restaurarRevisao(fichaAtual: Ficha, revisaoAlvoId: String) {
        if (!guardaRestaurarRevisao.entrar()) return
        scope.launch {
            try {
                val nova = withContext(NonCancellable) {
                    Biblioteca.emOrdem {
                        val novaId = UUID.randomUUID().toString()
                        val restaurada = Historico(bib.revisoes, fichaAtual.grupo) { novaId }.restaurarComoRascunho(revisaoAlvoId)
                        val origemFicha = bib.dao.porId(revisaoAlvoId)
                        val dadosRestaurados = origemFicha?.dados ?: aplicarConteudoNaFicha(fichaAtual, restaurada.conteudo)
                        val maxVersao = maxOf(
                            fichaAtual.versao,
                            bib.dao.maiorVersaoDoGrupo(fichaAtual.grupo) ?: 0
                        )
                        val copia = Ficha(
                            id = novaId,
                            grupo = fichaAtual.grupo,
                            produto = origemFicha?.produto ?: fichaAtual.produto,
                            cliente = origemFicha?.cliente ?: fichaAtual.cliente,
                            versao = maxVersao + 1,
                            dados = dadosRestaurados,
                            data = System.currentTimeMillis(),
                            aprovada = false
                        )
                        bib.dao.gravar(copia)
                        copia
                    }
                }
                lista = atualizarListaComFicha(lista, nova)
                ficha = nova
                fichaId = nova.id
                cliente = nova.cliente
                fecharHistorico()
                saindo.value = false
                tela = "Revisar"
                avisoCurto("Revisão restaurada como novo rascunho v${nova.versao}.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                avisoCurto(e.message ?: "Não foi possível restaurar a revisão.")
            } finally {
                guardaRestaurarRevisao.liberar()
            }
        }
    }
    fun abrirModeloInicial(modelo: Ficha, de: String) {
        if (!entraEmApresentacao(modelo.aprovada))return
        if (modelo.id != fichaId) {
            fecharHistorico()
        }
        origem = de
        saindo.value = false
        navegou = true
        ficha = modelo
        fichaId = modelo.id
        cliente = modelo.cliente
        tela = "Apresentar"
    }
    fun duplicarModeloInicial(modelo: Ficha, de: String) {
        if (duplicandoModelo)return
        duplicandoModelo = true
        scope.launch {
            val r = try {
                withContext(Dispatchers.IO) { Biblioteca.emOrdem { bib.reusarNoAcervo(CaminhoReuso.REUTILIZAR_ESTRUTURA, modelo) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ResultadoReuso.Recusado("Não foi possível duplicar o modelo. Nada foi alterado.")
            } finally {
                duplicandoModelo = false
            }
            when (r) {
                is ResultadoReuso.Criado -> {
                    lista = atualizarListaComFicha(lista, r.ficha)
                    abrirFicha(r.ficha, "Revisar", de)
                }
                is ResultadoReuso.Recusado -> avisoCurto(r.motivo)
                ResultadoReuso.DoZero -> Unit
            }
        }
    }

    /** Fora da ficha aberta, o snapshot da WebView não grava nem cria outra versão (D7, H9). */
    fun deixouFicha() = ignorarSnapshotDaFicha(saindo.value, tela)
    fun definirFila(passo: PassoFila, importadas: List<Ficha> = emptyList()) {
        val ids = filaApos(fila.map { it.id }, passo)
        val fonte = if (passo is PassoFila.Importou)importadas else fila
        fila = ids.mapNotNull { id -> fonte.find { it.id == id } }
    }
    fun seguirContinuidade(item: Ficha, acao: AcaoContinuidade) {
        if (item.id != fichaId) {
            fecharHistorico()
        }
        origem = TELA_BIBLIOTECA
        saindo.value = false
        navegou = true
        ficha = item
        fichaId = item.id
        cliente = item.cliente
        definirFila(PassoFila.AbriuFicha(item.id))
        tela = if (acao == AcaoContinuidade.ABRIR && entraEmApresentacao(item.aprovada))"Apresentar" else telaDeAcesso(OrigemAcesso.BIBLIOTECA, item.aprovada, acao.destino)
    }
    fun guardarColecoes(e: EstadoColecoes) {
        if (colecoesIlegiveis) {
            avisoCurto(AVISO_COLECOES_ILEGIVEIS)
            return
        }
        colecoes = e
        preferir(CHAVE_COLECOES, gravarColecoes(e))
    }
    var acesso by remember { mutableStateOf<Pair<Servico, Long>?>(null) }
    fun cancelarAcesso() {
        acesso?.let { cofre.sessoes.cancelar(it.first, it.second) }
        acesso = null
    }
    fun entrar(nome: String, token: String, validade: Long, id: Long, refreshToken: String? = null) {
        if (!cofre.sessoes.concluir(servico(nome), id, token, validade, refreshToken))return
        acesso = null
        prov = nome
        preferir("ia", nome)
        conectado = true
        navegou = true
        tela = if (retomar)"Confira antes de gerar" else TELA_INICIO
        retomar = false
    }
    fun falhou(causa: Throwable? = null) {
        val pendente = acesso
        if (causa is LoginRecusado && pendente != null) {
            cofre.sessoes.recusar(pendente.first, pendente.second)
            acesso = null
            conectado = cofre.ativo(prov)
        } else {
            cancelarAcesso()
        }
        if (causa is ContaExcluida)erro = ErroGeracao.CONTA_EXCLUIDA
        erroMateriais = false
        tela = if (retomar)"Erro" else TELA_BOAS_VINDAS
        avisoCurto(
            when (causa) {
                is LoginRecusado -> "Acesso recusado. Nada foi conectado."
                is ContaExcluida -> ErroGeracao.CONTA_EXCLUIDA.texto(GEM)
                else -> "O login não terminou. Tente entrar de novo."
            }
        )
    }
    LaunchedEffect(Unit) {
        val prefs = withContext(Dispatchers.IO) { bib.dao.preferencias().associate { it.chave to it.valor } }
        tema = prefs["tema"] ?: tema
        formato = prefs["formato"] ?: formato
        prov = prefs["ia"] ?: prov
        gemDesligado = prefs["gem"] == "off"
        gptDesligado = prefs["gpt"] == "off"
        favoritos = lerFavoritos(prefs[CHAVE_FAVORITOS])
        val colecoesLidas = lerColecoesOuNulo(prefs[CHAVE_COLECOES])
        colecoesIlegiveis = colecoesLidas == null
        colecoes = colecoesLidas ?: EstadoColecoes()
        ordenacaoBiblioteca = lerOrdenacao(prefs[CHAVE_ORDENACAO_BIBLIOTECA])
        conectado = cofre.ativo(prov)
        val carregadas = withContext(Dispatchers.IO) { bib.carregarInicial() to bib.dao.lixeira() }
        lista = carregadas.first
        lixeira = carregadas.second
        if (!jaRestaurou) {
            if (!navegou) {
                modo = modoPersistido(prefs[CHAVE_MODO])
                tela = destinoInicial(cofre.sessoes.estado(servico(prov)), lista.isEmpty())
            }
            jaRestaurou = true
        } else {
            val disponiveis = combinarComModelosIniciais(lista)
            val aplicada = retomar(Retomada(tela, fichaId, revisaoId, busca, origem), disponiveis.associate { it.id to it.aprovada })
            tela = aplicada.tela
            fichaId = aplicada.fichaId
            revisaoId = aplicada.revisaoId
            busca = aplicada.busca
            origem = aplicada.origem
            ficha = if (tela in TELAS_DE_FICHA)disponiveis.find { it.id == fichaId } else ficha
            if (revisaoId.isNotBlank())historicoAberto = true
        }
    }
    SideEffect { ficha?.let { fichaId = it.id } }
    LaunchedEffect(ficha?.id, revisaoId) {
        val id = revisaoId
        val grupo = ficha?.grupo ?: return@LaunchedEffect
        if (id.isBlank()) {
            vistaHistorico = null
            return@LaunchedEffect
        }
        val vista = runCatching { withContext(Dispatchers.IO) { vistaReaberta(Historico(bib.revisoes, grupo), id) } }.getOrNull()
        if (revisaoId == id && ficha?.grupo == grupo) {
            vistaHistorico = vista
            if (vista == null)avisoCurto("Não foi possível reabrir essa revisão.")
        }
    }
    LaunchedEffect(chavesDoPainel(tela, ficha)) {
        val atual = ficha
        if (tela != "Revisar" || atual == null)return@LaunchedEffect
        val grupo = atual.grupo
        val id = atual.id
        val datas = (lista.filter { it.grupo == grupo } + atual).associate { it.id to it.data }
        val painel = runCatching {
            withContext(Dispatchers.IO) {
                val h = Historico(bib.revisoes, grupo)
                val revs = h.revisoes()
                val linhas = linhasDoHistorico(revs, datas, runCatching { h.aprovada()?.id }.getOrNull())
                val ultima = revs.lastOrNull()
                val anterior = ultima?.let { u -> u.origemId?.let { oid -> revs.find { it.id == oid } } ?: revs.dropLast(1).lastOrNull() }
                val diff = if (ultima != null && anterior != null)valoresAlterados(h.comparar(anterior, ultima)) else emptyList()
                painelDaRevisao(atual.dados, linhas, diff)
            }
        }.getOrElse { painelDaRevisao(atual.dados, emptyList(), emptyList()) }
        if (ficha?.id == id && tela == "Revisar")painelRevisao = painel
    }
    LaunchedEffect(tela, ficha?.id, ficha?.aprovada) {
        val atual = ficha
        if (tela == "Apresentar" && atual != null && !entraEmApresentacao(atual.aprovada))tela = "Revisar"
    }
    fun google(token: String?) {
        val id = acesso?.takeIf { it.first == Servico.GEMINI }?.second ?: return
        if (token == null) {
            falhou()
            return
        }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { verificarGoogle(token) }
                entrar(GEM, token, System.currentTimeMillis() + 15 * 60_000L, id)
            } catch (e: Exception) {
                falhou(e)
            }
        }
    }
    val auth = remember { Identity.getAuthorizationClient(ctx) }
    val consentir = rememberLauncherForActivityResult(StartIntentSenderForResult()) { r ->
        runCatching { google(auth.getAuthorizationResultFromIntent(r.data).accessToken) }.onFailure { falhou() }
    }
    fun login(nome: String) {
        if (!loginRealLiberado(ctx.packageName)) {
            avisoCurto("Versão de teste, sem login real. Início e a biblioteca seguem offline.")
            navegou = true
            if (tela !in ABAS_PRINCIPAIS)tela = TELA_INICIO
            return
        }
        if (desligado(nome)) {
            avisoCurto("$nome desativado após recusa de acesso.")
            return
        }
        cancelarAcesso()
        val id = cofre.sessoes.iniciar(servico(nome))
        acesso = servico(nome) to id
        retomar = tela == "Erro"
        tela = "Conectando"
        if (nome == GPT) {
            trabalho = scope.launch {
                try {
                    val token = withContext(Dispatchers.IO) {
                        loginCodex { uri ->
                            runOnUiThread {
                                runCatching { abrirUrlOAuthNoNavegador(ctx, uri) }.onFailure { falhou() }
                            }
                        }
                    }
                    entrar(GPT, token.token, token.validade, id, token.refreshToken)
                } catch (e: Exception) {
                    if (isActive)falhou(e)
                }
            }
        } else {
            val req = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("email"), Scope("https://www.googleapis.com/auth/generative-language"))).build()
            auth.authorize(req).addOnSuccessListener {
                if (it.hasResolution())consentir.launch(IntentSenderRequest.Builder(it.pendingIntent!!).build()) else google(it.accessToken)
            }.addOnFailureListener { falhou() }
        }
    }
    val portabilidadeVm = obterPortabilidadeViewModel()
    val previaPortavel = portabilidadeVm.previaPortavel
    val substituirConflitosPortavel = portabilidadeVm.substituirConflitos
    val restaurarDaLixeiraPortavel = portabilidadeVm.restaurarDaLixeira
    var revisaoMeuJeito by rememberSaveable { mutableStateOf(0) }
    var mensagemPortavelTexto by rememberSaveable { mutableStateOf<String?>(null) }
    var mensagemPortavelErro by rememberSaveable { mutableStateOf(false) }
    fun definirMensagemPortavel(texto: String?, erro: Boolean = false) {
        mensagemPortavelTexto = texto
        mensagemPortavelErro = texto != null && erro
    }
    val mensagemPortavel = mensagemPortavelTexto?.let { MensagemPortabilidade(it, mensagemPortavelErro) }
    var fasePortavel by remember { mutableStateOf(FasePortabilidade.OCIOSA) }
    val controlePortavel = remember { ControlePortabilidade(aoMudarFase = { fasePortavel = it }) }
    var entregaPortavel by remember { mutableStateOf<EntregaExportacaoPortavel?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            entregaPortavel?.limpar()
            entregaPortavel = null
        }
    }
    val exportar = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val entrega = entregaPortavel
        entregaPortavel = null
        if (uri == null) {
            entrega?.limpar()
            return@rememberLauncherForActivityResult
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                controlePortavel.executar(FasePortabilidade.EXPORTANDO) {
                    val r = withContext(Dispatchers.IO) {
                        runCatching {
                            if (entrega != null) {
                                exportarEntregaPreparadaPara(ctx, bib, uri, entrega)
                            } else {
                                exportarBibliotecaPara(ctx, bib, uri)
                            }
                        }
                    }
                    val resultado = r.getOrElse { ResultadoExportacao.Falhou("Falha ao exportar. Nada foi alterado no acervo.") }
                    definirMensagemPortavel(mensagemExportacao(resultado), erro = resultado is ResultadoExportacao.Falhou)
                }
            } finally {
                entrega?.limpar()
            }
        }
    }
    val importar = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) {
            definirFila(PassoFila.TerminouOuCancelou)
            return@rememberLauncherForActivityResult
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            controlePortavel.executar(FasePortabilidade.LENDO_PREVIA) {
                val r = withContext(Dispatchers.IO) { runCatching { lerPreviaDoArquivo(ctx, bib, uri) } }
                r.onSuccess {
                    portabilidadeVm.definirPrevia(it)
                    definirMensagemPortavel(null)
                }.onFailure {
                    portabilidadeVm.limparPrevia()
                    definirMensagemPortavel(mensagemFalhaLeitura(it), erro = true)
                }
            }
        }
    }
    var recarregarPortavel by rememberSaveable { mutableStateOf(0) }
    val compartilhamentoVm = obterReceberCompartilhamentoViewModel()
    var expandirMateriais by rememberSaveable { mutableStateOf(0) }
    var abaMateriaisSolicitada by rememberSaveable { mutableStateOf<AbaMateriais?>(null) }
    var avisoBaseCompartilhamento by rememberSaveable { mutableStateOf<String?>(null) }
    var avisoBaseCompartilhamentoErro by rememberSaveable { mutableStateOf(false) }
    val intentCompartilhado = compartilhamentoIntentPendente
    LaunchedEffect(intentCompartilhado?.token) {
        val atual = intentCompartilhado ?: return@LaunchedEffect
        if (atual.token <= compartilhamentoVm.ultimoTokenProcessado) {
            limparIntentCompartilhamento(atual.token)
            return@LaunchedEffect
        }
        compartilhamentoVm.ultimoTokenProcessado = atual.token
        val lote = withContext(Dispatchers.IO) {
            prepararCompartilhamento(ctx, atual.bruto)
        }
        compartilhamentoVm.definirLote(lote)
        limparIntentCompartilhamento(atual.token)
    }
    fun confirmarPortabilidade(substituir: Boolean, restaurarDaLixeira: Boolean = false) {
        val p = portabilidadeVm.previaPortavel ?: return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            controlePortavel.executar(FasePortabilidade.RESTAURANDO) {
                val r = withContext(Dispatchers.IO) {
                    runCatching { restaurarNaBiblioteca(bib, p, true, substituir, restaurarDaLixeira) }
                }.getOrElse { ResultadoRestauracao.Falhou("Não foi possível gravar. O acervo anterior foi mantido.") }
                portabilidadeVm.limparPrevia()
                definirMensagemPortavel(mensagemResultado(r), erro = r is ResultadoRestauracao.Falhou)
                // Favoritar ou mexer em coleção grava o conjunto da tela: sem recarregar, apagaria o que acabou de entrar.
                if (r is ResultadoRestauracao.Restaurada) {
                    val (acervo, naLixeira) = withContext(Dispatchers.IO) { bib.acervoLocal() to bib.dao.lixeira() }
                    lista = acervo.fichas
                    lixeira = naLixeira
                    favoritos = acervo.favoritos
                    colecoes = acervo.colecoes
                    colecoesIlegiveis = acervo.colecoesIlegiveis
                    regras.carregar()
                    recarregarPortavel++
                }
            }
        }
    }
    val telaAtual = rememberUpdatedState(tela)
    fun iniciarExportacaoPortavel() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var abrirSeletor = false
            controlePortavel.executar(FasePortabilidade.PREPARANDO_EXPORTACAO) {
                entregaPortavel?.limpar()
                entregaPortavel = null
                val preparo = withContext(Dispatchers.IO) {
                    runCatching { prepararExportacaoBiblioteca(ctx, bib) }
                        .getOrElse { PreparoExportacao.Bloqueado(mensagemFalhaExportacao(it)) }
                }
                when (preparo) {
                    is PreparoExportacao.Pronto -> if (telaAtual.value == "Configurações") {
                        val novaEntrega = withContext(Dispatchers.IO) {
                            EntregaExportacaoPortavel.criar(preparo.pacote, ctx.cacheDir)
                        }
                        if (telaAtual.value == "Configurações") {
                            entregaPortavel?.limpar()
                            entregaPortavel = novaEntrega
                            definirMensagemPortavel(null)
                            abrirSeletor = true
                        } else {
                            novaEntrega.limpar()
                        }
                    } else {
                        preparo.pacote.bytesUtf8Preparados = null
                    }
                    is PreparoExportacao.Bloqueado -> definirMensagemPortavel(preparo.motivo, erro = true)
                }
            }
            if (abrirSeletor) {
                runCatching { exportar.launch("Tradutor-PJ.json") }.onFailure {
                    entregaPortavel?.limpar()
                    entregaPortavel = null
                }
            }
        }
    }
    fun soltarDitado(fim: FimCaptura) {
        val atual = sessaoEstado.value
        if (!atual.ouvindo) {
            ouvirEstado.value = false
            return
        }
        val encerrada = encerrarCaptura(atual, fim)
        sessaoEstado.value = encerrada
        pedidoEstado.value = encerrada.texto
        ouvirEstado.value = false
        fala?.cancel()
        avisoDeFim(fim)?.let { avisoCurto(it) }
    }
    fun abrirMicrofone() {
        val rec = fala ?: return
        if (!ctx.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        if (!telaOuveDitado(telaAtual.value))return
        sessaoEstado.value = iniciarCaptura(pedidoEstado.value)
        ouvirEstado.value = true
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(r: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(i: Int, b: Bundle?) {}
            override fun onError(i: Int) {
                if (!sessaoEstado.value.ouvindo)return
                val fim = fimPorErro(i) ?: return
                soltarDitado(fim)
            }
            override fun onPartialResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                val atual = aplicarParcial(sessaoEstado.value, t)
                sessaoEstado.value = atual
                pedidoEstado.value = atual.texto
            }
            override fun onResults(b: Bundle?) {
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                val atual = aplicarFinal(sessaoEstado.value, t)
                sessaoEstado.value = atual
                pedidoEstado.value = atual.texto
                ouvirEstado.value = atual.ouvindo
            }
        })
        val escuta = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR").putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        if (runCatching { rec.startListening(escuta) }.isFailure)soltarDitado(FimCaptura.INTERRUPCAO)
    }
    val microfone = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        val bloqueio = bloqueioParaGravar(fala != null, true, ok)
        if (bloqueio != null) {
            avisoCurto(mensagemDitado(bloqueio))
            return@rememberLauncherForActivityResult
        }
        abrirMicrofone()
    }
    fun tentarDitar() {
        if (ouvirEstado.value) {
            soltarDitado(FimCaptura.PARAR)
            return
        }
        if (fala == null || Build.VERSION.SDK_INT < 31) {
            avisoCurto(mensagemDitado(BloqueioDitado.SEM_RECONHECIMENTO))
            return
        }
        if (Build.VERSION.SDK_INT < 33) {
            avisoCurto(mensagemDitado(BloqueioDitado.SEM_IDIOMA))
            return
        }
        val consulta = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        fala.checkRecognitionSupport(
            consulta,
            ctx.mainExecutor,
            object : RecognitionSupportCallback {
                override fun onSupportResult(support: RecognitionSupport) {
                    if (!telaOuveDitado(telaAtual.value) || !ctx.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
                    if (!ptBrInstalado(support.installedOnDeviceLanguages)) {
                        avisoCurto(mensagemDitado(BloqueioDitado.SEM_IDIOMA))
                        return
                    }
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        abrirMicrofone()
                    } else {
                        microfone.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
                override fun onError(error: Int) {
                    if (!telaOuveDitado(telaAtual.value))return
                    avisoCurto(mensagemDitado(BloqueioDitado.SEM_IDIOMA))
                }
            }
        )
    }
    fun mudarPedido(novo: String) {
        val atual = sessaoEstado.value
        if (!atual.ouvindo) {
            pedidoEstado.value = novo
            return
        }
        val editada = editarCaptura(atual, novo)
        sessaoEstado.value = editada
        pedidoEstado.value = editada.texto
    }
    DisposableEffect(ctx) {
        val obs = LifecycleEventObserver { _, evento -> if (evento == Lifecycle.Event.ON_PAUSE)soltarDitado(FimCaptura.PAUSA) }
        ctx.lifecycle.addObserver(obs)
        onDispose { ctx.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(tela) { if (!telaOuveDitado(tela))soltarDitado(FimCaptura.PAUSA) }
    fun conferir() {
        if (sessaoEstado.value.ouvindo)soltarDitado(FimCaptura.PAUSA)
        val painel = leituraDaConferencia(produtoManual, pedido)
        val lido = camposInferidos(painel, clienteDoPedido(pedido))
        produto = painel.produto
        valor = lido.valor
        prazo = lido.prazo
        taxa = lido.taxa
        reserva = lido.reserva
        cliente = lido.cliente
        manuais = emptyList()
        painelDitado = painel
        validacaoConferencia = ValidacaoConferencia()
        tela = "Confira antes de gerar"
    }
    fun refazerConferencia(novo: String) {
        if (novo == pedido)return
        val painel = leituraDaConferencia(produtoManual, novo)
        val depois = camposInferidos(painel, clienteDoPedido(novo))
        val t = trocarInferidos(CamposInferidos(cliente, valor, prazo, taxa, reserva), manuais, depois)
        pedido = novo
        produto = painel.produto
        cliente = t.cliente
        valor = t.valor
        prazo = t.prazo
        taxa = t.taxa
        reserva = t.reserva
        painelDitado = painel
    }
    fun limparTroca() {
        modoManual = ""
        trocaPendente = ""
        instrucaoTravada = ""
        textoTravado = ""
    }
    fun gerarAgora(exigirAjuste: Boolean = false) {
        val anterior = ficha
        val emAjuste = exigirAjuste || tela == "Ajustar pedido"
        if (emAjuste) {
            val erroAjuste = validarAjustePedido(ajuste)
            if (erroAjuste != null || anterior == null) {
                avisoAjuste = erroAjuste ?: "Nenhuma versão anterior encontrada para ajustar."
                tela = "Ajustar pedido"
                return
            }
        }
        val ajustando = emAjuste || (anterior != null && ajuste.isNotBlank())
        val soTexto = ajustando && ajuste == reescrita
        // O pedido de reescrita cita trechos com números: não é pedido de número novo.
        val numeros = if (!ajustando || soTexto) {
            LeituraDoAjuste.SoTexto
        } else {
            numerosDoAjuste(ajuste, anterior!!.produto, runCatching { conteudoDe(registroPlano(anterior.dados)).valores }.getOrDefault(emptyMap()))
        }
        if (numeros is LeituraDoAjuste.Falta) {
            avisoAjuste = numeros.pergunta
            tela = "Ajustar pedido"
            return
        }
        avisoAjuste = ""
        val fundoPrevio = if (produto == "Consórcio" && !ajustando)reserva.replace(',', '.').trim().toDoubleOrNull() else 0.0
        val corpo = if (ajustando)pedido else textoEnviado(pedido, efeitoNaTela(modo, pedido, produto, valor, prazo, taxa, modoManual, instrucaoTravada, textoTravado).plano)
        val texto = "$corpo\nUse prioritariamente os campos conferidos abaixo.\nProduto: $produto\nCliente: $cliente\nValor: $valor\nMeses: $prazo\nTaxa: $taxa\nReserva: ${fundoPrevio ?: 0.0}%\nAjuste: $ajuste" + (if (materiaisNoPedido.isBlank())"" else "\n" + materiaisNoPedido)
        val validacao = validarConferencia(produto, pedido, reserva, texto.length, ajustando)
        if (!validacao.valido) {
            validacaoConferencia = validacao
            return
        }
        validacaoConferencia = ValidacaoConferencia()
        val fundo = validacao.fundoReserva ?: 0.0
        val tipo = if (ajustando)anterior!!.produto else produto
        // Só o toque em "Gerar nova versão" conta como correção: tentar de novo não repete, e mudança de número não vira regra.
        if (exigirAjuste && !soTexto && numeros !is LeituraDoAjuste.Numeros) regras.mudar { it.registrarCorrecao(ajuste, tipo) }
        val grupo = anterior?.grupo ?: UUID.randomUUID().toString()
        val provedor = prov
        val doPedido = if (ajustando) emptyMap() else numerosDoPedido(tipo, valor, prazo, taxa)
        pedidos.ativar(grupo)
        val corrente = pedidos.iniciar()
        // Materiais só seguem no pedido quando o texto vai inteiro; num ajuste eles não são enviados.
        val materiaisNoEnvio = !ajustando && materiaisNoPedido.isNotBlank()
        detalhe = ""
        erroMateriais = false
        correcao = null
        tela = "Gerando"
        trabalho = scope.launch {
            try {
                var corrigido: Desfecho.AguardandoRevisao? = null
                val conversa = when {
                    !ajustando -> null
                    numeros is LeituraDoAjuste.Numeros -> Ajuste.MudarNumeros(ajuste, numeros.novos)
                    else -> Ajuste.SoLinguagem(ajuste)
                }
                val memoria = regras.gravadas()
                if (memoria == null)avisoCurto(AVISO_REGRAS_ILEGIVEIS)
                val (gerados, origem) = withContext(Dispatchers.IO) {
                    val origem = anterior?.let { registrarRevisao(bib.revisoes, grupo, it.id, it.dados) }
                    val envio = if (conversa != null)Historico(bib.revisoes, grupo).contextoDoAjuste(origem!!, conversa) else texto
                    DesempenhoApp.atual.marcar(MarcoDesempenho.PROVEDOR_INICIO)
                    val respostaGerada = geracaoDoBuild(
                        envio,
                        provedor,
                        cofre,
                        tipo,
                        Opcoes(
                            maximoPedido = if (ajustando)MAXIMO_CONTEXTO else ComposicaoPedido.MAXIMO_PEDIDO,
                            cancelado = { !isActive },
                            conferir = when {
                                !ajustando -> conferirNumerosDoPedido(doPedido)
                                soTexto -> {
                                    val constantes = conferirConstantes(origem!!.conteudo, conversa)
                                    val numerosDoTexto = conferirNumerosDaReescrita(registroPlano(anterior!!.dados))
                                    val conferencia: (JSONObject) -> Diagnostico? = { o -> constantes(o) ?: numerosDoTexto(o) }
                                    conferencia
                                }
                                else -> conferirConstantes(origem!!.conteudo, conversa)
                            },
                            amostra = lerMeuJeito(ctx.noBackupFilesDir).paraEnvio,
                            regras = memoria?.textoParaPedido(tipo, grupo).orEmpty(),
                            aoCorrigir = { corrigido = it }
                        )
                    )
                    DesempenhoApp.atual.marcar(MarcoDesempenho.PROVEDOR_FIM)
                    respostaGerada to origem
                }
                if (!pedidos.aceitar(corrente))return@launch
                if (tipo == "Consórcio" && !ajustando)require(reservaConfere(gerados, fundo))
                val informados = when {
                    !ajustando -> doPedido.keys + if (tipo == "Consórcio") setOf("reserva") else emptySet()
                    else -> informadosDoRegistro(registroPlano(anterior!!.dados))?.plus((numeros as? LeituraDoAjuste.Numeros)?.novos?.keys.orEmpty())
                }
                val dados = if (informados == null) gerados else marcarInformados(gerados, informados)
                val nova = Ficha(grupo = grupo, produto = tipo, cliente = (if (ajustando)anterior!!.cliente else cliente).ifBlank { "Dados ilustrativos" }, versao = maxOf(anterior?.versao ?: 0, lista.filter { it.grupo == grupo }.maxOfOrNull { it.versao } ?: 0) + 1, dados = dados)
                withContext(Dispatchers.IO) {
                    if (conversa != null) {
                        Historico(bib.revisoes, grupo) { nova.id }.ajustar(origem!!, conversa, conteudoDe(JSONObject(dados)))
                    } else {
                        registrarRevisao(bib.revisoes, grupo, nova.id, dados)
                        // Última etapa antes da ficha: o vínculo troca o rascunho. Se outra gravação falhasse depois, a nova tentativa
                        // perderia a marca de conversa temporária. Se o vínculo falhar, a ficha não é salva.
                        vincularMateriaisDaGeracao(repositorioDeMateriais(ctx), grupo, fichaNova = anterior == null, materiaisNoEnvio = materiaisNoEnvio)
                    }
                }
                correcao = corrigido?.let { nova.id to it.diagnosticoInicial.texto() }
                definirFila(PassoFila.TerminouOuCancelou)
                ficha = nova
                guardarLocal(nova)
                if (anterior == null)materiaisNoPedido = ""
                if (soTexto) {
                    ajuste = ""
                    reescrita = ""
                }
                saindo.value = false
                tela = "Revisar"
            } catch (e: Exception) {
                if (!isActive)return@launch
                erro = erroDeGeracao(e)
                erroMateriais = e is FalhaVinculoMateriais
                if (e is RascunhoBloqueado)detalhe = "Rascunho bloqueado depois de ${e.desfecho.tentativas} correção(ões): ${e.desfecho.diagnosticoInicial.texto()}. Nada foi salvo. Volte e ajuste o pedido."
                if (erro == ErroGeracao.LOGIN || erro == ErroGeracao.CONTA_EXCLUIDA || erro == ErroGeracao.PROVEDOR_DESATIVADO) {
                    cofre.sessoes.revogar(servico(provedor))
                    conectado = false
                }
                if (erro == ErroGeracao.PROVEDOR_DESATIVADO) {
                    if (provedor == GEM) {
                        gemDesligado = true
                        preferir("gem", "off")
                    } else {
                        gptDesligado = true
                        preferir("gpt", "off")
                    }
                }
                tela = "Erro"
            }
        }
    }
    fun abrirHistorico() {
        linhasHistorico = null
        escolhasHistorico = emptyList()
        diferencasHistorico = null
        vistaHistorico = null
        historicoAberto = true
    }
    LaunchedEffect(historicoAberto, ficha?.grupo, ficha?.id) {
        val atual = ficha
        if (!historicoAberto || atual == null)return@LaunchedEffect
        val grupo = atual.grupo
        val datas = (lista.filter { it.grupo == grupo } + atual).associate { it.id to it.data }
        val carregado = runCatching {
            withContext(Dispatchers.IO) {
                val h = Historico(bib.revisoes, grupo)
                linhasDoHistorico(h.revisoes(), datas, h.aprovada()?.id)
            }
        }.getOrElse { emptyList() }
        if (historicoAberto && ficha?.grupo == grupo)linhasHistorico = carregado
    }
    fun voltar() {
        if (tela == "Apresentar") {
            if (sessaoControles.isNotBlank())sessaoControles = conservarControles(sessaoControles, PassoApresentacao.SAIR)
        }
        if (historicoAberto) {
            fecharHistorico()
            return
        }
        saindo.value = true
        soltarDitado(FimCaptura.PAUSA)
        cancelarAcesso()
        trabalho?.cancel()
        pedidos.cancelar()
        val abandono = tela == "Revisar" || tela == "Detalhe"
        val atualFicha = ficha
        if (atualFicha != null && ehModeloInicial(atualFicha)) {
            tela = voltarDeModeloInicial(tela, origem)
            revisaoId = ""
            if (tela !in TELAS_DE_FICHA) {
                ficha = null
                ajuste = ""
            }
            return
        }
        // A reescrita nasce na aba Revisão: cancelar ou voltar do erro leva de volta a ela.
        if (ajuste.isNotBlank() && ajuste == reescrita && (tela == "Gerando" || tela == "Erro")) {
            ajuste = ""
            reescrita = ""
            tela = "Revisar"
            return
        }
        val proxima = voltarSemCopia(Retomada(tela, atualFicha?.id ?: fichaId, revisaoId, busca, origem), retomar, atualFicha != null && ajuste.isNotBlank())
        tela = proxima.tela
        revisaoId = proxima.revisaoId
        if (tela !in TELAS_DE_FICHA && tela != "Confira antes de gerar" && tela != "Novo explicador" && tela != "Gerando" && tela != "Erro" && tela != "Conectando") {
            ficha = null
            ajuste = ""
        }
        if (abandono && tela in ABAS_PRINCIPAIS)definirFila(PassoFila.TerminouOuCancelou)
    }
    BackHandler(tela !in ABAS_PRINCIPAIS && tela != TELA_BOAS_VINDAS) { voltar() }
    val escuro = tema == "Escuro" || tema == "Sistema" && isSystemInDarkTheme()
    val cores = coresDoApp(escuro)
    val aberta = ficha
    // Editar ou aprovar mantém o id: sem comparar também os dados, a apresentação reaplicaria valores antigos.
    val baseAberta = remember(aberta) { aberta?.let(::baseDaSessao) }
    if (aberta != null && baseAberta != null && sessaoBase != baseAberta) {
        sessaoBase = baseAberta
        sessaoFicha = aberta.id
        sessaoControles = runCatching { aberta.dadosDoLeitor() }.getOrDefault("")
    }
    val aprovadaNaTela = aberta?.aprovada == true
    val apresentar = barrasDaTela(tela, aprovadaNaTela) == BarrasSistema.IMERSIVA
    val manterAcesa = manterTelaAcesa(tela, aprovadaNaTela)
    val chrome = chromeDaApresentacao(tela, aprovadaNaTela)
    DisposableEffect(apresentar, escuro) {
        val bars = WindowInsetsControllerCompat(window, window.decorView)
        bars.isAppearanceLightStatusBars = !escuro
        bars.isAppearanceLightNavigationBars = !escuro
        if (apresentar) {
            bars.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
    EfeitoManterTelaAcesa(window, manterAcesa)
    MaterialTheme(colorScheme = cores) {
        Surface(Modifier.fillMaxSize(), color = cores.background, contentColor = cores.onSurface) {
            val f = ficha
            val ver = tela in listOf("Apresentar", "Compartilhar com o cliente") && f != null
            val leitorFixo = telaComLeitorFixo(tela, f != null)
            val compartilharRolavel = telaCompartilharRolavel(tela, f != null)
            val abas = tela in ABAS_PRINCIPAIS
            val corRascunho = corDeRascunho(escuro)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    key(tela) {
                        if (tela == "Revisar" && f != null) {
                            var abaRevisar by rememberSaveable(f.id) { mutableStateOf(AbaRevisar.PREVIA) }
                            var aprovando by remember(f.id) { mutableStateOf(false) }
                            val guardaAprovacao = remember(f.id) { GuardaReentrada { aprovando = it } }
                            var web by remember { mutableStateOf<WebViewIsolada?>(null) }
                            var dadosEstaveis by remember(f.id) { mutableStateOf(f.dados) }
                            var falhaLeitor by remember(f.id) { mutableStateOf("") }
                            var reabertura by remember(f.id) { mutableIntStateOf(0) }
                            var editandoTexto by rememberSaveable(f.id) { mutableStateOf(false) }
                            var explicacaoEditada by rememberSaveable(f.id) { mutableStateOf("") }
                            var riscoEditado by rememberSaveable(f.id) { mutableStateOf("") }
                            var fonteEditada by rememberSaveable(f.id) { mutableStateOf("") }
                            var erroExplicacao by rememberSaveable(f.id) { mutableStateOf<String?>(null) }
                            var erroRisco by rememberSaveable(f.id) { mutableStateOf<String?>(null) }
                            var erroFonte by rememberSaveable(f.id) { mutableStateOf<String?>(null) }
                            val laudoRevisao = if (chrome.laudo)laudoParaRevisao(f.produto, f.dados) else null
                            val avisoCorrecao = correcao?.takeIf { it.first == f.id && !f.aprovada }
                            val apontamentos = remember(f.dados, f.aprovada, editandoTexto, explicacaoEditada, riscoEditado) {
                                when {
                                    editandoTexto -> revisarEscrita(explicacaoEditada, riscoEditado)
                                    f.aprovada -> emptyList()
                                    else -> runCatching {
                                        registroPlano(f.dados).let { revisarEscrita(it.optString("explicacao"), it.optString("risco")) }
                                    }.getOrDefault(emptyList())
                                }
                            }
                            fun iniciarEdicaoTexto() {
                                val plano = runCatching { registroPlano(f.dados) }.getOrNull() ?: return
                                explicacaoEditada = plano.optString("explicacao")
                                riscoEditado = plano.optString("risco")
                                fonteEditada = plano.optString("fonte")
                                erroExplicacao = null
                                erroRisco = null
                                erroFonte = null
                                editandoTexto = true
                            }
                            fun salvarEdicaoTexto() {
                                when (val res = aplicarEdicaoDeTexto(f, explicacaoEditada, riscoEditado, fonteEditada)) {
                                    is ResultadoEdicaoTexto.Invalido -> {
                                        erroExplicacao = res.erroExplicacao
                                        erroRisco = res.erroRisco
                                        erroFonte = res.erroFonte
                                    }
                                    is ResultadoEdicaoTexto.Sucesso -> {
                                        val salvo = res.ficha
                                        editandoTexto = false
                                        erroExplicacao = null
                                        erroRisco = null
                                        erroFonte = null
                                        if (salvo != f) {
                                            dadosEstaveis = salvo.dados
                                            ficha = salvo
                                            fichaId = salvo.id
                                            guardarLocal(salvo)
                                            scope.launch(Dispatchers.IO) {
                                                runCatching { registrarRevisao(bib.revisoes, salvo.grupo, salvo.id, salvo.dados) }
                                            }
                                            web = null
                                            reabertura++
                                        }
                                    }
                                }
                            }
                            val indicadorRevisao = indicadorAbaRevisao(laudoRevisao, avisoCorrecao != null || apontamentos.isNotEmpty())
                            val grupoAcao = grupoAcaoRevisar(f.aprovada, laudoRevisao, conferenciaExplicita, chrome.compartilhar)
                            fun transitarRevisar(destino: String) {
                                if (!podeExportarOuApresentar(f.aprovada, destino)) {
                                    tela = "Revisar"
                                    return
                                }
                                f.verificar()
                                val leitor = web ?: run {
                                    avisoCurto("Aguarde o carregamento do explicador.")
                                    return
                                }
                                leitor.capturar { raw ->
                                    runCatching {
                                        val dados = org.json.JSONArray("[${raw ?: throw IllegalStateException()}]").getString(0)
                                        validar(JSONObject(dados))
                                        if (webViewJsonEquivalente(dados, f.dadosDoLeitor())) {
                                            tela = destino
                                        } else {
                                            val copia = rascunhoDaAlteracao(f, dados, System.currentTimeMillis(), UUID.randomUUID().toString())
                                            if (copia != null) {
                                                ficha = copia
                                                guardarLocal(copia)
                                            }
                                            tela = "Revisar"
                                        }
                                    }.onFailure { avisoCurto("Aguarde o carregamento do explicador.") }
                                }
                            }
                            fun aprovarAgora() {
                                if (!guardaAprovacao.entrar())return
                                val atual = web
                                if (atual == null) {
                                    guardaAprovacao.liberar()
                                    avisoCurto("Aguarde o carregamento do explicador.")
                                    return
                                }
                                val base = f
                                atual.capturar { raw ->
                                    val dados = runCatching { org.json.JSONArray("[${raw ?: throw IllegalStateException()}]").getString(0).also { validar(JSONObject(it)) } }.getOrNull()
                                    if (dados == null) {
                                        guardaAprovacao.liberar()
                                        avisoCurto("Aguarde o carregamento do explicador.")
                                        return@capturar
                                    }
                                    val gravado = comVisualPreservado(base.dados, dados)
                                    val laudoSalvo = laudoParaRevisao(base.produto, gravado)
                                    if (laudoSalvo != null && !podeAprovar(laudoSalvo.classificacao, conferenciaExplicita)) {
                                        guardaAprovacao.liberar()
                                        avisoCurto("Inconsistência impede aprovar. Não há liberação manual.")
                                        return@capturar
                                    }
                                    val agora = if (fila.isEmpty())System.currentTimeMillis() else base.data
                                    val congelado = runCatching { congelar(base, dados, agora) }.getOrElse {
                                        guardaAprovacao.liberar()
                                        avisoCurto("Não consegui salvar. Tente de novo.")
                                        return@capturar
                                    }
                                    scope.launch {
                                        runCatching {
                                            withContext(Dispatchers.IO) {
                                                Biblioteca.emOrdem { bib.aprovarCongelado(congelado) }
                                            }
                                        }.onSuccess {
                                            lista = atualizarListaComFicha(lista, congelado.ficha)
                                            definirFila(PassoFila.Aprovou)
                                            ficha = fila.firstOrNull() ?: congelado.ficha
                                            guardaAprovacao.liberar()
                                            avisoCurto("Aprovado e salvo na biblioteca")
                                        }.onFailure {
                                            guardaAprovacao.liberar()
                                            avisoCurto("Não consegui salvar. Tente de novo.")
                                        }
                                    }
                                }
                            }
                            // H10: em paisagem o leitor fica ao lado; cabeçalho, revisão e ações empilhados o deixariam sem altura.
                            val config = LocalConfiguration.current
                            val lado = config.screenWidthDp > config.screenHeightDp
                            val barraTopo: @Composable () -> Unit = {
                                Surface(color = cores.background, contentColor = cores.onSurface) {
                                    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                                        if (packageName.endsWith(".qa")) {
                                            Text("TESTE LOCAL · Dados fictícios", color = cores.primary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                                        }
                                        FlowRow(
                                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            TextButton(onClick = { voltar() }, modifier = Modifier.heightIn(min = 48.dp).align(Alignment.CenterVertically)) { Text("← Voltar") }
                                            Text(
                                                f.produto,
                                                modifier = Modifier.weight(1f).align(Alignment.CenterVertically),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Surface(
                                                modifier = Modifier.align(Alignment.CenterVertically),
                                                color = cores.surfaceContainerHighest,
                                                shape = RoundedCornerShape(999.dp)
                                            ) {
                                                Text(
                                                    rotuloSeloRevisar(f.aprovada, f.versao),
                                                    color = if (f.aprovada)cores.primary else corRascunho,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                        PrimaryTabRow(selectedTabIndex = if (abaRevisar == AbaRevisar.PREVIA)0 else 1, containerColor = cores.background) {
                                            Tab(
                                                selected = abaRevisar == AbaRevisar.PREVIA,
                                                onClick = { abaRevisar = AbaRevisar.PREVIA },
                                                modifier = Modifier.heightIn(min = 48.dp),
                                                text = { Text("Prévia", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                            )
                                            Tab(
                                                selected = abaRevisar == AbaRevisar.REVISAO,
                                                onClick = { abaRevisar = AbaRevisar.REVISAO },
                                                modifier = Modifier.heightIn(min = 48.dp).semantics {
                                                    contentDescription = when (indicadorRevisao) {
                                                        IndicadorRevisao.BLOQUEIO -> "Revisão, inconsistência bloqueia aprovação"
                                                        IndicadorRevisao.ATENCAO -> "Revisão, atenção necessária"
                                                        IndicadorRevisao.NENHUM -> "Revisão"
                                                    }
                                                },
                                                text = {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Text("Revisão", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        when (indicadorRevisao) {
                                                            IndicadorRevisao.BLOQUEIO -> Text("!", color = cores.error, fontWeight = FontWeight.ExtraBold)
                                                            IndicadorRevisao.ATENCAO -> Box(Modifier.size(8.dp).background(corRascunho, RoundedCornerShape(50)))
                                                            IndicadorRevisao.NENHUM -> Unit
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            val barraAcao: @Composable () -> Unit = {
                                if (falhaLeitor.isEmpty()) {
                                    Surface(color = cores.surface, contentColor = cores.onSurface, tonalElevation = 2.dp) {
                                        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).imePadding()) {
                                            HorizontalDivider()
                                            if (chrome.laudo && !f.aprovada) {
                                                avisoSemConferencia(f.produto)?.let {
                                                    Text(it, color = corRascunho, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                                                }
                                            }
                                            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                                when (grupoAcao) {
                                                    GrupoAcaoRevisar.ConferirAntesDeAprovar -> Botao("Conferi esta revisão") { conferenciaExplicita = true }
                                                    GrupoAcaoRevisar.AprovarRascunho -> Botao(rotuloAprovar(aprovando), enabled = !aprovando) { aprovarAgora() }
                                                    GrupoAcaoRevisar.BloqueadoPorInconsistencia -> Text(
                                                        "Inconsistência impede aprovar. Não há liberação manual.",
                                                        color = cores.error,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    is GrupoAcaoRevisar.Aprovado -> {
                                                        if (grupoAcao.podeCompartilhar) {
                                                            FlowRow(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                                            ) {
                                                                Button(
                                                                    onClick = { transitarRevisar("Apresentar") },
                                                                    modifier = Modifier.heightIn(min = 52.dp),
                                                                    shape = RoundedCornerShape(16.dp)
                                                                ) { Text("Apresentar") }
                                                                OutlinedButton(
                                                                    onClick = { transitarRevisar("Compartilhar com o cliente") },
                                                                    modifier = Modifier.heightIn(min = 52.dp),
                                                                    shape = RoundedCornerShape(16.dp)
                                                                ) { Text("Compartilhar") }
                                                            }
                                                        } else {
                                                            Botao("Apresentar") { transitarRevisar("Apresentar") }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            val abaDeRevisao: @Composable () -> Unit = {
                                Column(
                                    Modifier.fillMaxSize().background(cores.background).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (laudoRevisao != null) {
                                        Text(
                                            textoLaudo(laudoRevisao),
                                            color = when (laudoRevisao.classificacao) {
                                                ClassificacaoConferencia.Verificado -> cores.primary
                                                ClassificacaoConferencia.RevisaoNecessaria -> corRascunho
                                                ClassificacaoConferencia.Inconsistencia -> cores.error
                                            }
                                        )
                                    }
                                    avisoCorrecao?.let {
                                        Text("Correção automática aplicada (${it.second}). Confira antes de aprovar.", color = corRascunho)
                                    }
                                    AvisoDeEscrita(
                                        apontamentos,
                                        corRascunho,
                                        if (chrome.edicao && fila.isEmpty() && !editandoTexto) {
                                            {
                                                reescrita = pedidoDeReescrita(apontamentos)
                                                ajuste = reescrita
                                                gerarAgora()
                                            }
                                        } else {
                                            null
                                        },
                                        aoEditarTexto = if (chrome.edicao && fila.isEmpty() && !editandoTexto) {
                                            { iniciarEdicaoTexto() }
                                        } else {
                                            null
                                        }
                                    )
                                    if (editandoTexto) {
                                        EditorTextoRevisao(
                                            explicacao = explicacaoEditada,
                                            risco = riscoEditado,
                                            fonte = fonteEditada,
                                            erroExplicacao = erroExplicacao,
                                            erroRisco = erroRisco,
                                            erroFonte = erroFonte,
                                            onExplicacao = {
                                                explicacaoEditada = it
                                                erroExplicacao = null
                                            },
                                            onRisco = {
                                                riscoEditado = it
                                                erroRisco = null
                                            },
                                            onFonte = {
                                                fonteEditada = it
                                                erroFonte = null
                                            },
                                            onSalvar = { salvarEdicaoTexto() },
                                            onCancelar = {
                                                editandoTexto = false
                                                erroExplicacao = null
                                                erroRisco = null
                                                erroFonte = null
                                            }
                                        )
                                    }
                                    if (chrome.notas) {
                                        val p = painelRevisao
                                        if (p == null) {
                                            Text("Carregando revisão…")
                                        } else {
                                            Text("Revisão ativa", fontWeight = FontWeight.Bold)
                                            Text(p.ativa)
                                            Text("Comparação com a anterior", fontWeight = FontWeight.Bold)
                                            Text(p.comparacao)
                                            Text("Memória", fontWeight = FontWeight.Bold)
                                            Text(p.memoria)
                                            if (!editandoTexto) {
                                                Text("Fontes", fontWeight = FontWeight.Bold)
                                                Text(p.fontes)
                                                Text("Riscos", fontWeight = FontWeight.Bold)
                                                Text(p.riscos)
                                            }
                                        }
                                        AcessoPesquisaAuditoria(f, bib.revisoes, cofre, persistirRascunho = persistirRascunho) { guardarLocal(it) }
                                    }
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (chrome.edicao && fila.isEmpty() && !editandoTexto) {
                                            TextButton(onClick = { iniciarEdicaoTexto() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Editar texto") }
                                        }
                                        if (!f.aprovada) {
                                            if (chrome.edicao && fila.isEmpty()) {
                                                TextButton(onClick = { tela = "Ajustar pedido" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ajustar pedido") }
                                            }
                                        } else {
                                            if (chrome.edicao && fila.isEmpty()) {
                                                TextButton(onClick = {
                                                    val campos = camposDaFicha(f)
                                                    cliente = f.cliente
                                                    produto = f.produto
                                                    produtoManual = f.produto
                                                    valor = campos.valor
                                                    prazo = campos.prazo
                                                    taxa = campos.taxa
                                                    reserva = campos.reserva
                                                    pedido = "Explique " + produto
                                                    ajuste = ""
                                                    avisoAjuste = ""
                                                    tela = "Ajustar pedido"
                                                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Criar nova versão") }
                                            }
                                        }
                                        if (chrome.historico) {
                                            TextButton(
                                                onClick = { abrirHistorico() },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) { Text("Histórico de revisões") }
                                        }
                                    }
                                }
                            }
                            Scaffold(
                                modifier = Modifier.fillMaxSize(),
                                containerColor = cores.background,
                                contentColor = cores.onSurface,
                                contentWindowInsets = WindowInsets.safeDrawing,
                                topBar = { if (!lado) barraTopo() },
                                bottomBar = { if (!lado) barraAcao() }
                            ) { innerPadding ->
                                Row(Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
                                    Box(Modifier.weight(1f).fillMaxHeight()) {
                                        Box(Modifier.fillMaxSize()) {
                                            key(f.id, f.aprovada) {
                                                if (falhaLeitor.isNotEmpty()) {
                                                    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                        Text(falhaLeitor)
                                                        Botao(if (f.aprovada)"Reabrir versão aprovada" else "Reabrir último rascunho estável") {
                                                            falhaLeitor = ""
                                                            web = null
                                                            reabertura++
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
                                                                falhaLeitor = "Não foi possível abrir o explicador."
                                                                return@LaunchedEffect
                                                            }
                                                            if (ficha?.id != item.id || ficha?.aprovada != item.aprovada)return@LaunchedEffect
                                                            val html = documentoDeAbertura(lido)
                                                            if (html == null) {
                                                                falhaLeitor = "O arquivo aprovado não está no aparelho. Nada foi regenerado."
                                                            } else {
                                                                htmlAberto = html
                                                            }
                                                        }
                                                        val html = htmlAberto
                                                        if (html == null) {
                                                            Box(Modifier.fillMaxSize().padding(18.dp)) { Text("Abrindo explicador…") }
                                                        } else {
                                                            AndroidView(
                                                                factory = { c ->
                                                                    WebViewIsolada(c).also { leitor ->
                                                                        web = leitor
                                                                        leitor.abrir(html, aoReceberSnapshot = { raw ->
                                                                            runCatching { org.json.JSONArray("[$raw]").getString(0).also { validar(JSONObject(it)) } }
                                                                                .onSuccess { dados ->
                                                                                    if (!webViewJsonEquivalente(dados, dadosEstaveis)) {
                                                                                        dadosEstaveis = dados
                                                                                        if (!deixouFicha()) {
                                                                                            val copia = rascunhoDaAlteracao(f, dados, System.currentTimeMillis(), UUID.randomUUID().toString())
                                                                                            if (copia != null) {
                                                                                                ficha = copia
                                                                                                guardarLocal(copia)
                                                                                            } else if (!f.aprovada) {
                                                                                                val atualizada = f.copy(dados = comVisualPreservado(f.dados, dados))
                                                                                                ficha = atualizada
                                                                                                guardarLocal(atualizada)
                                                                                            }
                                                                                        }
                                                                                    }
                                                                                }
                                                                        }, aoFalhar = { motivo ->
                                                                            val atual = ficha ?: f
                                                                            val recuperado = webViewDadosAposFalha(atual.aprovada, atual.dados, dadosEstaveis)
                                                                            val seguinte = atual.copy(dados = if (atual.aprovada)recuperado else comVisualPreservado(atual.dados, recuperado))
                                                                            if (!deixouFicha()) {
                                                                                ficha = seguinte
                                                                                if (!seguinte.aprovada)guardarLocal(seguinte)
                                                                            }
                                                                            falhaLeitor = motivo
                                                                        })
                                                                    }
                                                                },
                                                                update = { leitor ->
                                                                    val visivel = lado || abaRevisar == AbaRevisar.PREVIA
                                                                    leitor.visibility = if (visivel)View.VISIBLE else View.INVISIBLE
                                                                    leitor.importantForAccessibility = if (visivel)View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                                                                },
                                                                modifier = Modifier.fillMaxSize().clipToBounds(),
                                                                onReset = null,
                                                                onRelease = { leitor ->
                                                                    leitor.encerrar()
                                                                    if (web === leitor)web = null
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (!lado && abaRevisar == AbaRevisar.REVISAO)abaDeRevisao()
                                    }
                                    if (lado) {
                                        Column(Modifier.weight(1f).fillMaxHeight()) {
                                            barraTopo()
                                            Box(Modifier.weight(1f).fillMaxWidth()) { if (abaRevisar == AbaRevisar.REVISAO)abaDeRevisao() }
                                            barraAcao()
                                        }
                                    }
                                }
                            }
                            if (historicoAberto) {
                                FolhaHistoricoRevisoes(
                                    linhas = linhasHistorico,
                                    escolhas = escolhasHistorico,
                                    diferencas = diferencasHistorico,
                                    vista = vistaHistorico,
                                    corRascunho = corRascunho,
                                    aoFechar = { fecharHistorico() },
                                    aoEscolher = { id ->
                                        val proxima = alternarEscolhaHistorico(escolhasHistorico, id)
                                        escolhasHistorico = proxima
                                        diferencasHistorico = null
                                        if (proxima.size == 2) {
                                            scope.launch {
                                                val diff = runCatching {
                                                    withContext(Dispatchers.IO) {
                                                        val h = Historico(bib.revisoes, f.grupo)
                                                        val a = h.reabrir(proxima[0])
                                                        val b = h.reabrir(proxima[1])
                                                        val par = if (a.numero <= b.numero) a to b else b to a
                                                        valoresAlterados(h.comparar(par.first, par.second))
                                                    }
                                                }.getOrElse { emptyList() }
                                                if (escolhasHistorico == proxima) diferencasHistorico = diff
                                            }
                                        }
                                    },
                                    aoReabrir = { id ->
                                        revisaoId = id
                                        tela = telaDeAcesso(OrigemAcesso.HISTORICO, f.aprovada, "Apresentar")
                                    },
                                    aoRestaurar = { id ->
                                        restaurarRevisao(f, id)
                                    },
                                    restaurando = restaurandoRevisao
                                )
                            }
                        } else {
                            // Sem o efeito de esticar em Compartilhar: ele desenha a tela numa camada à parte e, com a WebView
                            // já rolada para fora (área visível zero), o Android derruba o app (GLFunctorDrawable::onDraw).
                            val esticar = if (compartilharRolavel) null else rememberOverscrollEffect()
                            Column(Modifier.fillMaxSize().then(if (abas)Modifier.statusBarsPadding() else Modifier.safeDrawingPadding()).imePadding().padding(horizontal = 18.dp).then(if (leitorFixo)Modifier else Modifier.verticalScroll(rememberScrollState(), overscrollEffect = esticar)).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                val apresentarDeitado = apresentar && LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
                                val etiquetaTeste: @Composable () -> Unit = { if (packageName.endsWith(".qa"))Text("TESTE LOCAL · Dados fictícios", color = cores.primary) }
                                val sairDaTela: @Composable () -> Unit = {
                                    if (tela != TELA_INICIO && tela != TELA_BIBLIOTECA && tela != TELA_BOAS_VINDAS && tela != TELA_AJUSTES)TextButton({ voltar() }) { Text(if (apresentar)"×  Fechar" else "←  Voltar") }
                                }
                                // Deitado sobra pouca altura: os botões dividem uma linha para o explicador caber.
                                if (apresentarDeitado) {
                                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        sairDaTela()
                                        etiquetaTeste()
                                    }
                                } else {
                                    etiquetaTeste()
                                    sairDaTela()
                                }
                                if (!apresentar && tela != TELA_INICIO && tela != TELA_BOAS_VINDAS && tela != TELA_BIBLIOTECA && tela != TELA_COLECOES && tela != TELA_LIXEIRA) {
                                    Text(
                                        when (tela) {
                                            "Revisar" -> f?.produto ?: ""
                                            "Erro" -> if (erroMateriais)"Não consegui salvar os materiais" else erro.titulo(prov)
                                            else -> tela
                                        },
                                        modifier = Modifier.semantics { heading() },
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                when (tela) {
                                    TELA_BOAS_VINDAS -> {
                                        TelaBoasVindas(
                                            aoEntrarChatGpt = { login(GPT) },
                                            aoEntrarGemini = { login(GEM) },
                                            aoContinuarOffline = {
                                                navegou = true
                                                tela = TELA_INICIO
                                            },
                                            aoAbrirBibliotecaOffline = {
                                                navegou = true
                                                tela = TELA_BIBLIOTECA
                                            }
                                        )
                                    }
                                    TELA_INICIO -> {
                                        CompositorInicio(
                                            pedido = pedido,
                                            ouvir = ouvir,
                                            modo = modo,
                                            aoMudarPedido = { mudarPedido(it) },
                                            aoTentarDitar = { tentarDitar() },
                                            aoCancelarDitado = { soltarDitado(FimCaptura.CANCELAR) },
                                            aoEscolherModo = {
                                                modo = it
                                                preferir(CHAVE_MODO, it)
                                            },
                                            aoConferir = {
                                                origem = TELA_INICIO
                                                saindo.value = false
                                                navegou = true
                                                ficha = null
                                                ajuste = ""
                                                produto = ""
                                                produtoManual = ""
                                                manuais = emptyList()
                                                revisaoId = ""
                                                historicoAberto = false
                                                limparTroca()
                                                conferir()
                                            }
                                        )
                                        val secoes = lembrarSecoesInicio(lista, favoritos)
                                        val fichasPorId = remember(lista) { lista.associateBy { it.id } }
                                        val aoAbrirInicio: (CartaoInicio) -> Unit = remember(fichasPorId) { { item -> fichasPorId[item.id]?.let { abrirFicha(it, "Revisar", TELA_INICIO) } } }
                                        val aoAtalhoInicio: (CartaoInicio, String) -> Unit = remember(fichasPorId) { { item, atalho -> fichasPorId[item.id]?.let { abrirFicha(it, atalho, TELA_INICIO) } } }
                                        val aoFavoritoInicio: (CartaoInicio) -> Unit = remember {
                                            { item ->
                                                val atualizados = if (item.grupo in favoritos)favoritos - item.grupo else favoritos + item.grupo
                                                favoritos = atualizados
                                                preferir(CHAVE_FAVORITOS, gravarFavoritos(atualizados))
                                            }
                                        }
                                        if (!secoes.temAlguma) {
                                            Text("Nenhum explicador salvo ainda. Peça por voz ou texto ou teste um modelo inicial offline.")
                                            GaleriaModelosIniciais(
                                                ocupado = duplicandoModelo,
                                                aoApresentar = { modelo -> abrirModeloInicial(modelo, TELA_INICIO) },
                                                aoDuplicar = { modelo -> duplicarModeloInicial(modelo, TELA_INICIO) }
                                            )
                                        }
                                        ListaInicio(secoes, corRascunho, aoAbrirInicio, aoAtalhoInicio, aoFavoritoInicio)
                                    }
                                    TELA_BIBLIOTECA -> {
                                        val filtrosBiblioteca = FiltrosBiblioteca(
                                            produto = if (filtro == "Todos")null else filtro,
                                            desdeTexto = desdeFiltro,
                                            somenteFavoritos = somenteFavoritosFiltro,
                                            colecaoId = colecaoFiltroId
                                        )
                                        val abaBiblioteca = AbaBiblioteca.porRotulo(situacaoFiltro)
                                        fun aplicarFiltros(novos: FiltrosBiblioteca) {
                                            filtro = novos.produto ?: "Todos"
                                            desdeFiltro = novos.desdeTexto
                                            somenteFavoritosFiltro = novos.somenteFavoritos
                                            colecaoFiltroId = novos.colecaoId
                                        }
                                        fun atualizarOrdenacao(nova: OrdenacaoBiblioteca) {
                                            ordenacaoBiblioteca = nova
                                            preferir(CHAVE_ORDENACAO_BIBLIOTECA, gravarOrdenacao(nova))
                                        }
                                        BibliotecaConteudo(
                                            lista = lista,
                                            favoritos = favoritos,
                                            colecoes = colecoes,
                                            busca = busca,
                                            aoMudarBusca = { busca = it },
                                            abaAtual = abaBiblioteca,
                                            aoEscolherAba = { situacaoFiltro = it.rotulo },
                                            filtros = filtrosBiblioteca,
                                            aoAbrirFiltros = { folhaFiltrosAberta = true },
                                            aoLimparFiltros = { aplicarFiltros(filtrosBiblioteca.limpar()) },
                                            aoAbrirColecoes = {
                                                origem = TELA_BIBLIOTECA
                                                navegou = true
                                                tela = TELA_COLECOES
                                            },
                                            aoSeguirContinuidade = { atual, acao -> seguirContinuidade(atual, acao) },
                                            aoAbrirDetalhes = { atual ->
                                                if (atual.id != fichaId) {
                                                    fecharHistorico()
                                                }
                                                origem = TELA_BIBLIOTECA
                                                saindo.value = false
                                                navegou = true
                                                definirFila(PassoFila.AbriuFicha(atual.id))
                                                ficha = atual
                                                fichaId = atual.id
                                                cliente = atual.cliente
                                                tela = telaDeAcesso(OrigemAcesso.BIBLIOTECA, atual.aprovada, "Detalhe")
                                            },
                                            aoAlternarFavorito = { grupo ->
                                                favoritos = if (grupo in favoritos)favoritos - grupo else favoritos + grupo
                                                preferir(CHAVE_FAVORITOS, gravarFavoritos(favoritos))
                                            },
                                            aoAlternarColecao = { colId, grupo, dentro ->
                                                guardarColecoes(if (dentro)removerDaColecao(colecoes, colId, grupo) else incluirNaColecao(colecoes, colId, grupo))
                                            },
                                            corRascunho = corRascunho,
                                            ocupadoModeloInicial = duplicandoModelo,
                                            aoApresentarModeloInicial = { modelo -> abrirModeloInicial(modelo, TELA_BIBLIOTECA) },
                                            aoDuplicarModeloInicial = { modelo -> duplicarModeloInicial(modelo, TELA_BIBLIOTECA) },
                                            quantidadeLixeira = remember(lixeira) { agruparLixeira(lixeira).size },
                                            aoAbrirLixeira = {
                                                origem = TELA_BIBLIOTECA
                                                navegou = true
                                                tela = TELA_LIXEIRA
                                            },
                                            ordenacao = ordenacaoBiblioteca,
                                            aoMudarOrdenacao = ::atualizarOrdenacao
                                        )
                                        if (folhaFiltrosAberta) {
                                            FolhaFiltrosBiblioteca(
                                                filtrosAtuais = filtrosBiblioteca,
                                                colecoes = colecoes,
                                                aoAplicar = { aplicarFiltros(it) },
                                                aoLimpar = { aplicarFiltros(filtrosBiblioteca.limpar()) },
                                                aoFechar = { folhaFiltrosAberta = false },
                                                colecoesIlegiveis = colecoesIlegiveis,
                                                ordenacaoAtual = ordenacaoBiblioteca,
                                                aoAplicarOrdenacao = ::atualizarOrdenacao
                                            )
                                        }
                                        val fichasParaModelos = remember(lista) { combinarComModelosIniciais(lista) }
                                        ModelosTela(
                                            fichas = fichasParaModelos,
                                            corRascunho = corRascunho,
                                            carregarMemoriaLigada = {
                                                withContext(Dispatchers.IO) {
                                                    val repo = repositorioDeMateriais(ctx)
                                                    repo.carregar(repo.rascunhoAtual()).base.memoriaLigada
                                                }
                                            },
                                            criarCopia = { escolha, origemModelo, nomeCliente ->
                                                withContext(Dispatchers.IO) { Biblioteca.emOrdem { bib.copiarComoRascunho(escolha, origemModelo, nomeCliente) } }
                                            },
                                            aoCriarDoZero = {
                                                origem = TELA_BIBLIOTECA
                                                fila = emptyList()
                                                ficha = null
                                                pedido = ""
                                                ajuste = ""
                                                produto = ""
                                                produtoManual = ""
                                                manuais = emptyList()
                                                tela = "Novo explicador"
                                            },
                                            aoCriarRascunho = { novo -> lista = atualizarListaComFicha(lista, novo) },
                                            aoAbrirRascunho = { novo -> abrirFicha(novo, "Revisar", TELA_BIBLIOTECA) }
                                        )
                                        // Folga para o fim da lista não ficar sob o botão "+ Novo explicador".
                                        Spacer(Modifier.height(88.dp))
                                    }
                                    TELA_COLECOES -> {
                                        ColecoesConteudo(
                                            lista = lista,
                                            favoritos = favoritos,
                                            colecoes = colecoes,
                                            corRascunho = corRascunho,
                                            aoCriarColecao = { nome ->
                                                val novo = criarColecao(colecoes, nome, id = UUID.randomUUID().toString())
                                                if (novo != colecoes)guardarColecoes(novo)
                                            },
                                            aoRenomearColecao = { id, novoNome ->
                                                val novo = renomearColecao(colecoes, id, novoNome)
                                                if (novo != colecoes)guardarColecoes(novo)
                                            },
                                            aoRemoverDaColecao = { colId, grupo ->
                                                guardarColecoes(removerDaColecao(colecoes, colId, grupo))
                                            },
                                            aoFiltrarNaBiblioteca = { colId ->
                                                colecaoFiltroId = colId
                                                navegou = true
                                                tela = TELA_BIBLIOTECA
                                            },
                                            aoSeguirContinuidade = { atual, acao -> seguirContinuidade(atual, acao) },
                                            aoAlternarFavorito = { grupo ->
                                                favoritos = if (grupo in favoritos)favoritos - grupo else favoritos + grupo
                                                preferir(CHAVE_FAVORITOS, gravarFavoritos(favoritos))
                                            },
                                            abrirDialogoCriar = criarColecaoAberto,
                                            aoFecharDialogoCriar = { criarColecaoAberto = false },
                                            colecoesIlegiveis = colecoesIlegiveis
                                        )
                                    }
                                    TELA_LIXEIRA -> {
                                        LixeiraConteudo(
                                            fichasNaLixeira = lixeira,
                                            corRascunho = corRascunho,
                                            escuro = escuro,
                                            ocupado = operandoLixeira,
                                            aoRestaurar = { grupo ->
                                                if (!guardaLixeira.entrar()) return@LixeiraConteudo
                                                scope.launch {
                                                    try {
                                                        val resultado = runCatching {
                                                            withContext(NonCancellable) {
                                                                Biblioteca.emOrdem {
                                                                    val ok = bib.restaurarDaLixeira(grupo)
                                                                    Triple(ok, bib.dao.todas(), bib.dao.lixeira())
                                                                }
                                                            }
                                                        }
                                                        resultado.onSuccess { (ok, ativas, naLixeira) ->
                                                            lista = ativas
                                                            lixeira = naLixeira
                                                            if (ok) {
                                                                avisoCurto("Explicador restaurado para a biblioteca.")
                                                            } else {
                                                                avisoCurto("Não foi possível restaurar o explicador.")
                                                            }
                                                        }.onFailure {
                                                            avisoCurto(it.message ?: "Não foi possível restaurar o explicador.")
                                                        }
                                                    } finally {
                                                        guardaLixeira.liberar()
                                                    }
                                                }
                                            },
                                            aoApagarDefinitivamente = { grupo ->
                                                if (!guardaLixeira.entrar()) return@LixeiraConteudo
                                                scope.launch {
                                                    try {
                                                        val resultado = runCatching {
                                                            withContext(NonCancellable) {
                                                                Biblioteca.emOrdem {
                                                                    val ok = bib.excluirDefinitivamenteComConfirmacao(grupo, true)
                                                                    ok to bib.dao.lixeira()
                                                                }
                                                            }
                                                        }
                                                        resultado.onSuccess { (ok, naLixeira) ->
                                                            lixeira = naLixeira
                                                            if (ok) {
                                                                avisoCurto("Explicador apagado definitivamente.")
                                                            } else {
                                                                avisoCurto("Não foi possível apagar o explicador.")
                                                            }
                                                        }.onFailure {
                                                            avisoCurto(it.message ?: "Não foi possível apagar o explicador.")
                                                        }
                                                    } finally {
                                                        guardaLixeira.liberar()
                                                    }
                                                }
                                            },
                                            aoEsvaziarLixeira = {
                                                if (!guardaLixeira.entrar()) return@LixeiraConteudo
                                                scope.launch {
                                                    try {
                                                        val resultado = runCatching {
                                                            withContext(NonCancellable) {
                                                                Biblioteca.emOrdem {
                                                                    val removidos = bib.esvaziarLixeiraComConfirmacao(true)
                                                                    removidos to bib.dao.lixeira()
                                                                }
                                                            }
                                                        }
                                                        resultado.onSuccess { (_, naLixeira) ->
                                                            lixeira = naLixeira
                                                            avisoCurto("Lixeira esvaziada.")
                                                        }.onFailure {
                                                            avisoCurto(it.message ?: "Não foi possível esvaziar a lixeira.")
                                                        }
                                                    } finally {
                                                        guardaLixeira.liberar()
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    "Novo explicador" -> {
                                        Text("O que você quer explicar ao cliente?")
                                        Escolha(produtos, produto) {
                                            produto = it
                                            produtoManual = it
                                            pedidoAposEscolherProduto(pedido, it, sessaoEstado.value.ouvindo)?.let { novo -> mudarPedido(novo) }
                                        }
                                        Campo(if (ouvir)"Transcrição ao vivo" else "Seu pedido", pedido, true) { mudarPedido(it) }
                                        BotaoSecundario(if (ouvir)"Microfone ativo · Parar" else "Ditar pedido") { tentarDitar() }
                                        if (ouvir) BotaoTerciario("Cancelar ditado") { soltarDitado(FimCaptura.CANCELAR) }
                                        Botao("Conferir pedido") {
                                            limparTroca()
                                            conferir()
                                        }
                                        HorizontalDivider()
                                        MateriaisAtendimento(
                                            aoIncluirNoPedido = { lista -> materiaisNoPedido = blocoDoPedido(lista) },
                                            recarregar = recarregarPortavel,
                                            expandirSolicitacao = expandirMateriais,
                                            abaSolicitada = abaMateriaisSolicitada,
                                            compartilhamentoPendente = compartilhamentoVm.entregaArquivos,
                                            aoConsumirCompartilhamento = { id -> compartilhamentoVm.consumirEntrega(id) },
                                            avisoBaseExterno = avisoBaseCompartilhamento,
                                            avisoBaseExternoErro = avisoBaseCompartilhamentoErro
                                        )
                                    }
                                    "Confira antes de gerar" -> {
                                        val erroPedidoAtual = validacaoConferencia.erroPedido ?: if (pedido.length > ComposicaoPedido.MAXIMO_PEDIDO)"Pedido longo demais (${pedido.length} / ${ComposicaoPedido.MAXIMO_PEDIDO}). Resuma o texto." else null
                                        Campo("Pedido transcrito", pedido, multi = true, erro = erroPedidoAtual, apoio = "${pedido.length} / ${ComposicaoPedido.MAXIMO_PEDIDO}") {
                                            refazerConferencia(it)
                                            validacaoConferencia = validacaoConferencia.copy(
                                                erroPedido = null,
                                                erroProduto = if (produto.isNotBlank())null else validacaoConferencia.erroProduto,
                                                erroReserva = if (produto != "Consórcio")null else validacaoConferencia.erroReserva
                                            )
                                        }
                                        if (materiaisNoPedido.isNotBlank())Text("Materiais no pedido (só leitura):\n" + materiaisNoPedido, style = MaterialTheme.typography.bodySmall)
                                        if (painelDitado.ambiguidades.isNotEmpty()) {
                                            Text("Ambiguidades")
                                            painelDitado.ambiguidades.forEach { Text(it.pergunta + " (" + it.trecho + ")") }
                                        }
                                        if (painelDitado.correcoes.isNotEmpty()) {
                                            Text("Correções aplicadas")
                                            painelDitado.correcoes.forEach { Text(it.original + " → " + it.normalizado) }
                                        }
                                        Campo("Produto", produto, erro = validacaoConferencia.erroProduto) {
                                            produto = it
                                            produtoManual = it
                                            painelDitado = painelDitado.copy(ambiguidades = painelDitado.ambiguidades.filter { a -> a.campo != CampoDitado.PRODUTO } + ambiguidadesDeProduto(it, pedido))
                                            validacaoConferencia = validacaoConferencia.copy(
                                                erroProduto = null,
                                                erroReserva = if (it != "Consórcio")null else validacaoConferencia.erroReserva
                                            )
                                        }
                                        Campo("Cliente", cliente) {
                                            cliente = it
                                            manuais = marcarEditado(manuais, CampoConferido.CLIENTE)
                                        }
                                        Campo("Valor", valor) {
                                            valor = it
                                            manuais = marcarEditado(manuais, CampoConferido.VALOR)
                                        }
                                        Campo("Prazo em meses", prazo) {
                                            prazo = it
                                            manuais = marcarEditado(manuais, CampoConferido.PRAZO)
                                        }
                                        Campo("Taxas", taxa) {
                                            taxa = it
                                            manuais = marcarEditado(manuais, CampoConferido.TAXA)
                                        }
                                        if (produto == "Consórcio") {
                                            Campo("Fundo de reserva (%) · exemplo editável", reserva, erro = validacaoConferencia.erroReserva) {
                                                reserva = it
                                                manuais = marcarEditado(manuais, CampoConferido.RESERVA)
                                                validacaoConferencia = validacaoConferencia.copy(erroReserva = null)
                                            }
                                        }
                                        val efeitoModo = efeitoNaTela(modo, pedido, produto, valor, prazo, taxa, modoManual, instrucaoTravada, textoTravado)
                                        PainelDoModo(efeitoModo, trocaPendente, { trocaPendente = it }, {
                                            val base = efeitoNaTela(modo, pedido, produto, valor, prazo, taxa, "", "", "")
                                            modoManual = trocaPendente
                                            instrucaoTravada = base.instrucao ?: ""
                                            textoTravado = pedido
                                            trocaPendente = ""
                                        })
                                        RegrasUsadas(regras, produto)
                                        Botao("Gerar com $prov") { gerarAgora() }
                                    }
                                    "Conectando", "Gerando" -> {
                                        CircularProgressIndicator()
                                        Text(if (tela == "Gerando")"Montando seu explicador · Meta de até 1 min\nBanco Central · Cálculos · Memória e fontes" else "Conectando sua conta...")
                                        Botao("Cancelar") { voltar() }
                                    }
                                    "Erro" -> {
                                        Surface(color = cores.errorContainer, contentColor = cores.onErrorContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    if (erroMateriais)"Não consegui ligar os materiais a este explicador, então ele não foi salvo. Tente de novo." else erro.texto(prov),
                                                    color = cores.onErrorContainer
                                                )
                                                if (detalhe.isNotEmpty())Text(detalhe, style = MaterialTheme.typography.bodySmall, color = cores.onErrorContainer)
                                            }
                                        }
                                        val outro = if (prov == GPT)GEM else GPT
                                        val principal = acaoPrincipalErro(erro, desligado(prov), desligado(outro))
                                        if (erro.tentarNovamente && !desligado(prov)) {
                                            if (principal == AcaoErro.TENTAR_NOVAMENTE) {
                                                Botao("Tentar novamente") { gerarAgora() }
                                            } else {
                                                BotaoSecundario("Tentar novamente") { gerarAgora() }
                                            }
                                        }
                                        if (!desligado(prov) && !erroMateriais) {
                                            if (principal == AcaoErro.ENTRAR) {
                                                Botao("Entrar com $prov") { login(prov) }
                                            } else {
                                                BotaoSecundario("Entrar com $prov") { login(prov) }
                                            }
                                        }
                                        if (!desligado(outro)) {
                                            val abrirOutro: () -> Unit = {
                                                prov = outro
                                                conectado = cofre.ativo(outro)
                                                if (conectado || packageName.endsWith(".qa"))tela = if (ficha == null)"Confira antes de gerar" else "Ajustar pedido" else login(outro)
                                            }
                                            if (principal == AcaoErro.OUTRO_PROVEDOR) {
                                                Botao("Gerar com $outro", acao = abrirOutro)
                                            } else {
                                                BotaoSecundario("Gerar com $outro", acao = abrirOutro)
                                            }
                                        }
                                        if (principal == AcaoErro.USAR_SALVO) {
                                            Botao("Usar explicador salvo") { tela = "Biblioteca" }
                                        } else {
                                            BotaoTerciario("Usar explicador salvo") { tela = "Biblioteca" }
                                        }
                                    }
                                    "Ajustar pedido" -> {
                                        Escolha(listOf("Linguagem mais simples", "Mais visual", "Adicionar exemplo do dia a dia"), ajuste) {
                                            ajuste = it
                                            avisoAjuste = ""
                                        }
                                        Campo("O que mudar?", ajuste, true, erro = avisoAjuste.takeIf { it.isNotBlank() }) {
                                            ajuste = it
                                            avisoAjuste = ""
                                        }
                                        ficha?.let { RegrasUsadas(regras, it.produto, it.grupo) }
                                        Botao("Gerar nova versão") { gerarAgora(exigirAjuste = true) }
                                    }
                                    "Detalhe" -> if (f != null) {
                                        val versoesDoGrupo = lista.filter { it.grupo == f.grupo }
                                        DetalheConteudo(
                                            ficha = f,
                                            versoesDoGrupo = versoesDoGrupo,
                                            cliente = cliente,
                                            erroCliente = erroClienteDetalhe,
                                            trocandoCliente = trocandoCliente,
                                            apagandoDetalhe = apagandoDetalhe,
                                            confirmarApagar = confirmar,
                                            aoMudarCliente = {
                                                cliente = it
                                                erroClienteDetalhe = null
                                            },
                                            aoTrocarCliente = {
                                                val erroValidacao = validarTrocaCliente(f.cliente, cliente)
                                                if (erroValidacao != null) {
                                                    erroClienteDetalhe = erroValidacao
                                                    return@DetalheConteudo
                                                }
                                                if (!guardaTrocarCliente.entrar()) return@DetalheConteudo
                                                val origemFicha = f
                                                val nome = cliente
                                                scope.launch {
                                                    try {
                                                        runCatching {
                                                            withContext(NonCancellable) {
                                                                Biblioteca.emOrdem { bib.trocarCliente(origemFicha, nome) }
                                                            }
                                                        }
                                                            .onSuccess { copia ->
                                                                erroClienteDetalhe = null
                                                                lista = atualizarListaComFicha(lista, copia.ficha)
                                                                ficha = copia.ficha
                                                                fichaId = copia.ficha.id
                                                                cliente = copia.ficha.cliente
                                                                saindo.value = false
                                                                tela = telaDeAcesso(OrigemAcesso.BIBLIOTECA, false, "Revisar")
                                                                if (copia.restos.isNotEmpty()) avisoCurto("Confira restos do nome anterior: " + copia.restos.joinToString())
                                                            }
                                                            .onFailure { avisoCurto(it.message ?: "Não foi possível trocar o cliente.") }
                                                    } finally {
                                                        guardaTrocarCliente.liberar()
                                                    }
                                                }
                                            },
                                            aoAbrirOffline = { alvo ->
                                                definirFila(PassoFila.AbriuFicha(alvo.id))
                                                saindo.value = false
                                                ficha = alvo
                                                fichaId = alvo.id
                                                tela = telaDeAcesso(OrigemAcesso.BIBLIOTECA, alvo.aprovada, "Abrir offline")
                                            },
                                            aoAlterarConfirmarApagar = { confirmar = it },
                                            aoConfirmarApagar = {
                                                if (!guardaApagarDetalhe.entrar()) return@DetalheConteudo
                                                confirmar = false
                                                val grupo = f.grupo
                                                val clienteMovido = f.cliente
                                                scope.launch {
                                                    var moveuParaLixeira = false
                                                    try {
                                                        val resultado = runCatching {
                                                            withContext(NonCancellable) {
                                                                Biblioteca.emOrdem {
                                                                    val ok = bib.excluirComConfirmacao(grupo, true)
                                                                    ok to bib.dao.lixeira()
                                                                }
                                                            }
                                                        }
                                                        resultado.onSuccess { (apagou, naLixeira) ->
                                                            if (apagou) {
                                                                moveuParaLixeira = true
                                                                lista = removerGrupoDaLista(lista, grupo)
                                                                lixeira = naLixeira
                                                                ficha = null
                                                                fichaId = ""
                                                                tela = TELA_BIBLIOTECA
                                                            } else {
                                                                avisoCurto("Não foi possível mover o explicador para a lixeira.")
                                                            }
                                                        }.onFailure {
                                                            avisoCurto(it.message ?: "Não foi possível mover o explicador para a lixeira.")
                                                        }
                                                    } finally {
                                                        guardaApagarDetalhe.liberar()
                                                    }
                                                    if (moveuParaLixeira) {
                                                        scope.launch {
                                                            snackbarHostState.currentSnackbarData?.dismiss()
                                                            val acao = snackbarHostState.showSnackbar(
                                                                message = "$clienteMovido movido para a lixeira.",
                                                                actionLabel = "Desfazer",
                                                                duration = SnackbarDuration.Long
                                                            )
                                                            if (acao == SnackbarResult.ActionPerformed) {
                                                                if (!guardaLixeira.entrar()) {
                                                                    avisoCurto("Aguarde a operação na lixeira terminar.")
                                                                } else {
                                                                    try {
                                                                        runCatching {
                                                                            withContext(NonCancellable) {
                                                                                Biblioteca.emOrdem {
                                                                                    val ok = bib.restaurarDaLixeira(grupo)
                                                                                    Triple(ok, bib.dao.todas(), bib.dao.lixeira())
                                                                                }
                                                                            }
                                                                        }.onSuccess { (ok, ativas, naLixeira) ->
                                                                            lista = ativas
                                                                            lixeira = naLixeira
                                                                            if (ok) {
                                                                                avisoCurto("Explicador restaurado para a biblioteca.")
                                                                            } else {
                                                                                avisoCurto("Não foi possível desfazer a exclusão.")
                                                                            }
                                                                        }.onFailure {
                                                                            avisoCurto(it.message ?: "Não foi possível desfazer a exclusão.")
                                                                        }
                                                                    } finally {
                                                                        guardaLixeira.liberar()
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    "Configurações" -> {
                                        AjustesContaEAparencia(
                                            prov,
                                            conectado,
                                            aoEscolherProvedor = {
                                                if (!desligado(it)) {
                                                    prov = it
                                                    preferir("ia", it)
                                                    conectado = cofre.ativo(it)
                                                }
                                            },
                                            aoEntrarOuSair = {
                                                if (conectado) {
                                                    cofre.sessoes.desconectar(servico(prov))
                                                    conectado = false
                                                } else {
                                                    login(prov)
                                                }
                                            },
                                            tema,
                                            aoEscolherTema = {
                                                tema = it
                                                preferir("tema", it)
                                            },
                                            formato,
                                            aoEscolherFormato = {
                                                formato = it
                                                preferir("formato", it)
                                            }
                                        )
                                        key(recarregarPortavel) {
                                            MeuJeitoDeEscrever(ctx.noBackupFilesDir, aoAlterar = { revisaoMeuJeito++ })
                                        }
                                        MinhasRegras(regras)
                                        Text("Organização")
                                        OutlinedButton({
                                            origem = TELA_AJUSTES
                                            navegou = true
                                            tela = TELA_COLECOES
                                        }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Coleções e favoritos") }
                                        PortabilidadeTela(
                                            ctx, bib, previaPortavel, mensagemPortavel, fasePortavel,
                                            { iniciarExportacaoPortavel() }, { if (!controlePortavel.ocupada)importar.launch(arrayOf("application/json")) },
                                            { substituir, restaurarLixeira -> confirmarPortabilidade(substituir, restaurarLixeira) },
                                            {
                                                controlePortavel.executarCancelamento {
                                                    portabilidadeVm.limparPrevia()
                                                    definirMensagemPortavel(mensagemResultado(ResultadoRestauracao.NaoConfirmada))
                                                }
                                            },
                                            corRascunho = corRascunho,
                                            revisaoEscopo = regras.estado to revisaoMeuJeito,
                                            substituirConflitos = substituirConflitosPortavel,
                                            onSubstituirConflitosChange = { portabilidadeVm.definirSubstituirConflitos(it) },
                                            restaurarDaLixeira = restaurarDaLixeiraPortavel,
                                            onRestaurarDaLixeiraChange = { portabilidadeVm.definirRestaurarDaLixeira(it) }
                                        )
                                        val versaoApp = remember(ctx) { versaoInstalada(ctx) }
                                        Text(rotuloVersaoApp(versaoApp))
                                    }
                                }
                                if (ver && f != null) {
                                    if (!apresentar)Text(if (f.aprovada)"✓ Aprovado v" + f.versao else "Rascunho · Revisar", color = if (f.aprovada)cores.primary else corRascunho)
                                    val laudoRevisao = if (chrome.laudo && tela == "Revisar")laudoParaRevisao(f.produto, f.dados) else null
                                    if (laudoRevisao != null) {
                                        Text(
                                            textoLaudo(laudoRevisao),
                                            color = when (laudoRevisao.classificacao) {
                                                ClassificacaoConferencia.Verificado -> cores.primary
                                                ClassificacaoConferencia.RevisaoNecessaria -> corRascunho
                                                ClassificacaoConferencia.Inconsistencia -> cores.error
                                            }
                                        )
                                    }
                                    if (chrome.notas && tela == "Revisar" && !historicoAberto) {
                                        val p = painelRevisao
                                        Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                                            if (p == null) {
                                                Text("Carregando revisão…")
                                            } else {
                                                Text("Revisão ativa", fontWeight = FontWeight.Bold)
                                                Text(p.ativa)
                                                Text("Comparação com a anterior", fontWeight = FontWeight.Bold)
                                                Text(p.comparacao)
                                                Text("Memória", fontWeight = FontWeight.Bold)
                                                Text(p.memoria)
                                                Text("Fontes", fontWeight = FontWeight.Bold)
                                                Text(p.fontes)
                                                Text("Riscos", fontWeight = FontWeight.Bold)
                                                Text(p.riscos)
                                            }
                                        }
                                        AcessoPesquisaAuditoria(f, bib.revisoes, cofre, persistirRascunho = persistirRascunho) { guardarLocal(it) }
                                    }
                                    var web by remember { mutableStateOf<WebViewIsolada?>(null) }
                                    val guardaAprovacao = remember(f.id) { GuardaReentrada() }
                                    correcao?.takeIf { it.first == f.id && !f.aprovada }?.let { Text("Correção automática aplicada (${it.second}). Confira antes de aprovar.") }
                                    fun transitar(destino: String) {
                                        if (!podeExportarOuApresentar(f.aprovada, destino)) {
                                            tela = "Revisar"
                                            return
                                        }
                                        f.verificar()
                                        val leitor = web ?: run {
                                            avisoCurto("Aguarde o carregamento do explicador.")
                                            return
                                        }
                                        leitor.capturar { raw ->
                                            runCatching {
                                                val dados = org.json.JSONArray("[${raw ?: throw IllegalStateException()}]").getString(0)
                                                validar(JSONObject(dados))
                                                val aoVivo = tela == "Apresentar" && entraEmApresentacao(f.aprovada)
                                                if (aoVivo) {
                                                    val gravada = versaoGravada(f.dadosDoLeitor())
                                                    val explorado = if (webViewJsonEquivalente(dados, gravada))gravada else estadoDeExploracao(gravada, dados, f.controlesDoPacote())
                                                    if (explorado == null) {
                                                        avisoCurto("A exploração ficou fora dos limites aprovados.")
                                                        return@capturar
                                                    }
                                                    sessaoFicha = f.id
                                                    sessaoControles = conservarControles(explorado, PassoApresentacao.ABRIR_PREVIA)
                                                    tela = destino
                                                } else if (webViewJsonEquivalente(dados, f.dadosDoLeitor())) {
                                                    tela = destino
                                                } else {
                                                    val copia = rascunhoDaAlteracao(f, dados, System.currentTimeMillis(), UUID.randomUUID().toString())
                                                    if (copia != null) {
                                                        ficha = copia
                                                        guardarLocal(copia)
                                                    }
                                                    tela = "Revisar"
                                                }
                                            }.onFailure { avisoCurto("Aguarde o carregamento do explicador.") }
                                        }
                                    }
                                    var dadosEstaveis by remember(f.id) { mutableStateOf(f.dados) }
                                    var falhaLeitor by remember(f.id) { mutableStateOf("") }
                                    var reabertura by remember(f.id) { mutableIntStateOf(0) }
                                    val temExploracao = sessaoFicha == f.id && sessaoControles.isNotBlank() && !webViewJsonEquivalente(sessaoControles, f.dadosDoLeitor())
                                    val temEdicaoCapitulos = remember(edicoesCapitulos.value) { lerEdicoes(edicoesCapitulos.value).isNotEmpty() }
                                    var modoExportacao by remember(f.id, tela) {
                                        mutableStateOf(if (temExploracao || temEdicaoCapitulos) ModoExportacao.EXPLORACAO else ModoExportacao.APROVADO)
                                    }
                                    var erroCompartilhar by remember(f.id, tela) { mutableStateOf("") }
                                    DisposableEffect(f.id, tela) {
                                        onDispose {
                                            val exploracaoPreservada = sessaoFicha == f.id && sessaoControles.isNotBlank() && !webViewJsonEquivalente(sessaoControles, f.dadosDoLeitor())
                                            if (tela == "Compartilhar com o cliente" && exploracaoPreservada && modoExportacao == ModoExportacao.APROVADO) {
                                                web?.aplicarEstado(conservarControles(sessaoControles, PassoApresentacao.APRESENTAR))
                                            }
                                        }
                                    }
                                    var capitulosAbertos by rememberSaveable(f.id) { mutableStateOf(false) }
                                    val comCapitulos = apresentar && remember(f.id, f.dados) { temCapitulos(f) }
                                    if (capitulosAbertos && comCapitulos) {
                                        CapitulosDialogo(
                                            f = f,
                                            dados = if (temExploracao) sessaoControles else f.dadosDoLeitor(),
                                            escuro = escuro,
                                            posicao = posicaoCapitulos,
                                            aoMudar = { novos ->
                                                sessaoFicha = f.id
                                                sessaoControles = conservarControles(novos, PassoApresentacao.APRESENTAR)
                                                web?.aplicarEstado(novos)
                                            },
                                            aoFechar = { capitulosAbertos = false },
                                            edicoesSalvas = edicoesCapitulos,
                                            aoCompartilhar = {
                                                capitulosAbertos = false
                                                abrirCompartilharCapitulos = true
                                                tela = "Compartilhar com o cliente"
                                            }
                                        )
                                    }
                                    val previaModifier = if (compartilharRolavel)Modifier.height(ALTURA_PREVIA_COMPARTILHAMENTO).fillMaxWidth() else Modifier.weight(1f).fillMaxWidth()
                                    key(f.id, f.aprovada) {
                                        if (historicoAberto) {
                                            HistoricoPainel(
                                                linhasHistorico,
                                                escolhasHistorico,
                                                diferencasHistorico,
                                                vistaHistorico,
                                                corRascunho,
                                                { fecharHistorico() },
                                                { id ->
                                                    val proxima = alternarEscolhaHistorico(escolhasHistorico, id)
                                                    escolhasHistorico = proxima
                                                    diferencasHistorico = null
                                                    if (proxima.size == 2) {
                                                        scope.launch {
                                                            val diff = runCatching {
                                                                withContext(Dispatchers.IO) {
                                                                    val h = Historico(bib.revisoes, f.grupo)
                                                                    val a = h.reabrir(proxima[0])
                                                                    val b = h.reabrir(proxima[1])
                                                                    val par = if (a.numero <= b.numero) a to b else b to a
                                                                    valoresAlterados(h.comparar(par.first, par.second))
                                                                }
                                                            }.getOrElse { emptyList() }
                                                            if (escolhasHistorico == proxima) diferencasHistorico = diff
                                                        }
                                                    }
                                                },
                                                { id ->
                                                    revisaoId = id
                                                    tela = telaDeAcesso(OrigemAcesso.HISTORICO, f.aprovada, "Apresentar")
                                                },
                                                aoRestaurar = { id ->
                                                    restaurarRevisao(f, id)
                                                },
                                                modifier = if (compartilharRolavel) Modifier.height(ALTURA_PREVIA_COMPARTILHAMENTO) else Modifier.weight(1f),
                                                restaurando = restaurandoRevisao
                                            )
                                        } else if (falhaLeitor.isNotEmpty()) {
                                            Text(falhaLeitor)
                                            Botao(if (f.aprovada)"Reabrir versão aprovada" else "Reabrir último rascunho estável") {
                                                falhaLeitor = ""
                                                web = null
                                                reabertura++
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
                                                        falhaLeitor = "Não foi possível abrir o explicador."
                                                        return@LaunchedEffect
                                                    }
                                                    if (ficha?.id != item.id || ficha?.aprovada != item.aprovada)return@LaunchedEffect
                                                    val html = documentoDeAbertura(lido)
                                                    if (html == null) {
                                                        falhaLeitor = "O arquivo aprovado não está no aparelho. Nada foi regenerado."
                                                    } else {
                                                        htmlAberto = html
                                                    }
                                                }
                                                val html = htmlAberto
                                                if (html == null) {
                                                    Text("Abrindo explicador…", previaModifier)
                                                } else {
                                                    AndroidView(factory = { c ->
                                                        WebViewIsolada(c).also { leitor ->
                                                            web = leitor
                                                            leitor.abrir(html, aoReceberSnapshot = { raw ->
                                                                runCatching { org.json.JSONArray("[$raw]").getString(0).also { validar(JSONObject(it)) } }
                                                                    .onSuccess { dados ->
                                                                        if (!webViewJsonEquivalente(dados, dadosEstaveis)) {
                                                                            dadosEstaveis = dados
                                                                            val aoVivo = (tela == "Apresentar" || tela == "Compartilhar com o cliente") && f.aprovada
                                                                            if (aoVivo) {
                                                                                if (!leitor.aplicacaoEmCurso) {
                                                                                    val transicao = avaliarSnapshotAoVivo(tela, f.aprovada, modoExportacao, dados, f.dadosDoLeitor(), f.controlesDoPacote())
                                                                                    if (transicao.atualizarSessao && transicao.sessaoControles != null) {
                                                                                        val novo = transicao.sessaoControles
                                                                                        if (sessaoFicha != f.id || !webViewJsonEquivalente(novo, sessaoControles)) {
                                                                                            sessaoFicha = f.id
                                                                                            sessaoControles = novo
                                                                                            edicoesCapitulos.value = "{}"
                                                                                        }
                                                                                        if (modoExportacao != transicao.modoExportacao) {
                                                                                            modoExportacao = transicao.modoExportacao
                                                                                        }
                                                                                    }
                                                                                }
                                                                            } else if (!deixouFicha()) {
                                                                                val copia = rascunhoDaAlteracao(f, dados, System.currentTimeMillis(), UUID.randomUUID().toString())
                                                                                if (copia != null) {
                                                                                    ficha = copia
                                                                                    guardarLocal(copia)
                                                                                } else if (!f.aprovada) {
                                                                                    val atualizada = f.copy(dados = comVisualPreservado(f.dados, dados))
                                                                                    ficha = atualizada
                                                                                    guardarLocal(atualizada)
                                                                                }
                                                                            }
                                                                        }
                                                                    }
                                                            }, aoFalhar = { motivo ->
                                                                val atual = ficha ?: f
                                                                val recuperado = webViewDadosAposFalha(atual.aprovada, atual.dados, dadosEstaveis)
                                                                val seguinte = atual.copy(dados = if (atual.aprovada)recuperado else comVisualPreservado(atual.dados, recuperado))
                                                                if (!deixouFicha()) {
                                                                    ficha = seguinte
                                                                    if (!seguinte.aprovada)guardarLocal(seguinte)
                                                                }
                                                                falhaLeitor = motivo
                                                            })
                                                            val estado = sessaoControles
                                                            val aplicarAoAbrir = tela == "Apresentar" || (tela == "Compartilhar com o cliente" && modoExportacao == ModoExportacao.EXPLORACAO)
                                                            if (aplicarAoAbrir && sessaoFicha == f.id && estado.isNotBlank() && !webViewJsonEquivalente(estado, f.dadosDoLeitor())) {
                                                                leitor.aplicarEstado(conservarControles(estado, if (tela == "Apresentar")PassoApresentacao.APRESENTAR else PassoApresentacao.ABRIR_PREVIA))
                                                            }
                                                        }
                                                    }, modifier = previaModifier.clipToBounds(), onReset = null, onRelease = { leitor ->
                                                        leitor.encerrar()
                                                        if (web === leitor)web = null
                                                    })
                                                }
                                            }
                                        }
                                    }
                                    val restaurarAprovados: () -> Unit = {
                                        val original = restaurarValores(f.dadosDoLeitor())
                                        sessaoFicha = f.id
                                        sessaoControles = conservarControles(original, if (apresentar)PassoApresentacao.APRESENTAR else PassoApresentacao.ABRIR_PREVIA)
                                        edicoesCapitulos.value = "{}"
                                        abrirCompartilharCapitulos = false
                                        modoExportacao = ModoExportacao.APROVADO
                                        erroCompartilhar = ""
                                        web?.aplicarEstado(original)
                                    }
                                    if (!historicoAberto && falhaLeitor.isEmpty() && f.aprovada && (apresentar || tela == "Compartilhar com o cliente")) {
                                        val visivel = if (temExploracao && (apresentar || modoExportacao == ModoExportacao.EXPLORACAO))sessaoControles else f.dadosDoLeitor()
                                        val textoCenario = cenarioAtual(visivel, f.dadosDoLeitor(), f.controlesDoPacote())
                                        val emExploracao = textoCenario == "Cenário: exploração" || (temExploracao && textoCenario.contains(" × "))
                                        // FlowRow: numa Row, com fonte grande os botões ficavam numa fresta, altíssimos, e a WebView ficava sem altura.
                                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                if (emExploracao)Box(Modifier.size(8.dp).background(corRascunho, RoundedCornerShape(50)))
                                                Text(textoCenario, color = if (emExploracao)corRascunho else cores.onSurfaceVariant, fontWeight = if (emExploracao)FontWeight.SemiBold else FontWeight.Normal)
                                            }
                                            FlowRow {
                                                TextButton(restaurarAprovados, Modifier.heightIn(min = 48.dp)) { Text("Restaurar valores") }
                                                if (apresentarDeitado && comCapitulos)TextButton({ capitulosAbertos = true }, Modifier.heightIn(min = 48.dp)) { Text("Capítulos") }
                                                if (apresentarDeitado && chrome.compartilhar)TextButton({ transitar("Compartilhar com o cliente") }, Modifier.heightIn(min = 48.dp)) { Text("Compartilhar") }
                                            }
                                        }
                                    }
                                    if (!historicoAberto && falhaLeitor.isEmpty() && !f.aprovada) {
                                        if (chrome.edicao && fila.isEmpty())TextButton({ tela = "Ajustar pedido" }) { Text("Ajustar pedido") }
                                        if (chrome.historico)TextButton({ abrirHistorico() }) { Text("Histórico de revisões") }
                                        val liberado = laudoRevisao == null || podeAprovar(laudoRevisao.classificacao, conferenciaExplicita)
                                        if (laudoRevisao?.classificacao == ClassificacaoConferencia.RevisaoNecessaria && !conferenciaExplicita)Botao("Conferi esta revisão") { conferenciaExplicita = true }
                                        if (liberado) {
                                            Botao("Aprovar e salvar") {
                                                if (!guardaAprovacao.entrar())return@Botao
                                                val atual = web
                                                if (atual == null) {
                                                    guardaAprovacao.liberar()
                                                    avisoCurto("Aguarde o carregamento do explicador.")
                                                    return@Botao
                                                }
                                                val base = f
                                                atual.capturar { raw ->
                                                    val dados = runCatching { org.json.JSONArray("[${raw ?: throw IllegalStateException()}]").getString(0).also { validar(JSONObject(it)) } }.getOrNull()
                                                    if (dados == null) {
                                                        guardaAprovacao.liberar()
                                                        avisoCurto("Aguarde o carregamento do explicador.")
                                                        return@capturar
                                                    }
                                                    val gravado = comVisualPreservado(base.dados, dados)
                                                    val laudoSalvo = laudoParaRevisao(base.produto, gravado)
                                                    if (laudoSalvo != null && !podeAprovar(laudoSalvo.classificacao, conferenciaExplicita)) {
                                                        guardaAprovacao.liberar()
                                                        avisoCurto("Inconsistência impede aprovar. Não há liberação manual.")
                                                        return@capturar
                                                    }
                                                    val agora = if (fila.isEmpty())System.currentTimeMillis() else base.data
                                                    val congelado = runCatching { congelar(base, dados, agora) }.getOrElse {
                                                        guardaAprovacao.liberar()
                                                        avisoCurto("Não consegui salvar. Tente de novo.")
                                                        return@capturar
                                                    }
                                                    scope.launch {
                                                        runCatching {
                                                            withContext(Dispatchers.IO) {
                                                                Biblioteca.emOrdem { bib.aprovarCongelado(congelado) }
                                                            }
                                                        }.onSuccess {
                                                            lista = atualizarListaComFicha(lista, congelado.ficha)
                                                            definirFila(PassoFila.Aprovou)
                                                            ficha = fila.firstOrNull() ?: congelado.ficha
                                                            avisoCurto("Aprovado e salvo na biblioteca")
                                                        }.onFailure {
                                                            guardaAprovacao.liberar()
                                                            avisoCurto("Não consegui salvar. Tente de novo.")
                                                        }
                                                    }
                                                }
                                            }
                                        } else if (laudoRevisao?.classificacao == ClassificacaoConferencia.Inconsistencia) {
                                            Text("Inconsistência impede aprovar. Não há liberação manual.")
                                        }
                                    } else if (!historicoAberto && falhaLeitor.isEmpty() && tela == "Compartilhar com o cliente" && f.aprovada) {
                                        if (erroCompartilhar.isNotEmpty()) {
                                            Surface(color = cores.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(erroCompartilhar, color = cores.onErrorContainer)
                                                    TextButton(restaurarAprovados, Modifier.heightIn(min = 48.dp)) { Text("Restaurar valores", color = cores.onErrorContainer, fontWeight = FontWeight.SemiBold) }
                                                }
                                            }
                                        }
                                        if (temExploracao) {
                                            Text("Versão para envio", color = cores.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                                            val fundoAmbar = if (escuro)Color(0xff3b2408) else Color(0xfffff3e0)
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FilterChip(
                                                    selected = modoExportacao == ModoExportacao.APROVADO,
                                                    onClick = {
                                                        modoExportacao = ModoExportacao.APROVADO
                                                        erroCompartilhar = ""
                                                        web?.aplicarEstado(f.dadosDoLeitor())
                                                    },
                                                    label = { Text("Valores aprovados") },
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                                )
                                                FilterChip(
                                                    selected = modoExportacao == ModoExportacao.EXPLORACAO,
                                                    onClick = {
                                                        modoExportacao = ModoExportacao.EXPLORACAO
                                                        erroCompartilhar = ""
                                                        web?.aplicarEstado(sessaoControles)
                                                    },
                                                    label = { Text("Exploração atual") },
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = fundoAmbar, selectedLabelColor = corRascunho),
                                                    border = FilterChipDefaults.filterChipBorder(enabled = true, selected = modoExportacao == ModoExportacao.EXPLORACAO, selectedBorderColor = corRascunho, selectedBorderWidth = 1.dp)
                                                )
                                            }
                                            Text(
                                                if (modoExportacao == ModoExportacao.EXPLORACAO) {
                                                    "O arquivo identificará que os valores vêm da exploração ao vivo."
                                                } else {
                                                    "O arquivo usará os valores oficiais aprovados na versão v${f.versao}."
                                                },
                                                color = cores.onSurfaceVariant
                                            )
                                        }
                                        CentralCompartilhamento(
                                            ctx,
                                            f,
                                            formato,
                                            explorando = modoExportacao == ModoExportacao.EXPLORACAO,
                                            dadosCapitulos = if (temExploracao && modoExportacao == ModoExportacao.EXPLORACAO) sessaoControles else f.dadosDoLeitor(),
                                            posicaoCapitulos = posicaoCapitulos.value,
                                            edicoesCapitulos = if (modoExportacao == ModoExportacao.EXPLORACAO) lerEdicoes(edicoesCapitulos.value) else emptyMap(),
                                            iniciarEmCapitulos = abrirCompartilharCapitulos,
                                            escuro = escuro,
                                            aoPdf = { i, aoAbrir ->
                                                erroCompartilhar = ""
                                                web?.let { compartilhar(ctx, f, it, true, i, modoExportacao, aoAbrir) { motivo -> erroCompartilhar = motivo } }
                                            },
                                            aoHtmlExplicador = { i, aoAbrir ->
                                                erroCompartilhar = ""
                                                web?.let { compartilhar(ctx, f, it, false, i, modoExportacao, aoAbrir) { motivo -> erroCompartilhar = motivo } }
                                            },
                                            painelMp4 = { i, trocarFormato, envio ->
                                                var capitulosVideo by rememberSaveable(f.id, stateSaver = capitulosVideoSaver) {
                                                    mutableStateOf(CapituloVideo.entries.toSet())
                                                }
                                                PainelVideoExport(ctx, f, web, i, capitulosVideo, { capitulosVideo = it }, envio) { rotulo ->
                                                    erroCompartilhar = ""
                                                    trocarFormato(rotulo)
                                                }
                                            }
                                        )
                                    } else if (!historicoAberto && falhaLeitor.isEmpty() && f.aprovada) {
                                        if (chrome.edicao && fila.isEmpty()) {
                                            TextButton({
                                                val campos = camposDaFicha(f)
                                                cliente = f.cliente
                                                produto = f.produto
                                                produtoManual = f.produto
                                                valor = campos.valor
                                                prazo = campos.prazo
                                                taxa = campos.taxa
                                                reserva = campos.reserva
                                                pedido = "Explique " + produto
                                                ajuste = ""
                                                avisoAjuste = ""
                                                tela = "Ajustar pedido"
                                            }) { Text("Criar nova versão") }
                                        }
                                        if (chrome.historico)TextButton({ abrirHistorico() }) { Text("Histórico de revisões") }
                                        if (!apresentar)Botao("Apresentar") { transitar("Apresentar") }
                                        if (comCapitulos && !apresentarDeitado)TextButton({ capitulosAbertos = true }, Modifier.heightIn(min = 48.dp)) { Text("Ver em capítulos") }
                                        if (chrome.compartilhar && !apresentarDeitado)TextButton({ transitar("Compartilhar com o cliente") }) { Text("Compartilhar") }
                                    }
                                }
                            }
                        }
                    }
                    if (tela == TELA_BIBLIOTECA) {
                        ExtendedFloatingActionButton(
                            onClick = {
                                origem = TELA_BIBLIOTECA
                                fila = emptyList()
                                ficha = null
                                pedido = ""
                                ajuste = ""
                                produto = ""
                                produtoManual = ""
                                manuais = emptyList()
                                tela = "Novo explicador"
                            },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                            shape = RoundedCornerShape(28.dp),
                            containerColor = cores.primary,
                            contentColor = cores.onPrimary
                        ) { Text("+ Novo explicador") }
                    }
                    if (tela == TELA_COLECOES) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                            color = cores.background
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                HorizontalDivider()
                                Box(Modifier.navigationBarsPadding().fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                                    Botao("Criar coleção") { criarColecaoAberto = true }
                                }
                            }
                        }
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = if (tela == TELA_BIBLIOTECA) 80.dp else 16.dp)
                    ) { data ->
                        Snackbar(
                            action = data.visuals.actionLabel?.let { rotulo ->
                                {
                                    TextButton(
                                        onClick = { data.performAction() },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text(rotulo, color = cores.inversePrimary, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        ) {
                            Text(data.visuals.message)
                        }
                    }
                }
                if (abas) {
                    BarraPrincipal(tela) {
                        navegou = true
                        saindo.value = false
                        tela = it
                    }
                }
            }
            compartilhamentoVm.lotePendente?.let { lote ->
                FolhaImportarCompartilhamento(
                    lote = lote,
                    ocupado = compartilhamentoVm.salvandoBase,
                    aoEscolherDestino = { destino ->
                        if (compartilhamentoVm.salvandoBase) return@FolhaImportarCompartilhamento
                        when (destino) {
                            DestinoCompartilhamento.RASCUNHO_ATUAL -> {
                                if (sessaoEstado.value.ouvindo) soltarDitado(FimCaptura.PAUSA)
                                val texto = lote.textoCompleto
                                if (!texto.isNullOrBlank()) {
                                    mudarPedido(anexarTextoAoPedido(pedido, texto))
                                }
                                val validos = lote.arquivosValidos
                                if (validos.isNotEmpty()) {
                                    compartilhamentoVm.entregarArquivos(
                                        EntregaArquivosCompartilhados(
                                            id = lote.id,
                                            arquivos = validos,
                                            pastaSessao = lote.pastaSessao,
                                            atendimentoIdAlvo = null
                                        )
                                    )
                                } else {
                                    compartilhamentoVm.dispensarLote()
                                }
                                avisoBaseCompartilhamento = null
                                avisoBaseCompartilhamentoErro = false
                                abaMateriaisSolicitada = AbaMateriais.ARQUIVOS
                                expandirMateriais++
                                navegou = true
                                saindo.value = false
                                tela = "Novo explicador"
                            }
                            DestinoCompartilhamento.NOVO_EXPLICADOR -> {
                                if (sessaoEstado.value.ouvindo) soltarDitado(FimCaptura.PAUSA)
                                scope.launch {
                                    val novoAtendimentoId = withContext(Dispatchers.IO) {
                                        runCatching { repositorioDeMateriais(ctx).novoRascunho() }.getOrNull()
                                    }
                                    ficha = null
                                    fila = emptyList()
                                    mudarPedido(lote.textoCompleto.orEmpty())
                                    ajuste = ""
                                    avisoAjuste = ""
                                    produto = ""
                                    produtoManual = ""
                                    cliente = ""
                                    valor = ""
                                    prazo = ""
                                    taxa = ""
                                    reserva = "2"
                                    materiaisNoPedido = ""
                                    manuais = emptyList()
                                    limparTroca()
                                    val validos = lote.arquivosValidos
                                    if (validos.isNotEmpty()) {
                                        compartilhamentoVm.entregarArquivos(
                                            EntregaArquivosCompartilhados(
                                                id = lote.id,
                                                arquivos = validos,
                                                pastaSessao = lote.pastaSessao,
                                                atendimentoIdAlvo = novoAtendimentoId
                                            )
                                        )
                                    } else {
                                        compartilhamentoVm.dispensarLote()
                                    }
                                    recarregarPortavel++
                                    avisoBaseCompartilhamento = null
                                    avisoBaseCompartilhamentoErro = false
                                    abaMateriaisSolicitada = AbaMateriais.ARQUIVOS
                                    expandirMateriais++
                                    navegou = true
                                    saindo.value = false
                                    tela = "Novo explicador"
                                }
                            }
                            DestinoCompartilhamento.BASE_CONHECIMENTO -> {
                                compartilhamentoVm.definirSalvandoBase(true)
                                scope.launch {
                                    try {
                                        val resultado = withContext(Dispatchers.IO) {
                                            salvarCompartilhamentoNaBase(ctx, lote)
                                        }
                                        compartilhamentoVm.definirLote(null)
                                        recarregarPortavel++
                                        val msg = resultado.mensagemResumo()
                                        avisoBaseCompartilhamento = msg
                                        avisoBaseCompartilhamentoErro = resultado.teveErro
                                        abaMateriaisSolicitada = AbaMateriais.BASE
                                        expandirMateriais++
                                        navegou = true
                                        saindo.value = false
                                        tela = "Novo explicador"
                                        snackbarHostState.showSnackbar(msg)
                                    } finally {
                                        compartilhamentoVm.definirSalvandoBase(false)
                                    }
                                }
                            }
                        }
                    },
                    aoDispensar = { compartilhamentoVm.dispensarLote() }
                )
            }
        }
    }
}

// Fica fora de Aplicativo: dentro dela o D8 gerava bytecode que o ART recusa (VerifyError ao abrir).
@Composable
private fun AjustesContaEAparencia(
    prov: String,
    conectado: Boolean,
    aoEscolherProvedor: (String) -> Unit,
    aoEntrarOuSair: () -> Unit,
    tema: String,
    aoEscolherTema: (String) -> Unit,
    formato: String,
    aoEscolherFormato: (String) -> Unit
) {
    Text("Conta de IA · $prov " + if (conectado)"conectado" else "desconectado")
    Escolha(listOf(GPT, GEM), prov, aoEscolherProvedor)
    Botao(if (conectado)"Desconectar" else "Entrar com $prov", acao = aoEntrarOuSair)
    Text("Aparência")
    Escolha(listOf("Claro", "Escuro", "Sistema"), tema, aoEscolherTema)
    Text("Formato padrão")
    Escolha(listOf("PDF", "HTML"), formato, aoEscolherFormato)
}

/** Chaves que fazem o painel "Revisão ativa" recarregar. */
internal fun chavesDoPainel(tela: String, ficha: Ficha?): List<Any?> = listOf(tela, ficha?.id, ficha?.dados, ficha?.aprovada)

@Composable
internal fun DetalheConteudo(
    ficha: Ficha,
    versoesDoGrupo: List<Ficha>,
    cliente: String,
    erroCliente: String?,
    trocandoCliente: Boolean,
    apagandoDetalhe: Boolean,
    confirmarApagar: Boolean,
    aoMudarCliente: (String) -> Unit,
    aoTrocarCliente: () -> Unit,
    aoAbrirOffline: (Ficha) -> Unit,
    aoAlterarConfirmarApagar: (Boolean) -> Unit,
    aoConfirmarApagar: () -> Unit
) {
    val qtdVersoes = versoesDoGrupo.size.coerceAtLeast(1)
    Text(
        ficha.produto + " · " + ficha.cliente,
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge
    )
    Campo("Trocar cliente", cliente, erro = erroCliente, f = aoMudarCliente)
    BotaoSecundario(
        if (trocandoCliente) "Trocando cliente…" else "Trocar cliente",
        enabled = !trocandoCliente && !apagandoDetalhe,
        acao = aoTrocarCliente
    )
    Botao("Abrir offline", enabled = !trocandoCliente && !apagandoDetalhe) {
        aoAbrirOffline(ficha)
    }
    TituloSecao("Versões")
    versoesDoGrupo.forEach { v ->
        TextButton(
            onClick = { aoAbrirOffline(v) },
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                (if (v.aprovada) "Aprovado" else "Rascunho") +
                    " v" + v.versao + " · " +
                    DateFormat.getDateInstance(DateFormat.MEDIUM, java.util.Locale.forLanguageTag("pt-BR"))
                        .format(java.util.Date(v.data))
            )
        }
    }
    TextButton(
        onClick = { aoAlterarConfirmarApagar(true) },
        modifier = Modifier.heightIn(min = 48.dp),
        enabled = !apagandoDetalhe && !trocandoCliente,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
    ) {
        Text(if (apagandoDetalhe) "Movendo…" else "Mover para a lixeira")
    }
    if (confirmarApagar) {
        val verboFicar = if (qtdVersoes == 1) "ficará" else "ficarão"
        AlertDialog(
            onDismissRequest = { if (!apagandoDetalhe) aoAlterarConfirmarApagar(false) },
            title = { Text("Mover para a lixeira?") },
            text = {
                Text(
                    "$qtdVersoes ${if (qtdVersoes == 1) "versão" else "versões"} de ${ficha.produto} para ${ficha.cliente} $verboFicar na lixeira por 30 dias antes da remoção definitiva."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !apagandoDetalhe,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = aoConfirmarApagar
                ) { Text("Mover para a lixeira") }
            },
            dismissButton = {
                TextButton(
                    onClick = { aoAlterarConfirmarApagar(false) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = !apagandoDetalhe
                ) { Text("Cancelar") }
            }
        )
    }
}
