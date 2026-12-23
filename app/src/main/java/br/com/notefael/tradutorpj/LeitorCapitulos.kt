package br.com.notefael.tradutorpj

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject

/*
 * V0.6 · Leitor offline dos capítulos (M37–M40). Kotlin puro: sem WebView, rede ou relógio.
 *
 * Os cálculos ficam no Kotlin (EstadoCapitulos, Comparador, Narrativa, LinhaDoTempo). A página gerada só
 * mostra o que o Kotlin calculou, num HTML autocontido com CSP sem rede. Edição numérica: passa pelo modelo
 * (definirTexto) e, quando recusada, não muda o estado; gerar a página de novo mostra o cenário editado.
 * A posição (capítulo, formato, cenário, passo) é um JSON versionado que a página devolve em estadoLeitor().
 */

const val VERSAO_LEITOR_CAPITULOS = 1

/** Prazos comparados (M39.4). O cenário é o próprio prazo; os demais valores vêm do mesmo estado. */
val PRAZOS_COMPARADOS: List<Int> = listOf(36, 48, 60)

/** Formatos da mesma narrativa (M38.1). Chaves do JSON: nome do enum em minúsculas. */
val FORMATOS_LEITOR: List<FormatoNarrativa> = FormatoNarrativa.entries.toList()

/** Cenários 36/48/60 (M39.4): só o prazo muda, via [Comparador.variando]. Ids: prazo-36, prazo-48, prazo-60. */
fun cenariosDePrazo(estado: EstadoCapitulos, prazos: List<Int> = PRAZOS_COMPARADOS): Comparador = Comparador.variando(estado, "prazo", prazos.map { BigDecimal(it) })

private fun idCenario(meses: Int) = "prazo-$meses"

/** Posição do leitor. Persistida como JSON versionado; reabrir nunca lança e volta ao padrão. */
data class PosicaoLeitor(val capitulo: String, val formato: String, val cenario: String, val passo: Int) {
    fun paraJson(): String = JSONObject()
        .put("versao", VERSAO_LEITOR_CAPITULOS)
        .put("capitulo", capitulo)
        .put("formato", formato)
        .put("cenario", cenario)
        .put("passo", passo)
        .toString()

    companion object {
        fun padrao(modelo: ModeloCapitulos, prazo: Int = PRAZOS_COMPARADOS.first()): PosicaoLeitor = PosicaoLeitor(modelo.capitulos.first().id, FormatoNarrativa.RELATORIO.name.lowercase(), idCenario(prazo), 0)

        /** Versão, capítulo, formato ou cenário desconhecido caem no padrão, campo a campo. */
        fun reabrir(json: String?, modelo: ModeloCapitulos, prazos: List<Int> = PRAZOS_COMPARADOS, prazoPadrao: Int = prazos.first()): PosicaoLeitor {
            val base = padrao(modelo, prazoPadrao)
            if (json == null) return base
            val o = try {
                JSONObject(json)
            } catch (e: org.json.JSONException) {
                return base
            }
            if (o.optInt("versao", -1) != VERSAO_LEITOR_CAPITULOS) return base
            val capitulo = o.optString("capitulo")
            val formato = o.optString("formato")
            val cenario = o.optString("cenario")
            return PosicaoLeitor(
                capitulo = if (modelo.capitulos.any { it.id == capitulo }) capitulo else base.capitulo,
                formato = if (FORMATOS_LEITOR.any { it.name.lowercase() == formato }) formato else base.formato,
                cenario = if (prazos.any { idCenario(it) == cenario }) cenario else base.cenario,
                passo = o.optInt("passo", 0).coerceAtLeast(0)
            )
        }
    }
}

private fun valorJson(v: ValorCapitulo): JSONObject = JSONObject().put("id", v.id).put("rotulo", v.rotulo).put("texto", v.texto)

