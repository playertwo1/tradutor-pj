package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/*
 * M27 · Segunda opinião opcional (Kotlin puro, sem rede própria).
 * Fluxo: propor (nenhuma chamada) → o gerente confirma (`autorizar`) → `pedirParecer` faz uma chamada.
 * O parecer é um objeto separado, preso ao id da revisão. Nada aqui altera o rascunho, aprova ou toca na Conferencia.
 */

/** Posição do revisor num debate (M28). Informa o gerente; não resolve achado nenhum. */
enum class Posicao { MANTEM, RETIRA, INCONCLUSIVO }

data class RespostaRevisor(
    val resumo: String,
    val achados: List<AchadoAuditoria> = emptyList(),
    val posicao: Posicao = Posicao.INCONCLUSIVO,
)

/** Única saída para o outro provedor. Sem sessão: lançar Falha(401). Implementação real fica fora desta fatia (R7). */
fun interface Revisor { fun revisar(provedor: String, copia: String): RespostaRevisor }

fun provedorRevisor(origem: String): String = when (origem) {
    GPT -> GEM
    GEM -> GPT
    else -> throw IllegalArgumentException("Provedor desconhecido")
}

const val AVISO_COTA = "Esta revisão pode consumir a cota da sua conta no provedor revisor."

/** O que a tela mostra antes do aceite: quem revisa, o texto exato que sai e o aviso de cota. */
class PropostaRevisao internal constructor(
    val atendimentoId: String,
    val revisaoId: String,
    val provedor: String,
    val dados: String,
    val maximoChamadas: Int,
) {
    val aviso: String = if (maximoChamadas == 1) AVISO_COTA else "$AVISO_COTA Até $maximoChamadas chamadas."

    /** Chamar somente a partir da ação explícita do gerente. */
    fun autorizar() = Autorizacao(this)
}

/** Vale para uma execução só. */
class Autorizacao internal constructor(val proposta: PropostaRevisao) {
    private val usada = AtomicBoolean(false)
    internal fun consumir() = check(usada.compareAndSet(false, true)) { "Autorização já usada" }
}

private val ignoradas = setOf("de", "da", "do", "das", "dos")

private fun palavras(s: String) = Regex("""\p{L}+|\p{N}+""")
    .findAll(Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "").lowercase())
    .map { it.value }.toList()

/** D9 no texto original e, depois, retirada das palavras do nome do cliente e da empresa. */
internal fun semIdentidade(texto: String, identidades: Collection<String>): String {
    protegido(texto) { Unit }
    val ids = identidades.flatMap { palavras(it) }.filter { it.length >= 2 && it !in ignoradas }.toSet()
    return normalizar(texto).split(' ', '\n').filter { t -> palavras(t).none { it in ids } }.joinToString(" ")
}

private fun numero(v: Double): String = BigDecimal.valueOf(v)
    .setScale(if (Math.abs(v) < 1000) 4 else 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/**
 * Cópia mínima (M27.2): fórmulas, premissas, fontes e números da revisão. O texto do explicador, o pedido original
 * e os nomes dos cenários não entram. `identidades` são o nome do cliente e da empresa.
 */
fun proporRevisao(
    revisao: Revisao,
    provedorOrigem: String,
    formulas: List<String>,
    fontes: List<String>,
    identidades: Collection<String>,
): PropostaRevisao {
    val c = revisao.conteudo
    fun limpo(s: String) = semIdentidade(s, identidades)
    fun numeros(m: Map<String, Double>) = m.toSortedMap().map { (k, v) -> "Número ${limpo(k)}: ${numero(v)}" }
    val linhas = formulas.map { "Fórmula: ${limpo(it)}" } +
        c.premissas.map { "Premissa: ${limpo(it)}" } +
        fontes.map { "Fonte: ${limpo(it)}" } +
        numeros(c.valores) +
        c.cenarios.flatMapIndexed { i, cenario -> listOf("Cenário ${i + 1}:") + numeros(cenario.valores) }
    val dados = linhas.joinToString("\n")
    protegido(dados) { Unit }
    return PropostaRevisao(revisao.atendimentoId, revisao.id, provedorRevisor(provedorOrigem), dados, 1)
}

/** Parecer guardado à parte da resposta original, preso à revisão que foi enviada. */
data class Parecer(
    val atendimentoId: String,
    val revisaoId: String,
    val provedor: String,
    val resumo: String,
    val achados: List<AchadoAuditoria>,
) {
    fun valePara(revisao: Revisao) = revisao.id == revisaoId && revisao.atendimentoId == atendimentoId
}

enum class FalhaRevisao { SEM_SESSAO, INDISPONIVEL, DEMOROU, CANCELADO }

sealed class DesfechoRevisao {
    data class Recebido(val parecer: Parecer) : DesfechoRevisao()
    data class Falhou(val motivo: FalhaRevisao) : DesfechoRevisao()
}

/** Interrupção pelo gerente. Um controle por pedido; depois de cancelado não volta. */
class ControleRevisao {
    private var tarefa: FutureTask<*>? = null
    @get:Synchronized var cancelado = false
        private set

    @Synchronized fun cancelar() {
        cancelado = true
        tarefa?.cancel(true)
    }

    @Synchronized internal fun vincular(nova: FutureTask<*>): Boolean {
        if (cancelado) return false
        tarefa = nova
        return true
    }
}

const val TEMPO_MAXIMO_REVISAO_MS = 60_000L

internal class Chamada(val resposta: RespostaRevisor?, val falha: FalhaRevisao?)

/** Uma chamada com prazo. Resposta que chega depois do prazo ou do cancelamento é descartada. */
internal fun chamar(revisor: Revisor, provedor: String, texto: String, controle: ControleRevisao, tempoMaximoMs: Long): Chamada {
    val tarefa = FutureTask { revisor.revisar(provedor, texto) }
    if (!controle.vincular(tarefa)) return Chamada(null, FalhaRevisao.CANCELADO)
    Thread(tarefa, "revisor").apply { isDaemon = true }.start()
    return try {
        val r = tarefa.get(tempoMaximoMs, TimeUnit.MILLISECONDS)
        if (controle.cancelado) Chamada(null, FalhaRevisao.CANCELADO) else Chamada(r, null)
    } catch (_: TimeoutException) {
        tarefa.cancel(true)
        Chamada(null, FalhaRevisao.DEMOROU)
    } catch (_: CancellationException) {
        Chamada(null, FalhaRevisao.CANCELADO)
    } catch (e: InterruptedException) {
        tarefa.cancel(true)
        Thread.currentThread().interrupt()
        Chamada(null, FalhaRevisao.CANCELADO)
    } catch (e: ExecutionException) {
        val codigo = (e.cause as? Falha)?.codigo
        Chamada(null, if (codigo == 401 || codigo == 403) FalhaRevisao.SEM_SESSAO else FalhaRevisao.INDISPONIVEL)
    }
}

/** Bloqueia a thread chamadora: usar fora da thread principal. */
fun pedirParecer(
    autorizacao: Autorizacao,
    revisor: Revisor,
    controle: ControleRevisao = ControleRevisao(),
    tempoMaximoMs: Long = TEMPO_MAXIMO_REVISAO_MS,
): DesfechoRevisao {
    autorizacao.consumir()
    val p = autorizacao.proposta
    val c = chamar(revisor, p.provedor, p.dados, controle, tempoMaximoMs)
    val r = c.resposta ?: return DesfechoRevisao.Falhou(c.falha!!)
    return DesfechoRevisao.Recebido(Parecer(p.atendimentoId, p.revisaoId, p.provedor, r.resumo, r.achados))
}
