// Referência independente: fórmula fechada de payback para fluxos constantes + simulação por meses.
const V=350000;
function price(v,i,n){ i/=100; return i===0? v/n : v*i/(1-Math.pow(1+i,-n)); }
function cen(p){ // p: entrada%, taxa, prazo, prod, margem, custo
  const aporte=V*p[0]/100, fin=V-aporte, parc=(fin>0&&p[2]>0)?price(fin,p[1],p[2]):0, lucro=p[3]*p[4];
  const f1=lucro-p[5]-parc, f2=lucro-p[5];
  // fechada: fase 1 (n meses) depois fase 2
  let ret=null;
  const n=p[2];
  if(f1>0){ const t=Math.ceil(aporte/f1-1e-12); if(t<=Math.max(n,0)||n===0) ret=Math.max(t,1) }
  if(ret===null){ const acumN=-aporte+f1*n; if(f2>0){ const t=n+Math.ceil(-acumN/f2-1e-12); if(t<=120) ret=t } }
  // simulação
  let acc=-aporte, sim=null; for(let m=1;m<=120;m++){acc+=lucro-p[5]-(m<=n?parc:0); if(sim===null&&acc>=-1e-9) sim=m}
  return {aporte,fin,parc:+parc.toFixed(6),lucro,f1:+f1.toFixed(6),f2,ret,sim,acc120:+acc.toFixed(6),juros:+(parc*n-fin).toFixed(6),totalPago:+(aporte+parc*n).toFixed(6)};
}
const cs={A:[100,0,0,300,60,4000],B:[20,1.45,60,300,60,4000],C:[20,1.45,60,100,60,4000],
 B_prod250:[20,1.45,60,250,60,4000],B_custo5000:[20,1.45,60,300,60,5000],B_ambos:[20,1.45,60,250,60,5000],
 B_juros0:[20,0,60,300,60,4000],B_entrada0:[0,1.45,60,300,60,4000]};
for(const k in cs) console.log(k, JSON.stringify(cen(cs[k])));
console.log('pmt200k', price(200000,1.45,60), 'sac1', 200000/60+200000*0.0145, 'pmt0', price(120000,0,48));
console.log('consorcio', 200000*(1+0.16+0.02)/120);
