package br.com.notefael.tradutorpj

import java.math.BigDecimal
import java.net.URI
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * M24: pesquisa orientada pela pergunta. Lógica pura, sem rede.
 * A consulta é montada só com termos de um vocabulário público: nome, valor, taxa do cliente ou anexo
 * que não esteja nele não sai do aparelho (H8, H9). Anexos nem entram aqui.
 */

data class Intervalo(val inicio: LocalDate, val fim: LocalDate)

data class Restricoes(val soOficiais: Boolean = false, val semProjecoes: Boolean = false, val periodo: Intervalo? = null)

data class Questao(val texto: String, val series: List<SerieOficial>, val normativa: Boolean)

sealed class Extracao {
    data class Questoes(val questoes: List<Questao>, val restricoes: Restricoes) : Extracao()
}

/** Ordem de declaração é a ordem de prioridade. */
enum class ClasseFonte(val rotulo: String, val oficial: Boolean) {
    API_OFICIAL("API oficial", true),
    REGULADOR_NORMA("Regulador ou norma", true),
    PUBLICACAO_RECONHECIDA("Publicação reconhecida", false),
    COMPLEMENTAR("Pesquisa complementar", false)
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
    /** Preenchidos só pelas séries do SGS. Os pontos servem à tela e nunca são gravados no explicador. */
    val serie: SerieOficial? = null,
    val pontos: List<Pair<LocalDate, BigDecimal>> = emptyList()
)

/** Parte das séries foi lida: [achados] valem, e [naoConsultadas] precisa ser dito ao gerente. */
class BuscaParcial(val achados: List<AchadoBruto>, val naoConsultadas: List<SerieOficial>) : java.io.IOException("Busca parcial")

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
    /** Séries cuja leitura falhou. Com alguma aqui, o resultado é parcial. */
    val naoConsultadas: List<SerieOficial> = emptyList()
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
private val ultimosAnos = Regex("""(?i)(?<![\p{L}\d])[úu]ltimos\s+(\d{1,2})\s+anos\b""")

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

