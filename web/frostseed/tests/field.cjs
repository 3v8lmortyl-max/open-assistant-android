const fs=require('fs');const d=require('path').join(__dirname,'..','src')+'/';
const code=fs.readFileSync(d+'util.js','utf8')+fs.readFileSync(d+'level.js','utf8')+';module.exports={LV};';
const m={exports:{}};new Function('module','exports',code)(m,m.exports);const {LV}=m.exports;
const W=LV.W,H=LV.H;
function field(ti){const dist=new Int32Array(W*H).fill(-1),q=[ti];dist[ti]=0;const NB=[[1,0],[-1,0],[0,1],[0,-1],[1,1],[1,-1],[-1,1],[-1,-1]];
for(let h=0;h<q.length;h++){const c=q[h],cx=c%W,cz=(c/W)|0;for(const[dx,dz]of NB){const ax=cx+dx,az=cz+dz;if(ax<0||az<0||ax>=W||az>=H)continue;const a=az*W+ax;if(dist[a]>=0||LV.solid[a])continue;
if(dx&&dz&&(LV.solid[cz*W+ax]||LV.solid[az*W+cx]||LV.kind[cz*W+ax]===2||LV.kind[az*W+cx]===2))continue;if(!LV.canStep(a,c,true))continue;dist[a]=dist[c]+(dx&&dz?3:2);q.push(a);}}return dist;}
const [tx,tz]=process.argv.slice(2).map(Number);
const f=field(tz*W+tx);
for(let z=Math.max(0,tz-8);z<Math.min(H,tz+10);z++){let s=String(z).padStart(3)+' ';for(let x=Math.max(0,tx-10);x<Math.min(W,tx+14);x++){const v=f[z*W+x];s+=(LV.solid[z*W+x]?'  ##':v<0?'  --':String(v).padStart(4));}console.log(s);}
console.log('fC/cC at 23,9:',LV.fC[9*W+23],LV.cC[9*W+23],'23,10:',LV.fC[10*W+23],LV.cC[10*W+23], ' 27,14:',LV.fC[14*W+27],LV.cC[14*W+27]);
