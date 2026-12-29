package br.com.notefael.tradutorpj

import android.content.Context
import androidx.room.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import org.json.*

@Suppress("ktlint:standard:property-naming")
const val aviso = "Simulação educativa com valores hipotéticos. Não é proposta nem oferta oficial; condições sujeitas a análise."

@Suppress("ktlint:standard:property-naming")
const val promptVersao = 10

@Suppress("ktlint:standard:property-naming")
const val modeloVersao = 9
val produtos = listOf("Consórcio", "SAC × Price", "Capital de giro", "Antecipação")

@Entity(indices = [Index(value = ["grupo"]), Index(value = ["excluidaEm"])])
data class Ficha(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val grupo: String,
    val produto: String,
    val cliente: String,
    val versao: Int,
    val dados: String,
    val data: Long = System.currentTimeMillis(),
    val prompt: Int = promptVersao,
    val modelo: Int = modeloVersao,
    val aprovada: Boolean = false,
    val excluidaEm: Long? = null
) {
    fun verificar() {
        require(aprovada)
    }
}

@Entity
data class Preferencia(@PrimaryKey val chave: String, val valor: String)

data class IdEGrupo(val id: String, val grupo: String)

@Dao interface Catalogo {
    @Query("SELECT * FROM Ficha WHERE excluidaEm IS NULL ORDER BY data DESC")
    fun todas(): List<Ficha>

    @Query("SELECT * FROM Ficha WHERE excluidaEm IS NOT NULL ORDER BY excluidaEm DESC, versao DESC")
    fun lixeira(): List<Ficha>

    @Query("SELECT * FROM Ficha WHERE id = :id LIMIT 1")
    fun porId(id: String): Ficha?

    @Query("SELECT MAX(versao) FROM Ficha WHERE grupo = :grupo")
    fun maiorVersaoDoGrupo(grupo: String): Int?

    @Query("SELECT id FROM Ficha WHERE grupo=:grupo")
    fun idsDoGrupo(grupo: String): List<String>

    @Query("UPDATE Ficha SET excluidaEm = :excluidaEm WHERE grupo = :grupo AND excluidaEm IS NULL")
    fun moverParaLixeira(grupo: String, excluidaEm: Long): Int

    @Query("UPDATE Ficha SET excluidaEm = NULL WHERE grupo = :grupo AND excluidaEm IS NOT NULL")
    fun restaurarDaLixeira(grupo: String): Int

    @Query("SELECT id, grupo FROM Ficha WHERE excluidaEm IS NOT NULL AND excluidaEm <= :limite")
    fun itensExpiradosNaLixeira(limite: Long): List<IdEGrupo>

    @Query("SELECT id, grupo FROM Ficha WHERE excluidaEm IS NOT NULL")
    fun itensNaLixeira(): List<IdEGrupo>

    @Query("SELECT DISTINCT grupo FROM Ficha WHERE grupo IN (:grupos)")
    fun gruposExistentes(grupos: List<String>): List<String>

    @Query("SELECT DISTINCT grupo FROM Ficha WHERE excluidaEm IS NOT NULL AND excluidaEm <= :limite")
    fun gruposExpiradosNaLixeira(limite: Long): List<String>

    @Query("SELECT DISTINCT grupo FROM Ficha WHERE excluidaEm IS NOT NULL")
    fun gruposNaLixeira(): List<String>

    @Query("SELECT id FROM Ficha WHERE grupo = :grupo AND excluidaEm IS NOT NULL")
    fun idsNaLixeiraDoGrupo(grupo: String): List<String>

    @Query("SELECT id FROM Ficha WHERE excluidaEm IS NOT NULL AND excluidaEm <= :limite")
    fun idsExpiradosNaLixeira(limite: Long): List<String>

    @Query("SELECT id FROM Ficha WHERE excluidaEm IS NOT NULL")
    fun idsNaLixeira(): List<String>

    @Query("DELETE FROM Ficha WHERE grupo = :grupo AND excluidaEm IS NOT NULL")
    fun excluirDaLixeira(grupo: String): Int

    @Query("DELETE FROM Ficha WHERE excluidaEm IS NOT NULL AND excluidaEm <= :limite")
    fun excluirExpiradosDaLixeira(limite: Long): Int

