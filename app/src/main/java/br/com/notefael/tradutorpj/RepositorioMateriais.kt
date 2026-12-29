package br.com.notefael.tradutorpj

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** Trecho escolhido e incluído no pedido. [chave] identifica a fonte e a posição: incluir de novo não duplica. */
data class TrechoIncluido(val chave: String, val origem: String, val texto: String)

/**
 * O que um atendimento guarda: base de conhecimento, anexos já lidos (com a prévia), escolhas de linhas e trechos
 * e o que foi incluído no pedido. [copiasSoltas] só é preenchido por [RepositorioMateriais.carregar].
 */
data class DadosAtendimento(
    val atendimentoId: String,
    val base: BaseConhecimento,
    val anexos: List<Anexo>,
    val linhas: Map<String, Set<Int>>,
    val trechos: Map<String, List<TrechoCitavel>>,
    val incluidos: List<TrechoIncluido>,
    /** Conversa temporária tocou este atendimento. Fica gravada; o conteúdo temporário nunca fica. */
    val origemTemporaria: Boolean,
    val copiasSoltas: Int = 0,
    /** Conferência do OCR por anexo. Sem ela, um valor duvidoso voltaria liberado ao reabrir. */
    val revisoesOcr: Map<String, RevisaoOcrAnexo> = emptyMap()
)

/**
 * Persistência dos materiais de cada atendimento (M30, M32, M35) no armazenamento interno. Sem Android, rede ou Room.
 *
 * Tudo fica dentro de [raiz] (no app, filesDir/materiais):
 * - rascunho.json: id do atendimento em edição. É o mesmo ao reabrir "Novo explicador", até a ficha ser gerada.
 * - vinculos.json: atendimento -> grupo da ficha, gravado quando a ficha é gerada, e a lista "temporarios" com os grupos
 *   ligados a conversa temporária. Sem a lista, é acervo antigo; arquivo ilegível nunca vira "sem marcação" ([gruposTemporarios]).
 * - base.json: a base de conhecimento ([BaseConhecimento.paraJson]), com o índice global. Conversa temporária não é gravada.
 * - atendimentos/<sha256 do id>.json: anexos já lidos (com o texto da prévia), linhas e trechos escolhidos e o que foi incluído.
 *   Materiais temporários não entram nele; só a marca "origemTemporaria" entra.
 * - anexos/<sha256 do id>/<id>: cópias privadas, gravadas e apagadas por [AnexosAtendimento].
 *
 * Regras de segurança:
 * - Gravação por arquivo temporário e troca atômica: uma falha deixa o arquivo anterior como estava.
 * - JSON ilegível nunca é sobrescrito sem antes ganhar uma cópia ".ilegivel-…" ao lado; a leitura segue vazia.
 * - Este módulo só apaga o arquivo temporário que ele mesmo criou. Nenhuma cópia, atendimento ou base é excluído aqui.
 * - Todas as operações passam por uma fila única, na ordem de chegada, e não dependem de a tela continuar aberta.
 */
class RepositorioMateriais(private val raiz: File) {

    /** Id do atendimento em edição. Cria um na primeira vez e devolve o mesmo nas seguintes. */
    fun rascunhoAtual(): String = noFundo { rascunhoSync() }

    /** Abre um novo atendimento em edição sem apagar os materiais do rascunho anterior. */
    fun novoRascunho(): String = noFundo { novoRascunhoSync() }

    /** Id do atendimento em edição, se já existir no disco. Não cria nem altera arquivos. */
    fun rascunhoExistente(): String? = noFundo {
        val texto = lerTextoSync(arquivoRascunho()) ?: return@noFundo null
        runCatching { JSONObject(texto).optString("atendimentoId", "").takeIf { it.isNotBlank() } }.getOrNull()
    }

