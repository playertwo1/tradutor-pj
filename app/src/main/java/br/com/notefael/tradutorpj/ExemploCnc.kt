package br.com.notefael.tradutorpj

import kotlin.math.floor

/*
 * M11 · Exemplo da máquina CNC de R$ 350 mil (Kotlin puro + HTML autocontido). Dados fictícios.
 *
 * Este exemplo prova o comportamento offline e o cálculo conferível. NÃO prova geração inédita: o HTML é escrito
 * aqui, não pela IA. A prova de tema inédito (M11.4) e o comparativo por provedor exigem execução autenticada (R7).
 *
 * Modelo, sem dupla contagem:
 *  - investimento total = valor da máquina; aporte próprio = entrada paga do bolso. O retorno é medido sobre o APORTE.
 *  - lucro adicional mensal = produtividade (peças/mês) × lucro por peça. A produtividade entra só aqui.
 *  - custo operacional é separado e não inclui efeito de produtividade.
 *  - parcela Price sobre o valor financiado, paga nos primeiros `prazo` meses. O financiamento não é contado de novo
 *    como investimento: só entra pelo fluxo.
 *  - fluxo do mês = lucro − custo operacional − parcela (se houver). Acumulado parte de −aporte.
 *  - retorno = primeiro mês, até 120, em que o acumulado chega a zero ou mais. Sem esse mês: null (não recupera).
 */
object ExemploCnc {
    const val VALOR_MAQUINA = 350_000.0
    const val HORIZONTE_MESES = 120

    /** Mesmo texto de `aviso` em Dados.kt. Duplicado para manter este módulo sem dependência de Room. */
    const val AVISO = "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."

    const val FONTE = "Entradas hipotéticas do exemplo, sem órgão oficial nem série de índice. Data: 12/12/2026."

    data class EntradaCnc(
        val entradaPercentual: Double,
        val taxaMensalPercentual: Double,
        val prazoMeses: Int,
        val produtividadePecasMes: Double,
        val lucroPorPeca: Double,
        val custoOperacionalMes: Double
    ) {
        init {
            require(entradaPercentual.isFinite() && entradaPercentual in 0.0..100.0) { "Entrada fora de 0 a 100" }
            require(taxaMensalPercentual.isFinite() && taxaMensalPercentual in 0.0..20.0) { "Taxa fora de 0 a 20" }
            if (entradaPercentual == 100.0) {
                require(prazoMeses == 0) { "Sem financiamento, o prazo é zero" }
            } else {
                require(prazoMeses in 1..HORIZONTE_MESES) { "Com financiamento, o prazo vai de 1 a 120" }
            }
            require(produtividadePecasMes.isFinite() && produtividadePecasMes in 0.0..100_000.0) { "Produtividade inválida" }
            require(lucroPorPeca.isFinite() && lucroPorPeca in 0.0..100_000.0) { "Lucro por peça inválido" }
            require(custoOperacionalMes.isFinite() && custoOperacionalMes in 0.0..10_000_000.0) { "Custo operacional inválido" }
        }
    }

    data class CenarioCnc(val nome: String, val entrada: EntradaCnc)

    data class ResultadoCnc(
        val nome: String,
        val aporteProprio: Double,
        val financiado: Double,
        val parcela: Double,
        val lucroMensal: Double,
        val fluxoComParcela: Double,
        val fluxoAposPrazo: Double,
        /** Mês do retorno do aporte, ou null quando o acumulado não chega a zero em [HORIZONTE_MESES]. */
        val prazoRetornoMeses: Int?,
        val fluxoAcumulado: List<Double>,
        val jurosTotais: Double,
        val totalPago: Double
    )

    /** Três cenários de referência. O terceiro tem fluxo líquido negativo durante as parcelas e não recupera o aporte. */
    val CENARIOS: List<CenarioCnc> = listOf(
        CenarioCnc("À vista", EntradaCnc(100.0, 0.0, 0, 300.0, 60.0, 4_000.0)),
        CenarioCnc("Financiado em 60 meses, entrada de 20%", EntradaCnc(20.0, 1.45, 60, 300.0, 60.0, 4_000.0)),
        CenarioCnc("Financiado com produtividade baixa", EntradaCnc(20.0, 1.45, 60, 100.0, 60.0, 4_000.0))
    )

