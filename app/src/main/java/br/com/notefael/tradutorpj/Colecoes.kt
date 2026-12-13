package br.com.notefael.tradutorpj

import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/*
 * M53 · Favoritos, coleções e busca (H5, H9, D7, D9). Funções puras: nada grava HTML nem muda aprovação.
 * Coleção é preferência JSON por id de grupo. Favoritos continuam em [CHAVE_FAVORITOS].
 */

const val CHAVE_COLECOES = "colecoes"

/** shortcut: 30 dias sem série SGS, mesma janela de fonte do reuso; trocar se a decisão de produto fixar outro prazo. */
private const val DIAS_IDADE_FONTE = 30L
private val DIA_FILTRO: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

data class Colecao(val id: String, val nome: String, val grupos: Set<String>, val restrita: Boolean = false)

data class EstadoColecoes(val colecoes: List<Colecao> = emptyList())

enum class SituacaoRevisao { RASCUNHO, APROVADO, DESATUALIZADO }

/** Aprovado abre ou apresenta. Rascunho continua a revisão. Desatualizado não apresenta (D7). */
enum class AcaoContinuidade(val rotulo: String, val destino: String) {
    ABRIR("Abrir", "Apresentar"),
    CONTINUAR("Continuar revisão", "Revisar"),
    ATUALIZAR("Atualizar", "Revisar"),
}

data class FiltroColecao(
    val texto: String = "",
    val produto: String? = null,
    val desde: Long? = null,
    val ate: Long? = null,
    val situacao: SituacaoRevisao? = null,
    val colecaoId: String? = null,
    val somenteFavoritos: Boolean = false,
)

data class ItemBiblioteca(
    val ficha: Ficha,
    val situacao: SituacaoRevisao,
    val favorito: Boolean,
    val colecoes: List<String>,
    val acao: AcaoContinuidade,
)

data class Recente(val ficha: Ficha, val acao: AcaoContinuidade)

/** Rótulo de busca: produto e cliente. Nunca um trecho dos dados. */
data class SugestaoGeral(val grupo: String, val rotulo: String)

private fun semAcento(s: String) =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "").lowercase()

private fun nomeValido(nome: String) =
    nome.isNotBlank() && nome.length <= 80 && nome.none { it in "<>\"\\\n" } && !bloqueado(nome)

private fun lerDia(s: String): LocalDate? =
    runCatching { LocalDate.parse(s) }.getOrNull() ?: runCatching { LocalDate.parse(s, DIA_FILTRO) }.getOrNull()

/** Início do dia local. Texto inválido não filtra. */
fun millisDoDia(texto: String, zona: ZoneId = ZoneId.systemDefault()): Long? {
    val dia = lerDia(texto.trim()) ?: return null
    return dia.atStartOfDay(zona).toInstant().toEpochMilli()
}

fun gruposRestritos(estado: EstadoColecoes): Set<String> =
    estado.colecoes.filter { it.restrita }.flatMap { it.grupos }.toSet()

fun criarColecao(
    estado: EstadoColecoes,
    nome: String,
    restrita: Boolean = false,
    id: String = UUID.randomUUID().toString(),
): EstadoColecoes {
    val nomeLimpo = nome.trim()
    if (!nomeValido(nomeLimpo) || id.isBlank()) return estado
    if (estado.colecoes.any { it.id == id || semAcento(it.nome) == semAcento(nomeLimpo) }) return estado
    return estado.copy(colecoes = estado.colecoes + Colecao(id, nomeLimpo, emptySet(), restrita))
}

/** Só muda o nome. Os ids de grupo permanecem; nenhum arquivo entra aqui. */
fun renomearColecao(estado: EstadoColecoes, id: String, nome: String): EstadoColecoes {
    val atual = estado.colecoes.find { it.id == id } ?: return estado
    val nomeLimpo = nome.trim()
    if (!nomeValido(nomeLimpo) || atual.nome == nomeLimpo) return estado
    if (estado.colecoes.any { it.id != id && semAcento(it.nome) == semAcento(nomeLimpo) }) return estado
    return estado.copy(colecoes = estado.colecoes.map { if (it.id == id) it.copy(nome = nomeLimpo) else it })
}

