(function(root){
  "use strict";
  const FALLBACK_BASES=[
    "https://de1.api.radio-browser.info/json",
    "https://de2.api.radio-browser.info/json",
    "https://all.api.radio-browser.info/json",
    "https://nl1.api.radio-browser.info/json"
  ];
  function createRadioBrowserAdapter(options){
    const o=options||{};
    const fetchImpl=o.fetch||root.fetch;
    const storage=o.storage||null;
    const key=o.storageKey||"or_mpd36";
    const cache=Object.create(null);
    let alive=[],dead=[],bases=FALLBACK_BASES.slice();
    if(typeof fetchImpl!=="function") throw new TypeError("fetch es obligatorio");
    function timedFetch(url,timeoutMs){
      const controller=typeof root.AbortController==="function"?new root.AbortController():null;
      let timer=null;
      if(controller&&timeoutMs>0) timer=root.setTimeout(()=>controller.abort(),timeoutMs);
      return Promise.resolve().then(()=>fetchImpl(url,controller?{signal:controller.signal}:undefined))
        .finally(()=>{if(timer!==null)root.clearTimeout(timer)});
    }
    function applyMirrors(){
      const priority=alive.map(name=>"https://"+name+"/json");
      bases=priority.concat(FALLBACK_BASES.filter(url=>!priority.includes(url))).slice(0,6);
      if(storage){
        try{storage.setItem(key,JSON.stringify({alive,dead,at:Date.now()}))}catch(e){}
      }
      return getBases();
    }
    function getBases(){return bases.slice()}
    function restoreMirrors(){
      if(!storage)return;
      try{
        const saved=JSON.parse(storage.getItem(key)||"null");
        if(saved&&Array.isArray(saved.alive)){
          alive=saved.alive.filter(x=>typeof x==="string"&&/^[a-z0-9.-]+$/i.test(x));
          dead=Array.isArray(saved.dead)?saved.dead.filter(x=>typeof x==="string"):[];
          if(alive.length)applyMirrors();
        }
      }catch(e){}
    }
    async function probe(name){
      try{
        const response=await timedFetch("https://"+name+"/json/stations/topvote/1?hidebroken=true",3500);
        return !!response&&response.ok;
      }catch(e){return false}
    }
    async function refreshMirrors(){
      try{
        const response=await timedFetch(FALLBACK_BASES[0]+"/servers",6000);
        if(!response||!response.ok)return getBases();
        const list=await response.json();
        const names=[...new Set((Array.isArray(list)?list:[]).map(x=>x&&x.name).filter(x=>typeof x==="string"&&/^[a-z0-9.-]+$/i.test(x)))];
        if(!names.length)return getBases();
        const checked=await Promise.all(names.slice(0,6).map(async name=>[name,await probe(name)]));
        alive=checked.filter(x=>x[1]).map(x=>x[0]);
        dead=checked.filter(x=>!x[1]).map(x=>x[0]);
        if(!alive.length)alive=[names[0]];
        return applyMirrors();
      }catch(e){return getBases()}
    }
    async function request(path,timeoutMs){
      const tries=2;
      let lastError=null;
      for(let round=0;round<tries;round++){
        for(const base of bases){
          try{
            const response=await timedFetch(base+path,timeoutMs||7000);
            if(response&&response.ok)return await response.json();
            lastError=new Error(response?"HTTP "+response.status:"Respuesta vacía");
          }catch(error){lastError=error}
        }
        if(round+1<tries)await new Promise(resolve=>root.setTimeout(resolve,1500));
      }
      throw lastError||new Error("sin conexión");
    }
    async function getRealLink(station){
      const id=station&&(station.stationuuid||"");
      if(!id||/^(laut|soma|url)-/.test(id))return null;
      if(cache[id])return cache[id];
      try{
        const result=await request("/url/"+encodeURIComponent(id),6000);
        if(result&&result.ok&&result.url){cache[id]=result.url;return result.url}
      }catch(e){}
      return null;
    }
    restoreMirrors();
    return {request,refreshMirrors,getRealLink,getBases,restoreMirrors};
  }
  const api={createRadioBrowserAdapter,FALLBACK_BASES};
  if(typeof module!=="undefined"&&module.exports)module.exports=api;
  root.OndaRadioBrowser=api;
})(typeof globalThis!=="undefined"?globalThis:this);
