package br.com.notefael.tradutorpj

/*
 * M65 · Revisor de escrita do rascunho (Kotlin puro, sem IA e sem rede).
 * Um sinal forte já avisa; sinal fraco só conta com outro na mesma frase. O aviso nunca bloqueia a aprovação.
 * A referência foi o blader/humanizer (MIT), feito para inglês; as regras daqui são próprias e nada foi copiado.
 */

data class ApontamentoEscrita(val campo: String, val trecho: String, val motivos: List<String>)

private const val MAXIMO_TRECHO = 160

/** Limite de [Ajuste] para o texto de um pedido. */
private const val MAXIMO_PEDIDO_AJUSTE = 1_000
private const val INICIO_REESCRITA =
    "Reescreva só o texto da explicação e do risco, com frases diretas, sem mudar número, premissa ou cenário e sem acrescentar fato. Corrija estes trechos:"

private const val ANTES = "(?<![\\p{L}\\p{N}])"
private const val DEPOIS = "(?![\\p{L}\\p{N}])"

private fun padrao(corpo: String) = Regex("$ANTES(?:$corpo)$DEPOIS", RegexOption.IGNORE_CASE)

private val FORTES = listOf(
    "contraste \"não é só X, é Y\"" to Regex(
        "${ANTES}não\\s+(?:é|são|se\\s+trata|significa|serve)\\s+(?:só|somente|apenas)$DEPOIS[^.!?\\n]{1,90}?[,;:.—–]\\s*(?:é|são|mas|e\\s+sim|trata-se|também)$DEPOIS",
        RegexOption.IGNORE_CASE
    ),
    "frase que só anuncia o que vem" to padrao(
        "vale(?:\\s+a\\s+pena)?\\s+(?:ressaltar|destacar|lembrar|mencionar|salientar|frisar)|" +
            "é\\s+(?:importante|fundamental|essencial|crucial)\\s+(?:destacar|ressaltar|notar|salientar|mencionar|lembrar|frisar|entender)|" +
            "cabe\\s+(?:ressaltar|destacar|salientar|lembrar)|vamos\\s+(?:entender|explorar|mergulhar|analisar|descobrir|conferir)|" +
            "sem\\s+mais\\s+delongas|neste\\s+(?:texto|artigo),?\\s+(?:vamos|você\\s+vai)"
    ),
    "resto de conversa com a IA" to padrao(
        "espero\\s+ter\\s+ajudado|espero\\s+que\\s+(?:isso|isto|esta\\s+explicação|essa\\s+explicação)\\s+(?:te\\s+)?ajude|" +
            "posso\\s+ajudar\\s+(?:com|em)\\s+(?:mais\\s+)?(?:alguma\\s+coisa|algo)|ótima\\s+pergunta|(?:claro|certamente)!|" +
            "como\\s+(?:um\\s+|uma\\s+)?(?:modelo\\s+de\\s+(?:linguagem|ia)|assistente\\s+(?:virtual|de\\s+ia)|inteligência\\s+artificial)|" +
            "aqui\\s+está\\s+(?:a|uma|sua)\\s+(?:explicação|resposta|versão)|(?:quer|gostaria)\\s+que\\s+eu"
    )
)

private const val MOTIVO_TRAVESSAO = "travessão ligando frases"
private const val MOTIVO_INFLADA = "palavra inflada"

private val INFLADAS = padrao(
    "crucial|cruciais|robust[oa]s?|solução\\s+completa|soluções\\s+completas|potencializ\\p{L}*|alavancar|alavancando|jornada|ecossistema|" +
        "sinergias?|impulsion\\p{L}*|transformador(?:a|es|as)?|inovador(?:a|es|as)?|fundamental|imprescindíve(?:l|is)|abrangentes?|" +
        "holístic[oa]s?|desbloque\\p{L}*|poderos[oa]s?"
)

