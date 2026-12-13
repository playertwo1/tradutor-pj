package br.com.notefael.tradutorpj

import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * M24: pesquisa orientada pela pergunta. Lógica pura, sem rede.
 * A consulta é montada só com termos de um vocabulário público: nome, valor, taxa do cliente ou anexo
 * que não esteja nele não sai do aparelho (D9, H8, H9). Anexos nem entram aqui.
 */

data class Intervalo(val inicio: LocalDate, val fim: LocalDate)

data class Restricoes(val soOficiais: Boolean = false, val semProjecoes: Boolean = false, val periodo: Intervalo? = null)

data class Questao(val texto: String, val series: List<SerieOficial>, val normativa: Boolean)

sealed class Extracao {
    data class Questoes(val questoes: List<Questao>, val restricoes: Restricoes) : Extracao()

    /** D9: nada é pesquisado. Só a categoria, sem trecho. */
    data class Bloqueada(val motivos: Set<Motivo>) : Extracao()
}

/** Ordem de declaração é a ordem de prioridade. */
enum class ClasseFonte(val rotulo: String, val oficial: Boolean) {
    API_OFICIAL("API oficial", true),
    REGULADOR_NORMA("Regulador ou norma", true),
    PUBLICACAO_RECONHECIDA("Publicação reconhecida", false),
    COMPLEMENTAR("Pesquisa complementar", false),
}

/**
 * O que a busca devolve. Não traz classe: ela sai do endereço, em [classificar].
 * [assunto] agrupa fontes sobre o mesmo ponto e [posicao] é o que a fonte afirma sobre ele.
 * [vigente] nulo: a fonte não confirma nem nega vigência.
 */
data class AchadoBruto(
    val titulo: String,
    val url: String,
    val publicadaEm: LocalDate? = null,
    val cobertura: Intervalo? = null,
    val assunto: String? = null,
    val posicao: String? = null,
    val vigente: Boolean? = null,
    val projecao: Boolean = false,
)

/** Recebe apenas [Questao.texto]. A implementação real fica de fora. */
fun interface BuscaPublica {
    fun buscar(consulta: String): List<AchadoBruto>
}

data class Fonte(val achado: AchadoBruto, val classe: ClasseFonte)

/** Fonte avaliada, com o motivo da inclusão ou do descarte. */
data class Decisao(val fonte: Fonte, val incluida: Boolean, val motivo: String)

/** [vencedora] nula: mesma classe e mesma data afirmam coisas diferentes, ou só há norma revogada. */
data class ConflitoDeFontes(val assunto: String, val vencedora: Fonte?, val divergentes: List<Fonte>, val criterio: String)

data class ResultadoQuestao(
    val questao: Questao,
    val decisoes: List<Decisao>,
    val conflitos: List<ConflitoDeFontes>,
    val lacunas: List<Intervalo>,
    /** Só verdadeiro em questão normativa com fonte oficial que confirma vigência, sem conflito em aberto. */
    val vigenciaConfirmada: Boolean,
    val consultasSgs: List<String>,
    val avisos: List<String>,
) {
    /** Em ordem de prioridade de classe e, dentro dela, da mais recente. */
    val incluidas: List<Fonte> get() = decisoes.filter { it.incluida }.map { it.fonte }
}

// ---------- M24.1 extração ----------

private const val NORMA_NUMERADA =
    """(?:lei(?:\s+complementar)?|resolu[çc][ãa]o(?:\s+(?:conjunta|cmn|bcb))?|circular(?:\s+bcb)?|instru[çc][ãa]o\s+normativa(?:\s+(?:bcb|rfb))?)(?:\s+n[º°o]?\.?)?\s+\d{1,3}(?:\.?\d{3})?(?:/\d{4})?"""

