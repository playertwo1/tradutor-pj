package br.com.notefael.tradutorpj

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

/*
 * M54 · Armazenamento e portabilidade na tela de Configurações (H9, H12, D7, D12).
 * Medição, prévia e mensagens são funções puras, testadas sem tela. Nenhum botão daqui apaga dados.
 */

// ---- Modelo da tela ----

enum class FasePortabilidade(val textoStatus: String?) {
    OCIOSA(null),
    PREPARANDO_EXPORTACAO("Preparando exportação…"),
    EXPORTANDO("Exportando biblioteca…"),
    LENDO_PREVIA("Lendo arquivo de importação…"),
    RESTAURANDO("Restaurando biblioteca…");

    val ocupada: Boolean get() = this != OCIOSA
}

/**
 * Coordena as operações de backup e restauração com entrada única ([GuardaReentrada]).
 * Toda operação assíncrona entra numa fase ocupada e libera em `finally`, evitando sobreposição no Room
 * ou cancelamento no meio da gravação.
 */
class ControlePortabilidade(
    private val guarda: GuardaReentrada = GuardaReentrada(),
    private val aoMudarFase: (FasePortabilidade) -> Unit = {}
) {
    var fase: FasePortabilidade = FasePortabilidade.OCIOSA
        private set

    val ocupada: Boolean get() = guarda.ocupada() || fase.ocupada

    fun iniciar(novaFase: FasePortabilidade): Boolean {
        require(novaFase.ocupada) { "Use encerrar() para voltar ao estado ocioso." }
        if (!guarda.entrar()) return false
        fase = novaFase
        aoMudarFase(novaFase)
        return true
    }

    fun encerrar() {
        fase = FasePortabilidade.OCIOSA
        aoMudarFase(FasePortabilidade.OCIOSA)
        guarda.liberar()
    }

    suspend fun <T> executar(novaFase: FasePortabilidade, acao: suspend () -> T): T? {
        if (!iniciar(novaFase)) return null
        return try {
            acao()
        } finally {
            encerrar()
        }
    }

    fun executarCancelamento(acao: () -> Unit): Boolean {
        if (!guarda.entrar()) return false
        return try {
            acao()
            true
        } finally {
            guarda.liberar()
        }
    }
}

/** Retém a prévia da importação e a escolha de substituição de conflitos durante rotações da Activity. */
internal class PortabilidadeViewModel : ViewModel() {
    var previaPortavel by mutableStateOf<PreviaRestauracao?>(null)
        private set
    var substituirConflitos by mutableStateOf(false)
        private set

    fun definirPrevia(previa: PreviaRestauracao?) {
        previaPortavel = previa
        substituirConflitos = false
    }

    fun definirSubstituirConflitos(substituir: Boolean) {
        if (previaPortavel == null) return
        substituirConflitos = substituir
    }

    fun limparPrevia() {
        previaPortavel = null
        substituirConflitos = false
    }
}

private tailrec fun Context.portabilidadeViewModelStoreOwner(): ViewModelStoreOwner? = when (this) {
    is ViewModelStoreOwner -> this
    is ContextWrapper -> baseContext.portabilidadeViewModelStoreOwner()
    else -> null
}

@Composable
internal fun obterPortabilidadeViewModel(): PortabilidadeViewModel {
    val owner = LocalContext.current.portabilidadeViewModelStoreOwner()
    return remember(owner) {
        if (owner != null) {
            ViewModelProvider(owner)[PortabilidadeViewModel::class.java]
        } else {
            PortabilidadeViewModel()
        }
    }
}

data class LinhaEspaco(val rotulo: String, val arquivos: Int, val bytes: Long, val recriavel: Boolean, val explicacao: String)

/** Uma linha por categoria, inclusive as vazias, na ordem de [CategoriaEspaco]. */
fun linhasDeEspaco(medicao: MedicaoEspaco): List<LinhaEspaco> = medicao.usos.map {
    LinhaEspaco(it.categoria.rotulo, it.arquivos, it.bytes, it.categoria.recriavel, it.categoria.explicacao)
}

fun formatarBytes(bytes: Long): String {
    val pt = Locale.forLanguageTag("pt-BR")
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(pt, bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(pt, bytes / (1024.0 * 1024.0))
        else -> "%.1f GB".format(pt, bytes / (1024.0 * 1024.0 * 1024.0))
    }
}

