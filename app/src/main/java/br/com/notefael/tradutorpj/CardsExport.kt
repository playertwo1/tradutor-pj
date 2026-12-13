package br.com.notefael.tradutorpj

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import org.json.JSONObject

/*
 * M45 · PNG e sequência de cards. O layout é Kotlin puro (medida de texto injetada); só o fim do arquivo usa Android.
 * Parte de `fichaParaCliente` (só aprovado, D7) e passa a D9 em todo texto. Nada é cortado: o texto quebra,
 * a fonte diminui até o mínimo legível ou a seção ocupa mais cards.
 * Os gráficos são os de `barrasDoGrafico` (mesmos do PDF), não os desenhados pelo JavaScript de um pacote visual.
 */

/** Largura em pixels de um texto de uma linha. */
fun interface MedidaTexto {
    fun largura(texto: String, tamanho: Int, negrito: Boolean): Int
}

const val CARD_LARGURA = 1080
const val CARD_ALTURA = 1920
/** Acima disso o bitmap da imagem única pesa demais; a saída é a série. */
const val IMAGEM_ALTURA_MAXIMA = 12000
private const val MARGEM = 64
private const val UTIL = CARD_LARGURA - 2 * MARGEM
private const val VAO = 24
private const val ALTURA_TRACO = 28

private const val SECAO_MAX = 56
private const val TITULO_MAX = 52
private const val TITULO_MIN = 40
private const val VALOR_MAX = 112
private const val VALOR_MIN = 56
private const val CORPO = 42
/** Menor fonte aceita numa imagem de 1080 px (cerca de 11 sp num celular de 360 dp). */
const val FONTE_MINIMA = 34

/** [base] é a linha de base do texto. */
data class LinhaCard(val texto: String, val x: Int, val base: Int, val tamanho: Int, val negrito: Boolean)

data class BarraCard(val x: Int, val y: Int, val largura: Int, val altura: Int, val cor: Int)

data class CardExplicador(
    val numero: Int,
    val total: Int,
    val secao: String,
    val cenario: String,
    val largura: Int,
    val altura: Int,
    val cabecalho: List<LinhaCard>,
    val corpo: List<LinhaCard>,
    val barras: List<BarraCard>,
    val rodape: List<LinhaCard>,
) {
    val sequencia: String get() = "$numero de $total"
    val linhas: List<LinhaCard> get() = cabecalho + corpo + rodape
}

/* ---------- conteúdo ---------- */

private sealed class ItemCard {
    data class Texto(val texto: String, val grande: Boolean = false, val negrito: Boolean = false) : ItemCard()
    data class Grafico(val barra: Barra, val fracao: Double, val cor: Int) : ItemCard()
}

private data class SecaoCard(val nome: String, val itens: List<ItemCard>)

private data class ConteudoCards(val titulo: String, val cenario: String, val destaque: String, val secoes: List<SecaoCard>)

private fun texto(s: String) = ItemCard.Texto(s)
private fun forte(s: String) = ItemCard.Texto(s, negrito = true)

