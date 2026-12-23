package br.com.notefael.tradutorpj

import androidx.room.*
import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import org.json.*

const val aviso="Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."
const val promptVersao=8
const val modeloVersao=7
val produtos=listOf("Consórcio","SAC × Price","Capital de giro","Antecipação")
@Entity
data class Ficha(@PrimaryKey val id:String=UUID.randomUUID().toString(),val grupo:String,val produto:String,val cliente:String,val versao:Int,val dados:String,val data:Long=System.currentTimeMillis(),val prompt:Int=promptVersao,val modelo:Int=modeloVersao,val aprovada:Boolean=false) {
 fun verificar(){require(aprovada)}
}
@Entity
data class Preferencia(@PrimaryKey val chave:String,val valor:String)
@Dao interface Catalogo {
 @Query("SELECT * FROM Ficha ORDER BY data DESC") fun todas():List<Ficha>
 @Query("SELECT id FROM Ficha WHERE grupo=:grupo") fun idsDoGrupo(grupo:String):List<String>
 @Insert(onConflict=OnConflictStrategy.REPLACE) fun gravar(item:Ficha)
 @Insert(onConflict=OnConflictStrategy.REPLACE) fun definir(p:Preferencia)
 @Query("SELECT * FROM Preferencia") fun preferencias():List<Preferencia>
 @Query("DELETE FROM Ficha WHERE grupo=:grupo") fun excluir(grupo:String)
}
@Database(entities=[Ficha::class,Preferencia::class,RevisaoGravada::class,Aprovacao::class],version=2,exportSchema=false)
abstract class Banco:RoomDatabase(){ abstract fun catalogo():Catalogo; abstract fun revisoes():CatalogoRevisoes }
class Biblioteca internal constructor(val contexto:Context,val db:Banco,val dao:Catalogo=db.catalogo()){
 constructor(contexto:Context):this(contexto,Room.databaseBuilder(contexto,Banco::class.java,"biblioteca.db").addMigrations(MIGRACAO_1_2).build())
 companion object{
  private var doApp:Biblioteca?=null
  private val gravacao=Mutex()
  /** Um Room por processo, nunca fechado pela tela. Outro Application (só nos testes) troca e fecha o anterior. */
  @Synchronized fun doProcesso(ctx:Context):Biblioteca{
   val app=ctx.applicationContext
   doApp?.let{if(it.contexto===app)return it else it.db.close()}
   return Biblioteca(app).also{doApp=it}
  }
  /** Gravações uma de cada vez, na ordem em que foram pedidas. */
  suspend fun <T> emOrdem(bloco:()->T):T=gravacao.withLock{withContext(Dispatchers.IO){bloco()}}
 }
 val revisoes=RepositorioRoom(db.revisoes())
 /** Carrega a biblioteca uma única vez na abertura e conclui pendências de arquivo local. */
 fun carregarInicial():List<Ficha> = dao.todas().onEach{runCatching{recuperarPendencia(it)}}
 fun excluir(grupo:String){
  var ids=emptyList<String>()
  db.runInTransaction{ids=dao.idsDoGrupo(grupo);dao.excluir(grupo);db.revisoes().excluir(grupo);db.revisoes().excluirAprovacao(grupo)}
  ids.forEach{arquivoPorId(it).delete();File(contexto.filesDir,nomeTemp(it)).delete()}
 }
 fun arquivo(f:Ficha)=arquivoPorId(f.id)
 private fun arquivoPorId(id:String)=File(contexto.filesDir,id+".html")
 fun salvar(f:Ficha){
  f.verificar()
  arquivo(f).writeText(htmlParaLeitor(f))
  dao.gravar(f)
 }
 /** M18: temporário, Room, renomear. Falha no meio não deixa aprovado sem o HTML congelado. */
 fun aprovarCongelado(congelado:Congelamento){
  val f=congelado.ficha
  val temp=File(contexto.filesDir,nomeTemp(f.id))
  val anterior=dao.todas().find{it.id==f.id}
  val resultado=executarAprovacao(f,congelado.html,
   escreverTemp={temp.writeText(it)},
   gravarRoom={dao.gravar(it)},
   promover={
    val destino=arquivo(f)
    if(destino.exists()&&!destino.delete())error("Não foi possível concluir o arquivo")
    if(!temp.renameTo(destino))error("Não foi possível concluir o arquivo")
   },
   apagarTemp={if(temp.exists())temp.delete()},
   reverterRoom={dao.gravar(anterior?:f.copy(aprovada=false))})
  if(resultado is ResultadoAprovacao.Falhou)error("Falha ao salvar (${resultado.etapa})")
 }
 /** Completa um aprovado cujo processo caiu antes do renomear, ou apaga temporário de rascunho. */
 fun recuperarPendencia(f:Ficha){
  val temp=File(contexto.filesDir,nomeTemp(f.id))
  val final=arquivo(f)
  val temTemp=temp.isFile&&temp.length()>0L
  val temFinal=final.isFile&&final.length()>0L
  when(decidirRecuperacao(f.aprovada,temFinal,temTemp)){
   Recuperacao.PROMOVER_TEMP->{if(final.exists())check(final.delete());check(temp.renameTo(final)){"Não foi possível recuperar o arquivo"}}
   Recuperacao.APAGAR_TEMP->temp.delete()
   Recuperacao.USAR_FINAL->if(temp.exists())temp.delete()
   Recuperacao.AUSENTE,Recuperacao.RASCUNHO->Unit
  }
 }
 fun exportar():String = exportarComResumo().texto
 /** Fora do arquivo: ficha com dados ilegíveis. As demais saem normalmente. */
 fun exportarComResumo():ExportacaoBiblioteca{
  val local=acervoLocal()
  val (ilegiveis,limpas)=local.fichas.filter{it.aprovada}.partition(::fichaIlegivel)
  return ExportacaoBiblioteca(acervoParaJson(limpas),ilegiveis.size)
 }
 /** Caminho atual da tela: rascunhos para revisão, sem sobrescrever nada. Conflito entra como cópia separada. */
 fun importar(s:String):List<Ficha>{
  val analise=analisarAcervo(s)
  require(analise.rejeitados.isEmpty()){"Arquivo com registros recusados"}
  val grupos=mutableMapOf<String,String>()
  val copias=analise.conflitos.map{c->c.importada.copy(id=UUID.randomUUID().toString(),grupo=grupos.getOrPut(c.importada.grupo){UUID.randomUUID().toString()})}
  return (analise.novos+copias).also{require(it.isNotEmpty()){"Nada novo para importar"}}
 }
}
data class ExportacaoBiblioteca(val texto:String,val ilegiveis:Int){
 val aviso get()=listOfNotNull("Biblioteca exportada.",
  "$ilegiveis com dados ilegíveis ficaram de fora.".takeIf{ilegiveis>0}).joinToString(" ")
}
fun resultadoEsperado(produto:String,valor:Double,prazo:Int,taxa:Double,reserva:Double):Double?{
 val i=taxa/100
 return when(produto){
  "Consórcio"->valor*(1+i+reserva/100)/prazo
  "SAC × Price","Capital de giro"->if(i==0.0)valor/prazo else valor*i/(1-Math.pow(1+i,-prazo.toDouble()))
  "Antecipação"->valor*(1-i*prazo)
  else->null
 }
}
fun validar(o:JSONObject){
 require(o.optDouble("reserva",0.0) in 0.0..20.0 && o.optDouble("lance",0.0) in 0.0..100.0)
 o.optJSONArray("cenarios")?.let{lista->
  require(lista.length() in 2..10 && o.optInt("selecionado",0) in 0 until lista.length())
  for(i in 0 until lista.length()){
   val item=lista.getJSONObject(i)
   for(k in listOf("nome","formula","calculo"))require(item.getString(k).isNotBlank())
   require(item.getDouble("valor") in 1.0..1e10 && item.getInt("prazo") in 1..1200 && item.getDouble("taxa") in 0.0..1000.0)
  }
 }
 for(k in listOf("explicacao","risco","fonte","formula","calculo")) require(o.getString(k).isNotBlank())
 require(o.getDouble("valor") in 1.0..1e10 && o.getInt("prazo") in 1..1200 && o.getDouble("taxa") in 0.0..1000.0)
}
/** Registro financeiro a partir da raiz já lida, sem alterar o objeto recebido. */
internal fun registroPlanoDe(raiz:JSONObject):JSONObject{
 if(raiz.optString("formato")==PacoteHibrido.VERSAO&&raiz.has("visual"))
  return raiz.getJSONObject("visual").getJSONObject("dadosIniciais")
 if(raiz.optString("formato")=="0.1.0"&&raiz.has("dados"))return raiz.getJSONObject("dados")
 return raiz
}
/** Registro financeiro guardado, sem envelope (1.0.0 ou 0.1.0) e sem o visual. */
internal fun registroPlano(dados:String):JSONObject{
 val raiz=JSONObject(dados)
 val plano=registroPlanoDe(raiz)
 if(plano===raiz)raiz.remove("visual")
 return plano
}
fun Ficha.dadosDoLeitor():String=registroPlano(dados).put("cliente",cliente).put("produto",produto).toString()
fun html(f:Ficha,escuro:Boolean?=null):String {
 val dados=f.dadosDoLeitor().replace("<","\\u003c")
 return """<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
 <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
 <style>label{display:block}body{overflow-wrap:anywhere;font:1rem/1.5 system-ui;margin:20px;color:#0f1f38}h2,strong{color:#0d3b7a}strong{display:block;font-size:1.875rem}
 section{padding:18px;background:#eaf0fa;border-radius:20px}input{width:100%;min-height:48px;accent-color:#1954a6}:root{--c1:#1954a6;--c2:#b45309;--c3:#0369a1}
 summary{padding:14px 0;font-weight:bold}button,select,summary{min-height:48px}@media (prefers-reduced-motion:reduce){*{transition:none!important;animation:none!important}}footer{margin:20px 0;font-size:.875rem}i{display:block;background:#1954a6;height:15px;border-radius:10px;transition:width .2s}
 @media ${when(escuro){true->"all";false->"not all";null->"(prefers-color-scheme:dark)"}}{body{color:#e8eef8;background:#0b1424}section{background:#1a2a44}strong,h2{color:#90bcff}i{background:#60a5fa}input{accent-color:#60a5fa}:root{--c1:#60a5fa;--c2:#fbbf24;--c3:#38bdf8}}</style>
 <h2 id="titulo"></h2><p id="texto"></p><section><div id="rotulo"></div><strong id="resultado"></strong><i id="barra"></i><p id="extra"></p></section>
 <p id="cenario"></p><div id="grafico"></div><div id="campos"></div><p id="risco"></p><details open><summary>Como calculei</summary><div id="memoria"></div><p id="fonte"></p></details><footer>$aviso</footer>
 <script>
 const d=$dados, el=id=>document.getElementById(id), money=n=>n.toLocaleString('pt-BR',{style:'currency',currency:'BRL'});
 el('titulo').textContent=d.produto+' · '+d.cliente; el('texto').textContent=d.explicacao;
 el('risco').textContent='Risco: '+d.risco;el('fonte').textContent='Fontes: '+d.fonte+' '+(d.indices||'');
 const c=d.produto==='Consórcio',s=d.produto==='SAC × Price',a=d.produto==='Antecipação',g=d.produto==='Capital de giro';
 const base={valor:+d.valor||0,prazo:+d.prazo||0,taxa:+d.taxa||0,reserva:+d.reserva||0,lance:+d.lance||0,selecionado:+d.selecionado||0};
 function campo(k,label,max,step,min=0){
 let l=document.createElement('label'),t=document.createElement('span'),x=document.createElement('input');
 x.type='range';x.min=min;x.max=max;x.step=step;x.value=d[k]||0;x.setAttribute('data-k',k);l.append(t,x);el('campos').append(l);
 x.oninput=(evento)=>{if(evento){if(k==='valor')d.limiteValor=+x.max;d[k]=+x.value;}x.setAttribute('aria-valuetext',k==='valor'?money(d[k]):d[k]+' '+label);t.textContent=label+': '+(k==='valor'?money(d[k]):d[k]);atualizar(!!evento)};x.oninput()}
 function atualizar(usuario){
 let v=+d.valor,n=+d.prazo,j=+d.taxa/100,r=+d.reserva||0,p=j?v*j/(1-Math.pow(1+j,-n)):v/n,b=v/n+v*j;
 let z=c?v*(1+j+r/100)/n:a?v*(1-j*n):p;
 let lanceValor=v*(+d.lance||0)/100;
 if(usuario&&(c||s||a||g)&&d.resultado!=null)d.resultado=Math.round(z*100)/100;
 if(s){
 const fim=v/n*(1+j),x=el('grafico'),h=k=>126-110*k/b;
 x.innerHTML='<svg role="img" width="100%" viewBox="0 0 320 140"><path d="M8 '+h(b)+' L312 '+h(fim)+'" stroke="#3986dd" stroke-width="5"/><path d="M8 '+h(p)+' H312" stroke="#d97706" stroke-dasharray="8 4" stroke-width="4"/></svg>';
 x.firstChild.setAttribute('aria-label','SAC cai de '+money(b)+' para '+money(fim)+'. Price constante '+money(p));
 x.append('SAC decrescente · Price constante')
 }else if(c)el('grafico').textContent='Composição: crédito '+money(v)+', administração '+money(v*j)+', fundo de reserva '+money(v*r/100);
 else el('grafico').textContent=(Array.isArray(d.cenarios)&&d.cenarios[(+d.selecionado)||0]?d.cenarios[(+d.selecionado)||0].nome+' · ':'')+money(v);
 el('rotulo').textContent=a?'Valor líquido':s?'Parcela Price':c||g?'Parcela estimada':'Valor de referência';
 el('resultado').textContent=money(c||g||a||s?z:v);
 el('barra').hidden=!c;
 if(c){
 const parte=100/(1+j+r/100),adm=parte*j;
 el('barra').style.background='linear-gradient(to right,var(--c1) 0 '+parte+'%,var(--c2) '+parte+'% '+(parte+adm)+'%,var(--c3) '+(parte+adm)+'% 100%)';
 el('barra').setAttribute('role','img');el('barra').setAttribute('aria-label',el('grafico').textContent)
 }else el('barra').style.display='none';
 el('extra').textContent=c?'Lance: '+money(lanceValor)+' · Crédito: '+(100/(1+j+r/100)).toFixed(1)+'%':s?'SAC · 1ª '+money(b)+' · última '+money(v/n*(1+j)):a?'Desconto: '+money(v-z):g?'Total: '+money(z*n):d.calculo;
 el('memoria').textContent=(c?'Crédito × (1 + administração + reserva) ÷ prazo':a?'Valor × (1 − taxa mensal × meses)':s||g?'Price = valor × i ÷ (1 − (1+i)⁻ⁿ)'+(s?' · SAC inicial = valor ÷ prazo + valor × i':''):d.formula+' '+d.calculo)+' · '+money(v)+' · '+n+' meses · '+d.taxa+'%'+(c?' · reserva '+r+'% · Lance: '+money(lanceValor):'')+' · '+el('resultado').textContent;
 let igual=(+d.valor==+base.valor)&&(+d.prazo==+base.prazo)&&(+d.taxa==+base.taxa)&&((+d.reserva||0)==(+base.reserva||0))&&((+d.lance||0)==(+base.lance||0))&&((+d.selecionado||0)==(+base.selecionado||0));
 let nome=Array.isArray(d.cenarios)&&d.cenarios[(+d.selecionado)||0]?d.cenarios[(+d.selecionado)||0].nome:(igual?'valores aprovados':'exploração');
 el('cenario').textContent='Cenário: '+nome;
 }
 if(!c&&!s&&!a&&!g&&Array.isArray(d.cenarios)){
 const seletor=document.createElement('select');seletor.setAttribute('aria-label','Cenário');
 seletor.style.cssText='width:100%;min-height:48px;font-size:1rem';
 d.cenarios.forEach((o,i)=>seletor.add(new Option(o.nome,i)));
 seletor.value=d.selecionado||0;
 seletor.onchange=()=>{d.selecionado=+seletor.value;const o=d.cenarios[d.selecionado];
 for(const k of ['valor','prazo','taxa','calculo','formula'])d[k]=o[k];atualizar()};
 el('campos').append(seletor)
 }
 atualizar();if(c||s||a||g){campo('valor','Valor',(d.limiteValor || d.valor*3),0.01,1);campo('prazo','Meses',Math.max(360,d.prazo),1,1);campo('taxa',c?'Administração total (%)':'Taxa mensal (%)',Math.max(c?40:10,d.taxa),0.01);if(c){campo('reserva','Reserva (%)',20,0.1);campo('lance','Lance (%)',100,1)}}
 </script></html>"""
}