data class ResumoEscopoBackup(
    val aprovadosColecoesEFavoritos: Int = 0,
    val rascunhos: Int = 0,
    val materiaisEMemorias: Int = 0,
    val regras: Int = 0,
    val temMeuJeito: Boolean = false,
    val meuJeitoAtivo: Boolean = false
)

/** Calcula os totais ao vivo dos 5 conjuntos incluídos no backup completo, excluindo conversas temporárias. */
fun resumoEscopoBackup(local: AcervoLocal, gruposTemporarios: Set<String> = emptySet()): ResumoEscopoBackup {
    val permitidas = local.fichas.filter { it.excluidaEm == null && it.grupo !in gruposTemporarios }
    val aprovadas = permitidas.count { it.aprovada }
    val rascunhos = permitidas.count { !it.aprovada }
    val grupos = permitidas.map { it.grupo }.toSet()
    val colecoes = local.colecoes.colecoes.count { c -> c.grupos.isEmpty() || c.grupos.any { it in grupos } }
    val favoritos = (local.favoritos intersect grupos).size
    val materiaisEMemorias = contarMateriaisExportaveis(local.conhecimento) + contarMemoriasExportaveis(local.conhecimento)
    val regras = contarRegrasExportaveis(local.regras)
    val temMeuJeito = local.meuJeito.amostra.isNotBlank()
    return ResumoEscopoBackup(
        aprovadosColecoesEFavoritos = aprovadas + colecoes + favoritos,
        rascunhos = rascunhos,
        materiaisEMemorias = materiaisEMemorias,
        regras = regras,
        temMeuJeito = temMeuJeito,
        meuJeitoAtivo = temMeuJeito && local.meuJeito.ligado
    )
}

data class ResumoPrevia(val titulo: String, val linhas: List<String>, val podeConfirmar: Boolean, val conflitos: Int)

/** Texto da prévia. Só descreve; quem grava é [restaurarPortavel], depois da confirmação. */
fun resumoDaPrevia(previa: PreviaRestauracao): ResumoPrevia {
    val a = previa.acervo
    val conflitos = previa.totalConflitos
    val linhas = mutableListOf(
        "Novos: ${a.novos.size} · Em conflito: $conflitos · Já existentes: ${a.duplicadas}",
        "Coleções: ${previa.colecoes.size} · Favoritos: ${previa.favoritos}"
    )
    if (previa.incluiEspacoCompleto) {
        linhas += "Rascunhos: ${previa.rascunhos} · Materiais: ${previa.materiais} · Memórias: ${previa.memorias}"
        linhas += "Regras pessoais: ${previa.regras} · Meu jeito de escrever: ${if (previa.temMeuJeito) "incluído" else "não incluído"}"
    }
    linhas += "Tudo entra como rascunho para revisão. A aprovação anterior não é restaurada."
    if (conflitos > 0) {
        linhas += "Conflitos ficam como estão, a menos que você marque substituir. Nada é apagado sem essa escolha."
    }
    if (a.rejeitados.isNotEmpty()) {
        linhas += "${a.rejeitados.size} registro(s) inválido(s). O pacote inteiro é recusado e nada será importado."
    }
    return ResumoPrevia("Prévia da importação", linhas, previa.podeRestaurar, conflitos)
}

fun mensagemResultado(r: ResultadoRestauracao): String = when (r) {
    ResultadoRestauracao.NaoConfirmada -> "Importação cancelada. Nada foi alterado."
    is ResultadoRestauracao.Restaurada -> {
        val extras = buildList {
            if (r.materiais > 0) add("${r.materiais} material(is)")
            if (r.memorias > 0) add("${r.memorias} memória(s)")
            if (r.regras > 0) add("${r.regras} regra(s)")
            if (r.meuJeito) add("meu jeito de escrever")
        }
        when {
            r.gravadas.isEmpty() && extras.isEmpty() ->
                "Nenhum explicador novo. Os que já estavam aqui ficaram como estavam."
            r.gravadas.isEmpty() ->
                "Backup restaurado: ${extras.joinToString(", ")}."
            extras.isEmpty() ->
                "${r.gravadas.size} explicador(es) importado(s) como rascunho para revisão."
            else ->
                "${r.gravadas.size} explicador(es) importado(s) como rascunho para revisão. Também restaurados: ${extras.joinToString(", ")}."
        }
    }
    is ResultadoRestauracao.Falhou -> r.motivo
}

