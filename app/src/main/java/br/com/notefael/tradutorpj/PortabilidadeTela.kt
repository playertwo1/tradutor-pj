package br.com.notefael.tradutorpj

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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

data class ResumoPrevia(val titulo: String, val linhas: List<String>, val podeConfirmar: Boolean, val conflitos: Int)

/** Texto da prévia. Só descreve; quem grava é [restaurarPortavel], depois da confirmação. */
fun resumoDaPrevia(previa: PreviaRestauracao): ResumoPrevia {
    val a = previa.acervo
    val linhas = mutableListOf(
        "Novos: ${a.novos.size} · Em conflito: ${a.conflitos.size} · Já existentes: ${a.duplicadas}",
        "Coleções: ${previa.colecoes.size} · Favoritos: ${previa.favoritos}",
        "Tudo entra como rascunho para revisão. A aprovação anterior não é restaurada."
    )
    if (a.conflitos.isNotEmpty()) {
        linhas += "Conflitos ficam como estão, a menos que você marque substituir. Nada é apagado sem essa escolha."
    }
    if (a.rejeitados.isNotEmpty()) {
        linhas += "${a.rejeitados.size} registro(s) inválido(s). O pacote inteiro é recusado e nada será importado."
    }
    return ResumoPrevia("Prévia da importação", linhas, previa.podeRestaurar, a.conflitos.size)
}

fun mensagemResultado(r: ResultadoRestauracao): String = when (r) {
    ResultadoRestauracao.NaoConfirmada -> "Importação cancelada. Nada foi alterado."
    is ResultadoRestauracao.Restaurada -> if (r.gravadas.isEmpty()) {
        "Nenhum explicador novo. Os que já estavam aqui ficaram como estavam."
    } else {
        "${r.gravadas.size} explicador(es) importado(s) como rascunho para revisão."
    }
    is ResultadoRestauracao.Falhou -> r.motivo
}

fun mensagemExportacao(r: ResultadoExportacao): String = when (r) {
    is ResultadoExportacao.Exportada ->
        "Biblioteca exportada: ${r.pacote.fichas} explicador(es) aprovado(s), " +
            "${r.pacote.colecoes} coleção(ões), ${r.pacote.favoritos} favorito(s)." +
            (if (r.pacote.recusadas > 0) " ${r.pacote.recusadas} ficaram de fora por não passarem na conferência." else "")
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
    medirEspaco: (Context, Biblioteca) -> MedicaoEspaco = ::medirAreaDoApp
) {
    var medicao by remember { mutableStateOf<MedicaoEspaco?>(null) }
    var medicaoFalhou by remember { mutableStateOf(false) }
    var tentativaMedicao by remember { mutableStateOf(0) }
    // Mede de novo depois de cada exportação, importação ou nova tentativa manual.
    LaunchedEffect(mensagem, tentativaMedicao) {
        medicaoFalhou = false
        val r = withContext(Dispatchers.IO) { runCatching { medirEspaco(contexto, bib) } }
        medicao = r.getOrNull()
        medicaoFalhou = r.isFailure
    }
    var substituir by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(previa == null) {
        if (previa == null) substituir = false
    }
    val controlesHabilitados = !fase.ocupada

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TituloSecao("Exportar e importar")
        Text(
            "O pacote leva só explicadores aprovados, coleções e favoritos. Na volta, tudo entra como rascunho.",
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            "Ficam de fora: rascunhos, anexos, materiais, memórias, regras pessoais, preferências, login e conversas temporárias. " +
                "Eles só existem neste aparelho: desinstalar o app ou trocar de celular apaga.",
            style = MaterialTheme.typography.bodySmall
        )
        BotaoSecundario("Exportar biblioteca", enabled = controlesHabilitados) { onExportar() }
        BotaoSecundario("Importar biblioteca", enabled = controlesHabilitados) { onImportar() }

        val textoFase = fase.textoStatus
        if (textoFase != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(textoFase, style = MaterialTheme.typography.bodySmall)
        }

        if (mensagem != null) AvisoDeStatus(mensagem.texto, erro = mensagem.erro)

        if (previa != null) {
            val resumo = resumoDaPrevia(previa)
            TituloSecao(resumo.titulo)
            resumo.linhas.forEach { Text(it) }
            if (resumo.podeConfirmar && resumo.conflitos > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = substituir,
                            enabled = controlesHabilitados,
                            role = Role.Checkbox,
                            onValueChange = { substituir = it }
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
            if (resumo.podeConfirmar) Botao("Confirmar importação", enabled = controlesHabilitados) { onConfirmar(substituir) }
            BotaoTerciario("Cancelar importação", enabled = controlesHabilitados) { onCancelar() }
        }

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