private const val ELOGIOS =
    "(?:rápid|simples|prátic|segur|flexíve|flexívei|eficiente|ágil|ágei|modern|complet|transparente|confiáve|confiávei|acessíve|acessívei|" +
        "inteligente|vantajos|econômic|sustentáve|sustentávei|eficiência|agilidade|segurança|crescimento|inovação|praticidade|flexibilidade|" +
        "tranquilidade|competitividade|transparência|economia|qualidade|confiança)(?:o|a|os|as|l|is|s)?"

private val FRACOS = listOf(
    "gerúndio de enfeite" to Regex(
        ",\\s*(?:garantindo|proporcionando|permitindo|assegurando|promovendo|oferecendo|trazendo|possibilitando|contribuindo|refletindo|" +
            "reforçando|destacando|otimizando|fortalecendo)$DEPOIS",
        RegexOption.IGNORE_CASE
    ),
    "três elogios em fila" to padrao("$ELOGIOS,\\s+$ELOGIOS\\s+e\\s+$ELOGIOS"),
    "fecho com lição" to Regex("^\\s*(?:em\\s+resumo|em\\s+suma|em\\s+síntese|em\\s+conclusão|no\\s+fim\\s+das\\s+contas)$DEPOIS", RegexOption.IGNORE_CASE),
    "contraste \"não só… mas também\"" to Regex("${ANTES}não\\s+(?:só|apenas|somente)$DEPOIS[^.!?\\n]{1,90}?mas\\s+também$DEPOIS", RegexOption.IGNORE_CASE),
    "rodeio no lugar de \"é\" ou \"tem\"" to padrao("conta\\s+com|se\\s+destaca\\s+como|surge\\s+como|se\\s+apresenta\\s+como")
)

private val TRAVESSAO = Regex("—|–|(?<=\\s)--(?=\\s)")
private val ENTRE_ASPAS = Regex("\"[^\"\\n]*\"|“[^”\\n]*”|«[^»\\n]*»|‘[^’\\n]*’")
private val RODAPE_PARECIDO = Regex("[^.!?\\n]*não\\s+é\\s+(?:uma\\s+)?(?:proposta|oferta)[^.!?\\n]*[.!?]?", RegexOption.IGNORE_CASE)
private val FIM_DE_FRASE = Regex("[.!?…]+(?=\\s|$)|\\n")

/** Fim de um número ("24", "10 mil", "2%", "12 meses") logo antes do travessão. */
private val NUMERO_ANTES = Regex("\\d[\\d.,]*\\s*(?:%|mil|milhão|milhões|meses|anos|dias)?\\s*$", RegexOption.IGNORE_CASE)
private val NUMERO_DEPOIS = Regex("^\\s*(?:R\\$\\s*)?\\d")

/** Apaga, sem mudar as posições, o que nunca é apontado: citações e o aviso do rodapé. */
private fun mascarar(texto: String): String {
    val saida = StringBuilder(texto)
    fun apagar(faixa: IntRange) = faixa.forEach { if (saida[it] != '\n') saida.setCharAt(it, ' ') }
    ENTRE_ASPAS.findAll(texto).forEach { apagar(it.range.first + 1 until it.range.last) }
    var i = texto.indexOf(aviso)
    while (i >= 0) {
        apagar(i until i + aviso.length)
        i = texto.indexOf(aviso, i + aviso.length)
    }
    RODAPE_PARECIDO.findAll(texto).forEach { apagar(it.range) }
    return saida.toString()
}

private fun frases(texto: String): List<IntRange> {
    val saida = mutableListOf<IntRange>()
    var inicio = 0
    for (m in FIM_DE_FRASE.findAll(texto)) {
        saida += inicio until m.range.last + 1
        inicio = m.range.last + 1
    }
    if (inicio < texto.length) saida += inicio until texto.length
    return saida
}

private fun comecaMaiuscula(texto: String, i: Int) = i < texto.length && texto[i].isUpperCase()

/** Palavra com maiúscula no meio da frase, ou seguida de outra com maiúscula, é tratada como nome próprio. */
private fun pareceNome(frase: String, m: MatchResult): Boolean {
    if (!comecaMaiuscula(frase, m.range.first)) return false
    if (frase.substring(0, m.range.first).isNotBlank()) return true
    var depois = m.range.last + 1
    while (depois < frase.length && frase[depois] == ' ') depois++
    return comecaMaiuscula(frase, depois)
}