fun mensagemExportacao(r: ResultadoExportacao): String = when (r) {
    is ResultadoExportacao.Exportada -> {
        val p = r.pacote
        val partes = buildList {
            if (p.fichas > 0) add("${p.fichas} explicador(es) aprovado(s)")
            if (p.rascunhos > 0) add("${p.rascunhos} rascunho(s)")
            if (p.colecoes > 0) add("${p.colecoes} coleção(ões)")
            if (p.favoritos > 0) add("${p.favoritos} favorito(s)")
            if (p.materiais > 0) add("${p.materiais} material(is)")
            if (p.memorias > 0) add("${p.memorias} memória(s)")
            if (p.regras > 0) add("${p.regras} regra(s)")
            if (p.meuJeito) add("meu jeito de escrever")
        }
        "Backup completo exportado: ${partes.joinToString(", ")}." +
            (if (p.recusadas > 0) " ${p.recusadas} ficaram de fora por não passarem na conferência." else "")
    }
    is ResultadoExportacao.Falhou -> r.motivo
}

fun mensagemFalhaExportacao(e: Throwable): String = when (e) {
    is IllegalArgumentException -> (e.message ?: "Nada para exportar") + ". Nada foi gravado."
    else -> "Falha ao montar o pacote. Nada foi gravado."
}

/** Falha ao ler o arquivo da importação. Em todos os casos o acervo continua como estava. */
fun mensagemFalhaLeitura(e: Throwable): String = when (e) {
    is IOException -> "Não foi possível ler o arquivo. Nada foi alterado."
    is JSONException -> "Arquivo incompleto ou ilegível. Nada foi alterado."
    is IllegalArgumentException, is IllegalStateException -> (e.message ?: "Arquivo inválido") + ". Nada foi alterado."
    else -> "Arquivo inválido. Nada foi alterado."
}

// ---- Tela ----

data class MensagemPortabilidade(val texto: String, val erro: Boolean = false)

@Composable
fun AvisoDeStatus(
    texto: String,
    erro: Boolean = false,
    modifier: Modifier = Modifier
) {
    Text(
        text = texto,
        color = if (erro) MaterialTheme.colorScheme.error else Color.Unspecified,
        modifier = if (erro) {
            modifier.semantics { liveRegion = LiveRegionMode.Polite }
        } else {
            modifier
        }
    )
}

@Composable
private fun LinhaResumoBackup(
    rotulo: String,
    valor: String,
    corRotulo: Color = MaterialTheme.colorScheme.onSurface,
    corValor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = rotulo,
            style = MaterialTheme.typography.bodyMedium,
            color = corRotulo,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valor,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = corValor
        )
    }
}

private fun formatarContagem(quantidade: Int, singular: String, plural: String): String = "$quantidade ${if (quantidade == 1) singular else plural}"