fun incluirNaColecao(estado: EstadoColecoes, colecaoId: String, grupo: String): EstadoColecoes {
    if (grupo.isBlank() || estado.colecoes.none { it.id == colecaoId }) return estado
    return estado.copy(colecoes = estado.colecoes.map {
        if (it.id == colecaoId) it.copy(grupos = it.grupos + grupo) else it
    })
}

/** Tira o grupo desta coleção. As outras coleções e o explicador ficam. */
fun removerDaColecao(estado: EstadoColecoes, colecaoId: String, grupo: String): EstadoColecoes =
    estado.copy(colecoes = estado.colecoes.map {
        if (it.id == colecaoId) it.copy(grupos = it.grupos - grupo) else it
    })

fun gravarColecoes(estado: EstadoColecoes): String {
    val arr = JSONArray()
    estado.colecoes.forEach { c ->
        val grupos = JSONArray()
        c.grupos.filter { it.isNotBlank() }.sorted().forEach { grupos.put(it) }
        arr.put(JSONObject().put("id", c.id).put("nome", c.nome).put("restrita", c.restrita).put("grupos", grupos))
    }
    return JSONObject().put("versao", 1).put("colecoes", arr).toString()
}

fun lerColecoes(valor: String?): EstadoColecoes {
    if (valor.isNullOrBlank()) return EstadoColecoes()
    val raiz = runCatching { JSONObject(valor) }.getOrNull() ?: return EstadoColecoes()
    if (raiz.optInt("versao") != 1) return EstadoColecoes()
    val arr = raiz.optJSONArray("colecoes") ?: return EstadoColecoes()
    val lista = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val nome = o.optString("nome")
            if (id.isBlank() || nome.isBlank()) continue
            val gruposJson = o.optJSONArray("grupos")
            val grupos = buildSet {
                if (gruposJson != null) for (j in 0 until gruposJson.length()) {
                    val g = gruposJson.optString(j)
                    if (g.isNotBlank()) add(g)
                }
            }
            add(Colecao(id, nome, grupos, o.optBoolean("restrita")))
        }
    }
    return EstadoColecoes(lista)
}

/**
 * Aprovado com série SGS vencida ([serieDefasada]) ou, sem série, com data de fonte acima de [DIAS_IDADE_FONTE].
 * Rascunho permanece rascunho: a ação é continuar a revisão, não apresentar.
 */
fun fonteDefasada(f: Ficha, hoje: LocalDate): Boolean {
    val raiz = runCatching { JSONObject(f.dados) }.getOrNull() ?: return false
    val indices = buildString {
        append(raiz.optString("indices"))
        val leitor = runCatching { f.dadosDoLeitor() }.getOrNull()
        if (!leitor.isNullOrBlank()) {
            append('\n')
            append(runCatching { JSONObject(leitor).optString("indices") }.getOrDefault(""))
        }
    }
    val observacoes = observacoesDoTexto(indices)
    if (observacoes.isNotEmpty()) return observacoes.any { serieDefasada(it.serie, it.dataReferencia, hoje) }
    val datas = mutableListOf<LocalDate>()
    lerDia(raiz.optString("fonteData"))?.let { datas += it }
    val fontes = raiz.optJSONObject("visual")?.optJSONArray("fontes")
    if (fontes != null) for (i in 0 until fontes.length()) {
        lerDia(fontes.optJSONObject(i)?.optString("data").orEmpty())?.let { datas += it }
    }
    if (datas.isEmpty()) return false
    return datas.any { ChronoUnit.DAYS.between(it, hoje) > DIAS_IDADE_FONTE }
}

fun situacaoDaFicha(f: Ficha, hoje: LocalDate): SituacaoRevisao = when {
    !f.aprovada -> SituacaoRevisao.RASCUNHO
    fonteDefasada(f, hoje) -> SituacaoRevisao.DESATUALIZADO
    else -> SituacaoRevisao.APROVADO
}

fun acaoDe(situacao: SituacaoRevisao): AcaoContinuidade = when (situacao) {
    SituacaoRevisao.APROVADO -> AcaoContinuidade.ABRIR
    SituacaoRevisao.RASCUNHO -> AcaoContinuidade.CONTINUAR
    SituacaoRevisao.DESATUALIZADO -> AcaoContinuidade.ATUALIZAR
}