    @Query("DELETE FROM Ficha WHERE excluidaEm IS NOT NULL")
    fun excluirTodaLixeira(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun gravar(item: Ficha)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun definir(p: Preferencia)

    @Query("SELECT * FROM Preferencia")
    fun preferencias(): List<Preferencia>

    @Query("DELETE FROM Ficha WHERE grupo=:grupo")
    fun excluir(grupo: String)
}

@Database(entities = [Ficha::class, Preferencia::class, RevisaoGravada::class, Aprovacao::class], version = 4, exportSchema = false)
abstract class Banco : RoomDatabase() {
    abstract fun catalogo(): Catalogo
    abstract fun revisoes(): CatalogoRevisoes
}
class Biblioteca internal constructor(val contexto: Context, val db: Banco, val dao: Catalogo = db.catalogo()) {
    constructor(contexto: Context) : this(contexto, Room.databaseBuilder(contexto, Banco::class.java, "biblioteca.db").addMigrations(MIGRACAO_1_2, MIGRACAO_2_3, MIGRACAO_3_4).build())
    companion object {
        internal const val TAMANHO_LOTE_SQLITE = 500
        private var doApp: Biblioteca? = null
        private val gravacao = Mutex()

        /** Um Room por processo, nunca fechado pela tela. Outro Application (só nos testes) troca e fecha o anterior. */
        @Synchronized fun doProcesso(ctx: Context): Biblioteca {
            val app = ctx.applicationContext
            doApp?.let { if (it.contexto === app)return it else it.db.close() }
            return Biblioteca(app).also { doApp = it }
        }

        /** Gravações uma de cada vez, na ordem em que foram pedidas. */
        suspend fun <T> emOrdem(bloco: () -> T): T = gravacao.withLock { withContext(Dispatchers.IO) { bloco() } }
    }
    val revisoes = RepositorioRoom(db.revisoes())

    private fun excluirRevisoesDeGruposOrfaos(grupos: List<String>) {
        if (grupos.isEmpty()) return
        val existentes = HashSet<String>()
        grupos.chunked(TAMANHO_LOTE_SQLITE).forEach { lote ->
            existentes.addAll(dao.gruposExistentes(lote))
        }
        val orfaos = grupos.filterNot { it in existentes }
        if (orfaos.isEmpty()) return
        val catalogoRevisoes = db.revisoes()
        orfaos.chunked(TAMANHO_LOTE_SQLITE).forEach { lote ->
            catalogoRevisoes.excluirEmLote(lote)
            catalogoRevisoes.excluirAprovacoesEmLote(lote)
        }
    }

    /** Remove definitivamente apenas versões na lixeira há 30 dias ou mais, preservando versões ativas ou não vencidas. */
    fun expurgarLixeiraExpirada(agora: Long = System.currentTimeMillis()): Int {
        val limite = agora - RETENCAO_LIXEIRA_MS
        var grupos = emptyList<String>()
        var ids = emptyList<String>()
        db.runInTransaction {
            val itens = dao.itensExpiradosNaLixeira(limite)
            if (itens.isEmpty()) return@runInTransaction
            ids = itens.map { it.id }
            grupos = itens.mapTo(LinkedHashSet()) { it.grupo }.toList()
            dao.excluirExpiradosDaLixeira(limite)
            excluirRevisoesDeGruposOrfaos(grupos)
        }
        ids.forEach {
            arquivoPorId(it).delete()
            File(contexto.filesDir, nomeTemp(it)).delete()
        }
        return grupos.size
    }

    /** Remove definitivamente apenas as versões na lixeira de [grupo], preservando versões ativas. */
    fun excluirDaLixeira(grupo: String): Boolean {
        var ids = emptyList<String>()
        db.runInTransaction {
            ids = dao.idsNaLixeiraDoGrupo(grupo)
            if (ids.isEmpty()) return@runInTransaction
            dao.excluirDaLixeira(grupo)
            if (dao.idsDoGrupo(grupo).isEmpty()) {
                db.revisoes().excluir(grupo)
                db.revisoes().excluirAprovacao(grupo)
            }
        }
        ids.forEach {
            arquivoPorId(it).delete()
            File(contexto.filesDir, nomeTemp(it)).delete()
        }
        return ids.isNotEmpty()
    }

    /** Remove definitivamente todas as versões na lixeira, preservando versões ativas de grupos mistos. */
    fun esvaziarLixeira(): Int {
        var grupos = emptyList<String>()
        var ids = emptyList<String>()
        db.runInTransaction {
            val itens = dao.itensNaLixeira()
            if (itens.isEmpty()) return@runInTransaction
            ids = itens.map { it.id }
            grupos = itens.mapTo(LinkedHashSet()) { it.grupo }.toList()
            dao.excluirTodaLixeira()
            excluirRevisoesDeGruposOrfaos(grupos)
        }
        ids.forEach {
            arquivoPorId(it).delete()
            File(contexto.filesDir, nomeTemp(it)).delete()
        }
        return grupos.size
    }