/** Travessão que não é faixa de números nem separa partes de um nome. */
private fun temTravessaoLigando(frase: String) = TRAVESSAO.findAll(frase).any { m ->
    val antes = frase.substring(0, m.range.first)
    val depois = frase.substring(m.range.last + 1)
    val faixa = NUMERO_ANTES.containsMatchIn(antes) && NUMERO_DEPOIS.containsMatchIn(depois)
    val nome = antes.trimEnd().substringAfterLast(' ').firstOrNull()?.isUpperCase() == true && depois.trimStart().firstOrNull()?.isUpperCase() == true
    !faixa && !nome
}

private fun motivosFracos(frase: String): List<String> = buildList {
    if (temTravessaoLigando(frase)) add(MOTIVO_TRAVESSAO)
    INFLADAS.findAll(frase).filterNot { pareceNome(frase, it) }.forEach { add(MOTIVO_INFLADA) }
    for ((motivo, regex) in FRACOS) if (regex.findAll(frase).any { !pareceNome(frase, it) }) add(motivo)
}

private fun trechoDe(texto: String, faixa: IntRange, alvo: Int): String {
    var trecho = texto.substring(faixa)
    if (trecho.length > MAXIMO_TRECHO) {
        val de = (alvo - faixa.first - 40).coerceIn(0, trecho.length - 1)
        trecho = (if (de > 0) "…" else "") + trecho.substring(de).take(MAXIMO_TRECHO - 2) + "…"
    }
    return trecho.replace(Regex("\\s+"), " ").trim()
}

private fun revisarCampo(campo: String, texto: String): List<ApontamentoEscrita> {
    val limpo = mascarar(texto)
    val faixas = frases(limpo)
    val achados = sortedMapOf<Int, Pair<Int, MutableList<String>>>()
    for ((motivo, regex) in FORTES) {
        for (m in regex.findAll(limpo)) {
            val i = faixas.indexOfFirst { m.range.first in it }
            if (i < 0) continue
            achados.getOrPut(i) { m.range.first to mutableListOf() }.second.add(motivo)
        }
    }
    faixas.forEachIndexed { i, faixa ->
        val frase = limpo.substring(faixa)
        val fracos = motivosFracos(frase)
        // Frase já apontada por sinal forte leva os fracos junto; sozinhos, precisam ser dois.
        if (i in achados || fracos.size >= 2) achados.getOrPut(i) { faixa.first to mutableListOf() }.second.addAll(fracos)
    }
    return achados.map { (i, achado) ->
        val (alvo, motivos) = achado
        // O contraste forte pode atravessar o ponto: o trecho vai até o fim da frase em que ele termina.
        val fim = FORTES.first().second.findAll(limpo)
            .filter { it.range.first in faixas[i] }
            .mapNotNull { m -> faixas.firstOrNull { m.range.last in it }?.last }
            .maxOrNull() ?: faixas[i].last
        ApontamentoEscrita(campo, trechoDe(texto, faixas[i].first..fim, alvo), motivos.distinct())
    }
}

/** Trechos com cara de IA na explicação e no risco. Lista vazia quando não há aviso. */
fun revisarEscrita(explicacao: String, risco: String): List<ApontamentoEscrita> = revisarCampo("Explicação", explicacao) + revisarCampo("Risco", risco)

/** Pedido fixo de "Reescrever só o texto", com os trechos apontados que couberem no limite do ajuste. */
fun pedidoDeReescrita(apontamentos: List<ApontamentoEscrita>): String = buildString {
    append(INICIO_REESCRITA)
    for (a in apontamentos) {
        val linha = "\n- ${a.campo}: “${a.trecho}” (${a.motivos.joinToString()})"
        if (length + linha.length <= MAXIMO_PEDIDO_AJUSTE) append(linha)
    }
}