    /**
     * Liga [atendimentoId] ao [grupo] da ficha recém-gerada. Lança se não conseguir: quem chama não salva a ficha
     * e pode tentar de novo sem gerar duas fichas. Em caso de falha o vínculo e o rascunho ficam como estavam.
     *
     * - Ligação igual a uma existente não muda nada (tentativa repetida).
     * - Atendimento já ligado a outro grupo é recusado: os materiais nunca vão para a ficha errada.
     * - [origemTemporaria] marca o grupo como ligado a conversa temporária (ver [gruposTemporarios]). Quem chama informa
     *   a origem que está na tela, a mesma que foi gravada no atendimento.
     * - Arquivo de vínculos ilegível lança e não é sobrescrito.
     * - Se [atendimentoId] for o rascunho atual, abre um rascunho novo. Os materiais antigos continuam guardados.
     */
    fun vincularAtendimentoAoGrupo(atendimentoId: String, grupo: String, origemTemporaria: Boolean) {
        noFundo { vincularSync(atendimentoId, grupo, origemTemporaria) }
    }

    /** Lê e vincula o mesmo rascunho sem intercalar outra operação na fila. */
    fun vincularRascunhoAoGrupo(grupo: String): String = noFundo {
        val id = rascunhoSync()
        vincularSync(id, grupo, lerAtendimentoSync(id).origemTemporaria)
        id
    }

    private fun vincularSync(atendimentoId: String, grupo: String, origemTemporaria: Boolean) {
        require(atendimentoId.isNotBlank()) { "Atendimento inválido" }
        require(grupo.isNotBlank()) { "Grupo inválido" }
        val vinculos = lerVinculosSync()
        val mapa = vinculos.getJSONObject("vinculos")
        val ligado = mapa.optString(atendimentoId, "").takeIf { it.isNotEmpty() }
        require(ligado == null || ligado == grupo) { "Materiais já ligados a outra ficha" }
        val temporarios = vinculos.optJSONArray("temporarios") ?: JSONArray()
        val jaMarcado = (0 until temporarios.length()).any { temporarios.getString(it) == grupo }
        val marcar = origemTemporaria && !jaMarcado
        if (ligado == null || marcar) {
            mapa.put(atendimentoId, grupo)
            if (marcar) temporarios.put(grupo)
            vinculos.put("temporarios", temporarios)
            gravarSeguro(arquivoVinculos(), vinculos.toString())
        }
        if (rascunhoSync() == atendimentoId) novoRascunhoSync()
    }

    private fun lerVinculosSync(): JSONObject {
        val arquivo = arquivoVinculos()
        if (Files.notExists(arquivo.toPath())) {
            return JSONObject().put("versao", 1).put("vinculos", JSONObject())
        }
        val doc = JSONObject(arquivo.readText())
        require(!doc.has("versao") || doc.get("versao") == 1) { "Versão de vínculos desconhecida" }
        val mapa = doc.getJSONObject("vinculos")
        for (id in mapa.keys()) {
            require(id.isNotBlank() && (mapa.get(id) as? String)?.isNotBlank() == true) { "Vínculo inválido" }
        }
        if (doc.has("temporarios")) {
            val grupos = doc.getJSONArray("temporarios")
            for (i in 0 until grupos.length()) {
                require((grupos.get(i) as? String)?.isNotBlank() == true) { "Grupo temporário inválido" }
            }
        }
        return doc
    }

    /**
     * Grupos ligados a conversa temporária, para ficarem fora da exportação. Arquivo ausente ou sem a lista "temporarios"
     * é acervo antigo: vazio, ausência legítima. Arquivo que não se lê ou não se entende lança, e quem chama recusa a
     * exportação em vez de tratar a falha como "nenhum grupo temporário".
     */
    fun gruposTemporarios(): Set<String> = noFundo {
        val grupos = lerVinculosSync().optJSONArray("temporarios") ?: return@noFundo emptySet()
        (0 until grupos.length()).mapTo(mutableSetOf()) { grupos.getString(it) }
    }

    /** Atendimentos já ligados a um grupo em `vinculos.json`. Não cria nem altera arquivos. */
    fun atendimentosVinculados(): Set<String> = noFundo {
        val mapa = lerVinculosSync().optJSONObject("vinculos") ?: return@noFundo emptySet()
        mapa.keys().asSequence().map { it.toString() }.toSet()
    }