private fun conteudoDosCards(f: Ficha, cenario: Int?): ConteudoCards {
    val o = JSONObject(fichaParaCliente(f, cenario).dados)
    fun t(k: String) = o.optString(k).trim()
    fun obrigatorio(k: String, nome: String) = t(k).also { require(it.isNotEmpty()) { "Falta $nome no explicador." } }
    val explicacao = obrigatorio("explicacao", "a explicação")
    val risco = obrigatorio("risco", "o risco")
    val fonte = obrigatorio("fonte", "a fonte")
    require(o.optDouble("valor", 0.0) > 0.0 && o.optInt("prazo", 0) > 0) { "Faltam valor e prazo no explicador." }

    val base = f.produto in produtos
    val valor = o.optDouble("valor", 0.0)
    val prazo = o.optInt("prazo", 0)
    val taxa = t("taxa")
    val nomeCenario = o.optJSONArray("cenarios")?.takeIf { !base }
        ?.optJSONObject(o.optInt("selecionado", 0))?.optString("nome")?.trim()?.takeIf { it.isNotEmpty() }
        ?: "valores aprovados"
    // Mesma conta do leitor: nos quatro produtos o destaque é calculado; nos demais vem do registro.
    val calculado = if (base) resultadoEsperado(f.produto, valor, prazo, o.optDouble("taxa", 0.0), o.optDouble("reserva", 0.0)) else null
    val principal = calculado ?: o.optDouble(if (o.has("resultado")) "resultado" else "valor", valor)
    val rotulo = when (f.produto) {
        "Consórcio" -> "Parcela estimada"
        "SAC × Price" -> "Parcela Price"
        "Capital de giro" -> "Parcela estimada"
        "Antecipação" -> "Valor líquido"
        else -> "Valor de referência"
    }
    val rotuloTaxa = when {
        f.produto == "Consórcio" -> "Administração total"
        base -> "Taxa mensal"
        else -> "Taxa"
    }
    val condicoes = listOfNotNull(
        "Valor: " + reais(valor),
        "Prazo: $prazo meses",
        "$rotuloTaxa: $taxa%",
        t("reserva").takeIf { o.optDouble("reserva", 0.0) > 0 }?.let { "Fundo de reserva: $it%" },
        t("lance").takeIf { o.optDouble("lance", 0.0) > 0 }?.let { "Lance: $it% (" + reais(valor * o.optDouble("lance") / 100) + ")" },
    )
    val barras = barrasDoGrafico(o)
    val maior = barras.maxOfOrNull { it.valor }?.coerceAtLeast(1.0) ?: 1.0
    val memoria = listOf(t("formula"), t("calculo")).filter { it.isNotEmpty() } + ("$rotulo: " + reais(principal))
    val origem = "Origem: Tradutor PJ, versão ${f.versao}, aprovada."

    val secoes = listOf(
        SecaoCard("Resumo", listOf(texto(explicacao))),
        SecaoCard("Valor principal", listOf(forte(rotulo), ItemCard.Texto(reais(principal), grande = true, negrito = true))),
        SecaoCard("Premissas", condicoes.map(::texto)),
        SecaoCard("Composição e custos", barras.mapIndexed { i, b -> ItemCard.Grafico(b, b.valor.coerceAtLeast(0.0) / maior, i) }),
        SecaoCard("Riscos", listOf(texto(risco))),
        SecaoCard(
            "Memória e fonte",
            listOf(forte("Como calculei")) + memoria.map(::texto) + forte("Fonte") +
                (listOf(fonte) + t("indices").split('\n').filter { it.isNotBlank() }).map(::texto) + texto(origem),
        ),
        SecaoCard(
            "Aviso",
            listOf(texto(aviso), texto("Cenário: $nomeCenario. $origem"), texto("Os riscos, a memória de cálculo e a fonte estão nos cards anteriores.")),
        ),
    ).filter { it.itens.isNotEmpty() }
    require(secoes.any { it.nome == "Composição e custos" }) { "Explicador sem valores para mostrar." }

    val titulo = f.produto + " · " + f.cliente
    val destaque = "$rotulo: " + reais(principal) + " · $prazo meses"
    val todos = listOf(titulo, "Cenário: $nomeCenario", destaque, aviso) + secoes.flatMap { s ->
        s.itens.map { if (it is ItemCard.Texto) it.texto else (it as ItemCard.Grafico).barra.legenda + ": " + reais(it.barra.valor) }
    }
    require(todos.none(::proibidoNaSaida)) { "O card teria dado bloqueado (CPF, CNPJ ou conta). Ajuste o explicador." }
    return ConteudoCards(titulo, nomeCenario, destaque, secoes)
}

/* ---------- quebra e medida ---------- */

/** Quebra nos espaços; palavra maior que a linha é partida por caractere. Nenhum caractere visível se perde. */
fun quebrarEmLinhas(texto: String, largura: Int, tamanho: Int, negrito: Boolean, medida: MedidaTexto): List<String> {
    fun cabe(s: String) = medida.largura(s, tamanho, negrito) <= largura
    val linhas = mutableListOf<String>()
    for (paragrafo in texto.split('\n')) {
        var atual = ""
        // Só o espaço comum separa: o de "R$ 1,00" é não separável.
        for (palavra in paragrafo.split(' ', '\t', '\r').filter { it.isNotEmpty() }) {
            val junto = if (atual.isEmpty()) palavra else "$atual $palavra"
            if (cabe(junto)) { atual = junto; continue }
            if (atual.isNotEmpty()) linhas += atual
            var resto = palavra
            while (!cabe(resto) && resto.codePointCount(0, resto.length) > 1) {
                var fim = resto.offsetByCodePoints(0, 1)
                while (fim < resto.length) {
                    val proximo = resto.offsetByCodePoints(fim, 1)
                    if (!cabe(resto.substring(0, proximo))) break
                    fim = proximo
                }
                linhas += resto.substring(0, fim)
                resto = resto.substring(fim)
            }
            atual = resto
        }
        if (atual.isNotEmpty()) linhas += atual
    }
    return linhas
}

