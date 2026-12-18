"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const vm=require("node:vm");
const source=fs.readFileSync("pwa-ui.js","utf8");

function fixture(){
  const listeners={};
  const elements={};
  const make=(id)=>{
    if(elements[id])return elements[id];
    const classes=new Set();
    return elements[id]={
      id,textContent:"",hidden:id==="pwaInstallBtn"||id==="retryBtn",disabled:false,
      attrs:{},classes,
      classList:{toggle(name,on){if(on)classes.add(name);else classes.delete(name)}},
      setAttribute(name,value){this.attrs[name]=value}
    };
  };
  const window={
    navigator:{onLine:true,standalone:false},
    document:{getElementById:make},
    matchMedia:()=>({matches:false}),
    addEventListener(name,callback){listeners[name]=callback}
  };
  vm.runInNewContext(source,{window});
  let activeSection="explore",loads=0;
  const messages=[];
  window.OndaPwaUi.init({load:()=>loads++,toast:m=>messages.push(m),getActiveSection:()=>activeSection});
  return {window,listeners,elements,make,messages,get loads(){return loads},setActiveSection(v){activeSection=v}};
}

test("PWA UI reports offline/online and exposes manual retry",()=>{
  const f=fixture();
  f.window.navigator.onLine=false;
  f.listeners.offline();
  assert.match(f.make("networkStatus").textContent,/Sin conexión/);
  assert.equal(f.loads,1);
  f.window.navigator.onLine=true;
  f.listeners.online();
  assert.match(f.make("networkStatus").textContent,/En línea/);
  assert.equal(f.make("retryBtn").hidden,false);
  f.make("retryBtn").onclick();
  assert.equal(f.loads,2);
});

test("PWA UI handles install prompt and installed event",async()=>{
  const f=fixture();
  const event={prevented:false,preventDefault(){this.prevented=true},prompt:async()=>{},userChoice:Promise.resolve({outcome:"accepted"})};
  f.listeners.beforeinstallprompt(event);
  assert.equal(event.prevented,true);
  assert.equal(f.make("pwaInstallBtn").hidden,false);
  await f.make("pwaInstallBtn").onclick();
  assert.equal(f.make("pwaInstallBtn").hidden,true);
  assert.match(f.make("pwaInstallInfo").textContent,/Instalación aceptada/);
  f.listeners.appinstalled();
  assert.match(f.make("pwaInstallInfo").textContent,/ya está instalada/);
  assert.ok(f.messages.some(message=>message.includes("instalada")));
});
