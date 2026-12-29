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
 * M53 · Favoritos, coleções e busca (H5, D7). Funções puras: nada grava HTML nem muda aprovação.
 * Coleção é preferência JSON por id de grupo. Favoritos continuam em [CHAVE_FAVORITOS].
 */

const val CHAVE_COLECOES = "colecoes"
const val CHAVE_ORDENACAO_BIBLIOTECA = "ordenacao_biblioteca"

/** shortcut: 30 dias sem série SGS, mesma janela de fonte do reuso; trocar se a decisão de produto fixar outro prazo. */
private const val DIAS_IDADE_FONTE = 30L
private val DIA_FILTRO: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")
private val REGEX_ACENTOS = Regex("""\p{M}""")
private val REGEX_ESPACOS = Regex("""\s+""")

data class Colecao(val id: String, val nome: String, val grupos: Set<String>)

data class EstadoColecoes(val colecoes: List<Colecao> = emptyList())

enum class SituacaoRevisao { RASCUNHO, APROVADO, DESATUALIZADO }

/** Aprovado abre ou apresenta. Rascunho continua a revisão. Desatualizado não apresenta (D7). */
enum class AcaoContinuidade(val rotulo: String, val destino: String) {
    ABRIR("Abrir", "Apresentar"),
    CONTINUAR("Continuar revisão", "Revisar"),
    ATUALIZAR("Atualizar", "Revisar")
}

enum class CriterioOrdenacao(val rotulo: String, val crescentePadrao: Boolean) {
    DATA("Data", false),
    CLIENTE("Cliente", true),
    PRODUTO("Produto", true),
    FAVORITOS("Favoritos", false)
}

data class OrdenacaoBiblioteca(
    val criterio: CriterioOrdenacao = CriterioOrdenacao.DATA,
    val crescente: Boolean = criterio.crescentePadrao
)

fun gravarOrdenacao(ordenacao: OrdenacaoBiblioteca): String = "${ordenacao.criterio.name}:${if (ordenacao.crescente) "ASC" else "DESC"}"

/** Lê a ordenação persistida; valores ausentes, corrompidos ou desconhecidos caem em Data decrescente. */
fun lerOrdenacao(valor: String?): OrdenacaoBiblioteca {
    if (valor.isNullOrBlank()) return OrdenacaoBiblioteca()
    val partes = valor.trim().uppercase().split(":")
    if (partes.size != 2) return OrdenacaoBiblioteca()
    val criterio = CriterioOrdenacao.entries.find { it.name == partes[0] } ?: return OrdenacaoBiblioteca()
    val crescente = when (partes[1]) {
        "ASC" -> true
        "DESC" -> false
        else -> return OrdenacaoBiblioteca()
    }
    return OrdenacaoBiblioteca(criterio, crescente)
}

data class FiltroColecao(
    val texto: String = "",
    val produto: String? = null,
    val desde: Long? = null,
    val ate: Long? = null,
    val situacao: SituacaoRevisao? = null,
    val colecaoId: String? = null,
    val somenteFavoritos: Boolean = false,
    val ordenacao: OrdenacaoBiblioteca = OrdenacaoBiblioteca()
)

data class ItemBiblioteca(
    val ficha: Ficha,
    val situacao: SituacaoRevisao,
    val favorito: Boolean,
    val colecoes: List<String>,
    val acao: AcaoContinuidade
)

data class Recente(val ficha: Ficha, val acao: AcaoContinuidade)

/** Rótulo de busca: produto e cliente. Nunca um trecho dos dados. */
data class SugestaoGeral(val grupo: String, val rotulo: String)

enum class ErroNomeColecao(val mensagem: String) {
    VAZIO("Informe um nome para a coleção."),
    MUITO_LONGO("O nome deve ter no máximo 80 caracteres."),
    CARACTERE_PROIBIDO("Evite os caracteres <, >, \", \\ ou quebras de linha."),
    DUPLICADO("Já existe uma coleção com esse nome."),
    SEM_ALTERACAO("Digite um nome diferente do atual.")
}

