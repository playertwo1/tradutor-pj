package br.com.notefael.tradutorpj

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Abre com o Room atual um banco no formato da versão 1: a migração precisa passar na validação de esquema. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigracaoTest {
    @Test fun versao1PreservaDadosEGanhaRevisoes() {
        val contexto = RuntimeEnvironment.getApplication()
        val arquivo = contexto.getDatabasePath("biblioteca.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            db.execSQL("CREATE TABLE `Ficha` (`id` TEXT NOT NULL, `grupo` TEXT NOT NULL, `produto` TEXT NOT NULL, `cliente` TEXT NOT NULL, `versao` INTEGER NOT NULL, `dados` TEXT NOT NULL, `data` INTEGER NOT NULL, `prompt` INTEGER NOT NULL, `modelo` INTEGER NOT NULL, `aprovada` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `Preferencia` (`chave` TEXT NOT NULL, `valor` TEXT NOT NULL, PRIMARY KEY(`chave`))")
            db.execSQL("INSERT INTO Ficha VALUES ('f1','g1','Consórcio','Empresa Fictícia',1,'{}',10,3,3,1)")
            db.execSQL("INSERT INTO Preferencia VALUES ('tema','Escuro')")
            db.version = 1
        }
        // O Room recusa acesso na thread principal; no app as chamadas usam Dispatchers.IO.
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            executor.submit { conferir(Biblioteca(contexto)) }.get()
        } finally {
            executor.shutdown()
        }
    }

    private fun conferir(bib: Biblioteca) {
        try {
            assertEquals(Ficha("f1", "g1", "Consórcio", "Empresa Fictícia", 1, "{}", 10, 3, 3, true), bib.dao.todas().single())
            assertEquals(Preferencia("tema", "Escuro"), bib.dao.preferencias().single())

            val historico = Historico(bib.revisoes, "g1") { "f1" }
            val revisao = historico.iniciar(Conteudo("Texto", emptyList(), mapOf("valor" to 1000.0), emptyList()))
            historico.aprovar(revisao.id)
            assertEquals(revisao, historico.ultimaValida())
            assertEquals(revisao, historico.aprovada())

            bib.excluir("g1")
            assertTrue(bib.dao.todas().isEmpty())
            assertTrue(bib.revisoes.listar("g1").isEmpty())
            assertNull(bib.revisoes.aprovada("g1"))
        } finally {
            bib.db.close()
        }
    }
}
