package br.com.notefael.tradutorpj

import org.json.JSONArray
import org.json.JSONObject

/*
 * M20 · Apresentação e controles ao vivo (D5, D7).
 * A tela só aplica o que estas funções decidem. Explorar dentro do slider
 * não grava fórmula nova nem substitui a versão aprovada.
 */

enum class BarrasSistema { IMERSIVA, VISIVEL }

enum class PassoApresentacao { GIRAR, APRESENTAR, SAIR, ABRIR_PREVIA }

data class ChromeApresentacao(
    val fechar: Boolean,
    val compartilhar: Boolean,
    val notas: Boolean,
    val laudo: Boolean,
    val historico: Boolean,
    val edicao: Boolean
)

data class LimiteControle(val min: Double, val max: Double)

data class QuadroAoVivo(val grafico: String, val totais: String, val memoria: String, val cenario: String)

data class TransicaoSnapshot(
    val atualizarSessao: Boolean,
    val sessaoControles: String?,
    val modoExportacao: ModoExportacao
)

private val CHAVES_SLIDER = listOf("valor", "prazo", "taxa", "reserva", "lance")
private val CHAVES_CENARIO = listOf("valor", "prazo", "taxa", "formula", "calculo")

/** Tela cheia só na rota Apresentar com versão aprovada (D7). */
fun barrasDaTela(tela: String, aprovada: Boolean): BarrasSistema = if (tela == "Apresentar" && aprovada) BarrasSistema.IMERSIVA else BarrasSistema.VISIVEL

/** Mantém a tela acesa só na apresentação de versão aprovada (D7). */
fun manterTelaAcesa(tela: String, aprovada: Boolean): Boolean = barrasDaTela(tela, aprovada) == BarrasSistema.IMERSIVA

/** Voltar devolve as barras do sistema. */
fun barrasAposVoltar(): BarrasSistema = BarrasSistema.VISIVEL

/** Na apresentação, fechar fica e o resto interno sai. Compartilhar só se estiver aprovado. */
fun chromeDaApresentacao(tela: String, aprovada: Boolean): ChromeApresentacao = if (tela == "Apresentar") {
    ChromeApresentacao(fechar = true, compartilhar = aprovada, notas = false, laudo = false, historico = false, edicao = false)
} else {
    ChromeApresentacao(fechar = false, compartilhar = aprovada, notas = true, laudo = true, historico = true, edicao = true)
}

/** Rascunho não entra em apresentação (D7). */
fun entraEmApresentacao(aprovada: Boolean): Boolean = aprovada

/** O leitor é o HTML local. Sem esse documento não há o que apresentar, com ou sem rede. */
fun podeApresentarSemRede(temDocumentoLocal: Boolean): Boolean = temDocumentoLocal

/** A WebView da apresentação não pede rede (D15). */
fun leitorBloqueiaRede(): Boolean = true

/** Girar, apresentar, sair e abrir a prévia devolvem o mesmo estado serializado. */
fun conservarControles(estado: String, passo: PassoApresentacao): String = estado

/** Impressão digital do que a ficha mostra ao abrir. Muda quando o rascunho é editado ou aprovado com outros valores. */
fun baseDaSessao(f: Ficha): String = f.id + ":" + runCatching { f.dadosDoLeitor() }.getOrDefault("").hashCode()

/** A versão aprovada gravada não é reescrita pela exploração. */
fun versaoGravada(aprovada: String): String = aprovada

/** Sair não publica texto. O nome do atendimento anterior não entra em notificação. */
fun limitesDoControle(chave: String, aprovado: JSONObject): LimiteControle {
    val valor = aprovado.optDouble("valor", 1.0).takeIf { it > 0.0 } ?: 1.0
    val prazo = aprovado.optDouble("prazo", 1.0)
    val taxa = aprovado.optDouble("taxa", 0.0)
    val consorcio = aprovado.optString("produto") == "Consórcio"
    val limiteValor = aprovado.optDouble("limiteValor", 0.0)
    return when (chave) {
        "valor" -> LimiteControle(1.0, if (limiteValor > 0.0) limiteValor else valor * 3.0)
        "prazo" -> LimiteControle(1.0, maxOf(360.0, prazo))
        "taxa" -> LimiteControle(0.0, maxOf(if (consorcio) 40.0 else 10.0, taxa))
        "reserva" -> LimiteControle(0.0, 20.0)
        "lance" -> LimiteControle(0.0, 100.0)
        else -> {
            val atual = aprovado.optDouble(chave, 0.0)
            LimiteControle(atual, atual)
        }
    }
}