    fun calcular(cenario: CenarioCnc): ResultadoCnc {
        val e = cenario.entrada
        val aporte = VALOR_MAQUINA * e.entradaPercentual / 100
        val financiado = VALOR_MAQUINA - aporte
        val parcela = if (financiado == 0.0 || e.prazoMeses == 0) 0.0 else Expressao.pmt(financiado, e.taxaMensalPercentual, e.prazoMeses.toDouble())
        val lucro = e.produtividadePecasMes * e.lucroPorPeca
        var acumulado = -aporte
        var retorno: Int? = null
        val serie = ArrayList<Double>(HORIZONTE_MESES)
        for (mes in 1..HORIZONTE_MESES) {
            val parcelaDoMes = if (mes <= e.prazoMeses) parcela else 0.0
            acumulado += lucro - e.custoOperacionalMes - parcelaDoMes
            serie += acumulado
            if (retorno == null && aporte > 0.0 && acumulado >= -1e-9) retorno = mes
        }
        val totalParcelas = parcela * e.prazoMeses
        return ResultadoCnc(
            nome = cenario.nome,
            aporteProprio = aporte,
            financiado = financiado,
            parcela = parcela,
            lucroMensal = lucro,
            fluxoComParcela = lucro - e.custoOperacionalMes - parcela,
            fluxoAposPrazo = lucro - e.custoOperacionalMes,
            prazoRetornoMeses = retorno,
            fluxoAcumulado = serie,
            jurosTotais = if (e.prazoMeses > 0) totalParcelas - financiado else 0.0,
            totalPago = aporte + totalParcelas
        )
    }

    fun calcularTodos(cenarios: List<CenarioCnc> = CENARIOS): List<ResultadoCnc> = cenarios.map { calcular(it) }

    /** Texto do retorno. Nunca mostra prazo finito quando o aporte não é recuperado. */
    fun textoRetorno(r: ResultadoCnc): String = when {
        r.aporteProprio == 0.0 -> "Sem aporte próprio: o retorno sobre o aporte não se aplica"
        r.prazoRetornoMeses != null -> "Retorno do aporte em ${r.prazoRetornoMeses} meses"
        else -> "Não recupera o aporte em $HORIZONTE_MESES meses"
    }

