const fs=require('fs'),vm=require('vm');
const html=fs.readFileSync(process.argv[2],'utf8');
const get=id=>new RegExp('<script id="'+id+'">([\\s\\S]*?)</script>').exec(html)[1];
// 1) cálculo puro contra a referência independente (referencia.js)
const ctx={};vm.createContext(ctx);vm.runInContext(get('calculo'),ctx);
const casos={A:[100,0,0,300,60,4000,25,null],B:[20,1.45,60,300,60,4000,11,7019.084753],C:[20,1.45,60,100,60,4000,null,7019.084753],
 B_prod250:[20,1.45,60,250,60,4000,18,0],B_custo5000:[20,1.45,60,300,60,5000,12,0],B_ambos:[20,1.45,60,250,60,5000,24,0],B_juros0:[20,0,60,300,60,4000,8,4666.666667],B_entrada0:[0,1.45,60,300,60,4000,null,0]};
let ok=true;
for(const k in casos){const c=casos[k];const r=vm.runInContext('calcular('+JSON.stringify({entrada:c[0],taxa:c[1],prazo:c[2],prod:c[3],margem:c[4],custo:c[5]})+')',ctx);
 const bom=r.retorno===c[6]&&(c[7]===null||c[7]===0||Math.abs(r.parcela-c[7])<1e-5)&&r.serie.length===120&&r.serie.every(Number.isFinite);
 console.log(k,'retorno',r.retorno,'esperado',c[6],'parcela',r.parcela.toFixed(6),bom?'OK':'DIVERGE');ok=ok&&bom}
// 2) interface com DOM falso: precisa rodar sem erro e reagir à alteração
const campos={};for(const m of html.matchAll(/<input id="([^"]+)"[^>]* value="([^"]*)"/g))campos[m[1]]={value:m[2],ouvintes:[],addEventListener(t,f){this.ouvintes.push(f)}};
const outros={};const el=id=>campos[id]||(outros[id]=outros[id]||{textContent:'',className:'',innerHTML:'',firstChild:{setAttribute(){}}});
const dom={document:{getElementById:el,querySelectorAll:()=>Object.values(campos)}};vm.createContext(dom);
vm.runInContext(get('calculo')+get('interface'),dom);
console.log('campos',Object.keys(campos).length,'| c0:',outros['c0-retorno'].textContent,'| c1:',outros['c1-retorno'].textContent,'| c2:',outros['c2-retorno'].textContent);
campos['c1-prod'].value='250';campos['c1-prod'].ouvintes[0]();
console.log('c1 após produtividade 250:',outros['c1-retorno'].textContent);
campos['c0-custo'].value='-5';campos['c0-custo'].ouvintes[0]();
console.log('c0 com custo inválido:',outros['c0-retorno'].textContent);
console.log('svg tem NaN/Infinity:',/NaN|Infinity/.test(outros['grafico'].innerHTML));
process.exit(ok?0:1);
