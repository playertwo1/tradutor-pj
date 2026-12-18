package br.com.notefael.tradutorpj

import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testes dos ícones vetoriais locais da navegação e da estrutura acessível de TelaCheia/TituloSecao. */
class IconesEDialogoTest {

    @Test
    fun iconesDasAbasSaoDistintosComVariantesSelecionadaENaoSelecionada() {
        val abas = listOf(TELA_INICIO, TELA_BIBLIOTECA, TELA_AJUSTES)
        val selecionados = abas.map { iconeDaAba(it, selecionada = true) }
        val inativos = abas.map { iconeDaAba(it, selecionada = false) }
        val todos = selecionados + inativos

        assertEquals(3, selecionados.toSet().size)
        assertEquals(3, inativos.toSet().size)
        assertEquals(6, todos.toSet().size)

        for (aba in abas) {
            assertNotEquals(iconeDaAba(aba, true), iconeDaAba(aba, false))
        }

        for (icone in todos) {
            assertEquals(24.dp, icone.defaultWidth)
            assertEquals(24.dp, icone.defaultHeight)
            assertEquals(24f, icone.viewportWidth)
            assertEquals(24f, icone.viewportHeight)
            assertTrue(icone.name, icone.root.size > 0)
        }
    }

    @Test
    fun barraPrincipalUsaIconeVetorialSemCirculosUnicode() {
        val inicioKt = File("src/main/java/br/com/notefael/tradutorpj/Inicio.kt").readText()
        assertFalse("BarraPrincipal não deve usar círculo preenchido Unicode", "●" in inicioKt)
        assertFalse("BarraPrincipal não deve usar círculo vazio Unicode", "○" in inicioKt)
        assertTrue("BarraPrincipal deve usar Icon com contentDescription = null", "Icon(iconeDaAba(id, selecionada), contentDescription = null)" in inicioKt)
    }

    @Test
    fun telaCheiaUsaScaffoldComInsetsTopAppBarEHeadingSemantics() {
        val pesquisaKt = File("src/main/java/br/com/notefael/tradutorpj/PesquisaTela.kt").readText()
        assertTrue("decorFitsSystemWindows = false" in pesquisaKt)
        assertTrue("contentWindowInsets = WindowInsets.safeDrawing" in pesquisaKt)
        assertTrue("TopAppBar(" in pesquisaKt)
        assertTrue("titulo = \"Pesquisa de fontes\"" in pesquisaKt)
        assertTrue("titulo = \"Segunda opinião e auditoria\"" in pesquisaKt)
        assertTrue(".padding(innerPadding)" in pesquisaKt)
        assertTrue(".consumeWindowInsets(innerPadding)" in pesquisaKt)
        assertTrue(".imePadding()" in pesquisaKt)
        assertTrue("Modifier.semantics { heading() }" in pesquisaKt)
    }
}