    private fun num(d: Double): String = if (d == floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    private fun campo(i: Int, chave: String, rotulo: String, valor: Double, min: String, max: String, passo: String): String = "<label>$rotulo<input id=\"c$i-$chave\" type=\"number\" inputmode=\"decimal\" min=\"$min\" max=\"$max\" step=\"$passo\" value=\"${num(valor)}\"></label>"

    private fun cartao(i: Int, c: CenarioCnc): String {
        val e = c.entrada
        return buildString {
            append("<section class=\"cartao\" aria-labelledby=\"t$i\"><h2 id=\"t$i\">${c.nome}</h2><div class=\"campos\">")
            append(campo(i, "entrada", "Entrada (% do valor da máquina)", e.entradaPercentual, "0", "100", "1"))
            append(campo(i, "taxa", "Juros (% ao mês)", e.taxaMensalPercentual, "0", "20", "0.01"))
            append(campo(i, "prazo", "Prazo do financiamento (meses)", e.prazoMeses.toDouble(), "0", "120", "1"))
            append(campo(i, "prod", "Produtividade (peças por mês)", e.produtividadePecasMes, "0", "100000", "1"))
            append(campo(i, "margem", "Lucro por peça (R$)", e.lucroPorPeca, "0", "100000", "1"))
            append(campo(i, "custo", "Custo operacional (R$ por mês)", e.custoOperacionalMes, "0", "10000000", "100"))
            append("</div><dl aria-live=\"polite\">")
            for ((chave, rotulo) in listOf(
                "aporte" to "Aporte próprio (define o retorno)",
                "parcela" to "Parcela mensal",
                "lucro" to "Lucro adicional por mês",
                "fluxo" to "Fluxo líquido com parcela",
                "livre" to "Fluxo líquido após as parcelas",
                "juros" to "Juros totais do financiamento"
            )) {
                append("<dt>$rotulo</dt><dd id=\"c$i-$chave\"></dd>")
            }
            append("</dl><p class=\"retorno\" id=\"c$i-retorno\"></p></section>")
        }
    }

    /** Documento único, sem recurso externo: CSS e JS embutidos, abre offline. Não usa dado de cliente. */
    fun html(): String = buildString {
        append("<!doctype html><html lang=\"pt-BR\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'\">")
        append("<title>Máquina CNC · exemplo fictício</title><style>").append(CSS).append("</style>")
        append("<h1>Máquina CNC de R\$ 350 mil: três cenários</h1>")
        append("<p>Compare aquisição à vista e financiada. Altere qualquer valor e os resultados mudam na hora, sem rede. ")
        append("O retorno é medido sobre o aporte próprio: o valor financiado não é somado ao investimento, ele aparece nas parcelas do fluxo. ")
        append("A produtividade entra uma única vez, no lucro adicional.</p>")
        for ((i, c) in CENARIOS.withIndex()) append(cartao(i, c))
        append("<section class=\"cartao\"><h2>Fluxo acumulado em 120 meses</h2><div id=\"grafico\"></div><p id=\"legenda\"></p></section>")
        append("<p><strong>Riscos:</strong> produtividade abaixo do previsto, custo operacional maior, parcelas fixas mesmo sem produção e máquina parada. Os valores são hipotéticos.</p>")
        append("<details open><summary>Como calculei</summary><div id=\"memoria\"><ul>")
        append("<li>Aporte próprio = valor da máquina × entrada ÷ 100. Valor financiado = valor da máquina − aporte.</li>")
        append("<li>Parcela Price = financiado × i ÷ (1 − (1 + i)<sup>−n</sup>), com i = juros ao mês ÷ 100. Sem juros: financiado ÷ n.</li>")
        append("<li>Lucro adicional = produtividade × lucro por peça. Fluxo do mês = lucro − custo operacional − parcela, enquanto houver parcelas.</li>")
        append("<li>Retorno = primeiro mês, em até 120, em que o fluxo acumulado, iniciado em −aporte, chega a zero ou mais. Caso contrário: não recupera.</li>")
        append("</ul><p>Fonte: ").append(FONTE).append("</p></div></details>")
        append("<footer>").append(AVISO).append("</footer>")
        append("<script id=\"calculo\">").append(JS_CALCULO).append("</script>")
        append("<script id=\"interface\">").append(JS_INTERFACE).append("</script></html>")
    }

    private const val CSS = "body{font:16px/1.5 system-ui;margin:20px;color:#0f1f38;overflow-wrap:anywhere}h1{font-size:28px;line-height:1.2;color:#0d3b7a}h2{font-size:20px;color:#0d3b7a;margin:0 0 8px}" +
        ".cartao{padding:16px;margin:16px 0;background:#eaf0fa;border-radius:20px}.campos{display:grid;gap:10px}label{display:block;font-size:14px}" +
        "input{display:block;width:100%;min-height:48px;font-size:16px;box-sizing:border-box;margin-top:4px}dl{margin:12px 0 0}dt{font-size:14px}dd{margin:0 0 8px;font-weight:bold;font-size:18px;color:#0d3b7a}" +
        ".retorno{font-size:18px;font-weight:bold;margin:8px 0 0}.aviso{color:#9a3412}summary{padding:14px 0;font-weight:bold}footer{margin:20px 0;font-size:14px}svg{width:100%;height:auto}" +
        "@media (prefers-color-scheme:dark){body{color:#e8eef8;background:#0b1424}.cartao{background:#1a2a44}h1,h2,dd{color:#90bcff}.aviso{color:#fdba74}}"

    private const val JS_CALCULO = "var VALOR=350000,H=120;" +
        "function pmt(v,t,n){var i=t/100;return i===0?v/n:v*i/(1-Math.pow(1+i,-n))}" +
        "function calcular(e){var aporte=VALOR*e.entrada/100,fin=VALOR-aporte,parcela=(fin===0||e.prazo===0)?0:pmt(fin,e.taxa,e.prazo),lucro=e.prod*e.margem,acum=-aporte,ret=null,serie=[];" +
        "for(var m=1;m<=H;m++){var p=m<=e.prazo?parcela:0;acum+=lucro-e.custo-p;serie.push(acum);if(ret===null&&aporte>0&&acum>=-1e-9)ret=m}" +
        "return{aporte:aporte,financiado:fin,parcela:parcela,lucro:lucro,fluxoComParcela:lucro-e.custo-parcela,fluxoAposPrazo:lucro-e.custo,retorno:ret,serie:serie," +
        "juros:e.prazo>0?parcela*e.prazo-fin:0,totalPago:aporte+parcela*e.prazo}}"

    private const val JS_INTERFACE = "var NOMES=['À vista','Financiado em 60 meses, entrada de 20%','Financiado com produtividade baixa'],CORES=['#1954a6','#d97706','#0f766e'],TRACOS=['','8 4','2 3'];" +
        "function el(id){return document.getElementById(id)}" +
        "function real(n){return n.toLocaleString('pt-BR',{style:'currency',currency:'BRL'})}" +
        "function ler(i){var g=function(c){return Number(el('c'+i+'-'+c).value)};var e={entrada:g('entrada'),taxa:g('taxa'),prazo:g('prazo'),prod:g('prod'),margem:g('margem'),custo:g('custo')};if(e.entrada>=100)e.prazo=0;return e}" +
        "function valido(e){for(var k in e){if(!isFinite(e[k]))return false}" +
        "return e.entrada>=0&&e.entrada<=100&&e.taxa>=0&&e.taxa<=20&&e.prazo>=0&&e.prazo<=120&&Math.floor(e.prazo)===e.prazo&&(e.entrada>=100||e.prazo>=1)&&e.prod>=0&&e.prod<=100000&&e.margem>=0&&e.margem<=100000&&e.custo>=0&&e.custo<=10000000}" +
        "function texto(id,t){el(id).textContent=t}" +
        "function atualizar(){var series=[];for(var i=0;i<3;i++){var e=ler(i);el('c'+i+'-retorno').className='retorno';" +
        "if(!valido(e)){['aporte','parcela','lucro','fluxo','livre','juros'].forEach(function(k){texto('c'+i+'-'+k,'—')});texto('c'+i+'-retorno','Confira os valores: algum campo está fora do intervalo permitido.');el('c'+i+'-retorno').className='retorno aviso';series.push(null);continue}" +
        "var r=calcular(e);texto('c'+i+'-aporte',real(r.aporte));texto('c'+i+'-parcela',real(r.parcela));texto('c'+i+'-lucro',real(r.lucro));texto('c'+i+'-fluxo',real(r.fluxoComParcela));texto('c'+i+'-livre',real(r.fluxoAposPrazo));texto('c'+i+'-juros',real(r.juros));" +
        "if(r.aporte===0){texto('c'+i+'-retorno','Sem aporte próprio: o retorno sobre o aporte não se aplica')}else if(r.retorno===null){texto('c'+i+'-retorno','Não recupera o aporte em '+H+' meses');el('c'+i+'-retorno').className='retorno aviso'}else{texto('c'+i+'-retorno','Retorno do aporte em '+r.retorno+' meses')}" +
        "series.push(r.serie)}desenhar(series)}" +
        "function desenhar(series){var min=0,max=0;series.forEach(function(s){if(s)s.forEach(function(v){if(v<min)min=v;if(v>max)max=v})});if(max===min)max=min+1;" +
        "var y=function(v){return 130-120*(v-min)/(max-min)},x=function(m){return 8+304*(m-1)/(H-1)},o='<svg role=\"img\" viewBox=\"0 0 320 140\"><line x1=\"8\" x2=\"312\" y1=\"'+y(0)+'\" y2=\"'+y(0)+'\" stroke=\"#64748b\" stroke-width=\"1\"/>',l=[];" +
        "series.forEach(function(s,i){if(!s){l.push(NOMES[i]+': sem cálculo');return}var p=s.map(function(v,k){return x(k+1).toFixed(1)+','+y(v).toFixed(1)}).join(' ');" +
        "o+='<polyline fill=\"none\" stroke=\"'+CORES[i]+'\" stroke-width=\"3\" stroke-dasharray=\"'+TRACOS[i]+'\" points=\"'+p+'\"/>';l.push(NOMES[i]+': saldo em 120 meses '+real(s[H-1]))});" +
        "o+='</svg>';el('grafico').innerHTML=o;el('grafico').firstChild.setAttribute('aria-label','Fluxo acumulado. '+l.join('. '));texto('legenda','Linha contínua, tracejada e pontilhada, na ordem dos cenários. '+l.join(' · '))}" +
        "document.querySelectorAll('input').forEach(function(c){c.addEventListener('input',atualizar)});atualizar();"
}