/** Maior fonte, entre [maximo] e [minimo], que cabe em [maxLinhas]. No mínimo devolve quantas linhas precisar. */
private fun ajustarFonte(texto: String, maximo: Int, minimo: Int, maxLinhas: Int, negrito: Boolean, medida: MedidaTexto): Pair<Int, List<String>> {
    var tamanho = maximo
    while (true) {
        val linhas = quebrarEmLinhas(texto, UTIL, tamanho, negrito, medida)
        if (linhas.size <= maxLinhas || tamanho <= minimo) return tamanho to linhas
        tamanho = maxOf(minimo, tamanho - 4)
    }
}

private fun passo(tamanho: Int) = tamanho * 13 / 10

/** Pedaço indivisível do corpo, com coordenadas relativas ao próprio topo. */
private data class PecaCard(val altura: Int, val linhas: List<LinhaCard>, val barra: BarraCard? = null)

private fun linhasDe(textos: List<String>, tamanho: Int, negrito: Boolean) =
    textos.map { PecaCard(passo(tamanho), listOf(LinhaCard(it, MARGEM, tamanho, tamanho, negrito))) }

private fun pecas(item: ItemCard, corpo: Int, medida: MedidaTexto): List<PecaCard> = when (item) {
    is ItemCard.Texto -> {
        val lista = if (item.grande) {
            ajustarFonte(item.texto, VALOR_MAX, VALOR_MIN, 1, true, medida).let { (tam, l) -> linhasDe(l, tam, true) }
        } else linhasDe(quebrarEmLinhas(item.texto, UTIL, corpo, item.negrito, medida), corpo, item.negrito)
        if (lista.isEmpty()) lista else lista.dropLast(1) + lista.last().let { it.copy(altura = it.altura + VAO) }
    }
    is ItemCard.Grafico -> {
        val legenda = item.barra.legenda + ": " + reais(item.barra.valor)
        val linhas = linhasDe(quebrarEmLinhas(legenda, UTIL, corpo, false, medida), corpo, false)
        val ultima = linhas.last()
        val barra = BarraCard(MARGEM, ultima.altura + 4, (UTIL * item.fracao).toInt(), ALTURA_TRACO, item.cor)
        // A barra anda junto com o fim da legenda.
        linhas.dropLast(1) + ultima.copy(altura = ultima.altura + 4 + ALTURA_TRACO + VAO, barra = barra)
    }
}

private fun repartir(pecas: List<PecaCard>, alturaUtil: Int): List<List<PecaCard>> {
    val cards = mutableListOf(mutableListOf<PecaCard>())
    var usado = 0
    for (p in pecas) {
        require(p.altura <= alturaUtil) { "Imagem incompleta: um trecho não cabe no card." }
        if (usado + p.altura > alturaUtil) { cards += mutableListOf<PecaCard>(); usado = 0 }
        cards.last() += p
        usado += p.altura
    }
    return cards
}

/* ---------- cabeçalho e rodapé ---------- */

private class Pilha(var y: Int) {
    val linhas = mutableListOf<LinhaCard>()
    fun por(textos: List<String>, tamanho: Int, negrito: Boolean, depois: Int = 0) {
        for (t in textos) {
            linhas += LinhaCard(t, MARGEM, y + tamanho, tamanho, negrito)
            y += passo(tamanho)
        }
        y += depois
    }
}

/** Contexto repetido em todo card. O que não couber vai inteiro para o começo do resumo. */
private class CabecalhoCard(c: ConteudoCards, medida: MedidaTexto) {
    val paraOResumo = mutableListOf<String>()
    private val titulo: Pair<Int, List<String>>
    private val cenario: List<String>
    private val destaque: List<String>

    init {
        var t = ajustarFonte(c.titulo, TITULO_MAX, TITULO_MIN, 3, true, medida)
        if (t.second.size > 3) {
            paraOResumo += c.titulo
            t = TITULO_MAX to listOf("Título completo no card 1")
        }
        titulo = t
        var n = quebrarEmLinhas("Cenário: " + c.cenario, UTIL, FONTE_MINIMA, true, medida)
        if (n.size > 2) {
            paraOResumo += "Cenário: " + c.cenario
            n = listOf("Cenário: nome completo no card 1")
        }
        cenario = n
        destaque = quebrarEmLinhas(c.destaque, UTIL, FONTE_MINIMA, false, medida)
    }

    fun empilhar(secao: String, sequencia: String, medida: MedidaTexto): Pilha {
        val p = Pilha(MARGEM)
        p.por(quebrarEmLinhas("$sequencia · $secao", UTIL, SECAO_MAX, true, medida), SECAO_MAX, true, VAO)
        identificar(p)
        return p
    }

