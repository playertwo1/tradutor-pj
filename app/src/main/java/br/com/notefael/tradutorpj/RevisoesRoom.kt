package br.com.notefael.tradutorpj

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/* M09 · Revisões no mesmo banco da biblioteca. A migração só acrescenta tabelas. */

@Entity(indices = [Index(value = ["atendimentoId"])])
data class RevisaoGravada(@PrimaryKey val id: String, val atendimentoId: String, val numero: Int, val origemId: String?, val conteudo: String)

@Entity
data class Aprovacao(@PrimaryKey val atendimentoId: String, val revisaoId: String)

@Dao
interface CatalogoRevisoes {
    @Insert fun gravar(item: RevisaoGravada)

    @Query("SELECT * FROM RevisaoGravada WHERE atendimentoId=:atendimento ORDER BY numero")
    fun listar(atendimento: String): List<RevisaoGravada>

    @Query("SELECT revisaoId FROM Aprovacao WHERE atendimentoId=:atendimento")
    fun aprovada(atendimento: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun aprovar(item: Aprovacao)

    @Query("DELETE FROM RevisaoGravada WHERE atendimentoId=:atendimento")
    fun excluir(atendimento: String)

    @Query("DELETE FROM Aprovacao WHERE atendimentoId=:atendimento")
    fun excluirAprovacao(atendimento: String)

    @Query("DELETE FROM RevisaoGravada WHERE atendimentoId IN (:atendimentos)")
    fun excluirEmLote(atendimentos: List<String>)

    @Query("DELETE FROM Aprovacao WHERE atendimentoId IN (:atendimentos)")
    fun excluirAprovacoesEmLote(atendimentos: List<String>)
}

val MIGRACAO_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `RevisaoGravada` (`id` TEXT NOT NULL, `atendimentoId` TEXT NOT NULL, `numero` INTEGER NOT NULL, `origemId` TEXT, `conteudo` TEXT NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `Aprovacao` (`atendimentoId` TEXT NOT NULL, `revisaoId` TEXT NOT NULL, PRIMARY KEY(`atendimentoId`))")
    }
}

val MIGRACAO_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Ficha` ADD COLUMN `excluidaEm` INTEGER")
    }
}

val MIGRACAO_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Ficha_grupo` ON `Ficha` (`grupo`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_Ficha_excluidaEm` ON `Ficha` (`excluidaEm`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_RevisaoGravada_atendimentoId` ON `RevisaoGravada` (`atendimentoId`)")
    }
}

class RepositorioRoom(private val dao: CatalogoRevisoes) : RepositorioRevisoes {
    override fun gravar(revisao: Revisao) = dao.gravar(RevisaoGravada(revisao.id, revisao.atendimentoId, revisao.numero, revisao.origemId, revisao.paraJson()))

    override fun listar(atendimentoId: String) = dao.listar(atendimentoId).map { Revisao(it.id, it.atendimentoId, it.numero, it.origemId, conteudoDeJson(it.conteudo)) }

    override fun aprovada(atendimentoId: String) = dao.aprovada(atendimentoId)

    override fun marcarAprovada(atendimentoId: String, revisaoId: String) {
        require(dao.listar(atendimentoId).any { it.id == revisaoId }) { "Revisão desconhecida" }
        dao.aprovar(Aprovacao(atendimentoId, revisaoId))
    }
}