/** Prende o pedido no mínimo e no máximo do slider aprovado. */
fun explorarControle(chave: String, pedido: Double, aprovado: JSONObject): Double {
    val limite = limitesDoControle(chave, aprovado)
    if (pedido.isNaN()) return limite.min
    return pedido.coerceIn(limite.min, limite.max)
}

/** Cópia explorada. Chave fora do slider, inclusive fórmula, é ignorada. */
fun explorar(aprovado: String, pedidos: Map<String, Double>): String {
    val origem = JSONObject(aprovado)
    val saida = JSONObject(aprovado)
    for ((chave, pedido) in pedidos) {
        if (chave !in CHAVES_SLIDER) continue
        saida.put(chave, explorarControle(chave, pedido, origem))
    }
    saida.put("formula", origem.optString("formula"))
    saida.put("calculo", origem.optString("calculo"))
    return saida.toString()
}

private fun formulaAprovada(origem: JSONObject, formula: String, calculo: String): Boolean {
    if (formula == origem.optString("formula") && calculo == origem.optString("calculo")) return true
    val lista = origem.optJSONArray("cenarios") ?: return false
    for (i in 0 until lista.length()) {
        val item = lista.getJSONObject(i)
        if (item.optString("formula") == formula && item.optString("calculo") == calculo) return true
    }
    return false
}

/**
 * Estado da sessão a partir do que o leitor capturou.
 * Fórmula que não está na versão aprovada (nem num cenário dela) devolve null.
 * O JSON aprovado não é alterado.
 *
 * Com [controles] (pacote híbrido), o leitor do pacote recalcula memória e resultado: a fórmula
 * continua tendo de ser a aprovada e cada controle declarado fora de minimo..maximo recusa tudo.
 */
fun estadoDeExploracao(aprovado: String, capturado: String, controles: JSONArray? = null): String? {
    val origem = runCatching { JSONObject(aprovado) }.getOrNull() ?: return null
    val captura = runCatching { JSONObject(capturado) }.getOrNull() ?: return null
    val formula = if (captura.has("formula")) captura.optString("formula") else origem.optString("formula")
    val calculo = if (captura.has("calculo")) captura.optString("calculo") else origem.optString("calculo")
    val memoriaDoPacote = controles != null && formula == origem.optString("formula")
    if (!memoriaDoPacote && !formulaAprovada(origem, formula, calculo)) return null
    val saida = JSONObject(aprovado)
    for (chave in CHAVES_SLIDER) {
        if (!captura.has(chave)) continue
        saida.put(chave, explorarControle(chave, captura.optDouble(chave), origem))
    }
    val lista = origem.optJSONArray("cenarios")
    if (lista != null && lista.length() > 0 && captura.has("selecionado")) {
        val indice = captura.optInt("selecionado").coerceIn(0, lista.length() - 1)
        saida.put("selecionado", indice)
        val item = lista.getJSONObject(indice)
        for (chave in CHAVES_CENARIO) if (item.has(chave)) saida.put(chave, item.get(chave))
    } else {
        saida.put("formula", origem.optString("formula"))
        saida.put("calculo", origem.optString("calculo"))
    }
    if (lista != null && lista.length() > 0 && captura.has("comparado") && !captura.isNull("comparado")) {
        saida.put("comparado", captura.optInt("comparado").coerceIn(0, lista.length() - 1))
    }
    if (captura.optBoolean("comparar", false)) {
        saida.put("comparar", true)
    }
    if (controles != null) {
        for (i in 0 until controles.length()) {
            val controle = controles.getJSONObject(i)
            val id = controle.getString("id")
            if (!captura.has(id)) continue
            val valor = captura.optDouble(id)
            if (valor.isNaN() || valor < controle.getDouble("minimo") || valor > controle.getDouble("maximo")) return null
            saida.put(id, captura.get(id))
        }
        saida.put("calculo", calculo)
        if (captura.has("resultado")) saida.put("resultado", captura.get("resultado"))
    }
    return saida.toString()
}