    fun identificar(p: Pilha) {
        p.por(titulo.second, titulo.first, true)
        p.por(cenario, FONTE_MINIMA, true)
        p.por(destaque, FONTE_MINIMA, false, VAO)
    }
}

private fun rodape(altura: Int, medida: MedidaTexto): Pair<Int, List<LinhaCard>> {
    val linhas = quebrarEmLinhas(aviso, UTIL, FONTE_MINIMA, false, medida)
    val topo = altura - MARGEM - linhas.size * passo(FONTE_MINIMA)
    return topo to Pilha(topo).apply { por(linhas, FONTE_MINIMA, false) }.linhas
}

private fun posicionar(pecas: List<PecaCard>, topo: Int): Pair<List<LinhaCard>, List<BarraCard>> {
    var y = topo
    val linhas = mutableListOf<LinhaCard>()
    val barras = mutableListOf<BarraCard>()
    for (p in pecas) {
        linhas += p.linhas.map { it.copy(base = y + it.base) }
        p.barra?.let { barras += it.copy(y = y + it.y) }
        y += p.altura
    }
    return linhas to barras
}

/* ---------- montagem ---------- */

private fun secoesCom(c: ConteudoCards, cabecalho: CabecalhoCard) = c.secoes.mapIndexed { i, s ->
    if (i == 0 && cabecalho.paraOResumo.isNotEmpty()) s.copy(itens = cabecalho.paraOResumo.map(::forte) + s.itens) else s
}

/** Série de cards verticais, na ordem resumo, valor, premissas, custos, riscos, memória e fonte, aviso. */
fun montarCards(f: Ficha, medida: MedidaTexto, cenario: Int? = null): List<CardExplicador> {
    val c = conteudoDosCards(f, cenario)
    val cabecalho = CabecalhoCard(c, medida)
    val (topoRodape, linhasRodape) = rodape(CARD_ALTURA, medida)

    class Parte(val secao: String, val pecas: List<PecaCard>)
    val partes = secoesCom(c, cabecalho).flatMap { s ->
        // "99 de 99" reserva a largura da sequência antes de o total ser conhecido.
        val inicio = cabecalho.empilhar(s.nome + " (continuação)", "99 de 99", medida).y
        val util = topoRodape - VAO - inicio
        val normal = repartir(s.itens.flatMap { pecas(it, CORPO, medida) }, util)
        val menor = repartir(s.itens.flatMap { pecas(it, FONTE_MINIMA, medida) }, util)
        (if (menor.size < normal.size) menor else normal).mapIndexed { i, p ->
            Parte(if (i == 0) s.nome else s.nome + " (continuação)", p)
        }
    }
    val cards = partes.mapIndexed { i, parte ->
        val topo = cabecalho.empilhar(parte.secao, "${i + 1} de ${partes.size}", medida)
        val (linhas, barras) = posicionar(parte.pecas, topo.y)
        CardExplicador(i + 1, partes.size, parte.secao, c.cenario, CARD_LARGURA, CARD_ALTURA, topo.linhas, linhas, barras, linhasRodape)
    }
    verificarCards(cards, medida)
    return cards
}

/** Imagem vertical única com todas as seções. A altura acompanha o conteúdo. */
fun montarImagemUnica(f: Ficha, medida: MedidaTexto, cenario: Int? = null): CardExplicador {
    val c = conteudoDosCards(f, cenario)
    val cabecalho = CabecalhoCard(c, medida)
    val topo = Pilha(MARGEM).also { cabecalho.identificar(it) }
    // O aviso já é o rodapé da imagem; o card de aviso só faz sentido na série.
    val corpo = secoesCom(c, cabecalho).filter { it.nome != "Aviso" }.flatMap { s ->
        linhasDe(quebrarEmLinhas(s.nome, UTIL, SECAO_MAX, true, medida), SECAO_MAX, true) +
            s.itens.flatMap { pecas(it, CORPO, medida) }
    }
    val fimCorpo = topo.y + corpo.sumOf { it.altura }
    val alturaRodape = MARGEM - rodape(0, medida).first
    val altura = maxOf(CARD_ALTURA, fimCorpo + VAO + alturaRodape)
    require(altura <= IMAGEM_ALTURA_MAXIMA) { "Conteúdo grande demais para uma imagem só. Envie a série de cards." }
    val (linhas, barras) = posicionar(corpo, topo.y)
    val card = CardExplicador(1, 1, "Explicador completo", c.cenario, CARD_LARGURA, altura, topo.linhas, linhas, barras, rodape(altura, medida).second)
    verificarCards(listOf(card), medida)
    return card
}