private fun secaoJson(s: SecaoNarrativa): JSONObject = JSONObject()
    .put("id", s.idCapitulo)
    .put("titulo", s.titulo)
    .put("pergunta", s.pergunta)
    .put("destaque", valorJson(s.destaque))
    .put("legenda", s.legenda)
    .put("transicao", s.transicao)
    .put("texto", s.texto.orEmpty())
    .put("indicadores", JSONArray(s.indicadores.map(::valorJson)))
    .put("graficos", JSONArray(s.graficos))

/** Uma versão da narrativa, já filtrada pelo formato (texto, indicadores e gráficos conforme [FormatoNarrativa]). */
fun versaoLeitorJson(v: VersaoNarrativa): JSONObject = JSONObject()
    .put("formato", v.formato.name.lowercase())
    .put("rotulo", v.formato.rotulo)
    .put("secoes", JSONArray(v.secoes.map(::secaoJson)))
    .put("custos", JSONArray(v.custos.map(::valorJson)))
    .put("riscos", JSONArray(v.riscos))
    .put("limitacoes", JSONArray(v.limitacoes))
    .put("referencias", JSONArray(v.referencias))

private fun capituloJson(c: CapituloLido): JSONObject = JSONObject()
    .put("id", c.id)
    .put("titulo", c.titulo)
    .put("texto", c.texto)
    .put("indicadores", JSONArray(c.indicadores.map(::valorJson)))
    .put(
        "graficos",
        JSONArray(
            c.graficos.map { g ->
                val barras = g.series.filter { it.valor != null }.map { s ->
                    JSONObject().put("rotulo", s.rotulo).put("texto", g.unidade.formatar(s.valor!!, 2)).put("valor", s.valor.toDouble()).put("traco", s.traco.name.lowercase())
                }
                JSONObject().put("titulo", g.titulo).put("alternativo", g.textoAlternativo).put("barras", JSONArray(barras))
            }
        )
    )

/** O rótulo é o prazo atual do cenário; um cenário editado depois de criado leva "(editado)". */
private fun cenarioJson(c: CenarioSimulado): JSONObject {
    val prazo = c.estado.leitura.valores.getValue("prazo")
    val editado = c.id != "prazo-${prazo.valor?.toPlainString()}"
    return JSONObject()
        .put("id", c.id)
        .put("rotulo", if (editado) "${prazo.texto} (editado)" else prazo.texto)
        .put("valores", JSONArray(c.estado.leitura.valores.values.map(::valorJson)))
}

private fun tempoJson(linha: LinhaDoTempo): JSONObject = JSONObject()
    .put(
        "etapas",
        JSONArray(
            linha.etapas.map { e ->
                JSONObject()
                    .put("mes", e.mes)
                    .put("natureza", e.natureza.rotulo)
                    .put("realizado", e.natureza == NaturezaFato.REALIZADO)
                    .put("entrada", UnidadeCapitulo.REAL.formatar(e.entrada, 2))
                    .put("saida", UnidadeCapitulo.REAL.formatar(e.saida, 2))
                    .put("saldo", UnidadeCapitulo.REAL.formatar(e.saldo, 2))
                    .put("explicacao", e.explicacao)
            }
        )
    )
    .put("retorno", linha.mesRetorno != null)
    .put("mesRetorno", linha.mesRetorno ?: 0)
    .put("conclusao", linha.conclusao)
    .put("riscos", JSONArray(linha.riscos))

/**
 * Tudo o que a página mostra. Os formatos vêm da mesma [gerarNarrativa]; os cenários de prazo vêm do mesmo
 * [estado]; a linha do tempo só entra quando há [operacao]. Nada é inventado: sem valor, sai "indefinido".
 */