private fun semAcento(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(REGEX_ACENTOS, "").lowercase()

private fun nomeValido(nome: String) = nome.isNotBlank() && nome.length <= 80 && nome.none { it in "<>\"\\\n" }

/** Valida nome de coleção (criação ou renomeação) de forma pura e offline. */
fun validarNomeColecao(
    estado: EstadoColecoes,
    nome: String,
    ignorarId: String? = null
): ErroNomeColecao? {
    val nomeLimpo = nome.trim()
    if (nomeLimpo.isEmpty()) return ErroNomeColecao.VAZIO
    if (nomeLimpo.length > 80) return ErroNomeColecao.MUITO_LONGO
    if (nomeLimpo.any { it in "<>\"\\\n" }) return ErroNomeColecao.CARACTERE_PROIBIDO
    if (ignorarId != null) {
        val atual = estado.colecoes.find { it.id == ignorarId }
        if (atual != null && atual.nome == nomeLimpo) return ErroNomeColecao.SEM_ALTERACAO
    }
    val chave = semAcento(nomeLimpo)
    if (estado.colecoes.any { it.id != ignorarId && semAcento(it.nome) == chave }) {
        return ErroNomeColecao.DUPLICADO
    }
    return null
}

private fun lerDia(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull() ?: runCatching { LocalDate.parse(s, DIA_FILTRO) }.getOrNull()

/** Início do dia local. Texto inválido não filtra. */
fun millisDoDia(texto: String, zona: ZoneId = ZoneId.systemDefault()): Long? {
    val dia = lerDia(texto.trim()) ?: return null
    return dia.atStartOfDay(zona).toInstant().toEpochMilli()
}

fun criarColecao(
    estado: EstadoColecoes,
    nome: String,
    id: String = UUID.randomUUID().toString()
): EstadoColecoes {
    val nomeLimpo = nome.trim()
    if (id.isBlank() || estado.colecoes.any { it.id == id }) return estado
    if (validarNomeColecao(estado, nomeLimpo) != null) return estado
    return estado.copy(colecoes = estado.colecoes + Colecao(id, nomeLimpo, emptySet()))
}

/** Só muda o nome. Os ids de grupo permanecem; nenhum arquivo entra aqui. */
fun renomearColecao(estado: EstadoColecoes, id: String, nome: String): EstadoColecoes {
    if (estado.colecoes.none { it.id == id }) return estado
    val nomeLimpo = nome.trim()
    if (validarNomeColecao(estado, nomeLimpo, ignorarId = id) != null) return estado
    return estado.copy(colecoes = estado.colecoes.map { if (it.id == id) it.copy(nome = nomeLimpo) else it })
}

fun incluirNaColecao(estado: EstadoColecoes, colecaoId: String, grupo: String): EstadoColecoes {
    if (grupo.isBlank() || estado.colecoes.none { it.id == colecaoId }) return estado
    return estado.copy(
        colecoes = estado.colecoes.map {
            if (it.id == colecaoId) it.copy(grupos = it.grupos + grupo) else it
        }
    )
}

/** Tira o grupo desta coleção. As outras coleções e o explicador ficam. */
fun removerDaColecao(estado: EstadoColecoes, colecaoId: String, grupo: String): EstadoColecoes = estado.copy(
    colecoes = estado.colecoes.map {
        if (it.id == colecaoId) it.copy(grupos = it.grupos - grupo) else it
    }
)

fun gravarColecoes(estado: EstadoColecoes): String {
    val arr = JSONArray()
    estado.colecoes.forEach { c ->
        val grupos = JSONArray()
        c.grupos.filter { it.isNotBlank() }.sorted().forEach { grupos.put(it) }
        arr.put(JSONObject().put("id", c.id).put("nome", c.nome).put("grupos", grupos))
    }
    return JSONObject().put("versao", 1).put("colecoes", arr).toString()
}

/** Aviso quando a tela tenta mudar coleções que não se leem. Nada é gravado por cima. */
const val AVISO_COLECOES_ILEGIVEIS = "Não consegui ler suas coleções salvas. Nada foi alterado."

/** Aviso da restauração recusada porque as coleções deste aparelho não se leem. */
const val AVISO_COLECOES_ILEGIVEIS_RESTAURACAO = "Não consegui ler as coleções salvas neste aparelho. Nada foi restaurado e o acervo foi mantido."

/** Texto sem ponto final: [mensagemFalhaExportacao] acrescenta ". Nada foi gravado.". */
const val AVISO_COLECOES_ILEGIVEIS_EXPORTACAO = "Não consegui ler as coleções salvas neste aparelho, então não exporto sem elas"

/**
 * Coleções do valor salvo. Nulo quando o valor existe e não se lê (JSON inválido, versão diferente de 1, sem a lista
 * "colecoes" ou item malformado): quem grava não pode substituí-lo. Valor nulo ou vazio é lista vazia normal.
 */
fun lerColecoesOuNulo(valor: String?): EstadoColecoes? {
    if (valor.isNullOrBlank()) return EstadoColecoes()
    val raiz = runCatching { JSONObject(valor) }.getOrNull() ?: return null
    if (raiz.optInt("versao") != 1) return null
    val arr = raiz.optJSONArray("colecoes") ?: return null
    val lista = mutableListOf<Colecao>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: return null
        val id = o.optString("id")
        val nome = o.optString("nome")
        val gruposJson = o.optJSONArray("grupos") ?: return null
        if (id.isBlank() || nome.isBlank()) return null
        val grupos = buildSet {
            for (j in 0 until gruposJson.length()) {
                val g = gruposJson.optString(j)
                if (g.isNotBlank()) add(g)
            }
        }
        lista += Colecao(id, nome, grupos)
    }
    return EstadoColecoes(lista)
}

/** Como [lerColecoesOuNulo], mas valor ilegível vira lista vazia. Só para leitura: quem grava usa [lerColecoesOuNulo]. */
fun lerColecoes(valor: String?): EstadoColecoes = lerColecoesOuNulo(valor) ?: EstadoColecoes()

data class EntradaIndiceBiblioteca(
    val situacao: SituacaoRevisao,
    val explicacaoNormalizada: String,
    val publicoNormalizado: String
)

/** Índice por id de ficha para evitar re-leitura de JSON ao filtrar, listar recentes ou sugerir. */
data class IndiceBiblioteca(
    val hoje: LocalDate,
    val porFichaId: Map<String, EntradaIndiceBiblioteca>
) {
    fun situacaoDe(f: Ficha, dataReferencia: LocalDate): SituacaoRevisao = if (hoje == dataReferencia) {
        porFichaId[f.id]?.situacao ?: situacaoDaFicha(f, dataReferencia)
    } else {
        situacaoDaFicha(f, dataReferencia)
    }

    fun explicacaoDe(f: Ficha): String = porFichaId[f.id]?.explicacaoNormalizada ?: explicacaoNormalizadaDaFicha(f)

    fun publicoDe(f: Ficha): String = porFichaId[f.id]?.publicoNormalizado ?: semAcento("${f.produto} ${f.cliente}")
}

private fun explicacaoDoJson(raiz: JSONObject): String {
    val direta = raiz.optString("explicacao")
    if (direta.isNotEmpty()) return direta
    val plano = runCatching { registroPlanoDe(raiz) }.getOrNull()
    return if (plano != null && plano !== raiz) plano.optString("explicacao") else ""
}

private fun explicacaoNormalizadaDaFicha(f: Ficha): String {
    val texto = runCatching { explicacaoDoJson(JSONObject(f.dados)) }.getOrDefault("")
    return if (texto.isEmpty()) "" else semAcento(texto)
}

private fun fonteDefasadaDe(raiz: JSONObject, hoje: LocalDate): Boolean {
    val plano = runCatching { registroPlanoDe(raiz) }.getOrNull()
    val indicesRaiz = raiz.optString("indices")
    val indicesPlano = if (plano != null && plano !== raiz) plano.optString("indices") else ""
    val indices = when {
        indicesPlano.isEmpty() -> indicesRaiz
        indicesRaiz.isEmpty() -> indicesPlano
        else -> "$indicesRaiz\n$indicesPlano"
    }
    val observacoes = observacoesDoTexto(indices)
    if (observacoes.isNotEmpty()) return observacoes.any { serieDefasada(it.serie, it.dataReferencia, hoje) }
    val datas = mutableListOf<LocalDate>()
    lerDia(raiz.optString("fonteData"))?.let { datas += it }
    val fontes = raiz.optJSONObject("visual")?.optJSONArray("fontes")
    if (fontes != null) {
        for (i in 0 until fontes.length()) {
            lerDia(fontes.optJSONObject(i)?.optString("data").orEmpty())?.let { datas += it }
        }
    }
    if (datas.isEmpty()) return false
    return datas.any { ChronoUnit.DAYS.between(it, hoje) > DIAS_IDADE_FONTE }
}

/** Lê cada `Ficha.dados` uma única vez para pré-calcular situação e texto normalizado de busca. */
fun indexarBiblioteca(fichas: List<Ficha>, hoje: LocalDate): IndiceBiblioteca {
    val mapa = HashMap<String, EntradaIndiceBiblioteca>(fichas.size)
    for (f in fichas) {
        val raiz = runCatching { JSONObject(f.dados) }.getOrNull()
        val situacao = when {
            !f.aprovada -> SituacaoRevisao.RASCUNHO
            raiz != null && fonteDefasadaDe(raiz, hoje) -> SituacaoRevisao.DESATUALIZADO
            else -> SituacaoRevisao.APROVADO
        }
        val explicacao = if (raiz != null) explicacaoDoJson(raiz) else ""
        mapa[f.id] = EntradaIndiceBiblioteca(
            situacao = situacao,
            explicacaoNormalizada = if (explicacao.isEmpty()) "" else semAcento(explicacao),
            publicoNormalizado = semAcento("${f.produto} ${f.cliente}")
        )
    }
    return IndiceBiblioteca(hoje, mapa)
}

/**
 * Aprovado com série SGS vencida ([serieDefasada]) ou, sem série, com data de fonte acima de [DIAS_IDADE_FONTE].
 * Rascunho permanece rascunho: a ação é continuar a revisão, não apresentar.
 */
fun fonteDefasada(f: Ficha, hoje: LocalDate): Boolean {
    val raiz = runCatching { JSONObject(f.dados) }.getOrNull() ?: return false
    return fonteDefasadaDe(raiz, hoje)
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
    indice: IndiceBiblioteca? = null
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
    val filtrados = itens.mapNotNull { item ->
        val f = item.atual
        if (gruposColecao != null && f.grupo !in gruposColecao) return@mapNotNull null
        if (filtro.somenteFavoritos && f.grupo !in favoritos) return@mapNotNull null
        if (filtro.desde != null && f.data < filtro.desde) return@mapNotNull null
        if (filtro.ate != null && f.data > filtro.ate) return@mapNotNull null
        val situacao = indice?.situacaoDe(f, hoje) ?: situacaoDaFicha(f, hoje)
        if (filtro.situacao != null && situacao != filtro.situacao) return@mapNotNull null
        ItemBiblioteca(
            f,
            situacao,
            f.grupo in favoritos,
            estado.colecoes.filter { f.grupo in it.grupos }.map { it.id },
            acaoDe(situacao)
        )
    }
    return ordenarBiblioteca(filtrados, filtro.ordenacao)
}

private fun ordenarBiblioteca(itens: List<ItemBiblioteca>, ordenacao: OrdenacaoBiblioteca): List<ItemBiblioteca> {
    if (itens.size <= 1) return itens
    val comparador: Comparator<ItemBiblioteca> = when (ordenacao.criterio) {
        CriterioOrdenacao.DATA -> if (ordenacao.crescente) {
            compareBy { it.ficha.data }
        } else {
            compareByDescending { it.ficha.data }
        }
        CriterioOrdenacao.CLIENTE -> if (ordenacao.crescente) {
            compareBy<ItemBiblioteca> { semAcento(it.ficha.cliente) }.thenByDescending { it.ficha.data }
        } else {
            compareByDescending<ItemBiblioteca> { semAcento(it.ficha.cliente) }.thenByDescending { it.ficha.data }
        }
        CriterioOrdenacao.PRODUTO -> if (ordenacao.crescente) {
            compareBy<ItemBiblioteca> { semAcento(it.ficha.produto) }.thenByDescending { it.ficha.data }
        } else {
            compareByDescending<ItemBiblioteca> { semAcento(it.ficha.produto) }.thenByDescending { it.ficha.data }
        }
        CriterioOrdenacao.FAVORITOS -> if (ordenacao.crescente) {
            compareBy<ItemBiblioteca> { it.favorito }.thenByDescending { it.ficha.data }
        } else {
            compareByDescending<ItemBiblioteca> { it.favorito }.thenByDescending { it.ficha.data }
        }
    }
    return itens.sortedWith(comparador)
}

fun recentes(
    fichas: List<Ficha>,
    hoje: LocalDate,
    limite: Int = 8,
    indice: IndiceBiblioteca? = null
): List<Recente> = fichas.groupBy { it.grupo }.values
    .map { grupo -> grupo.maxWith(compareBy<Ficha> { it.versao }.thenBy { it.data }) }
    .sortedByDescending { it.data }
    .take(limite.coerceAtLeast(0))
    .map { Recente(it, acaoDe(indice?.situacaoDe(it, hoje) ?: situacaoDaFicha(it, hoje))) }

/**
 * Sugestão geral pela última versão de cada atendimento. O rótulo é produto e cliente, nunca o texto do explicador.
 */
fun sugestoesGerais(
    fichas: List<Ficha>,
    texto: String,
    hoje: LocalDate = LocalDate.now(),
    indice: IndiceBiblioteca? = null
): List<SugestaoGeral> {
    if (texto.isBlank()) return emptyList()
    val palavras = semAcento(texto).split(REGEX_ESPACOS).filter { it.isNotEmpty() }
    if (palavras.isEmpty()) return emptyList()
    return fichas.groupBy { it.grupo }.values.mapNotNull { versoes ->
        val f = versoes.maxWith(compareBy<Ficha> { it.versao }.thenBy { it.data })
        val publico = indice?.publicoDe(f) ?: semAcento("${f.produto} ${f.cliente}")
        val interno = indice?.explicacaoDe(f) ?: explicacaoNormalizadaDaFicha(f)
        if (palavras.any { it !in publico && it !in interno }) return@mapNotNull null
        SugestaoGeral(f.grupo, "${f.produto} · ${f.cliente}")
    }.sortedBy { it.rotulo }
}