/** Visual do pacote, quando o registro guardado é o envelope ou o registro financeiro com `visual` ao lado. */
fun visualEmbutido(dados: String): JSONObject? = runCatching {
    val visual = when (val leitura = PacoteHibrido.ler(dados)) {
        is PacoteHibrido.Leitura.Novo -> leitura.pacote.getJSONObject("visual")
        is PacoteHibrido.Leitura.Legado -> JSONObject(dados).optJSONObject("visual")
    }
    if (visual == null || visual.optString("html").isBlank() || !visual.has("css") || !visual.has("js")) null else visual
}.getOrNull()

/** Devolve o snapshot do leitor sem perder o HTML/CSS/JS do pacote, que o `d` observado não carrega. */
fun comVisualPreservado(origem: String, snapshot: String): String {
    val visual = runCatching { JSONObject(origem).optJSONObject("visual") }.getOrNull() ?: return snapshot
    return JSONObject(snapshot).put("visual", JSONObject(visual.toString())).toString()
}

/** Pacote híbrido abre o próprio HTML/CSS/JS. Registro antigo continua no leitor de `html`. */
fun htmlParaLeitor(f: Ficha, escuro: Boolean? = null): String {
    val visual = visualEmbutido(f.dados) ?: return html(f, escuro)
    return documentoPacote(visual, f.dadosDoLeitor(), escuro)
}