/** Controles declarados pelo pacote; null nos registros sem HTML próprio. */
fun Ficha.controlesDoPacote(): JSONArray? = visualEmbutido(dados)?.optJSONArray("controles")

/** Volta ao JSON aprovado. */
fun restaurarValores(aprovado: String): String = aprovado

/**
 * Decide se um snapshot da WebView atualiza a sessão de exploração e o modo de exportação.
 * Na prévia de valores aprovados da tela de compartilhamento, snapshots equivalentes ao aprovado
 * são ignorados para preservar a exploração viva.
 */
fun avaliarSnapshotAoVivo(
    tela: String,
    aprovada: Boolean,
    modoExportacao: ModoExportacao,
    capturado: String,
    aprovado: String,
    controles: JSONArray? = null
): TransicaoSnapshot {
    val aoVivo = (tela == "Apresentar" || tela == "Compartilhar com o cliente") && aprovada
    if (!aoVivo) {
        return TransicaoSnapshot(
            atualizarSessao = false,
            sessaoControles = null,
            modoExportacao = modoExportacao
        )
    }
    val gravada = versaoGravada(aprovado)
    val explorado = estadoDeExploracao(gravada, capturado, controles)
        ?: return TransicaoSnapshot(
            atualizarSessao = false,
            sessaoControles = null,
            modoExportacao = modoExportacao
        )
    val igualAoAprovado = webViewJsonEquivalente(explorado, gravada)
    if (tela == "Compartilhar com o cliente" && modoExportacao == ModoExportacao.APROVADO) {
        if (igualAoAprovado) {
            return TransicaoSnapshot(
                atualizarSessao = false,
                sessaoControles = null,
                modoExportacao = ModoExportacao.APROVADO
            )
        }
        return TransicaoSnapshot(
            atualizarSessao = true,
            sessaoControles = conservarControles(explorado, PassoApresentacao.ABRIR_PREVIA),
            modoExportacao = ModoExportacao.EXPLORACAO
        )
    }
    val passo = if (tela == "Apresentar") PassoApresentacao.APRESENTAR else PassoApresentacao.ABRIR_PREVIA
    val proximoModo = if (igualAoAprovado) ModoExportacao.APROVADO else ModoExportacao.EXPLORACAO
    return TransicaoSnapshot(
        atualizarSessao = true,
        sessaoControles = conservarControles(explorado, passo),
        modoExportacao = proximoModo
    )
}

private fun controlesIguais(atual: JSONObject, origem: JSONObject, controles: JSONArray?): Boolean {
    val declarados = (0 until (controles?.length() ?: 0)).map { controles!!.getJSONObject(it).getString("id") }
    if ((CHAVES_SLIDER + declarados).any { atual.optDouble(it, 0.0) != origem.optDouble(it, 0.0) }) return false
    return atual.optInt("selecionado", 0) == origem.optInt("selecionado", 0)
}

/** Nome do cenário escolhido, ou se a tela ainda está nos valores aprovados. */
fun cenarioAtual(estado: String, aprovado: String, controles: JSONArray? = null): String {
    val atual = runCatching { JSONObject(estado) }.getOrNull() ?: return "Cenário: valores aprovados"
    val lista = atual.optJSONArray("cenarios")
    if (lista != null && lista.length() > 0) {
        val indice = atual.optInt("selecionado", 0).coerceIn(0, lista.length() - 1)
        val nome = lista.getJSONObject(indice).optString("nome").ifBlank { "${indice + 1}" }
        if (atual.has("comparado") && !atual.isNull("comparado")) {
            val compIdx = atual.optInt("comparado").coerceIn(0, lista.length() - 1)
            if (compIdx != indice) {
                val nomeComp = lista.getJSONObject(compIdx).optString("nome").ifBlank { "${compIdx + 1}" }
                return "Cenário: $nome × $nomeComp"
            }
        }
        return "Cenário: $nome"
    }
    val origem = runCatching { JSONObject(aprovado) }.getOrNull() ?: atual
    return if (controlesIguais(atual, origem, controles)) "Cenário: valores aprovados" else "Cenário: exploração"
}