fun payloadLeitor(
    estado: EstadoCapitulos,
    roteiro: RoteiroNarrativa,
    titulo: String,
    posicao: PosicaoLeitor,
    operacao: OperacaoTemporal? = null,
    cenarios: Comparador = cenariosDePrazo(estado)
): JSONObject {
    val leitura = estado.leitura
    val formatos = JSONObject()
    for (formato in FORMATOS_LEITOR) {
        formatos.put(formato.name.lowercase(), versaoLeitorJson(gerarNarrativa(estado, roteiro, formato)))
    }
    val o = JSONObject()
        .put("versao", VERSAO_LEITOR_CAPITULOS)
        .put("titulo", titulo)
        .put("aviso", aviso)
        .put("capitulo", posicao.capitulo)
        .put("formato", posicao.formato)
        .put("cenario", posicao.cenario)
        .put("passo", posicao.passo)
        .put("capitulos", JSONArray(leitura.capitulos.map(::capituloJson)))
        .put("formatos", formatos)
        .put("cenarios", JSONArray(cenarios.cenarios.map(::cenarioJson)))
    operacao?.let { o.put("tempo", tempoJson(linhaDoTempo(it))) }
    return o
}

/** HTML autocontido: CSS e JS embutidos, sem rede (CSP), texto por textContent, aviso fixo no rodapé (D15). */
fun htmlLeitorCapitulos(
    estado: EstadoCapitulos,
    roteiro: RoteiroNarrativa,
    titulo: String,
    posicao: PosicaoLeitor,
    operacao: OperacaoTemporal? = null,
    cenarios: Comparador = cenariosDePrazo(estado),
    /** Tema escolhido no app. Null segue o aparelho. */
    escuro: Boolean? = null
): String {
    val temaEscuro = when (escuro) {
        true -> "all"
        false -> "not all"
        null -> "(prefers-color-scheme:dark)"
    }
    val dados = payloadLeitor(estado, roteiro, titulo, posicao, operacao, cenarios).toString().replace("<", "\\u003c")
    return """<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src data:; base-uri 'none'; object-src 'none'; form-action 'none'; frame-ancestors 'none'"><title>Tradutor PJ · Leitor</title>
<style>
:root{--ink:#0f1f38;--muted:#475b78;--primary:#0d3b7a;--accent:#1954a6;--soft:#eaf0fa;--border:#cbd7e8;--draft:#d97706;--bg:#f5f8fc;--surface:#ffffff;--sobre:#ffffff}
@media $temaEscuro{:root{--ink:#e8eef8;--muted:#9fb0c8;--primary:#60a5fa;--sobre:#0b1424;--accent:#60a5fa;--soft:#1a2a44;--border:#2c3f5f;--draft:#fbbf24;--bg:#0b1424;--surface:#131f33}}
body{font:1rem/1.5 system-ui,sans-serif;margin:0;padding:16px;color:var(--ink);background:var(--bg);overflow-wrap:anywhere}
main{max-width:920px;margin:0 auto}
h1{font-size:1.5rem;color:var(--primary);margin:8px 0}
h2{font-size:1.125rem;color:var(--primary);margin:4px 0}
h3{font-size:1rem;margin:12px 0 4px}
button{min-height:48px;min-width:48px;padding:8px 14px;border-radius:12px;border:1px solid var(--border);background:var(--surface);color:var(--ink);font:inherit;cursor:pointer}
button[aria-pressed=true]{background:var(--primary);color:var(--sobre);border-color:var(--primary)}
button:disabled{opacity:.5;cursor:default}
button:focus-visible,[tabindex]:focus-visible{outline:3px solid var(--accent);outline-offset:2px}
.bloco{background:var(--surface);border:1px solid var(--border);border-radius:16px;padding:16px;margin:12px 0}
.grupo{display:flex;flex-wrap:wrap;gap:8px;margin:8px 0;align-items:center}
.numero{font-size:1.75rem;font-weight:700;font-variant-numeric:tabular-nums}
.rotulo{font-size:.875rem;color:var(--muted)}
table{width:100%;border-collapse:collapse;font-variant-numeric:tabular-nums}
th,td{text-align:left;padding:8px;border-bottom:1px solid var(--border);vertical-align:top}
td{white-space:nowrap}
th{overflow-wrap:normal}
th:first-child{position:sticky;left:0;background:var(--surface)}
#tabela{overflow-x:auto}
th[aria-current=true]{text-decoration:underline}
.barra{height:14px;border-radius:7px;min-width:2px;background:var(--accent)}
.barra.tracejado{background:repeating-linear-gradient(90deg,var(--accent) 0 8px,transparent 8px 12px)}
.barra.pontilhado{background:repeating-linear-gradient(90deg,var(--accent) 0 3px,transparent 3px 7px)}
.barra.traco_ponto{background:repeating-linear-gradient(90deg,var(--accent) 0 8px,transparent 8px 11px,var(--accent) 11px 13px,transparent 13px 16px)}
.so-leitor{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%);white-space:nowrap}
li.estimativa{border-left:4px dashed var(--draft);padding-left:8px;margin:8px 0}
li.realizado{border-left:4px solid var(--primary);padding-left:8px;margin:8px 0}
footer{margin-top:24px;font-size:.875rem;color:var(--muted)}
@media (prefers-reduced-motion:reduce){*{transition:none!important;animation:none!important}}
</style></head><body>
<header><div class="grupo" role="group" aria-label="Capítulos" id="capitulos"></div><div class="grupo" role="group" aria-label="Formato" id="formatos"></div></header>
<main id="principal" tabindex="-1">
<h1 id="titulo"></h1>
<section class="bloco" aria-live="polite"><span id="posicao"></span><div class="grupo"><button type="button" id="voltar">Anterior</button><button type="button" id="avancar">Próximo</button></div></section>
<div id="conteudo"></div>
<section class="bloco" aria-labelledby="cab-cen"><h2 id="cab-cen">Comparação de prazos</h2><div class="grupo" role="group" aria-label="Cenário de prazo" id="cenarios"></div><p class="rotulo">O prazo escolhido fica sublinhado. Arraste a tabela para o lado para ver todos os prazos.</p><div id="tabela" tabindex="0" role="region" aria-label="Tabela de prazos"></div></section>
<section class="bloco" id="tempo" aria-labelledby="cab-tempo"><h2 id="cab-tempo">Linha do tempo</h2><div class="grupo"><button type="button" id="tocar">Tocar</button><button type="button" id="repetir">Repetir</button><button type="button" id="passoAnt">Passo anterior</button><button type="button" id="passoProx">Próximo passo</button></div><p id="posTempo" aria-live="polite"></p><ol id="etapas"></ol><p id="conclusao"></p><h3>Riscos da operação</h3><ul id="riscosTempo"></ul></section>
<section class="bloco" id="garantias" aria-label="Resultados, custos, riscos e limitações"></section>
</main>
<footer id="rodape"></footer>
<script>
var d=$dados;
(function(){
'use strict';
var caps=d.capitulos, nomes={infografico:'Infográfico',slides:'Slides',relatorio:'Relatório',resumo:'Resumo'};
var cap=d.capitulo, fmt=d.formatos[d.formato]?d.formato:'relatorio';
var cen=d.cenarios.some(function(c){return c.id===d.cenario;})?d.cenario:d.cenarios[0].id;
var reduz=!!(window.matchMedia&&window.matchMedia('(prefers-reduced-motion: reduce)').matches);
var tempo=d.tempo||null, passo=tempo?Math.max(0,Math.min(d.passo|0,tempo.etapas.length-1)):0, timer=null;
function el(id){return document.getElementById(id);}
function vazio(n){while(n.firstChild)n.removeChild(n.firstChild);return n;}
function no(tag,texto,classe){var x=document.createElement(tag);if(texto!=null)x.textContent=texto;if(classe)x.className=classe;return x;}
function botao(texto,ativo,acao){var b=no('button',texto);b.type='button';b.setAttribute('aria-pressed',ativo?'true':'false');b.onclick=acao;return b;}
function indiceCap(){for(var i=0;i<caps.length;i++){if(caps[i].id===cap)return i;}return 0;}
function textoDe(c,id){for(var i=0;i<c.valores.length;i++){if(c.valores[i].id===id)return c.valores[i].texto;}return 'indefinido';}
function lista(pai,titulo,itens){pai.appendChild(no('h3',titulo));var u=no('ul');itens.forEach(function(t){u.appendChild(no('li',t));});pai.appendChild(u);}
// As barras são só visuais; o leitor de tela recebe a descrição completa do gráfico.
function desenho(g){
 var x=no('div'), b=no('div'), maior=Math.max.apply(null,g.barras.map(function(s){return Math.abs(s.valor);}).concat([0]));
 b.setAttribute('aria-hidden','true');
 b.appendChild(no('h3',g.titulo));
 g.barras.forEach(function(s){
  b.appendChild(no('div',s.rotulo+': '+s.texto,'rotulo'));
  var r=no('div',null,'barra '+s.traco);r.style.width=(maior?Math.abs(s.valor)/maior*100:0)+'%';b.appendChild(r);
 });
 x.appendChild(b);x.appendChild(no('p',g.alternativo,'so-leitor'));
 return x;
}
function secao(s,mostraTexto){
 var a=no('article',null,'bloco');a.id='sec-'+s.id;
 if(s.id===cap)a.setAttribute('aria-current','true');
 a.appendChild(no('h2',s.titulo));
 a.appendChild(no('p',s.pergunta));
 a.appendChild(no('div',s.destaque.rotulo,'rotulo'));
 a.appendChild(no('div',s.destaque.texto,'numero'));
 a.appendChild(no('p',s.legenda));
 s.indicadores.forEach(function(v){a.appendChild(no('p',v.rotulo+': '+v.texto));});
 if(s.graficos.length)caps.forEach(function(c){if(c.id===s.id)c.graficos.forEach(function(g){a.appendChild(desenho(g));});});
 if(mostraTexto&&s.texto)a.appendChild(no('p',s.texto));
 a.appendChild(no('p',s.transicao,'rotulo'));
 return a;
}
// O app lê a posição no próprio documento; a página não chama o app.
function guardar(){d.capitulo=cap;d.formato=fmt;d.cenario=cen;d.passo=passo;}
function render(){
 guardar();
 var i=indiceCap(), f=d.formatos[fmt];
 var cab=vazio(el('capitulos'));
 caps.forEach(function(c){cab.appendChild(botao(c.titulo,c.id===cap,function(){irPara(c.id);}));});
 var fm=vazio(el('formatos'));
 Object.keys(nomes).forEach(function(k){fm.appendChild(botao(nomes[k],k===fmt,function(){fmt=k;render();}));});
 el('titulo').textContent=d.titulo+' · '+nomes[fmt];
 el('voltar').disabled=i<=0;
 el('avancar').disabled=i>=caps.length-1;
 el('posicao').textContent='Capítulo '+(i+1)+' de '+caps.length+': '+caps[i].titulo;
 var corpo=vazio(el('conteudo'));
 f.secoes.forEach(function(s){if(fmt==='slides'&&s.id!==cap)return;corpo.appendChild(secao(s,fmt==='relatorio'));});
 var cn=vazio(el('cenarios'));
 d.cenarios.forEach(function(c){cn.appendChild(botao(c.rotulo,c.id===cen,function(){cen=c.id;render();}));});
 var t=no('table');

 var cabecalho=no('tr');cabecalho.appendChild(no('th','Valor'));
 d.cenarios.forEach(function(c){var th=no('th',c.rotulo);if(c.id===cen)th.setAttribute('aria-current','true');cabecalho.appendChild(th);});
 t.appendChild(cabecalho);
 d.cenarios[0].valores.forEach(function(v){
  var r=no('tr');r.appendChild(no('th',v.rotulo));
  d.cenarios.forEach(function(c){var td=no('td',textoDe(c,v.id));if(c.id===cen)td.style.fontWeight='700';r.appendChild(td);});
  t.appendChild(r);
 });
 vazio(el('tabela')).appendChild(t);
 var g=vazio(el('garantias'));
 g.appendChild(no('h2','Resultados, custos, riscos e limitações'));
 lista(g,'Custos',f.custos.map(function(v){return v.rotulo+': '+v.texto;}));
 lista(g,'Riscos',f.riscos);
 lista(g,'Limitações',f.limitacoes);
 lista(g,'Memória de cálculo e fontes',f.referencias);
}
function parar(){if(timer){clearInterval(timer);timer=null;}}
function renderTempo(){
 guardar();
 var sec=el('tempo');
 if(!tempo){sec.hidden=true;return;}
 var n=tempo.etapas.length, lista=vazio(el('etapas'));
 for(var k=0;k<=passo;k++){
  var e=tempo.etapas[k];
  var li=no('li',null,e.realizado?'realizado':'estimativa');
  li.appendChild(no('strong',(e.mes===0?'Contratação':'Mês '+e.mes)+' · '+e.natureza+(e.realizado?'':' (não é certeza)')));
  li.appendChild(no('p',e.explicacao));
  li.appendChild(no('p','Entrada '+e.entrada+' · saída '+e.saida+' · saldo '+e.saldo));
  lista.appendChild(li);
 }
 el('posTempo').textContent='Passo '+(passo+1)+' de '+n+'.';
 el('conclusao').textContent=tempo.conclusao;
 var r=vazio(el('riscosTempo'));
 tempo.riscos.forEach(function(t){r.appendChild(no('li',t));});
 el('tocar').textContent=timer?'Pausar':'Tocar';
 el('tocar').hidden=reduz;
 el('passoAnt').disabled=passo<=0;
 el('passoProx').disabled=passo>=n-1;
}
function tocarTempo(){
 if(!tempo||reduz)return;
 if(timer){parar();renderTempo();return;}
 if(passo>=tempo.etapas.length-1)passo=0;
 timer=setInterval(function(){
  if(passo>=tempo.etapas.length-1){parar();}else{passo++;}
  renderTempo();
 },1600);
 renderTempo();
}
function irCap(delta){
 var i=indiceCap();
 irPara(caps[Math.max(0,Math.min(caps.length-1,i+delta))].id);
}
// Slides mostram um capítulo por vez; nos outros formatos a página rola até ele.
function irPara(id){
 cap=id;render();
 if(fmt!=='slides')el('sec-'+id).scrollIntoView();
}
el('voltar').onclick=function(){irCap(-1);};
el('avancar').onclick=function(){irCap(1);};
el('tocar').onclick=tocarTempo;
el('repetir').onclick=function(){if(!tempo)return;parar();passo=0;renderTempo();tocarTempo();};
el('passoAnt').onclick=function(){if(!tempo)return;parar();passo=Math.max(0,passo-1);renderTempo();};
el('passoProx').onclick=function(){if(!tempo)return;parar();passo=Math.min(tempo.etapas.length-1,passo+1);renderTempo();};
var x0=null, principal=el('principal');
// Arrastar a tabela para o lado rola a tabela, não troca de capítulo.
principal.addEventListener('touchstart',function(e){x0=el('tabela').contains(e.target)?null:e.touches[0].clientX;},{passive:true});
principal.addEventListener('touchend',function(e){
 if(x0===null)return;
 var dx=e.changedTouches[0].clientX-x0;x0=null;
 if(Math.abs(dx)>48)irCap(dx<0?1:-1);
},{passive:true});
document.addEventListener('keydown',function(e){
 if(e.key==='ArrowRight')irCap(1);else if(e.key==='ArrowLeft')irCap(-1);
});
window.estadoLeitor=function(){return JSON.stringify({versao:d.versao,capitulo:cap,formato:fmt,cenario:cen,passo:passo});};
el('rodape').textContent=d.aviso;
render();
renderTempo();
})();
</script></body></html>"""
}