    /**
     * Indica se o arquivo local do atendimento já guarda anexos, linhas, trechos ou itens incluídos.
     * Não cria nem altera arquivos; lança se o JSON salvo estiver ilegível ou divergente.
     */
    fun temConteudoNoAtendimento(atendimentoId: String): Boolean = noFundo {
        val arquivo = arquivoAtendimento(atendimentoId)
        val texto = lerTextoSync(arquivo) ?: return@noFundo false
        val doc = JSONObject(texto)
        require(doc.getInt("versao") == 1 && doc.getString("atendimentoId") == atendimentoId) { "Atendimento divergente" }
        val anexos = lerAnexos(atendimentoId, doc.getJSONArray("anexos"))
        val linhas = lerLinhas(doc.getJSONObject("linhas"))
        val trechos = lerTrechos(doc.getJSONObject("trechos"))
        val incluidos = lerIncluidos(doc.getJSONArray("incluidos"))
        anexos.isNotEmpty() ||
            linhas.values.any { it.isNotEmpty() } ||
            trechos.values.any { it.isNotEmpty() } ||
            incluidos.isNotEmpty()
    }

    /** Grupo ao qual o atendimento foi ligado, ou nulo se ainda é rascunho. */
    fun grupoDo(atendimentoId: String): String? = noFundo {
        lerJsonSync(arquivoVinculos())?.optJSONObject("vinculos")?.optString(atendimentoId, "")?.takeIf { it.isNotEmpty() }
    }

    /** Lê o que está salvo. Arquivo ausente vira estado vazio; arquivo ilegível é preservado e a leitura segue vazia. */
    fun carregar(atendimentoId: String): DadosAtendimento = noFundo {
        val doc = lerAtendimentoSync(atendimentoId)
        val referenciadas = doc.anexos.mapNotNull { it.caminho }
        doc.copy(base = lerBaseSync(), copiasSoltas = copiasSemVinculoSync(atendimentoId, referenciadas).size)
    }

    /** Grava agora, na thread de quem chama. Falha lança exceção e deixa os arquivos anteriores intactos. */
    fun gravar(dados: DadosAtendimento) = noFundo { gravarSync(dados) }

    /**
     * Grava depois, na ordem de chegada, mesmo que a tela saia. [aoTerminar] recebe true se gravou
     * e é invocado na thread em segundo plano da fila; quem atualiza estado Compose deve despachar para a thread principal.
     * Falha não lança: o chamador decide o aviso.
     */
    fun gravarEmSegundoPlano(dados: DadosAtendimento, aoTerminar: (Boolean) -> Unit = {}) {
        fila.execute {
            val gravou = try {
                gravarSync(dados)
                true
            } catch (e: Exception) {
                false
            }
            aoTerminar(gravou)
        }
    }

    /** Cópias da pasta do atendimento que nenhum anexo em [referenciadas] usa. Só listadas: nada é apagado. */
    fun copiasSemVinculo(atendimentoId: String, referenciadas: Collection<String>): List<String> = noFundo { copiasSemVinculoSync(atendimentoId, referenciadas) }

    /** Área privada dos anexos: a mesma raiz dos materiais. */
    fun armazenamento(): ArmazenamentoAnexos = ArmazenamentoArquivos(raiz)

    // ---- Tudo abaixo roda dentro da fila e nunca chama [noFundo] (a fila é de uma thread só).

    private fun rascunhoSync(): String = lerJsonSync(arquivoRascunho())?.optString("atendimentoId", "")?.takeIf { it.isNotBlank() } ?: novoRascunhoSync()

    private fun novoRascunhoSync(): String {
        val id = "atendimento-" + UUID.randomUUID()
        gravarSeguro(arquivoRascunho(), JSONObject().put("versao", 1).put("atendimentoId", id).toString())
        return id
    }

    private fun copiasSemVinculoSync(atendimentoId: String, referenciadas: Collection<String>): List<String> {
        val pasta = pastaDeAnexos(atendimentoId)
        val arquivos = File(raiz, pasta).listFiles() ?: return emptyList()
        return arquivos.map { "$pasta/${it.name}" }.filter { it !in referenciadas }
    }

