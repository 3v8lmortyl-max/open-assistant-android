const fs=require('fs');const d=require('path').join(__dirname,'..','src')+'/';
const code=fs.readFileSync(d+'util.js','utf8')+fs.readFileSync(d+'level.js','utf8')+';module.exports={LV};';
const m={exports:{}};new Function('module','exports',code)(m,m.exports);const {LV}=m.exports;
let s='    '+[...Array(LV.W)].map((_,x)=>x%10).join('')+'\n';
for(let z=0;z<LV.H;z++){s+=String(z).padStart(3)+' ';for(let x=0;x<LV.W;x++)s+=LV.g[z*LV.W+x];s+='\n';}
console.log(s);