@Composable
fun PortabilidadeTela(
    contexto: Context,
    bib: Biblioteca,
    previa: PreviaRestauracao?,
    mensagem: MensagemPortabilidade?,
    fase: FasePortabilidade = FasePortabilidade.OCIOSA,
    onExportar: () -> Unit,
    onImportar: () -> Unit,
    onConfirmar: (substituirConflitos: Boolean) -> Unit,
    onCancelar: () -> Unit,
    medirEspaco: (Context, Biblioteca) -> MedicaoEspaco = ::medirAreaDoApp,
    lerEscopo: (Context, Biblioteca) -> ResumoEscopoBackup = ::resumoEscopoDoApp,
    corRascunho: Color = corDeRascunho(false),
    revisaoEscopo: Any? = Unit,
    substituirConflitos: Boolean? = null,
    onSubstituirConflitosChange: ((Boolean) -> Unit)? = null
) {
    var medicao by remember { mutableStateOf<MedicaoEspaco?>(null) }
    var escopo by remember { mutableStateOf(ResumoEscopoBackup()) }
    var medicaoFalhou by remember { mutableStateOf(false) }
    var tentativaMedicao by remember { mutableStateOf(0) }
    // Mede e atualiza as contagens do backup depois de exportação, importação, edições nos Ajustes ou nova tentativa manual.
    LaunchedEffect(mensagem, tentativaMedicao, revisaoEscopo) {
        medicaoFalhou = false
        val lidoEscopo = Biblioteca.emOrdem { runCatching { lerEscopo(contexto, bib) }.getOrNull() }
        if (lidoEscopo != null) escopo = lidoEscopo
        val r = withContext(Dispatchers.IO) { runCatching { medirEspaco(contexto, bib) } }
        medicao = r.getOrNull()
        medicaoFalhou = r.isFailure
    }
    var substituirLocal by rememberSaveable { mutableStateOf(false) }
    val substituir = substituirConflitos ?: substituirLocal
    val aoMudarSubstituir: (Boolean) -> Unit = onSubstituirConflitosChange ?: { substituirLocal = it }
    val controlesHabilitados = !fase.ocupada
    val divisorCor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TituloSecao("Exportar e importar")
        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(
                    text = "Backup completo do espaço de trabalho",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LinhaResumoBackup(
                    rotulo = "Explicadores aprovados, coleções e favoritos",
                    valor = formatarContagem(escopo.aprovadosColecoesEFavoritos, "item", "itens")
                )
                HorizontalDivider(color = divisorCor)
                LinhaResumoBackup(
                    rotulo = "Rascunhos em andamento",
                    valor = formatarContagem(escopo.rascunhos, "rascunho", "rascunhos"),
                    corRotulo = corRascunho,
                    corValor = corRascunho
                )
                HorizontalDivider(color = divisorCor)
                LinhaResumoBackup(
                    rotulo = "Base de conhecimento e memórias",
                    valor = formatarContagem(escopo.materiaisEMemorias, "material", "materiais")
                )
                HorizontalDivider(color = divisorCor)
                LinhaResumoBackup(
                    rotulo = "Regras pessoais",
                    valor = formatarContagem(escopo.regras, "regra", "regras")
                )
                HorizontalDivider(color = divisorCor)
                val statusJeito = when {
                    escopo.meuJeitoAtivo -> "Ativo"
                    escopo.temMeuJeito -> "Salvo"
                    else -> "Não definido"
                }
                LinhaResumoBackup(
                    rotulo = "Meu jeito de escrever",
                    valor = statusJeito,
                    corValor = if (escopo.meuJeitoAtivo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = "Ficam de fora apenas login, anexos binários e conversas temporárias. Na importação, explicadores entram como rascunho para revisão.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Botao("Exportar backup completo", enabled = controlesHabilitados) { onExportar() }
            BotaoSecundario("Importar backup", enabled = controlesHabilitados) { onImportar() }
        }

        val textoFase = fase.textoStatus
        if (textoFase != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(textoFase, style = MaterialTheme.typography.bodySmall)
        }

        if (mensagem != null) AvisoDeStatus(mensagem.texto, erro = mensagem.erro)

        if (previa != null) {
            val resumo = resumoDaPrevia(previa)
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TituloSecao(resumo.titulo)
                    resumo.linhas.forEach { Text(it) }
                    if (resumo.podeConfirmar && resumo.conflitos > 0) {
                        HorizontalDivider(color = divisorCor)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .toggleable(
                                    value = substituir,
                                    enabled = controlesHabilitados,
                                    role = Role.Checkbox,
                                    onValueChange = aoMudarSubstituir
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = substituir,
                                onCheckedChange = null,
                                enabled = controlesHabilitados
                            )
                            Text("Substituir os ${resumo.conflitos} registro(s) locais em conflito")
                        }
                    }
                    if (resumo.podeConfirmar) {
                        Botao("Confirmar importação", enabled = controlesHabilitados) {
                            val escolha = substituir
                            if (substituirConflitos == null) substituirLocal = false
                            onConfirmar(escolha)
                        }
                    }
                    BotaoTerciario("Cancelar importação", enabled = controlesHabilitados) {
                        if (substituirConflitos == null) substituirLocal = false
                        onCancelar()
                    }
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)

        // Por último: a medição chega depois e cresce. Acima dos botões, empurraria o toque para fora deles.
        TituloSecao("Armazenamento")
        val m = medicao
        when {
            m != null -> {
                Text("Total ocupado: ${formatarBytes(m.total)} · Pode ser recriado: ${formatarBytes(m.recriavel)}")
                linhasDeEspaco(m).forEach { l ->
                    Text(
                        "${l.rotulo} · ${l.arquivos} arquivo(s) · ${formatarBytes(l.bytes)} · " +
                            (if (l.recriavel) "recriável" else "não recriável")
                    )
                    Text(l.explicacao, style = MaterialTheme.typography.bodySmall)
                }
                Text("Nada é apagado por esta tela.", style = MaterialTheme.typography.bodySmall)
            }
            medicaoFalhou -> {
                AvisoDeStatus("Não foi possível medir o espaço agora.", erro = true)
                BotaoTerciario("Tentar medir novamente") { tentativaMedicao++ }
            }
            else -> Text("Medindo o espaço usado…")
        }
    }
}
