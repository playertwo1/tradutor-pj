package br.com.notefael.tradutorpj

/**
 * Geração sintética, sem rede, pelo mesmo caminho do release. Palavras no pedido simulam falhas: cota, offline,
 * divergente (fica bloqueado) e reparo (primeira resposta inválida, segunda válida). "simples" muda só a linguagem.
 */
fun geracaoDoBuild(pedido:String,provedor:String,cofre:Cofre,produto:String,opcoes:Opcoes):String{
 Thread.sleep(1800)
 val resposta=Ia{envio,_->
  if(pedido.contains("cota",true)&&provedor==GPT)throw Falha(429)
  // No ajuste, devolve os valores da revisão de origem que vieram no pedido.
  fun valor(nome:String,padrao:Double)=Regex("(?m)^$nome = ([0-9.E]+)$").find(pedido)?.groupValues?.get(1)?.toDouble()?:padrao
  val v=valor("valor",200000.0);val n=valor("prazo",120.0).toInt();val t=valor("taxa",16.0);val r=valor("reserva",2.0)
  val errado=pedido.contains("divergente",true)||pedido.contains("reparo",true)&&!envio.contains("Diagnóstico:")
  val parcela=if(errado)0.0 else Math.round((resultadoEsperado(produto,v,n,t,r)?:0.0)*100)/100.0
  val mensagem=if(pedido.contains("simples",true))"Conta simplificada." else "Cenário de teste."
  """{"valor":$v,"prazo":$n,"taxa":$t,"reserva":$r,"lance":${valor("lance",20.0)},"explicacao":"$mensagem","risco":"Lance sem garantia.","fonte":"Exemplo fictício","formula":"v*(1+i+r)/n","calculo":"Exemplo sintético","resultado":$parcela}"""
 }
 return solicitar(pedido,produto,"teste",resposta,opcoes){
  if(pedido.contains("offline",true))throw java.io.IOException()
  "Simulação local"
 }
}