/** Impede o envio de sequência com buraco, rodapé cortado ou conteúdo fora da imagem. */
fun verificarCards(cards: List<CardExplicador>, medida: MedidaTexto) {
    require(cards.isNotEmpty()) { "Imagem incompleta: nenhum card." }
    fun semEspaco(s: String) = s.filterNot { it == ' ' }
    cards.forEachIndexed { i, c ->
        require(c.numero == i + 1 && c.total == cards.size) { "Imagem incompleta: sequência fora de ordem." }
        require(semEspaco(c.rodape.joinToString("") { it.texto }) == semEspaco(aviso)) { "Imagem incompleta: rodapé cortado." }
        require(c.corpo.isNotEmpty()) { "Imagem incompleta: card vazio." }
        require(c.linhas.all { it.x >= 0 && it.base <= c.altura && it.x + medida.largura(it.texto, it.tamanho, it.negrito) <= c.largura }) {
            "Imagem incompleta: texto fora da imagem."
        }
        val topoRodape = c.rodape.minOf { it.base - it.tamanho }
        require(c.corpo.all { it.base <= topoRodape } && c.barras.all { it.y + it.altura <= topoRodape }) {
            "Imagem incompleta: conteúdo sobre o rodapé."
        }
    }
}

/** Nome ASCII que ordena na sequência: `...-card-01-de-07.png`. */
fun nomeDoCard(f: Ficha, card: CardExplicador): String {
    val base = nomeArquivo(f.produto, f.cliente, f.versao, true).removeSuffix(".pdf")
    fun n(v: Int) = v.toString().padStart(2, '0')
    return if (card.total == 1) "$base.png" else "$base-card-${n(card.numero)}-de-${n(card.total)}.png"
}

/** Assinatura, dimensões do IHDR e bloco final IEND. Não decodifica os pixels. */
fun pngCompleto(bytes: ByteArray, largura: Int, altura: Int): Boolean {
    val assinatura = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    val fim = byteArrayOf(0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126)
    if (bytes.size < 33 + fim.size) return false
    val ihdr = ByteBuffer.wrap(bytes, 16, 8)
    return bytes.copyOfRange(0, 8).contentEquals(assinatura) && ihdr.int == largura && ihdr.int == altura &&
        bytes.copyOfRange(bytes.size - fim.size, bytes.size).contentEquals(fim)
}

/* ---------- Android ---------- */

private fun tinta(tamanho: Int, negrito: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = tamanho.toFloat()
    typeface = if (negrito) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
}

/** A mesma fonte do desenho. */
fun medidaAndroid() = MedidaTexto { texto, tamanho, negrito ->
    kotlin.math.ceil(tinta(tamanho, negrito).measureText(texto).toDouble()).toInt()
}

fun pngDoCard(card: CardExplicador): ByteArray {
    val bitmap = Bitmap.createBitmap(card.largura, card.altura, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val cores = intArrayOf(Color.rgb(25, 84, 166), Color.rgb(217, 119, 6), Color.rgb(14, 165, 233))
        val barra = Paint(Paint.ANTI_ALIAS_FLAG)
        for (b in card.barras) {
            barra.color = cores[b.cor % cores.size]
            canvas.drawRect(b.x.toFloat(), b.y.toFloat(), (b.x + b.largura).toFloat(), (b.y + b.altura).toFloat(), barra)
        }
        for (l in card.linhas) {
            val paint = tinta(l.tamanho, l.negrito)
            paint.color = if (l.negrito) Color.rgb(13, 59, 122) else Color.rgb(15, 31, 56)
            canvas.drawText(l.texto, l.x.toFloat(), l.base.toFloat(), paint)
        }
        val saida = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, saida)) { "Não foi possível gerar a imagem." }
        return saida.toByteArray().also { require(pngCompleto(it, card.largura, card.altura)) { "Imagem incompleta." } }
    } finally {
        bitmap.recycle()
    }
}

/**
 * Grava os PNGs em [dir], na ordem. Passe o resultado de [montarCards] ou `listOf(montarImagemUnica(...))`
 * feito com [medidaAndroid]. Em falha lança exceção: não envie o que sobrou na pasta.
 */
fun gravarPngs(dir: File, f: Ficha, cards: List<CardExplicador>): List<File> {
    verificarCards(cards, medidaAndroid())
    require(dir.isDirectory || dir.mkdirs()) { "Não foi possível criar a pasta do envio." }
    return cards.map { c ->
        val bytes = pngDoCard(c)
        File(dir, nomeDoCard(f, c)).apply {
            writeBytes(bytes)
            require(length() == bytes.size.toLong()) { "Imagem incompleta." }
        }
    }
}