    /** Carrega a biblioteca uma única vez na abertura, expurga lixeira vencida e conclui pendências de arquivo local. */
    fun carregarInicial(agora: Long = System.currentTimeMillis()): List<Ficha> {
        expurgarLixeiraExpirada(agora)
        return dao.todas().onEach { runCatching { recuperarPendencia(it) } }
    }
    fun excluir(grupo: String) {
        var ids = emptyList<String>()
        db.runInTransaction {
            ids = dao.idsDoGrupo(grupo)
            dao.excluir(grupo)
            db.revisoes().excluir(grupo)
            db.revisoes().excluirAprovacao(grupo)
        }
        ids.forEach {
            arquivoPorId(it).delete()
            File(contexto.filesDir, nomeTemp(it)).delete()
        }
    }
    fun arquivo(f: Ficha) = arquivoPorId(f.id)
    private fun arquivoPorId(id: String) = File(contexto.filesDir, id + ".html")
    fun salvar(f: Ficha) {
        f.verificar()
        arquivo(f).writeText(htmlParaLeitor(f))
        dao.gravar(f)
    }

    /** M18/M56: temporário, Room (ficha e revisão aprovada na mesma transação), renomear. Falha no meio não deixa aprovado sem o HTML congelado. */
    fun aprovarCongelado(congelado: Congelamento) {
        val f = congelado.ficha
        val temp = File(contexto.filesDir, nomeTemp(f.id))
        val anterior = dao.porId(f.id)
        val aprovacaoAnterior = revisoes.aprovada(f.grupo)
        val resultado = executarAprovacao(
            f,
            congelado.html,
            escreverTemp = { temp.writeText(it) },
            gravarRoom = {
                db.runInTransaction {
                    dao.gravar(it)
                    if (it.aprovada) {
                        // Sem runCatching: falha no histórico desfaz também a ficha.
                        Historico(revisoes, it.grupo).aprovar(registrarRevisao(revisoes, it.grupo, it.id, it.dados).id)
                    }
                }
            },
            promover = {
                val destino = arquivo(f)
                if (destino.exists() && !destino.delete())error("Não foi possível concluir o arquivo")
                if (!temp.renameTo(destino))error("Não foi possível concluir o arquivo")
            },
            apagarTemp = { if (temp.exists())temp.delete() },
            reverterRoom = {
                db.runInTransaction {
                    dao.gravar(anterior ?: f.copy(aprovada = false))
                    if (aprovacaoAnterior != null) {
                        revisoes.marcarAprovada(f.grupo, aprovacaoAnterior)
                    } else {
                        db.revisoes().excluirAprovacao(f.grupo)
                    }
                }
            }
        )
        if (resultado is ResultadoAprovacao.Falhou)error("Falha ao salvar (${resultado.etapa})")
    }

    /** Completa um aprovado cujo processo caiu antes do renomear, ou apaga temporário de rascunho. */
    fun recuperarPendencia(f: Ficha) {
        if (ehModeloInicial(f))return
        val temp = File(contexto.filesDir, nomeTemp(f.id))
        val final = arquivo(f)
        val temTemp = temp.isFile && temp.length() > 0L
        val temFinal = final.isFile && final.length() > 0L
        when (decidirRecuperacao(f.aprovada, temFinal, temTemp)) {
            Recuperacao.PROMOVER_TEMP -> {
                if (final.exists())check(final.delete())
                check(temp.renameTo(final)) { "Não foi possível recuperar o arquivo" }
            }
            Recuperacao.APAGAR_TEMP -> temp.delete()
            Recuperacao.USAR_FINAL -> if (temp.exists())temp.delete()
            Recuperacao.AUSENTE, Recuperacao.RASCUNHO -> Unit
        }
    }
    fun exportar(): String = exportarComResumo().texto

    /** Fora do arquivo: ficha com dados ilegíveis. As demais saem normalmente. */
    fun exportarComResumo(): ExportacaoBiblioteca {
        val local = acervoLocal()
        val (ilegiveis, limpas) = local.fichas.filter { it.aprovada }.partition(::fichaIlegivel)
        return ExportacaoBiblioteca(acervoParaJson(limpas), ilegiveis.size)
    }

