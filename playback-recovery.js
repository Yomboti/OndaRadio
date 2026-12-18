(function(root){
  "use strict";
  function categorizeMediaError(code){
    return ({1:"desconocido",2:"red",3:"codec no soportado",4:"formato no soportado"})[code]||"desconocido";
  }
  function categorizePlayError(error){
    const name=error&&error.name;
    if(name==="NotAllowedError") return "autoplay";
    if(name==="NotSupportedError") return "formato no soportado";
    if(name==="AbortError"||name==="NetworkError") return "red";
    return name||"desconocido";
  }
  function isNetworkFailure(detail){
    return detail==="red"||detail==="timeout 15s"||/network/i.test(String(detail||""));
  }
  function createModePlan(station,httpsPage){
    const url=(station&&(station.url_resolved||station.url))||"";
    if(!url) return [];
    const hls=station.hls===1||/\.m3u8($|[?#])/i.test(url);
    const pair=(target,https)=>hls
      ?[{kind:"hls",url:target,https:!!https},{kind:"direct",url:target,cors:false,https:!!https}]
      /* El audio no necesita CORS para sonar. Probar primero sin CORS evita que
         un servidor sin ACAO se confunda con una caída de red y consuma reintentos. */
      :[{kind:"direct",url:target,cors:false,https:!!https},{kind:"direct",url:target,cors:true,https:!!https}];
    const modes=pair(url,false);
    if(httpsPage&&/^http:/i.test(url)) modes.push(...pair(url.replace(/^http:/i,"https:"),true));
    return modes;
  }
  function getFailureAction(detail,retryCount,maxRetries,modeIndex,modeCount){
    if(detail==="autoplay") return "stop";
    if(isNetworkFailure(detail)&&retryCount<maxRetries) return "retry";
    if(modeIndex+1<modeCount) return "next-mode";
    return "next-variant";
  }
  const api={categorizeMediaError,categorizePlayError,isNetworkFailure,createModePlan,getFailureAction};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaPlaybackRecovery=api;
})(typeof globalThis!=="undefined"?globalThis:this);