fun filtrarBiblioteca(
    fichas: List<Ficha>,
    favoritos: Set<String>,
    estado: EstadoColecoes,
    filtro: FiltroColecao,
    hoje: LocalDate = LocalDate.now(),
): List<ItemBiblioteca> {
    if (fichas.isEmpty()) return emptyList()
    val estadoBusca = when (filtro.situacao) {
        SituacaoRevisao.RASCUNHO -> EstadoAcervo.RASCUNHO
        SituacaoRevisao.APROVADO, SituacaoRevisao.DESATUALIZADO -> EstadoAcervo.APROVADO
        null -> EstadoAcervo.TODOS
    }
    val busca = buscarAcervo(fichas, FiltroAcervo(filtro.texto, filtro.produto, estadoBusca)) { true }
    val itens = (busca as? ResultadoBusca.Itens)?.itens ?: return emptyList()
    val gruposColecao = filtro.colecaoId?.let { id -> estado.colecoes.find { it.id == id }?.grupos ?: emptySet() }
    return itens.mapNotNull { item ->
        val f = item.atual
        if (gruposColecao != null && f.grupo !in gruposColecao) return@mapNotNull null
        if (filtro.somenteFavoritos && f.grupo !in favoritos) return@mapNotNull null
        if (filtro.desde != null && f.data < filtro.desde) return@mapNotNull null
        if (filtro.ate != null && f.data > filtro.ate) return@mapNotNull null
        val situacao = situacaoDaFicha(f, hoje)
        if (filtro.situacao != null && situacao != filtro.situacao) return@mapNotNull null
        ItemBiblioteca(
            f,
            situacao,
            f.grupo in favoritos,
            estado.colecoes.filter { f.grupo in it.grupos }.map { it.id },
            acaoDe(situacao),
        )
    }
}

fun recentes(fichas: List<Ficha>, hoje: LocalDate, limite: Int = 8): List<Recente> =
    fichas.groupBy { it.grupo }.values
        .map { grupo -> grupo.maxWith(compareBy<Ficha> { it.versao }.thenBy { it.data }) }
        .sortedByDescending { it.data }
        .take(limite.coerceAtLeast(0))
        .map { Recente(it, acaoDe(situacaoDaFicha(it, hoje))) }

/**
 * Sugestão geral: não lista grupo de coleção restrita e não devolve nome nem trecho desses itens.
 * O rótulo dos demais é só produto e cliente, nunca o texto do explicador.
 */
fun sugestoesGerais(
    fichas: List<Ficha>,
    estado: EstadoColecoes,
    texto: String,
    hoje: LocalDate = LocalDate.now(),
): List<SugestaoGeral> {
    val palavras = semAcento(texto).split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (palavras.isEmpty()) return emptyList()
    val restritos = gruposRestritos(estado)
    return fichas.groupBy { it.grupo }.values.mapNotNull { versoes ->
        val f = versoes.maxWith(compareBy<Ficha> { it.versao }.thenBy { it.data })
        val publico = semAcento("${f.produto} ${f.cliente}")
        val interno = semAcento(runCatching { JSONObject(f.dados).optString("explicacao") }.getOrDefault(""))
        if (palavras.any { it !in publico && it !in interno }) return@mapNotNull null
        if (f.grupo in restritos) return@mapNotNull null
        SugestaoGeral(f.grupo, "${f.produto} · ${f.cliente}")
    }.sortedBy { it.rotulo }
}

/** Estruturas reutilizáveis fora de coleção restrita. O grupo restrito nem entra na lista. */
fun estruturasGerais(
    fichas: List<Ficha>,
    estado: EstadoColecoes,
    pedido: PedidoDeReuso,
    memoriaLigada: Boolean,
    grupoAtual: String? = null,
): List<EstruturaSugerida> {
    val ocultos = gruposRestritos(estado)
    return sugerirEstruturas(fichas.filter { it.grupo !in ocultos }, pedido, memoriaLigada, grupoAtual)
}