private fun textoHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private fun quebrarTag(texto: String, tag: String) = texto.replace("</$tag", "<\\/$tag", ignoreCase = true)

private fun aplicarRecursos(texto: String, recursos: JSONObject): String {
    val ids = recursos.keys().asSequence().toList().sortedByDescending { it.length }
    var saida = texto
    for (id in ids) saida = saida.replace("resource://$id", recursos.optString(id))
    return saida
}

private fun memoriaDoRegistro(registro: String): String {
    val o = runCatching { JSONObject(registro) }.getOrNull() ?: return ""
    fun t(k: String) = if (o.has(k)) textoHtml(o.optString(k)) else ""
    return """<section><p id="titulo">${t("produto")} · ${t("cliente")}</p><p id="texto">${t("explicacao")}</p><p id="rotulo"></p><strong id="resultado"></strong><p id="extra"></p><div id="grafico"></div><div id="campos"></div><p id="risco">${t("risco")}</p><details open><summary>Como calculei</summary><div id="memoria">${t("formula")} ${t("calculo")}</div><p id="fonte">${t("fonte")} ${t("indices")}</p></details></section>"""
}

/** Documento autocontido. O JS do pacote roda só na WebView isolada; `d` segue o registro financeiro para o snapshot. */
fun documentoPacote(visual: JSONObject, registro: String, escuro: Boolean? = null): String {
    val recursos = visual.optJSONObject("recursos") ?: JSONObject()
    val corpo = aplicarRecursos(visual.optString("html"), recursos)
    val css = quebrarTag(aplicarRecursos(visual.optString("css"), recursos), "style")
    val js = quebrarTag(visual.optString("js"), "script")
    val dados = registro.replace("<", "\\u003c")
    val midiaEscura = when (escuro) {
        true -> "all"
        false -> "not all"
        null -> "(prefers-color-scheme:dark)"
    }
    return """<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; script-src 'unsafe-inline'; base-uri 'none'; object-src 'none'; form-action 'none'; frame-ancestors 'none'"><style>body{overflow-wrap:anywhere;font:1rem/1.5 system-ui;margin:20px;color:#0f1f38;background:#ffffff}@media $midiaEscura{body{color:#e8eef8;background:#0b1424}}
$css
input[type=range],button,select,summary{min-height:48px}input[type=number],input[type=checkbox],input[type=radio]{min-height:48px}input[type=checkbox],input[type=radio]{min-width:48px}@media (prefers-reduced-motion:reduce){*{transition:none!important;animation:none!important}}</style></head><body>$corpo${memoriaDoRegistro(registro)}<footer>$aviso</footer><script>var d=$dados;function el(id){return document.getElementById(id)||{textContent:''};}
$js
</script></body></html>"""
}