    private fun gravarSync(dados: DadosAtendimento) {
        gravarSeguro(arquivoBase(), dados.base.paraJson())
        gravarSeguro(arquivoAtendimento(dados.atendimentoId), paraJsonDoAtendimento(dados))
    }

    private fun lerBaseSync(): BaseConhecimento {
        val arquivo = arquivoBase()
        val texto = lerTextoSync(arquivo) ?: return BaseConhecimento()
        return try {
            BaseConhecimento.deJson(texto)
        } catch (e: Exception) {
            preservar(arquivo)
            BaseConhecimento()
        }
    }

    private fun lerAtendimentoSync(atendimentoId: String): DadosAtendimento {
        val vazio = DadosAtendimento(atendimentoId, BaseConhecimento(), emptyList(), emptyMap(), emptyMap(), emptyList(), origemTemporaria = false)
        val arquivo = arquivoAtendimento(atendimentoId)
        val texto = lerTextoSync(arquivo) ?: return vazio
        return try {
            val doc = JSONObject(texto)
            require(doc.getInt("versao") == 1 && doc.getString("atendimentoId") == atendimentoId) { "Atendimento divergente" }
            val anexos = doc.getJSONArray("anexos")
            vazio.copy(
                origemTemporaria = doc.optBoolean("origemTemporaria", false),
                anexos = lerAnexos(atendimentoId, anexos),
                revisoesOcr = lerRevisoesOcr(anexos),
                linhas = lerLinhas(doc.getJSONObject("linhas")),
                trechos = lerTrechos(doc.getJSONObject("trechos")),
                incluidos = lerIncluidos(doc.getJSONArray("incluidos"))
            )
        } catch (e: Exception) {
            preservar(arquivo)
            vazio
        }
    }

    private fun lerJsonSync(arquivo: File): JSONObject? {
        val texto = lerTextoSync(arquivo) ?: return null
        return try {
            JSONObject(texto)
        } catch (e: Exception) {
            preservar(arquivo)
            null
        }
    }

    private fun lerTextoSync(arquivo: File): String? = if (arquivo.isFile) arquivo.readText(Charsets.UTF_8) else null

    /** Copia o arquivo ilegível para o lado. A cópia nunca sobrescreve outra; o original fica até a próxima gravação. */
    private fun preservar(arquivo: File) {
        val sufixo = ".ilegivel-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().take(8)
        arquivo.copyTo(File(arquivo.parentFile, arquivo.name + sufixo), overwrite = false)
    }

    private fun arquivoBase() = File(raiz, "base.json")
    private fun arquivoRascunho() = File(raiz, "rascunho.json")
    private fun arquivoVinculos() = File(raiz, "vinculos.json")
    private fun arquivoAtendimento(atendimentoId: String) = File(raiz, "atendimentos/" + sha256Hex(atendimentoId) + ".json")

    /** Mesma pasta que [AnexosAtendimento] usa: o id do atendimento nunca vira caminho. */
    private fun pastaDeAnexos(atendimentoId: String) = "anexos/" + sha256Hex(atendimentoId)

    private fun paraJsonDoAtendimento(d: DadosAtendimento): String {
        val anexos = JSONArray()
        for (a in d.anexos) {
            val previa = a.estado as? EstadoAnexo.PreviaPronta ?: continue
            if (a.atendimentoId != d.atendimentoId) continue
            anexos.put(
                JSONObject()
                    .put("id", a.id)
                    .put("nome", a.nome)
                    .put("mime", a.mime ?: JSONObject.NULL)
                    .put("tipo", a.tipo?.name ?: JSONObject.NULL)
                    .put("origem", a.origem.name)
                    .put("tamanho", a.tamanho ?: JSONObject.NULL)
                    .put("caminho", a.caminho ?: JSONObject.NULL)
                    .put("hash", a.hash ?: JSONObject.NULL)
                    .put("texto", previa.texto ?: JSONObject.NULL)
                    .also { o -> d.revisoesOcr[a.id]?.let { o.put("ocr", revisaoParaJson(it)) } }
            )
        }
        val linhas = JSONObject()
        for ((id, numeros) in d.linhas) if (numeros.isNotEmpty()) linhas.put(id, JSONArray(numeros.sorted()))
        val trechos = JSONObject()
        for ((id, lista) in d.trechos) {
            if (lista.isEmpty()) continue
            val array = JSONArray()
            lista.forEach { array.put(trechoParaJson(it)) }
            trechos.put(id, array)
        }
        val incluidos = JSONArray()
        d.incluidos.forEach {
            incluidos.put(JSONObject().put("chave", it.chave).put("origem", it.origem).put("texto", it.texto))
        }
        return JSONObject()
            .put("versao", 1)
            .put("atendimentoId", d.atendimentoId)
            .put("origemTemporaria", d.origemTemporaria)
            .put("anexos", anexos)
            .put("linhas", linhas)
            .put("trechos", trechos)
            .put("incluidos", incluidos)
            .toString()
    }

