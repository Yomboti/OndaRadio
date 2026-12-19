(function(root){
  "use strict";
  function isStale(attempt,currentAttempt){return attempt!==currentAttempt;}
  function retryDelay(retryCount){return Math.pow(2,Math.max(1,retryCount))*1000;}
  function isCurrentReader(reader,activeReader,generation,activeGeneration,selection,activeSelection){
    return !!reader&&reader===activeReader&&generation===activeGeneration&&selection===activeSelection;
  }
  function decideFailure(recovery,detail,retryCount,maxRetries,modeIndex,modeCount){
    if(!recovery||typeof recovery.getFailureAction!=="function") throw new TypeError("recovery policy is required");
    return recovery.getFailureAction(detail,retryCount,maxRetries,modeIndex,modeCount);
  }
  function nextVariant(pool,currentKey,keyOf){
    if(!Array.isArray(pool)||typeof keyOf!=="function") return null;
    const index=pool.findIndex(item=>keyOf(item)===currentKey);
    return index>=0 ? (pool[index+1]||null) : null;
  }
  function buildPlaylistVariants(station,firstUrl,alternateUrls){
    const seen=new Set();
    return [firstUrl].concat(Array.isArray(alternateUrls)?alternateUrls:[])
      .map(url=>String(url||"").trim())
      .filter(url=>{
        if(!/^https?:\/\//i.test(url)||seen.has(url)) return false;
        seen.add(url);return true;
      })
      .map(url=>Object.assign({},station,{url,url_resolved:url,_metadataUrl:url,_metadataUrlPending:false}));
  }
  function exhaustedMessage(station,detail){
    const name=station&&station.name?String(station.name):"esta emisora";
    const reason=detail?String(detail):"sin respuesta";
    return name+" no pudo reproducirse ("+reason+"). Prueba otra calidad o vuelve a intentarlo.";
  }
  const api={isStale,retryDelay,isCurrentReader,decideFailure,nextVariant,buildPlaylistVariants,exhaustedMessage};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaPlaybackCoordinator=api;
})(typeof globalThis!=="undefined"?globalThis:this);