private const val VOCABULARIO =
    """sgs\s*\d{1,5}|capital de giro|custo efetivo total|banco central|taxa referencial|antecipa[çc][ãa]o|receb[íi]veis|""" +
        """cdi|selic|ipca|inpc|igp-?m|tr|iof|fgc|cdb|lci|lca|cet|sac|price|bcb|cmn|cvm|susep|copom|""" +
        """cons[óo]rcios?|contempla[çc][ãa]o|lance|taxa de administra[çc][ãa]o|fundo de reserva|""" +
        """financiamentos?|empr[ée]stimos?|cr[ée]dito|amortiza[çc][ãa]o|portabilidade|seguros?|tributa[çc][ãa]o|impostos?|""" +
        """juros|taxas?|infla[çc][ãa]o|[íi]ndices?|s[ée]rie|hist[óo]ric[oa]|""" +
        """normas?|leis?|resolu[çc][ãa]o|circular|regulamenta[çc][ãa]o|regras?|vig[êe]ncia|vigentes?"""

private val termo = Regex("""(?<![\p{L}\p{N}])(?:$NORMA_NUMERADA|$VOCABULARIO)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

/** Sozinhos não dizem sobre o que pesquisar. */
private val generico = Regex(
    """(?i)taxas?|juros|[íi]ndices?|s[ée]rie|hist[óo]ric[oa]|normas?|leis?|resolu[çc][ãa]o|circular|regulamenta[çc][ãa]o|regras?|vig[êe]ncia|vigentes?|bcb|banco central|cr[ée]dito"""
)
private val normativo = Regex("""(?i)\b(?:normas?|leis?|resolu|circular|instru[çc]|regulament|regras?|vig[êe]n)""")
private val fimDeFrase = Regex("""[?!;\n]+|\.(?=\s+\p{Lu}|\s*$)""")

private val soOficiaisRx =
    Regex("""(?i)\b(?:s[óo]|somente|apenas|exclusivamente)\s+(?:(?:em|com|de|as|use|usar)\s+)*(?:fontes?|dados)\s+oficia(?:l|is)""")
private val semProjecoesRx = Regex("""(?i)\b(?:sem|nada de|n[ãa]o (?:use|usar|incluir|inclua))\s+(?:proje[çc]|previs|expectativa|estimativa)""")
private val faixaAnos = Regex("""(?i)\b(?:entre|de)\s+((?:19|20)\d{2})\s+(?:e|a|at[ée])\s+((?:19|20)\d{2})\b""")
private val desdeAno = Regex("""(?i)\bdesde\s+((?:19|20)\d{2})\b""")
private val anoUnico = Regex("""(?i)\b(?:em|no ano de|ao longo de)\s+((?:19|20)\d{2})\b""")
private val ultimosAnos = Regex("""(?i)\b[úu]ltimos\s+(\d{1,2})\s+anos\b""")

private fun periodoPedido(texto: String, hoje: LocalDate): Intervalo? {
    fun anos(a: Int, b: Int): Intervalo? {
        val inicio = LocalDate.of(minOf(a, b), 1, 1)
        if (inicio.isAfter(hoje)) return null
        return Intervalo(inicio, minOf(LocalDate.of(maxOf(a, b), 12, 31), hoje))
    }
    faixaAnos.find(texto)?.let { return anos(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
    ultimosAnos.find(texto)?.let { return Intervalo(hoje.minusYears(it.groupValues[1].toLong()), hoje) }
    desdeAno.find(texto)?.let { return anos(it.groupValues[1].toInt(), hoje.year) }
    anoUnico.find(texto)?.let { return anos(it.groupValues[1].toInt(), it.groupValues[1].toInt()) }
    return null
}

/** [identidades]: cliente, empresa e outros nomes da ficha do atendimento. */
fun extrairQuestoes(pedido: String, identidades: Collection<String>, hoje: LocalDate = LocalDate.now()): Extracao {
    val recusa = motivos(pedido) + motivosDitado(pedido)
    if (recusa.isNotEmpty()) return Extracao.Bloqueada(recusa)

    val texto = normalizarDitado(normalizar(pedido)).texto
    val restricoes = Restricoes(
        soOficiais = soOficiaisRx.containsMatchIn(texto),
        semProjecoes = semProjecoesRx.containsMatchIn(texto),
        periodo = periodoPedido(texto, hoje),
    )
    val sufixo = restricoes.periodo?.let { " ${it.inicio.year}-${it.fim.year}" }.orEmpty()
    val questoes = normalizar(pedido).split(fimDeFrase).mapNotNull { frase ->
        val semNomes = consultaPublica(frase, identidades)
        val termos = termo.findAll(semNomes).map { it.value }.distinctBy { it.lowercase() }.toList()
        if (termos.none { !generico.matches(it) }) return@mapNotNull null
        val consulta = termos.joinToString(" ")
        Questao(consulta + sufixo, seriesPertinentes("", consulta), normativo.containsMatchIn(consulta))
    }.distinct()
    return Extracao.Questoes(questoes, restricoes)
}

// ---------- M24.2 classes ----------

private val reguladores = listOf("bcb.gov.br", "planalto.gov.br", "in.gov.br", "cvm.gov.br", "susep.gov.br", "fazenda.gov.br", "ibge.gov.br")
private val publicacoes = listOf("b3.com.br", "anbima.com.br", "fgv.br", "ipea.gov.br")

/** Classe pelo endereço. Sem https ou fora das listas é complementar. */
fun classificar(url: String): ClasseFonte {
    val uri = runCatching { URI(url) }.getOrNull()
    val host = uri?.host?.lowercase()
    if (host == null || !uri.scheme.equals("https", ignoreCase = true)) return ClasseFonte.COMPLEMENTAR
    fun em(lista: List<String>) = lista.any { host == it || host.endsWith(".$it") }
    return when {
        host == "api.bcb.gov.br" -> ClasseFonte.API_OFICIAL
        em(publicacoes) -> ClasseFonte.PUBLICACAO_RECONHECIDA
        em(reguladores) || host == "www.gov.br" -> ClasseFonte.REGULADOR_NORMA
        else -> ClasseFonte.COMPLEMENTAR
    }
}

private val DATA_URL: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu")

/** URLs do SGS para o período, só com código e datas. A API limita séries diárias a 10 anos por consulta. */
fun urlsSgs(serie: SerieOficial, periodo: Intervalo): List<String> =
    generateSequence(periodo.inicio) { it.plusYears(10) }.takeWhile { !it.isAfter(periodo.fim) }.map { inicio ->
        val fim = minOf(inicio.plusYears(10).minusDays(1), periodo.fim)
        "https://api.bcb.gov.br/dados/serie/bcdata.sgs.${serie.codigo}/dados?formato=json" +
            "&dataInicial=${inicio.format(DATA_URL)}&dataFinal=${fim.format(DATA_URL)}"
    }.toList()

// ---------- M24.3 restrições, conflitos e lacunas ----------

private val pareceProjecao = Regex("""(?i)proje[çc][ãõa]|previs[ãõa]o|previs[õo]es|expectativas?|boletim focus""")

private val prioridade = compareBy<Fonte> { it.classe.ordinal }
    .thenByDescending { it.achado.publicadaEm ?: LocalDate.MIN }

private fun motivoDescarte(f: Fonte, q: Questao, r: Restricoes): String? {
    val a = f.achado
    val periodo = r.periodo
    return when {
        r.soOficiais && !f.classe.oficial -> "descartada: pedido só aceita fontes oficiais (${f.classe.rotulo})"
        r.semProjecoes && (a.projecao || pareceProjecao.containsMatchIn(a.titulo)) -> "descartada: projeção, e o pedido é sem projeções"
        !q.normativa && periodo != null && a.cobertura != null &&
            (a.cobertura.fim.isBefore(periodo.inicio) || a.cobertura.inicio.isAfter(periodo.fim)) ->
            "descartada: fora do período pedido"
        q.normativa && a.vigente == false -> "descartada: norma não vigente"
        else -> null
    }
}

private fun conflitos(avaliadas: List<Decisao>): List<ConflitoDeFontes> = avaliadas
    .filter { it.fonte.achado.assunto != null && it.fonte.achado.posicao != null }
    .groupBy { it.fonte.achado.assunto!! }
    .mapNotNull { (assunto, grupo) ->
        if (grupo.map { it.fonte.achado.posicao!!.trim().lowercase() }.distinct().size < 2) return@mapNotNull null
        val candidatas = grupo.filter { it.incluida }.map { it.fonte }.sortedWith(prioridade)
        val primeira = candidatas.firstOrNull()
        val empate = primeira != null && candidatas.any {
            prioridade.compare(it, primeira) == 0 && !it.achado.posicao.equals(primeira.achado.posicao, ignoreCase = true)
        }
        val vencedora = primeira.takeUnless { empate }
        val criterio = when {
            primeira == null -> "nenhuma fonte elegível"
            empate -> "mesma classe e mesma data: sem desempate"
            else -> "prioridade de classe e, depois, publicação mais recente"
        }
        ConflitoDeFontes(assunto, vencedora, grupo.map { it.fonte }.filter { it != vencedora }, criterio)
    }

private fun lacunas(periodo: Intervalo, coberturas: List<Intervalo>): List<Intervalo> {
    val faltas = mutableListOf<Intervalo>()
    var proximo = periodo.inicio
    for (c in coberturas.sortedBy { it.inicio }) {
        if (c.fim.isBefore(proximo) || c.inicio.isAfter(periodo.fim)) continue
        if (c.inicio.isAfter(proximo)) faltas += Intervalo(proximo, c.inicio.minusDays(1))
        proximo = c.fim.plusDays(1)
    }
    if (!proximo.isAfter(periodo.fim)) faltas += Intervalo(proximo, periodo.fim)
    return faltas
}

private fun pesquisarUma(q: Questao, r: Restricoes, busca: BuscaPublica): ResultadoQuestao {
    val avisos = mutableListOf<String>()
    val achados = try {
        busca.buscar(q.texto)
    } catch (_: Exception) {
        avisos += "Busca indisponível. Nenhuma fonte consultada."
        emptyList()
    }
    val decisoes = achados.map { Fonte(it, classificar(it.url)) }.sortedWith(prioridade).map { f ->
        val descarte = motivoDescarte(f, q, r)
        Decisao(f, descarte == null, descarte ?: "incluída: ${f.classe.rotulo}" + if (f.classe.oficial) "" else " (sem selo oficial)")
    }
    val incluidas = decisoes.filter { it.incluida }.map { it.fonte }
    val emConflito = conflitos(decisoes)
    val vigencia = q.normativa && emConflito.none { it.vencedora == null } && incluidas.any { f ->
        // Quem perdeu o conflito não confirma vigência.
        f.classe.oficial && f.achado.vigente == true && emConflito.none { f in it.divergentes }
    }
    if (q.normativa && !vigencia) avisos += "Vigência não confirmada em fonte oficial. Não afirmar que a norma está em vigor."
    emConflito.forEach { avisos += "Fontes divergem sobre ${it.assunto} (${it.criterio})." }

    val periodo = r.periodo.takeUnless { q.normativa }
    val faltas = periodo?.let { p -> lacunas(p, incluidas.mapNotNull { it.achado.cobertura }) }.orEmpty()
    faltas.forEach { avisos += "Sem cobertura de ${it.inicio.format(DATA_URL)} a ${it.fim.format(DATA_URL)}." }

    return ResultadoQuestao(
        q, decisoes, emConflito, faltas, vigencia,
        consultasSgs = periodo?.let { p -> q.series.flatMap { urlsSgs(it, p) } }.orEmpty(),
        avisos = avisos,
    )
}

/** Pesquisa cada questão. Extração bloqueada não chega aqui: só [Extracao.Questoes] é aceita. */
fun pesquisar(extracao: Extracao.Questoes, busca: BuscaPublica): List<ResultadoQuestao> =
    extracao.questoes.map { pesquisarUma(it, extracao.restricoes, busca) }