/** Gráfico, totais e memória saem do mesmo registro, no mesmo passo. */
fun quadroAoVivo(dados: String, aprovado: String): QuadroAoVivo {
    val o = JSONObject(dados)
    val produto = o.optString("produto")
    val v = o.optDouble("valor")
    val n = o.optInt("prazo").coerceAtLeast(1)
    val taxa = o.optDouble("taxa")
    val j = taxa / 100.0
    val reserva = o.optDouble("reserva", 0.0)
    val lance = v * o.optDouble("lance", 0.0) / 100.0
    val parcela = resultadoEsperado(produto, v, n, taxa, reserva)
    val grafico = when (produto) {
        "Consórcio" -> "crédito $v; administração ${v * j}; fundo de reserva ${v * reserva / 100}"
        "SAC × Price" -> "SAC ${v / n + v * j}; Price ${parcela ?: (v / n)}"
        else -> o.optString("calculo").ifBlank { "$v" }
    }
    val totais = when (produto) {
        "Consórcio" -> "lance $lance; parcela ${parcela ?: 0.0}"
        "Antecipação" -> "líquido ${parcela ?: 0.0}; desconto ${v - (parcela ?: 0.0)}"
        "Capital de giro" -> "parcela ${parcela ?: 0.0}; total ${(parcela ?: 0.0) * n}"
        else -> "referência ${parcela ?: v}"
    }
    val memoria = o.optString("formula") + " · " + grafico + " · " + totais
    return QuadroAoVivo(grafico, totais, memoria, cenarioAtual(dados, aprovado))
}

/** Aplica o estado serializado no `d` do leitor e dispara o mesmo `atualizar` do slider. */
fun scriptAplicarEstado(estadoJson: String): String {
    val literal = JSONObject.quote(estadoJson)
    return "(function(){try{var n=JSON.parse($literal);if(typeof d!='object'||!d)return;" +
        "['valor','prazo','taxa','reserva','lance'].forEach(function(k){if(n[k]!=null)d[k]=+n[k];});" +
        "if(n.comparar===true)d.comparar=true;else delete d.comparar;" +
        "if(n.selecionado!=null&&Array.isArray(d.cenarios)){d.selecionado=+n.selecionado;var o=d.cenarios[d.selecionado];" +
        "if(o)['valor','prazo','taxa','calculo','formula'].forEach(function(k){if(o[k]!=null)d[k]=o[k];});}" +
        "if(n.comparado!=null&&Array.isArray(d.cenarios))d.comparado=+n.comparado;else delete d.comparado;" +
        "var mapa={'Valor':'valor','Meses':'prazo','Administração total (%)':'taxa','Taxa mensal (%)':'taxa','Reserva (%)':'reserva','Lance (%)':'lance'};" +
        "var viu=false;document.querySelectorAll('#campos label').forEach(function(l){var r=l.querySelector('input[type=\"range\"]')||l.querySelector('input');var num=l.querySelector('input[type=\"number\"]');var t=l.querySelector('span');if(!r)return;" +
        "var nome=t?t.textContent.split(':')[0]:'';var k=r.getAttribute('data-k')||mapa[nome];if(k&&d[k]!=null){r.value=d[k];if(num)num.value=d[k];viu=true;if(r.oninput)r.oninput();}});" +
        "var seletor=document.querySelector('#campos select[data-sel=\"ref\"]')||document.querySelector('#campos select');" +
        "var selComp=document.querySelector('#campos select[data-sel=\"comp\"]');" +
        "if(selComp)selComp.value=d.comparado!=null?String(d.comparado):'';" +
        "if(seletor&&d.selecionado!=null){seletor.value=String(d.selecionado);" +
        "if(seletor.onchange)seletor.onchange();else if(typeof atualizar==='function')atualizar(false);}" +
        "else if(typeof atualizar==='function')atualizar(false);" +
        "document.querySelectorAll('[data-id]').forEach(function(x){var k=x.getAttribute('data-id');if(n[k]==null)return;d[k]=+n[k];" +
        "var marca=x.type==='checkbox';if(marca)x.checked=+n[k]>=0.5;else x.value=n[k];" +
        "x.dispatchEvent(new Event(marca||x.tagName==='SELECT'?'change':'input'));});}catch(e){}})()"
}