    /** Caminho atual da tela: rascunhos para revisão, sem sobrescrever nada. Conflito entra como cópia separada. */
    fun importar(s: String): List<Ficha> {
        val analise = analisarAcervo(s)
        require(analise.rejeitados.isEmpty()) { "Arquivo com registros recusados" }
        val grupos = mutableMapOf<String, String>()
        val copias = analise.conflitos.map { c -> c.importada.copy(id = UUID.randomUUID().toString(), grupo = grupos.getOrPut(c.importada.grupo) { UUID.randomUUID().toString() }) }
        return (analise.novos + copias).also { require(it.isNotEmpty()) { "Nada novo para importar" } }
    }
}
data class ExportacaoBiblioteca(val texto: String, val ilegiveis: Int) {
    val aviso get() = listOfNotNull(
        "Biblioteca exportada.",
        "$ilegiveis com dados ilegíveis ficaram de fora.".takeIf { ilegiveis > 0 }
    ).joinToString(" ")
}
fun resultadoEsperado(produto: String, valor: Double, prazo: Int, taxa: Double, reserva: Double): Double? {
    val i = taxa / 100
    return when (produto) {
        "Consórcio" -> valor * (1 + i + reserva / 100) / prazo
        "SAC × Price", "Capital de giro" -> if (i == 0.0)valor / prazo else valor * i / (1 - Math.pow(1 + i, -prazo.toDouble()))
        "Antecipação" -> valor * (1 - i * prazo)
        else -> null
    }
}
fun validar(o: JSONObject) {
    require(o.optDouble("reserva", 0.0) in 0.0..20.0 && o.optDouble("lance", 0.0) in 0.0..100.0)
    o.optJSONArray("cenarios")?.let { lista ->
        require(lista.length() in 2..10 && o.optInt("selecionado", 0) in 0 until lista.length())
        for (i in 0 until lista.length()) {
            val item = lista.getJSONObject(i)
            for (k in listOf("nome", "formula", "calculo"))require(item.getString(k).isNotBlank())
            require(item.getDouble("valor") in 1.0..1e10 && item.getInt("prazo") in 1..1200 && item.getDouble("taxa") in 0.0..1000.0)
        }
    }
    for (k in listOf("explicacao", "risco", "fonte", "formula", "calculo")) require(o.getString(k).isNotBlank())
    require(o.getDouble("valor") in 1.0..1e10 && o.getInt("prazo") in 1..1200 && o.getDouble("taxa") in 0.0..1000.0)
}

/** Registro financeiro a partir da raiz já lida, sem alterar o objeto recebido. */
internal fun registroPlanoDe(raiz: JSONObject): JSONObject {
    if (raiz.optString("formato") == PacoteHibrido.VERSAO && raiz.has("visual")) {
        return raiz.getJSONObject("visual").getJSONObject("dadosIniciais")
    }
    if (raiz.optString("formato") == "0.1.0" && raiz.has("dados"))return raiz.getJSONObject("dados")
    return raiz
}

/** Registro financeiro guardado, sem envelope (1.0.0 ou 0.1.0) e sem o visual. */
internal fun registroPlano(dados: String): JSONObject {
    val raiz = JSONObject(dados)
    val plano = registroPlanoDe(raiz)
    if (plano === raiz)raiz.remove("visual")
    return plano
}
fun Ficha.dadosDoLeitor(): String = registroPlano(dados).put("cliente", cliente).put("produto", produto).toString()
fun html(f: Ficha, escuro: Boolean? = null): String {
    val dados = f.dadosDoLeitor().replace("<", "\\u003c")
    return """<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
 <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
 <style>*{box-sizing:border-box}label{display:block;margin-bottom:12px}body{overflow-wrap:anywhere;font:1rem/1.5 system-ui;margin:20px;color:#0f1f38}h2,strong{color:#0d3b7a}strong{display:block;font-size:1.875rem}
 section{padding:18px;background:#eaf0fa;border-radius:20px}input{width:100%;min-height:48px;accent-color:#1954a6}:root{--c1:#1954a6;--c2:#b45309;--c3:#0369a1}
 summary{padding:14px 0;font-weight:bold}button,select,summary{min-height:48px}@media (prefers-reduced-motion:reduce){*{transition:none!important;animation:none!important}}footer{margin:20px 0;font-size:.875rem}i{display:block;background:#1954a6;height:15px;border-radius:10px;transition:width .2s}
 .ctrl-linha{display:grid;grid-template-columns:minmax(0,1fr) minmax(5.5rem,7.5rem);gap:10px;align-items:center}input[type=number],select{padding:8px 10px;font-size:1rem;border-radius:10px;border:1px solid #64748b;background:#ffffff;color:#0f1f38;width:100%}.campo-lim{display:block;font-size:.8125rem;color:#334155}
 .barra-topo{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:8px;margin:12px 0}.cmp-btn{padding:8px 14px;border-radius:12px;border:1px solid #1954a6;background:#ffffff;color:#0d3b7a;font-size:.9375rem;font-weight:600;cursor:pointer}.cmp-btn[aria-pressed=true]{background:#eaf0fa}
 .cmp{margin:14px 0;padding:14px;border-radius:18px;background:#f4f7fc;border:1px solid #cbd5e1}.cmp[hidden]{display:none}.cmp-tit{margin:0 0 10px;font-size:1rem;font-weight:700;color:#0d3b7a}.cmp-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}.cmp-col{padding:11px;border-radius:14px;background:#ffffff;border:1px solid #b8c8e0}.cmp-sim{background:#fff8eb;border:2px solid #b45309}.cmp-tag{font-size:.75rem;font-weight:700;text-transform:uppercase;letter-spacing:.03em;color:#0d3b7a;margin-bottom:4px}.cmp-sim .cmp-tag{color:#92400e}.cmp-val{font-size:clamp(.875rem,3.6vw,1.2rem);font-weight:700;font-variant-numeric:tabular-nums;overflow-wrap:anywhere;color:#0d3b7a;line-height:1.25}.cmp-sim .cmp-val{color:#92400e}.cmp-sub{font-size:.875rem;margin-top:4px}.cmp-deltas{margin-top:12px;padding-top:10px;border-top:1px solid #cbd5e1;display:flex;flex-direction:column;gap:6px}.cmp-linha{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:baseline;gap:6px;font-size:.875rem}.cmp-delta{display:inline-block;padding:2px 8px;border-radius:999px;font-weight:600;font-size:.8125rem;font-variant-numeric:tabular-nums;background:#fef3c7;color:#78350f}.cmp-zero{background:#e2e8f0;color:#334155}#campos{margin-top:14px}.sel-grupo{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin:10px 0}.sel-grupo label{display:flex;flex-direction:column;justify-content:space-between;gap:4px;margin-bottom:0}
 @media (max-width:340px){.cmp-grid,.ctrl-linha,.sel-grupo{grid-template-columns:1fr}}
 @media ${when (escuro){
        true -> "all"
        false -> "not all"
        null -> "(prefers-color-scheme:dark)"
    }}{body{color:#e8eef8;background:#0b1424}section{background:#1a2a44}strong,h2{color:#90bcff}i{background:#60a5fa}input{accent-color:#60a5fa}:root{--c1:#60a5fa;--c2:#fbbf24;--c3:#38bdf8}input[type=number],select{background:#122036;color:#e8eef8;border-color:#64748b}.campo-lim{color:#cbd5e1}.cmp-btn{background:#122036;color:#90bcff;border-color:#60a5fa}.cmp-btn[aria-pressed=true]{background:#1a2a44}.cmp{background:#111d33;border-color:#35507a}.cmp-tit,.cmp-tag,.cmp-val{color:#90bcff}.cmp-col{background:#122036;border-color:#35507a}.cmp-sim{background:#2b1f0e;border-color:#fbbf24}.cmp-sim .cmp-tag,.cmp-sim .cmp-val{color:#fcd34d}.cmp-deltas{border-top-color:#35507a}.cmp-delta{background:#452a08;color:#fde68a}.cmp-zero{background:#1e293b;color:#cbd5e1}}</style>
 <h2 id="titulo"></h2><p id="texto"></p><section><div id="rotulo"></div><strong id="resultado"></strong><i id="barra"></i><p id="extra"></p></section>
 <div class="barra-topo"><p id="cenario" style="margin:0"></p><button type="button" id="btnComparar" class="cmp-btn" aria-pressed="false" aria-controls="comparacao" hidden>Comparar lado a lado</button></div>
 <div id="comparacao" class="cmp" role="region" aria-label="Comparação lado a lado" aria-live="polite" hidden></div>
 <div id="grafico"></div><div id="campos"></div><p id="risco"></p><details open><summary>Como calculei</summary><div id="memoria"></div><p id="fonte"></p></details><footer>$aviso</footer>
 <script>
 const d=$dados, el=id=>document.getElementById(id), money=n=>n.toLocaleString('pt-BR',{style:'currency',currency:'BRL'});
 const fmtNum=(n,dec=2)=>Number(n).toLocaleString('pt-BR',{minimumFractionDigits:0,maximumFractionDigits:dec});
 el('titulo').textContent=d.produto+' · '+d.cliente; el('texto').textContent=d.explicacao;
 el('risco').textContent='Risco: '+d.risco;el('fonte').textContent='Fontes: '+d.fonte+' '+(d.indices||'');
 const c=d.produto==='Consórcio',s=d.produto==='SAC × Price',a=d.produto==='Antecipação',g=d.produto==='Capital de giro';
 const base=Object.freeze({valor:+d.valor||0,prazo:+d.prazo||0,taxa:+d.taxa||0,reserva:+d.reserva||0,lance:+d.lance||0,selecionado:+d.selecionado||0,calculo:d.calculo||'',formula:d.formula||''});
 function calc(o){
 const v=+o.valor||0,n=Math.max(1,+o.prazo||1),j=(+o.taxa||0)/100,r=+o.reserva||0,lc=+o.lance||0;
 const p=j?v*j/(1-Math.pow(1+j,-n)):v/n,b=v/n+v*j,fim=v/n*(1+j),z=c?v*(1+j+r/100)/n:a?v*(1-j*n):p,lanceValor=v*lc/100;
 const total=c?v*(1+j+r/100):s?p*n:g?z*n:a?(v-z):v;
 const totalRotulo=c?'Total pago':a?'Desconto':s?'Total Price':g?'Total':'Valor de referência';
 return {v,n,j,r,lc,p,b,fim,z,lanceValor,total,totalRotulo,primario:(c||g||a||s?z:v)};
 }
 function fmtDelta(diff,tipo){
 if(Math.abs(diff)<(tipo==='moeda'?0.005:0.0005))return {txt:'Sem alteração',zero:true};
 const sg=diff>0?'+':'−',m=Math.abs(diff);
 if(tipo==='moeda')return {txt:sg+money(m),zero:false};
 if(tipo==='mes'){const q=Math.round(m);return {txt:sg+q+(q===1?' mês':' meses'),zero:false};}
 return {txt:sg+fmtNum(m,2)+'%',zero:false};
 }
 function criarColuna(tag,valorTexto,linhas,destaque){
 const col=document.createElement('div');col.className='cmp-col'+(destaque?' cmp-sim':'');
 const h=document.createElement('div');h.className='cmp-tag';h.textContent=tag;
 const val=document.createElement('div');val.className='cmp-val';val.textContent=valorTexto;
 col.append(h,val);
 linhas.forEach(txt=>{const p=document.createElement('div');p.className='cmp-sub';p.textContent=txt;col.append(p);});
 return col;
 }
 function criarLinhaDelta(rotulo,detalhe,deltaObj){
 const row=document.createElement('div');row.className='cmp-linha';
 const esq=document.createElement('span');esq.textContent=detalhe?rotulo+' ('+detalhe+')':rotulo;
 const badge=document.createElement('span');badge.className='cmp-delta'+(deltaObj.zero?' cmp-zero':'');badge.textContent=deltaObj.txt;
 row.append(esq,badge);return row;
 }
 function renderComparacao(igual){
 const box=el('comparacao'),btn=el('btnComparar');
 const temCenarios=!c&&!s&&!a&&!g&&Array.isArray(d.cenarios)&&d.cenarios.length>=2;
 const padrao=c||s||a||g;
 if(!padrao&&!temCenarios){box.hidden=true;btn.hidden=true;return;}
 btn.hidden=false;
 if(padrao){
 const mostrar=!igual||d.comparar===true;
 btn.setAttribute('aria-pressed',mostrar?'true':'false');
 btn.textContent=!igual?'Comparando Aprovado × Simulação':(mostrar?'Ocultar comparação':'Comparar lado a lado');
 box.hidden=!mostrar;
 if(!mostrar){box.textContent='';return;}
 const apr=calc(base),sim=calc(d),rot=a?'Valor líquido':s?'Parcela Price':'Parcela estimada';
 box.textContent='';
 const tit=document.createElement('div');tit.className='cmp-tit';tit.textContent='Aprovado × Simulação';
 const grid=document.createElement('div');grid.className='cmp-grid';
 const linhasBase=[apr.totalRotulo+': '+money(apr.total),'Valor: '+money(apr.v)+' · '+apr.n+' meses · '+fmtNum(base.taxa)+'%'];
 const linhasSim=[sim.totalRotulo+': '+money(sim.total),'Valor: '+money(sim.v)+' · '+sim.n+' meses · '+fmtNum(+d.taxa||0)+'%'];
 if(c){linhasBase.push('Reserva: '+fmtNum(apr.r)+'% · Lance: '+fmtNum(apr.lc)+'% ('+money(apr.lanceValor)+')');linhasSim.push('Reserva: '+fmtNum(sim.r)+'% · Lance: '+fmtNum(sim.lc)+'% ('+money(sim.lanceValor)+')');}
 grid.append(criarColuna('Aprovado',money(apr.primario),linhasBase,false),criarColuna('Simulação',money(sim.primario),linhasSim,!igual));
 const deltas=document.createElement('div');deltas.className='cmp-deltas';
 deltas.append(criarLinhaDelta('Diferença · '+rot,'',fmtDelta(sim.primario-apr.primario,'moeda')));
 deltas.append(criarLinhaDelta('Diferença · '+sim.totalRotulo,'',fmtDelta(sim.total-apr.total,'moeda')));
 const entradas=[
  ['valor','Valor','moeda',money(base.valor)+' → '+money(+d.valor||0)],
  ['prazo','Meses','mes',base.prazo+' → '+(+d.prazo||0)+' meses'],
  ['taxa',c?'Administração total (%)':'Taxa mensal (%)','pct',fmtNum(base.taxa)+'% → '+fmtNum(+d.taxa||0)+'%'],
  ['reserva','Reserva (%)','pct',fmtNum(base.reserva)+'% → '+fmtNum(+d.reserva||0)+'%'],
  ['lance','Lance (%)','pct',fmtNum(base.lance)+'% → '+fmtNum(+d.lance||0)+'% ('+money(sim.lanceValor)+')']
 ];
 entradas.forEach(([k,nome,tipo,det])=>{
  if((+d[k]||0)!==(+base[k]||0))deltas.append(criarLinhaDelta(nome,det,fmtDelta((+d[k]||0)-(+base[k]||0),tipo)));
 });
 box.append(tit,grid,deltas);
 }else{
 const temComp=d.comparado!=null&&d.comparado!=='';
 const mostrar=temComp||d.comparar===true;
 btn.setAttribute('aria-pressed',mostrar?'true':'false');
 btn.textContent=mostrar?'Ocultar comparação':'Comparar cenários';
 box.hidden=!mostrar;
 if(!mostrar){box.textContent='';return;}
 const refIdx=Math.max(0,Math.min(d.cenarios.length-1,+d.selecionado||0));
 const compIdx=temComp?Math.max(0,Math.min(d.cenarios.length-1,+d.comparado)):(refIdx===0?1:0);
 const ref=d.cenarios[refIdx],comp=d.cenarios[compIdx],diffCenario=refIdx!==compIdx;
 box.textContent='';
 const tit=document.createElement('div');tit.className='cmp-tit';tit.textContent=ref.nome+' × '+comp.nome;
 const grid=document.createElement('div');grid.className='cmp-grid';
 grid.append(
  criarColuna('Referência · '+ref.nome,money(+ref.valor||0),[(+ref.prazo||0)+' meses · '+fmtNum(+ref.taxa||0)+'%',ref.formula,ref.calculo],false),
  criarColuna('Comparação · '+comp.nome,money(+comp.valor||0),[(+comp.prazo||0)+' meses · '+fmtNum(+comp.taxa||0)+'%',comp.formula,comp.calculo],diffCenario)
 );
 const deltas=document.createElement('div');deltas.className='cmp-deltas';
 deltas.append(criarLinhaDelta('Valor',money(+ref.valor||0)+' → '+money(+comp.valor||0),fmtDelta((+comp.valor||0)-(+ref.valor||0),'moeda')));
 deltas.append(criarLinhaDelta('Prazo',(+ref.prazo||0)+' → '+(+comp.prazo||0)+' meses',fmtDelta((+comp.prazo||0)-(+ref.prazo||0),'mes')));
 deltas.append(criarLinhaDelta('Taxa',fmtNum(+ref.taxa||0)+'% → '+fmtNum(+comp.taxa||0)+'%',fmtDelta((+comp.taxa||0)-(+ref.taxa||0),'pct')));
 box.append(tit,grid,deltas);
 }
 }
 el('btnComparar').onclick=()=>{
 const padrao=c||s||a||g;
 const igual=(+d.valor==+base.valor)&&(+d.prazo==+base.prazo)&&(+d.taxa==+base.taxa)&&((+d.reserva||0)==(+base.reserva||0))&&((+d.lance||0)==(+base.lance||0))&&((+d.selecionado||0)==(+base.selecionado||0));
 if(padrao){
  if(!igual)return;
  if(d.comparar===true)delete d.comparar; else d.comparar=true;
 }else if(Array.isArray(d.cenarios)&&d.cenarios.length>=2){
  const ativo=(d.comparado!=null&&d.comparado!=='')||d.comparar===true;
  const selComp=document.querySelector('#campos select[data-sel="comp"]');
  if(ativo){delete d.comparar;delete d.comparado;if(selComp)selComp.value='';}
  else{const refIdx=+d.selecionado||0;d.comparar=true;d.comparado=refIdx===0?1:0;if(selComp)selComp.value=String(d.comparado);}
 }
 atualizar(false);
 };
 function campo(k,label,max,step,min=0){
 let l=document.createElement('label'),t=document.createElement('span'),lim=document.createElement('span'),linha=document.createElement('div'),x=document.createElement('input'),num=document.createElement('input');
 linha.className='ctrl-linha';lim.className='campo-lim';
 lim.textContent='Limites: '+(k==='valor'?money(min)+' a '+money(max):fmtNum(min,2)+' a '+fmtNum(max,2));
 x.type='range';x.min=min;x.max=max;x.step=step;x.value=d[k]||0;x.setAttribute('data-k',k);x.setAttribute('aria-label',label);
 num.type='number';num.min=min;num.max=max;num.step=step;num.value=d[k]||0;num.inputMode=step<1?'decimal':'numeric';num.setAttribute('data-k',k);num.setAttribute('data-num','1');num.setAttribute('aria-label',label+' (valor numérico)');
 linha.append(x,num);l.append(t,lim,linha);el('campos').append(l);
 const sincronizar=(valorAtual,evento)=>{
  x.value=valorAtual;if(document.activeElement!==num)num.value=valorAtual;
  x.setAttribute('aria-valuetext',k==='valor'?money(valorAtual):valorAtual+' '+label);
  t.textContent=label+': '+(k==='valor'?money(valorAtual):valorAtual);
  atualizar(!!evento);
 };
 x.oninput=(evento)=>{if(evento){if(k==='valor')d.limiteValor=+x.max;d[k]=+x.value;}sincronizar(d[k]||0,evento);};
 const aplicarNumero=(fixarCampo)=>{
  const bruto=parseFloat(String(num.value).replace(',','.'));
  if(isNaN(bruto)){if(fixarCampo)num.value=d[k]||0;return;}
  let clamped=Math.min(max,Math.max(min,bruto));
  if(step>=1)clamped=Math.round(clamped);
  if(k==='valor')d.limiteValor=+x.max;
  d[k]=clamped;
  if(fixarCampo)num.value=clamped;
  sincronizar(clamped,true);
 };
 num.oninput=()=>aplicarNumero(false);
 num.onchange=()=>aplicarNumero(true);
 num.onblur=()=>aplicarNumero(true);
 x.oninput();
 }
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
 el('extra').textContent=c?'Lance: '+money(lanceValor)+' · Crédito: '+(100/(1+j+r/100)).toFixed(1).replace('.',',')+'%':s?'SAC · 1ª '+money(b)+' · última '+money(v/n*(1+j)):a?'Desconto: '+money(v-z):g?'Total: '+money(z*n):d.calculo;
 el('memoria').textContent=(c?'Crédito × (1 + administração + reserva) ÷ prazo':a?'Valor × (1 − taxa mensal × meses)':s||g?'Price = valor × i ÷ (1 − (1+i)⁻ⁿ)'+(s?' · SAC inicial = valor ÷ prazo + valor × i':''):d.formula+' '+d.calculo)+' · '+money(v)+' · '+n+' meses · '+d.taxa+'%'+(c?' · reserva '+r+'% · Lance: '+money(lanceValor):'')+' · '+el('resultado').textContent;
 let igual=(+d.valor==+base.valor)&&(+d.prazo==+base.prazo)&&(+d.taxa==+base.taxa)&&((+d.reserva||0)==(+base.reserva||0))&&((+d.lance||0)==(+base.lance||0))&&((+d.selecionado||0)==(+base.selecionado||0));
 let nome=Array.isArray(d.cenarios)&&d.cenarios[(+d.selecionado)||0]?d.cenarios[(+d.selecionado)||0].nome:(igual?'valores aprovados':'exploração');
 if(Array.isArray(d.cenarios)&&d.comparado!=null&&d.comparado!==''&&d.cenarios[+d.comparado]&&(+d.comparado!==(+d.selecionado||0)))nome+=' × '+d.cenarios[+d.comparado].nome;
 el('cenario').textContent='Cenário: '+nome;
 renderComparacao(igual);
 }
 if(!c&&!s&&!a&&!g&&Array.isArray(d.cenarios)){
 const grupo=document.createElement('div');grupo.className='sel-grupo';
 const wrapRef=document.createElement('label'),lblRef=document.createElement('span'),seletor=document.createElement('select');
 lblRef.textContent='Cenário de referência';
 seletor.setAttribute('aria-label','Cenário de referência');seletor.setAttribute('data-sel','ref');
 d.cenarios.forEach((o,i)=>seletor.add(new Option(o.nome,i)));
 seletor.value=d.selecionado||0;
 seletor.onchange=()=>{d.selecionado=+seletor.value;const o=d.cenarios[d.selecionado];
 for(const k of ['valor','prazo','taxa','calculo','formula'])d[k]=o[k];atualizar()};
 wrapRef.append(lblRef,seletor);grupo.append(wrapRef);
 if(d.cenarios.length>=2){
  const wrapComp=document.createElement('label'),lblComp=document.createElement('span'),selComp=document.createElement('select');
  lblComp.textContent='Comparar com';
  selComp.setAttribute('aria-label','Comparar com cenário');selComp.setAttribute('data-sel','comp');
  selComp.add(new Option('Não comparar',''));
  d.cenarios.forEach((o,i)=>selComp.add(new Option(o.nome,i)));
  selComp.value=(d.comparado!=null&&d.comparado!=='')?String(d.comparado):'';
  selComp.onchange=()=>{if(selComp.value===''){delete d.comparado;delete d.comparar;}else{d.comparado=+selComp.value;}atualizar(false);};
  wrapComp.append(lblComp,selComp);grupo.append(wrapComp);
 }
 el('campos').append(grupo)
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
