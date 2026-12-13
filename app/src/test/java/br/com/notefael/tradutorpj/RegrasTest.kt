package br.com.notefael.tradutorpj
import org.junit.Test
import org.junit.Assert.*

class RegrasTest {
 @Test fun pedidoPermitido(){
  assertEquals(42,protegido("Consórcio R$ 200.000,00 em 120 meses, 16% para Padaria Silva"){42})
 }
 @Test fun rascunho(){
  val f=Ficha(grupo="teste",produto="Consórcio",cliente="Exemplo",versao=1,dados="{}")
  assertThrows(IllegalArgumentException::class.java){f.verificar()}
  f.copy(aprovada=true).verificar()
 }
}
