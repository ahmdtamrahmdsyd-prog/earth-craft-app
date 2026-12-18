(()=>{
'use strict';
let ls=null;
try{ls=window.localStorage}catch(e){}
if(ls){
const SP=Storage.prototype,rawSet=SP.setItem,rawGet=SP.getItem,rawRem=SP.removeItem;
const LIMIT=4000,DELAY=1500,pend=new Map();
let timer=0;
function flush(){
timer=0;
for(const [k,v] of pend){try{rawSet.call(ls,k,v)}catch(e){}}
pend.clear();
}
function schedule(){
if(timer)return;
timer=setTimeout(()=>{
timer=0;
if(window.requestIdleCallback)requestIdleCallback(flush,{timeout:3000});else flush();
},DELAY);
}
SP.setItem=function(k,v){
if(this!==ls)return rawSet.call(this,k,v);
k=String(k);v=String(v);
if(v.length<LIMIT&&!pend.has(k))return rawSet.call(this,k,v);
pend.set(k,v);
schedule();
};
SP.getItem=function(k){
if(this===ls){k=String(k);if(pend.has(k))return pend.get(k)}
return rawGet.call(this,k);
};
SP.removeItem=function(k){
if(this===ls)pend.delete(String(k));
return rawRem.call(this,k);
};
const now=()=>{if(timer){clearTimeout(timer);timer=0}flush()};
document.addEventListener('visibilitychange',()=>{if(document.hidden)now()});
addEventListener('pagehide',now);
addEventListener('beforeunload',now);
}
if(window.requestIdleCallback){
const si=window.setInterval;
window.setInterval=function(fn,ms,...a){
if(typeof fn!=='function'||!(ms>=2000))return si.call(this,fn,ms,...a);
let busy=false;
return si.call(this,function(){
if(busy)return;
busy=true;
requestIdleCallback(()=>{
busy=false;
try{fn.apply(window,a)}catch(e){console.error(e)}
},{timeout:Math.min(1500,ms/2)});
},ms);
};
}
const AC=window.AudioContext||window.webkitAudioContext;
if(AC&&AC.prototype.createOscillator){
const co=AC.prototype.createOscillator,MAX=36;
let live=0;
const p={value:0};
for(const m of ['setValueAtTime','linearRampToValueAtTime','exponentialRampToValueAtTime','setTargetAtTime','cancelScheduledValues','setValueCurveAtTime','cancelAndHoldAtTime'])p[m]=()=>p;
const stub=()=>({type:'sine',frequency:p,detune:p,onended:null,connect:n=>n,disconnect(){},start(){},stop(){},addEventListener(){},removeEventListener(){}});
AC.prototype.createOscillator=function(){
if(live>=MAX)return stub();
const o=co.call(this);
live++;
let done=false;
const dec=()=>{if(!done){done=true;live--}};
o.addEventListener('ended',dec);
setTimeout(dec,12000);
return o;
};
}
const gc=HTMLCanvasElement.prototype.getContext;
HTMLCanvasElement.prototype.getContext=function(t,...a){
const c=gc.call(this,t,...a);
if(c&&!this._ecLost&&/webgl/.test(t)){
this._ecLost=1;
this.addEventListener('webglcontextlost',e=>e.preventDefault());
}
return c;
};
if(/[?&]perf=1/.test(location.search)){
const d=document.createElement('div');
d.style.cssText='position:fixed;left:6px;bottom:6px;z-index:99999;padding:3px 8px;border-radius:8px;background:#000a;color:#6f6;font:12px monospace;pointer-events:none';
document.addEventListener('DOMContentLoaded',()=>document.body.append(d));
let last=0,frames=0,worst=0,t0=0;
const loop=t=>{
if(last){const dt=t-last;if(dt<1000&&dt>worst)worst=dt;frames++}
last=t;
if(!t0)t0=t;
if(t-t0>1000){d.textContent=Math.round(frames*1000/(t-t0))+' fps | worst '+Math.round(worst)+' ms';frames=0;worst=0;t0=t}
requestAnimationFrame(loop);
};
requestAnimationFrame(loop);
}
})();