    private fun revisaoParaJson(r: RevisaoOcrAnexo): JSONObject {
        val linhas = JSONArray()
        r.linhas.forEach { l ->
            val o = JSONObject().put("numero", l.numero).put("texto", l.texto).put("origem", l.origem).put("editada", l.editada)
            l.confianca?.let { o.put("confianca", it) }
            l.regiao?.let {
                val lados = JSONArray(listOf(it.left.toDouble(), it.top.toDouble(), it.right.toDouble(), it.bottom.toDouble()))
                o.put("regiao", lados).put("pagina", it.paginaIndex ?: JSONObject.NULL)
            }
            linhas.put(o)
        }
        return JSONObject()
            .put("linhas", linhas)
            .put("paginas", r.paginas)
            .put("usouOcr", r.usouOcr)
            .put("ilegivel", r.ilegivel)
            .put("motivo", r.motivoIlegivel ?: JSONObject.NULL)
            .put("naoLidas", JSONArray(r.paginasNaoLidas))
    }

    /** Anexo sem "ocr" é de antes da leitura de PDF e foto, ou não passou por ela. */
    private fun lerRevisoesOcr(a: JSONArray): Map<String, RevisaoOcrAnexo> = objetos(a).filter { it.has("ocr") }.associate { anexo ->
        val r = anexo.getJSONObject("ocr")
        val naoLidas = r.getJSONArray("naoLidas")
        anexo.getString("id") to RevisaoOcrAnexo(
            linhas = objetos(r.getJSONArray("linhas")).map { l ->
                val lados = l.optJSONArray("regiao")
                LinhaExtraida(
                    numero = l.getInt("numero"),
                    texto = l.getString("texto"),
                    origem = l.getString("origem"),
                    confianca = if (l.has("confianca")) l.getDouble("confianca") else null,
                    regiao = lados?.let {
                        fun lado(i: Int) = it.getDouble(i).toFloat()
                        RegiaoOcr(lado(0), lado(1), lado(2), lado(3), if (l.isNull("pagina")) null else l.getInt("pagina"))
                    },
                    editada = l.getBoolean("editada")
                )
            },
            paginas = r.getInt("paginas"),
            usouOcr = r.getBoolean("usouOcr"),
            ilegivel = r.getBoolean("ilegivel"),
            motivoIlegivel = textoOpcional(r, "motivo"),
            paginasNaoLidas = (0 until naoLidas.length()).map { naoLidas.getInt(it) }
        )
    }

    private fun trechoParaJson(t: TrechoCitavel) = JSONObject()
        .put("materialId", t.materialId).put("titulo", t.titulo).put("colecao", t.colecao).put("origem", t.origem)
        .put("validade", t.validade?.toString() ?: JSONObject.NULL)
        .put("posicao", t.posicao).put("texto", t.texto).put("estado", t.estado.name).put("vencido", t.vencido)

    private fun trechoDeJson(o: JSONObject) = TrechoCitavel(
        materialId = o.getString("materialId"), titulo = o.getString("titulo"), colecao = o.getString("colecao"),
        origem = o.getString("origem"), validade = textoOpcional(o, "validade")?.let { LocalDate.parse(it) },
        posicao = o.getInt("posicao"), texto = o.getString("texto"),
        estado = EstadoFonte.valueOf(o.getString("estado")), vencido = o.getBoolean("vencido")
    )