fun extrairQuestoes(pedido: String, hoje: LocalDate = LocalDate.now()): Extracao {
    val texto = normalizarDitado(normalizar(pedido)).texto
    val restricoes = Restricoes(
        soOficiais = soOficiaisRx.containsMatchIn(texto),
        semProjecoes = semProjecoesRx.containsMatchIn(texto),
        periodo = periodoPedido(texto, hoje)
    )
    val sufixo = restricoes.periodo?.let { " ${it.inicio.year}-${it.fim.year}" }.orEmpty()
    val questoes = normalizar(pedido).split(fimDeFrase).mapNotNull { frase ->
        val termos = termo.findAll(frase).map { it.value }.distinctBy { it.lowercase() }.toList()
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
fun urlsSgs(serie: SerieOficial, periodo: Intervalo): List<String> = generateSequence(periodo.inicio) { it.plusYears(10) }.takeWhile { !it.isAfter(periodo.fim) }.map { inicio ->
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
        !q.normativa &&
            periodo != null &&
            a.cobertura != null &&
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
        val empate = primeira != null &&
            candidatas.any {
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
    var naoConsultadas = emptyList<SerieOficial>()
    val achados = try {
        busca.buscar(q.texto)
    } catch (e: BuscaParcial) {
        naoConsultadas = e.naoConsultadas
        avisos += "Resultado parcial. Não consultadas: ${naoConsultadas.joinToString { nomeDaSerie(it) }}."
        e.achados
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
    val vigencia = q.normativa &&
        emConflito.none { it.vencedora == null } &&
        incluidas.any { f ->
            // Quem perdeu o conflito não confirma vigência.
            f.classe.oficial && f.achado.vigente == true && emConflito.none { f in it.divergentes }
        }
    if (q.normativa && !vigencia) avisos += "Vigência não confirmada em fonte oficial. Não afirmar que a norma está em vigor."
    emConflito.forEach { avisos += "Fontes divergem sobre ${it.assunto} (${it.criterio})." }

    val periodo = r.periodo.takeUnless { q.normativa }
    // Por série quando se sabe qual é: a cobertura de uma não esconde a lacuna da outra.
    val porSerie = incluidas.filter { it.achado.serie != null }.groupBy { it.achado.serie!! }
    val faltasPorSerie: List<Pair<SerieOficial?, Intervalo>> = periodo?.let { p ->
        val lidas = if (porSerie.isEmpty() && naoConsultadas.isEmpty()) {
            lacunas(p, incluidas.mapNotNull { it.achado.cobertura }).map { null to it }
        } else {
            porSerie.flatMap { (serie, fontes) -> lacunas(p, fontes.mapNotNull { it.achado.cobertura }).map { serie to it } }
        }
        lidas + naoConsultadas.map { it to p }
    }.orEmpty()
    faltasPorSerie.forEach { (serie, it) ->
        val nome = serie?.let { s -> " (${nomeDaSerie(s)})" }.orEmpty()
        avisos += "Sem cobertura de ${it.inicio.format(DATA_URL)} a ${it.fim.format(DATA_URL)}$nome."
    }
    if (periodo == null) naoConsultadas.forEach { avisos += "Lacuna: ${nomeDaSerie(it)} sem dado." }
    val faltas = faltasPorSerie.map { it.second }.distinct()

    return ResultadoQuestao(
        q,
        decisoes,
        emConflito,
        faltas,
        vigencia,
        consultasSgs = periodo?.let { p -> q.series.flatMap { urlsSgs(it, p) } }.orEmpty(),
        avisos = avisos,
        naoConsultadas = naoConsultadas
    )
}

/** Pesquisa cada questão. */
fun pesquisar(extracao: Extracao.Questoes, busca: BuscaPublica): List<ResultadoQuestao> = extracao.questoes.map { pesquisarUma(it, extracao.restricoes, busca) }

fun nomeDaSerie(s: SerieOficial): String = "${s.rotulo} (SGS ${s.codigo})"

// ---------- M25 · histórico do período pesquisado (só para a tela) ----------

/** Linha do histórico. [fracao] nula é lacuna; senão é o tamanho da barra em relação ao maior valor da própria série. */
data class LinhaPeriodo(val texto: String, val fracao: Float?)

data class HistoricoPeriodo(val titulo: String, val resumo: String, val linhas: List<LinhaPeriodo>)

/** Até aqui todo ponto vira linha; acima, resume por mês. */
private const val MAXIMO_PONTOS_SEM_RESUMO = 24

/** Acima disto em meses, resume por ano. */
private const val MAXIMO_MESES = 120

private val MES_BR: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/uuuu")

/** Nulo se a fonte não é série do SGS. Não interpola nem projeta: mês sem ponto aparece como lacuna. */
fun historicoDoPeriodo(a: AchadoBruto, periodo: Intervalo?): HistoricoPeriodo? {
    val serie = a.serie ?: return null
    val mensal = serie.periodicidade == PeriodicidadeSerie.MENSAL
    fun data(d: LocalDate) = d.format(if (mensal) MES_BR else DATA_URL)
    // O ponto mensal do dia 1 vale para um período que começa no meio do mês.
    val inicio = periodo?.inicio?.let { if (mensal) it.withDayOfMonth(1) else it }
    val pontos = a.pontos
        .filter { (d, _) -> periodo == null || (!d.isBefore(inicio) && !d.isAfter(periodo.fim)) }
        .sortedBy { it.first }
    val porMes = pontos.associateBy { YearMonth.from(it.first) }.values.toList()
    val (mostrados, resumo) = when {
        pontos.size <= MAXIMO_PONTOS_SEM_RESUMO -> pontos to "Todos os pontos lidos."
        porMes.size <= MAXIMO_MESES -> porMes to "Resumo: último valor de cada mês. Não é média nem acumulado."
        else -> pontos.associateBy { it.first.year }.values.toList() to "Resumo: último valor de cada ano. Não é média nem acumulado."
    }
    val maior = mostrados.maxOfOrNull { it.second.abs().toDouble() } ?: 0.0
    val linhas = mostrados.map { (d, v) ->
        val fracao = if (maior <= 0.0) 0f else (v.abs().toDouble() / maior).toFloat()
        d to LinhaPeriodo("${serie.rotulo} · ${data(d)} · ${v.toPlainString()} ${serie.unidade}", fracao)
    }
    val comDado = pontos.map { YearMonth.from(it.first) }.toSet()
    val faltas = periodo?.let { p ->
        val vazios = generateSequence(YearMonth.from(p.inicio)) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(YearMonth.from(p.fim)) }
            .filter { it !in comDado }
        val trechos = mutableListOf<Pair<YearMonth, YearMonth>>()
        for (mes in vazios) {
            val anterior = trechos.lastOrNull()
            if (anterior != null && anterior.second.plusMonths(1) == mes) {
                trechos[trechos.lastIndex] = anterior.first to mes
            } else {
                trechos += mes to mes
            }
        }
        trechos.map { (de, ate) ->
            val quando = if (de == ate) "em ${de.format(MES_BR)}" else "de ${de.format(MES_BR)} a ${ate.format(MES_BR)}"
            de.atDay(1) to LinhaPeriodo("Lacuna: ${serie.rotulo} sem dado $quando.", null)
        }
    }.orEmpty()
    val intervalo = if (pontos.isEmpty()) "sem dado no período" else "${data(pontos.first().first)} a ${data(pontos.last().first)}"
    return HistoricoPeriodo(
        "${nomeDaSerie(serie)} · ${serie.unidade} · $intervalo",
        resumo,
        (linhas + faltas).sortedBy { it.first }.map { it.second }
    )
}