    /**
     * Só volta o anexo cuja cópia está na pasta deste atendimento, com o nome gerado pelo app. Caminho estranho é
     * descartado da lista; nenhum arquivo é tocado.
     */
    private fun lerAnexos(atendimentoId: String, a: JSONArray): List<Anexo> = objetos(a).mapNotNull { o ->
        val id = o.getString("id")
        val caminho = textoOpcional(o, "caminho")
        val hash = textoOpcional(o, "hash")
        if (caminho == null ||
            hash == null ||
            !id.matches(Regex("[A-Za-z0-9_-]+")) ||
            caminho != "${pastaDeAnexos(atendimentoId)}/$id"
        ) {
            null
        } else {
            Anexo(
                id = id, atendimentoId = atendimentoId, nome = o.getString("nome"),
                mime = textoOpcional(o, "mime"),
                tipo = textoOpcional(o, "tipo")?.let { TipoAnexo.valueOf(it) },
                origem = OrigemAnexo.valueOf(o.getString("origem")),
                tamanho = if (o.isNull("tamanho")) null else o.getLong("tamanho"),
                estado = EstadoAnexo.PreviaPronta(textoOpcional(o, "texto")),
                caminho = caminho, hash = hash
            )
        }
    }

    private fun lerLinhas(o: JSONObject): Map<String, Set<Int>> = o.keys().asSequence().map { it.toString() }.associateWith { chave ->
        val numeros = o.getJSONArray(chave)
        (0 until numeros.length()).map { numeros.getInt(it) }.toSet()
    }

    private fun lerTrechos(o: JSONObject): Map<String, List<TrechoCitavel>> = o.keys().asSequence().map { it.toString() }.associateWith { chave ->
        objetos(o.getJSONArray(chave)).map { trechoDeJson(it) }
    }

    private fun lerIncluidos(a: JSONArray): List<TrechoIncluido> = objetos(a).map { TrechoIncluido(it.getString("chave"), it.getString("origem"), it.getString("texto")) }

    private fun objetos(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    private fun textoOpcional(o: JSONObject, chave: String): String? = if (o.isNull(chave)) null else o.getString(chave)

    /** Grava num arquivo temporário do próprio app e troca pelo destino. O destino anterior só some se a troca der certo. */
    private fun gravarSeguro(destino: File, conteudo: String) {
        destino.parentFile?.mkdirs()
        val temporario = File(destino.parentFile, destino.name + ".tmp")
        try {
            temporario.outputStream().use { saida ->
                saida.write(conteudo.toByteArray(Charsets.UTF_8))
                saida.flush()
                saida.fd.sync()
            }
            try {
                Files.move(temporario.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temporario.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporario.delete()
        }
    }

    private fun <T> noFundo(acao: () -> T): T = try {
        fila.submit(Callable { acao() }).get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    private companion object {
        /** Uma thread para todos os repositórios: leitura e gravação nunca se cruzam, e a ordem é a de chegada. */
        val fila = Executors.newSingleThreadExecutor { r -> Thread(r, "materiais-tradutor-pj").apply { isDaemon = true } }
    }
}

/** Os materiais não ficaram ligados à ficha. Quem gera não salva a ficha. */
class FalhaVinculoMateriais(causa: Throwable) : Exception("Materiais não ligados à ficha", causa)

/**
 * Liga o atendimento de materiais ao [grupo] antes de a ficha ser salva. A ficha nova sempre liga; versão seguinte liga
 * só se os materiais seguiram no pedido ([materiaisNoEnvio]). Sem isso, nenhum arquivo é tocado.
 * Qualquer falha vira [FalhaVinculoMateriais].
 */
fun vincularMateriaisDaGeracao(repo: RepositorioMateriais, grupo: String, fichaNova: Boolean, materiaisNoEnvio: Boolean) {
    if (!fichaNova && !materiaisNoEnvio) return
    try {
        repo.vincularRascunhoAoGrupo(grupo)
    } catch (e: Exception) {
        throw FalhaVinculoMateriais(e)
    }
}
