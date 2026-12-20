
"use strict";
const $=s=>document.querySelector(s);
/* ===== Paso36: clon del mecanismo interno de RadioDroid (APK analizado completo) =====
   MPDServersRepository: pide /json/servers, clasifica vivos/muertos, cachea la lista en
   localStorage (or_mpd36), refresca al abrir y cada 15 min, y SIEMPRE cae a de1 si todo falla.
   GetRealLinkAndPlayTask: json/url/<uuid> antes de reproducir (Paso35, aqui cacheado).
   IcyDataSource (ExoPlayer): lee Icy-MetaData + icy-name/genre/br/metaint del flujo;
   en web = nuestro lector fetch+buffer sobre la SENAL YA RESUELTA, con las mismas cabeceras.
   TrackMetadataSearcher: API de la emisora -> ICY -> status-json -> currentsong -> caratula
   iTunes/Deezer (en Android: Last.fm). Todo esto es la BASE de la APK pendiente: la misma
   maquina, cambiando en Android el lector web por ExoPlayer+IcyDataSource nativo. */
const radioBrowser=window.OndaRadioBrowser.createRadioBrowserAdapter({
  fetch:window.fetch.bind(window),
  storage:window.localStorage
});
radioBrowser.refreshMirrors();
window.setInterval(()=>radioBrowser.refreshMirrors(),15*60*1000);
async function getRealLink36(st){return radioBrowser.getRealLink(st);}
const store=window.OndaStateStore.createJsonStore(window.localStorage);
const stationState=window.OndaStationState.createStationState(store);

let stations=[],countries=[],siblingList=null,bestQualityPref=store.get("or_bestq",false),qualityTarget=Number(store.get("or_quality",0))||0,favs=stationState.loadFavorites(),genre="",botUser=store.get("or_bot",""),current=null,currentIdx=-1,shownOnlyFavs=false,songInfo=null,songPoll=null,sleepTimer=null,sleepEnd=0,recorder=null,recChunks=[],recStream=null,previewAudio=null,stationSelectionGeneration=0,songLookupGeneration=0,artworkGeneration=0;
const audio=$("#player");
if(![0,64,128,192,256].includes(qualityTarget))qualityTarget=0;
if($("#qualitySel"))$("#qualitySel").value=String(qualityTarget);
function qualityInRange(st,target){return window.OndaQualityPolicy.matches(effBitrate(st),target==null?qualityTarget:target,10)}
function filterQualityVariants(list,target){return window.OndaQualityPolicy.filter(list,target==null?qualityTarget:target,effBitrate,10)}

/* ===== Paso46: motor de reproduccion clon fiel de la web de Radio Browser (verificado en su main.js: bg=15e3, bc=3, _g=2, funcion Dg + PlayerService) =====
   Como RB: startDirect crea un Audio NUEVO por intento (crossOrigin puesto ANTES de src solo en el modo CORS, que en RB es el PRIMERO);
   startHls usa un <video> dedicado con hls.js y carga la fuente en MEDIA_ATTACHED; timeout de conexion 15 s; reintentos de red del mismo
   paso hasta 3 veces (2s/4s/8s); al agotar pasos, reproductor externo. El <audio id=player> de esta pagina queda fuera del camino. */
let _rbAttempt=0, _rbTimer=null, _rbModes=[], _rbModeIdx=0, _rbNetRetry=0, _rbRetryTimer=null, _rbNextTimer=null;
let _rbAudio=null, _rbHls=null, _rbVideo=null; /* Paso46: clon fiel de Radio Browser — Audio NUEVO por intento (startDirect) y <video> dedicado para HLS (startHls). El <audio id=player> de la pagina queda fuera del camino de reproduccion. */
const RB_CONNECT_TIMEOUT=15000, RB_MAX_RETRY=3, RB_HLS_MEDIA_RETRY=2; /* bg=15e3, bc=3, _g=2 en main.js */
function _rbE(tag){ const el=$("#songArtist"); if(el) el.textContent=tag; }
const _rbDiag=[]; /* Paso48-web: diagnostico compartible en la web (mismo principio que Android: sin URLs completas ni credenciales; sesion en memoria, max 300) */
function _rbDiagClean(s){ return String(s==null?"":s).replace(/https?:\/\/\S+/gi,"<url>").replace(/\b(stationuuid|uuid)=\S+/gi,"$1=<uuid>"); }
function rbLog(){
  try{ console.log("[OndaRadio Player]", ...arguments); }catch(e){}
  try{
    const msg=Array.prototype.map.call(arguments,function(a){ return _rbDiagClean(a&&a.message?a.name+": "+a.message:a); }).join(" ");
    _rbDiag.push(new Date().toISOString()+" | "+msg); if(_rbDiag.length>300) _rbDiag.shift();
    const v=$("#diagView"); if(v) v.textContent=_rbDiag.join("\n");
    const el=$("#songArtist"); if(el&&arguments.length) el.dataset.rbLog=String(arguments[0]);
  }catch(e){}
}
function rbDiagText(){
  return ["OndaRadio web diagnostico","cuando="+new Date().toISOString(),"ua="+((navigator.userAgent||"").slice(0,160)),"sesion=in-memory (sin URLs de senal ni credenciales)","---"].concat(_rbDiag.length?_rbDiag:["sin eventos aun"]).join("\n");
}
function rbDiagRender(){ try{ const v=$("#diagView"); if(v) v.textContent=_rbDiag.length?_rbDiag.join("\n"):"Todavía no hay eventos de reproducción en esta sesión."; }catch(e){} }
function rbDiagShare(){
  const txt=rbDiagText();
  if(navigator.share){ navigator.share({title:"OndaRadio diagnostico",text:txt}).catch(()=>{}); return; }
  try{ if(navigator.clipboard&&navigator.clipboard.writeText){ navigator.clipboard.writeText(txt).then(()=>toast("Log copiado — pegalo en el chat 📋")).catch(()=>toast("Copia el texto del panel de Diagnostico")); return; } }catch(e){}
  toast("Copia el texto del panel de Diagnostico");
}
let _rbUserPaused=false; /* Paso48-web: pausa pedida por el usuario (ver togglePlay) */
try{ rbLog("diag init (Paso48-web v13)"); }catch(e){} /* Paso48-web v13: el log nunca nace vacio; si esto falta en pantalla, el app.js cargado es viejo (cache PWA) */
function clearRbTimers(){
  clearTimeout(_rbTimer); _rbTimer=null;
  clearTimeout(_rbRetryTimer); _rbRetryTimer=null;
  clearTimeout(_rbNextTimer); _rbNextTimer=null;
}
function releaseMedia46(){
  /* RB releaseMedia(): limpia handlers, pausa, quita src y destruye HLS; aqui ademas timers. */
  clearRbTimers();
  if(_rbAudio){ const a=_rbAudio; _rbAudio=null; try{ a.onerror=null; a.onplaying=null; a.onwaiting=null; a.pause(); a.removeAttribute("src"); try{a.load()}catch(e){} }catch(e){} }
  if(_rbHls){ try{ _rbHls.destroy(); }catch(e){} _rbHls=null; }
  if(_rbVideo){ const v=_rbVideo; _rbVideo=null; try{ v.onerror=null; v.onplaying=null; v.onwaiting=null; v.pause(); v.removeAttribute("src"); try{v.load()}catch(e){} if(v.parentNode) v.parentNode.removeChild(v); }catch(e){} }
  try{ audio.onerror=null; audio.onplaying=null; audio.onwaiting=null; audio.pause(); audio.removeAttribute("src"); try{audio.load()}catch(e){} }catch(e){}
}
function categorize46(code){ return window.OndaPlaybackRecovery.categorizeMediaError(code); }
function categorizePlay46(err){
  /* Paso48-web: AbortError = play() interrumpido por nuestro propio load()/pause() al cambiar de modo.
     No es un fallo de red: se etiqueta "abortada" y failStep46 lo ignora (el intento vigente ya manda).
     La clasificacion pura en playback-recovery.js no se toca (sus pruebas la fijan como "red"). */
  if(err&&err.name==="AbortError") return "abortada";
  return window.OndaPlaybackRecovery.categorizePlayError(err);
}
function isNetDetail46(d){ return window.OndaPlaybackRecovery.isNetworkFailure(d); }
function rbModesFor46(st){
  /* La política pura de modos vive en playback-recovery.js; no se inventan hosts. */
  const modes=window.OndaPlaybackRecovery.createModePlan(
    st, typeof location!=="undefined" && location.protocol==="https:"
  );
  rbLog("ways:", modes.map(m=>m.kind+(m.cors?" CORS":"")+(m.https?" https":"")).join(" -> "));
  return modes;
}
function finishPlaybackFailure46(message, st){
  /* Un fallo terminal debe dejar el motor en reposo real: sin modos antiguos,
     sin reintentos pendientes y con la interfaz sincronizada con el audio. */
  clearRbTimers();
  _rbModes=[]; _rbModeIdx=0; _rbNetRetry=0;
  releaseMedia46();
  rbSyncUi46(false);
  if(stationState&&current)stationState.savePlaybackState(current,false);
  if(message){_rbE(message);toast(message);}
}
function failStep46(att, st, modes, idx, detail){
  if(detail==="abortada") return; /* Paso48-web: AbortError propio (interrumpe releaseMedia/load) — no es fallo de red */
  if(window.OndaPlaybackCoordinator.isStale(att,_rbAttempt)) return;
  /* Ignora eventos de audio pertenecientes a emisoras/intentos anteriores. */
  if(att!==_rbAttempt) return;
  _rbAttempt++;
  clearRbTimers();
  rbLog("failed:", detail, "station:",st&&st.stationuuid||st&&st.name,
    "attempt:",att,"mode:",idx,"/",modes.length,
    modes[idx]&&modes[idx].kind, modes[idx]&&modes[idx].url);
  const action=window.OndaPlaybackCoordinator.decideFailure(window.OndaPlaybackRecovery,detail,_rbNetRetry,RB_MAX_RETRY,idx,modes.length);
  if(action==="stop"){
    finishPlaybackFailure46("Toca ▶ para volver a intentar",st);
    return;
  }
  if(action==="retry" && modes[idx] && modes[idx].cors && idx+1<modes.length){
    _rbNetRetry=0; runStep46(st, modes, idx+1); return; /* Paso48-web: sin cabeceras CORS, reintentar el mismo modo 3 veces deja el Play muerto ~1 min */
  }
  if(action==="retry"){
    _rbNetRetry++;
    const wait=window.OndaPlaybackCoordinator.retryDelay(_rbNetRetry);
    _rbE("Red ocupada — reintentando en "+(wait/1000)+"s ("+_rbNetRetry+"/"+RB_MAX_RETRY+")…");
    releaseMedia46();
    const att2=_rbAttempt;
    _rbRetryTimer=setTimeout(()=>{ if(att2===_rbAttempt) runStep46(st, modes, idx); }, wait);
    return;
  }
  _rbNetRetry=0;
  if(action==="next-mode"){ runStep46(st, modes, idx+1); return; }
  /* La URL agotó sus modos: probar otra variante real de la misma emisora. */
  if(!runStep46NextVariant47(st)){
    const message=window.OndaPlaybackCoordinator.exhaustedMessage(st,detail);
    finishPlaybackFailure46(message,st);
  }
}
function runStep46NextVariant47(st){
  try{
    const pool=filterQualityVariants(siblingList||[]); if(!pool.length||!current) return false;
    const curKey=streamKey(st.url_resolved||st.url||"");
    const nxt=window.OndaPlaybackCoordinator.nextVariant(
      pool,curKey,s=>streamKey(s.url_resolved||s.url||"")
    );
    if(nxt && streamKey(nxt.url_resolved||nxt.url)!==curKey){
      rbLog("next variant:", nxt.url_resolved||nxt.url);
      stopIcyReader();
      current=Object.assign({},current,nxt,{_metadataUrl:nxt.url_resolved||nxt.url,_metadataUrlPending:false});
      renderQuality();
      const miniSub=$("#miniSub");if(miniSub)miniSub.textContent=(flag(current.countrycode)+" "+(current.country||""))+" · "+(current.codec||"")+" "+(current.bitrate||"—")+" kbps";
      startIcyReader(current._metadataUrl);pollSong();
      _rbModes=[]; _rbModeIdx=0; _rbNetRetry=0;
      const att=++_rbAttempt; clearTimeout(_rbNextTimer);
      _rbNextTimer=setTimeout(()=>{ if(att===_rbAttempt) playStationRB46(current); },350);
      return true;
    }
  }catch(e){}
  return false;
}
function rbActiveEl(){ return _rbVideo||_rbAudio||audio; } /* Paso46: elemento que suena de verdad (directo o HLS) */
function rbIsPlaying(){ const a=rbActiveEl(); return a&&!a.paused&&!a.ended&&a.readyState>=2; }
function rbSyncUi46(playing){
  try{
    $("#playBtn").textContent=playing?"⏸":"▶"; $("#miniPlay").textContent=playing?"⏸":"▶";
    $("#playBtn").classList.toggle("is-playing", !!playing);
    $("#miniPlay").classList.toggle("is-playing", !!playing);
    $("#playBtn").setAttribute("aria-label",playing?"Pausar":"Reproducir");
    $("#miniPlay").setAttribute("aria-label",playing?"Pausar":"Reproducir");
    /* Paso51: barritas solo en la emisora que suena, nunca en todas */
    document.querySelectorAll(".st.live").forEach(function(el){ el.classList.toggle("playing-eq", !!playing); });
  }catch(e){}
}
function onSound46(st){
  clearTimeout(_rbTimer); _rbTimer=null;
  _rbNetRetry=0;
  _rbE("♪ "+(st&&st.name?st.name:"En vivo"));
  rbLog("playing:", st&&st.name);
  rbSyncUi46(true);
  if(stationState&&current)stationState.savePlaybackState(current,true);
  /* los modos quedan cerrados: el listener global de error vuelve a vigilar caidas posteriores */
  _rbModes=[]; _rbModeIdx=0;
}
function startDirect46(st, mode, att, fail){
  try{
    const attempt=window.OndaWebPlaybackEngine.createDirectAudio({
      url:mode.url,
      cors:!!mode.cors,
      onPlaying:()=>{if(att===_rbAttempt)onSound46(st);},
      onPause:()=>{if(att===_rbAttempt&&_rbUserPaused){rbSyncUi46(false);if(stationState&&current)stationState.savePlaybackState(current,false);}},
      onWaiting:()=>{if(att===_rbAttempt){const el=$("#songArtist");if(el&&!/♪|suena|no dice/i.test(el.textContent))el.textContent="Conectando con la emisora…";}},
      onError:(error,element)=>{if(att===_rbAttempt){rbLog("audio media error",error&&error.code,error&&error.message,"networkState",element&&element.networkState,"readyState",element&&element.readyState,"src",element&&element.currentSrc);fail(categorize46(error?error.code:0));}},
      onPlayRejected:error=>{if(att===_rbAttempt){rbLog("audio play rejected",error&&error.name,error&&error.message);fail(categorizePlay46(error));}}
    });
    _rbAudio=attempt.element;
    attempt.start();
  }catch(e){rbLog("startDirect exception",e&&e.message);fail("desconocido");}
}
function ensureHlsVideo46(){
  /* RB init(video): un <video> persistente recibido del componente; aqui se crea uno oculto reutilizable SOLO para HLS. */
  let v=_rbVideo||document.getElementById("rbHlsVideo");
  if(!v){
    v=document.createElement("video");
    v.id="rbHlsVideo";
    v.setAttribute("playsinline","");
    v.muted=false; /* Paso47: HLS debe sonar. El toque en la emisora es el gesto que autoriza audio; muted=true dejaba Groove Salad HLS mudo. */
    v.style.display="none";
    document.body.appendChild(v);
  }
  _rbVideo=v;
  return v;
}
function startHls46(st, mode, att, fail){
  if(!window.Hls||!window.Hls.isSupported()){fail("formato no soportado");return;}
  const v=ensureHlsVideo46();
  if(!v){fail("desconocido");return;}
  try{
    _rbHls=window.OndaWebPlaybackEngine.createHlsPlayback({
      Hls:window.Hls,
      video:v,
      url:mode.url,
      isCurrent:()=>att===_rbAttempt,
      categorizeMediaError:categorize46,
      maxMediaRetries:RB_HLS_MEDIA_RETRY,
      onPlaying:()=>{if(att===_rbAttempt)onSound46(st);},
      onPause:()=>{if(att===_rbAttempt&&_rbUserPaused){rbSyncUi46(false);if(stationState&&current)stationState.savePlaybackState(current,false);}},
      onWaiting:()=>{if(att===_rbAttempt){const el=$("#songArtist");if(el&&!/♪|suena|no dice/i.test(el.textContent))el.textContent="Conectando con la emisora…";}},
      onError:detail=>{if(att===_rbAttempt){rbLog("HLS error",detail);fail(detail);}},
      onPlayRejected:error=>{if(att===_rbAttempt){rbLog("HLS play rejected",error&&error.name,error&&error.message);const kind=categorizePlay46(error);fail(kind==="autoplay"?kind:"formato no soportado");}}
    });
    _rbVideo=v;
  }catch(e){rbLog("startHls exception",e&&e.message);fail("desconocido");}
}
function runStep46(st, modes, idx){
  /* RB runStep: releaseMedia(); r=++attempt; timeout bg; kind hls->startHls else startDirect; external->window.open */
  releaseMedia46();
  const att=++_rbAttempt;
  const mode=modes[idx];
  if(!mode){
    finishPlaybackFailure46("Error de señal — esta emisora no respondió en ningún modo. En ⋮ → Enlaces puedes abrirla a mano ↗",st);
    return;
  }
  _rbModes=modes; _rbModeIdx=idx;
  rbLog("runStep mode="+(idx+1)+"/"+modes.length+" kind="+mode.kind+(mode.cors?" CORS":"")+(mode.https?" https":"")); /* Paso48-web: diagnostico sin URL */
  _rbE(idx===0 ? "Conectando con la emisora…" : ("Probando otro modo… ("+(idx+1)+"/"+modes.length+")"));
  rbSyncUi46(false); /* Paso48-web: mientras conecta, ▶ (tocarlo para) y no un ⏸ falso */
  if(mode.kind==="external"){ /* Paso47: inalcanzable (nadie empuja este kind); no se abre nada automaticamente */ _rbModes=[]; return; }
  const fail=(detail)=>failStep46(att, st, modes, idx, detail);
  clearTimeout(_rbTimer);
  _rbTimer=setTimeout(()=>fail("timeout 15s"), RB_CONNECT_TIMEOUT);
  if(mode.kind==="hls") startHls46(st, mode, att, fail);
  else startDirect46(st, mode, att, fail);
}
function playStationRB46(st){
  /* RB startPlaybackProcess: stopAll(); currentRetry=0; validate; modes=Dg(st, httpsPage); runStep(0). */
  _rbAttempt++; clearRbTimers(); releaseMedia46();
  _rbNetRetry=0;
  if(!st||!(st.url_resolved||st.url)){ _rbE("Sin señal para reproducir"); return; }
  try{ new URL(st.url_resolved||st.url); }catch(e){ _rbE("Señal inválida: "+(st.url_resolved||st.url)); return; }
  const modes=rbModesFor46(st);
  if(!modes.length){ _rbE("Sin señal para reproducir"); return; }
  runStep46(st, modes, 0);
}
function playWithModes39(urlOrSt, selection){
  if(selection==null) selection=++stationSelectionGeneration;
  const isCurrentSelection=()=>selection===stationSelectionGeneration;
  /* Paso46: entrada unica del motor. Acepta estacion (preferido) o URL/playlist:
     una .pls/.m3u se resuelve primero (nunca va a <audio>); el resto va directo a los modos RB. */
  if(urlOrSt && typeof urlOrSt==="object"){
    const u=urlOrSt.url_resolved||urlOrSt.url||"";
    if(/\.(pls|m3u)($|[?#])/i.test(u) && !/\.m3u8($|[?#])/i.test(u)){
      _rbE("Resolviendo la señal…");
      resolveStreamUrl(u).then(r=>{
        if(!isCurrentSelection())return;
        if(!r||!r.url||/\.(pls|m3u)([?#]|$)/i.test(r.url)){
          _rbE("No se pudo resolver la lista de señales.");
          toast("No se pudo resolver la lista de señales de esta emisora.");
          return;
        }
        const u2=r.url;
        if(r.alternates&&r.alternates.length&&current&&(!siblingList||siblingList.length<=1)){
          siblingList=window.OndaPlaybackCoordinator.buildPlaylistVariants(current,u2,r.alternates).map(v=>{const _m=/-(\d+)-(mp3|aac)\b/i.exec(v.url||"");return Object.assign(v,{bitrate:_m?parseInt(_m[1],10):current.bitrate})});
          renderQuality();
        }
        playStationRB46(Object.assign({}, urlOrSt, {url_resolved:u2, url:u2}));
      }).catch(()=>{if(!isCurrentSelection())return;_rbE("No se pudo resolver la lista de señales.");toast("No se pudo resolver la lista de esta emisora.");});
      return;
    }
    playStationRB46(urlOrSt);
    return;
  }
  const u=String(urlOrSt||"");
  if(/\.(pls|m3u)($|[?#])/i.test(u) && !/\.m3u8($|[?#])/i.test(u)){
    _rbE("Resolviendo la señal…");
    resolveStreamUrl(u).then(r=>{
      if(!isCurrentSelection())return;
      if(!r||!r.url||/\.(pls|m3u)([?#]|$)/i.test(r.url)){
        _rbE("No se pudo resolver la lista de señales.");
        toast("No se pudo resolver la lista de esta emisora.");
        return;
      }
      playStationRB46({name:(current&&current.name)||"Radio", url_resolved:r.url, url:r.url, codec:(current&&current.codec)||"", bitrate:(current&&current.bitrate)||0, stationuuid:(current&&current.stationuuid)||""});
    }).catch(()=>{_rbE("No se pudo resolver la lista de señales.");toast("No se pudo resolver la lista de esta emisora.");});
    return;
  }
  playStationRB46({name:(current&&current.name)||"Radio", url_resolved:u, url:u, codec:(current&&current.codec)||"", bitrate:(current&&current.bitrate)||0, stationuuid:(current&&current.stationuuid)||""});
}
/* sin crossOrigin: la reproducción manda; el EQ es opcional */
try{audio.removeAttribute("crossorigin");audio.crossOrigin=null}catch(e){} /* Paso38 limpieza de arranque */
function toast(m){const t=$("#toast");t.textContent=m;t.classList.add("show");clearTimeout(t._h);t._h=setTimeout(()=>t.classList.remove("show"),2600)}
async function api(path,timeoutMs){return radioBrowser.request(path,timeoutMs||7000)}
function flag(cc){if(!cc||cc.length!==2)return"🌐";return cc.toUpperCase().split("").map(c=>String.fromCodePoint(127397+c.charCodeAt(0))).join("")}
function quality(b){if(!b)return["Sin dato",""];if(b>=256)return["Excelente · "+b+" kbps","q2"];if(b>=192)return["Alta · "+b+" kbps","q1"];if(b>=128)return["Buena · "+b+" kbps",""];if(b>=64)return["Media · "+b+" kbps","q3"];return["Baja · "+b+" kbps","q4"]}
const GENRES=[["","🎧 Todos"],["pop","Pop"],["salsa","Salsa"],["reggaeton","Reguetón"],["bachata","Bachata"],["merengue","Merengue"],["rock","Rock"],["dance","Dance"],["electronic","Electrónica"],["house","House"],["jazz","Jazz"],["blues","Blues"],["reggae","Reggae"],["hip-hop","Hip-Hop"],["classical","Clásica"],["cumbia","Cumbia"],["tango","Tango"],["flamenco","Flamenco"],["romantica","Romántica"],["80s","Años 80"],["90s","Años 90"],["chillout","Chillout"],["lounge","Lounge"],["metal","Metal"],["indie","Indie"],["fav","❤️ Favoritos"]];
function buildGenres(){$("#genreChips").innerHTML=GENRES.map(g=>`<button type="button" class="chip${g[0]===genre?" on":""}" data-g="${g[0]}">${g[1]}</button>`).join("");document.querySelectorAll("#genreChips .chip").forEach(c=>c.onclick=()=>{genre=c.dataset.g;shownOnlyFavs=(genre==="fav");buildGenres();load()})}
var KEEP_COUNTRIES=[/* Paso50: solo 26 paises elegidos por el usuario (2026-12-19) */"The United States Of America","Germany","France","Brazil","The Russian Federation","The United Kingdom Of Great Britain And Northern Ireland","Mexico","Spain","Canada","Colombia","Argentina","Chile","Belgium","Peru","Bolivarian Republic Of Venezuela","Uruguay","The Dominican Republic","Bolivia","Paraguay","Honduras","El Salvador","Guatemala","Panama","Nicaragua","Costa Rica","Puerto Rico"];
function keepStationCountry(s){var c=(s&&s.country||"").trim();if(!c)return false;if(KEEP_COUNTRIES.indexOf(c)>=0)return true;var low=c.toLowerCase();for(var i=0;i<KEEP_COUNTRIES.length;i++){if(low.indexOf(KEEP_COUNTRIES[i].toLowerCase())>=0)return true}return false}
async function loadCountries(){try{countries=await api("/countries?hidebroken=true&order=stationcount&reverse=true");countries=countries.filter(c=>!window.OndaContentPolicy.isExcludedCountry({country:c.name,countrycode:c.iso_3166_1})&&KEEP_COUNTRIES.indexOf(c.name)>=0);const sel=$("#countrySel");sel.innerHTML='<option value="">🌍 Todos los países</option>'+countries.map(c=>`<option value="${escapeHtml(c.name)}">${flag(c.iso_3166_1)} ${escapeHtml(c.name)} (${Number(c.stationcount)||0})</option>`).join("")}catch(e){}}
function currentParams(){return window.OndaCatalogQuery.buildCatalogQuery({query:$("#q").value,country:$("#countrySel").value,genre:genre,sort:$("#sortSel").value,qualityTarget:qualityTarget})}

/* ===== Paso27: servidores alternativos (si Radio Browser se cae 503/timeout) =====
   Orden POR CANTIDAD: 1) Radio Browser (69.456) de1/de2/all/nl1
          2) laut.fm stations (17.162, CORS *)
          3) SomaFM channels.json (51 canales, CORS *)
   Solo se usan si el principal falla: es escaneo real de otros servidores, no lista fija. */
async function fetchJSON(url,ms){
  const ctl=("AbortController"in window)?new AbortController():null; let h=null;
  if(ctl){try{h=setTimeout(()=>ctl.abort(),ms||9000)}catch(e){}}
  try{const r=await fetch(url,ctl?{signal:ctl.signal}:undefined); if(h)clearTimeout(h); if(!r.ok)throw new Error(r.status); return await r.json()}
  catch(e){if(h)clearTimeout(h); throw e}
}
/* SomaFM: conservar exactamente la playlist oficial que entrega channels.json.
   Sus entradas FileN contienen servidores reales; no construir hosts ni variantes ice*.
   El resolver convierte la playlist en la señal directa y sus alternativas verificadas. */
function somaPlsUrl(pl){ return (pl&&pl.url)||""; }

/* Política común: solo música; bloquea también cualquier señal con temática religiosa. */
function isNonMusicStation(s){
  return !window.OndaStationModel || !window.OndaStationModel.isPlayableStation(s);
}
function qtext(){try{return ($("#q")&&$("#q").value)||""}catch(e){return ""}}
async function loadAltStations(q,genreSel){
  return window.OndaStationAdapters.fetchFallbackStations({
    fetchJson:fetchJSON,
    query:q,
    isPlayableStation:station=>window.OndaStationModel.isPlayableStation(station)
  });
}
async function load(){
  const list=$("#list");
  const retryButton=$("#retryBtn");if(retryButton)retryButton.hidden=true;
  if(!navigator.onLine&&!shownOnlyFavs){
    $("#count").textContent="Sin conexión — Favoritos y Recientes siguen disponibles";
    list.innerHTML='<div class="empty">📡 No hay conexión. Puedes escuchar tus emisoras guardadas cuando vuelvas a tener red.<br>Cuando se recupere, toca «Reintentar».</div>';
    if(retryButton)retryButton.hidden=false;
    return;
  }
  list.innerHTML='<div class="skels"><div class="sk"></div><div class="sk"></div><div class="sk"></div><div class="sk"></div></div>';
  $("#count").textContent="Buscando emisoras…";
  if(shownOnlyFavs){
    stations=Object.values(favs).map(window.OndaStationModel.normalizeStation).filter(Boolean);
    applyClientFilters();warmPlaylistVariants(stations);render();return;
  }
  try{
    const {mode,qs}=currentParams();
    const result=await window.OndaCatalogService.loadCatalog({
      fetchPrimary:()=>mode==="topvote"
        ?api("/stations/topvote/80?"+qs)
        :api("/stations/search?"+qs),
      fetchFallback:()=>loadAltStations(qtext(),genre),
      onRetry:attempt=>{
        $("#count").textContent="El directorio está ocupado, reintentando… ("+(attempt+1)+"/3)";
      }
    });
    stations=result.stations;
    if(retryButton)retryButton.hidden=true;
    applyClientFilters();
    warmPlaylistVariants(stations);
    render();
    if(result.source==="fallback"){
      $("#count").textContent=stations.length+" emisoras (por cantidad: laut.fm 2º · SomaFM 3º)";
      return;
    }
    if(!stations.length){
      const empty=$("#list");
      if(empty)empty.innerHTML='<div class="empty">🔍 El directorio no devolvió emisoras con esos filtros.<br>Prueba otro género o toca Buscar ↻</div>';
    }
  }catch(e){
    stations=[];
    const empty=$("#list");
    if(empty)empty.innerHTML='<div class="empty">📡 El servidor de emisoras (Radio Browser) está ocupado o caído ahora mismo.<br>No es tu internet: vuelve a tocar <b>Buscar</b> en unos segundos ↻</div>';
    $("#count").textContent="Directorio ocupado — toca Reintentar ↻";
    if(retryButton)retryButton.hidden=false;
  }
}
function applyClientFilters(){
  const cod=$("#codecSel").value;
  let filtered=stations.map(window.OndaStationModel.normalizeStation).filter(s=>s&&keepStationCountry(s)&&!isNonMusicStation(s)&&qualityInRange(s)&&(!cod||(s.codec||"").toUpperCase().includes(cod)||(cod==="HLS"&&s.hls===1)));
  if(qualityTarget>0){
    const groups=new Map();
    filtered.forEach(s=>{const key=baseName(s.name)||s.name;if(!groups.has(key))groups.set(key,[]);groups.get(key).push(s)});
    filtered=Array.from(groups.values()).map(group=>window.OndaQualityPolicy.pickClosest(group,qualityTarget,effBitrate)).filter(Boolean);
  }
  stations=filtered;
}

let activeSection="explore";
function setActiveSection(section,options){
  const next=["explore","favorites","recent"].includes(section)?section:"explore";
  activeSection=next;
  const main=$("#mainContent");if(main)main.dataset.section=next;
  document.querySelectorAll("#sectionTabs [data-section]").forEach(button=>{
    if(button.dataset.section===next)button.setAttribute("aria-current","page");
    else button.removeAttribute("aria-current");
  });
  const title=$("#sectionTitle"),description=$("#sectionDescription");
  if(title)title.textContent=next==="explore"?"Explorar emisoras":next==="favorites"?"Tus emisoras favoritas":"Escuchadas recientemente";
  if(description)description.textContent=next==="explore"?"Descubre música por país, género y calidad.":next==="favorites"?"Tus radios guardadas para volver a escucharlas.":"Tu historial de emisoras escuchadas en este dispositivo.";
  if(next==="explore"){shownOnlyFavs=false;if(!options||options.load!==false)load();return}
  if(next==="favorites"){shownOnlyFavs=true;load();return}
  const retryButton=$("#retryBtn");if(retryButton)retryButton.hidden=true;
  shownOnlyFavs=false;
  stations=stationState.loadHistory().map(window.OndaStationModel.normalizeStation).filter(s=>s&&!isNonMusicStation(s));
  applyClientFilters();
  render();
  $("#count").textContent=stations.length?stations.length+" emisoras recientes":"Todavía no hay emisoras recientes";
}

function secureFavicon(f){/* Paso53: logos http:// mezclados bajan la pagina a "no segura"; se piden por https */try{if(!f)return"";if(f.indexOf("http://")===0)return"https://"+f.slice(7);return f}catch(e){return f}}
function render(){
  $("#count").textContent=stations.length?stations.length+" emisoras de música":"Sin resultados";
  const list=$("#list");
  if(!stations.length){const emptyText=activeSection==="favorites"?"Todavía no has guardado emisoras favoritas. Toca el corazón de una radio para guardarla.":activeSection==="recent"?"Aquí aparecerán las emisoras que escuches.":"🔍 Nada por aquí con esos filtros.<br>Prueba otro género, país o cambia el rango de calidad.";list.innerHTML='<div class="empty">'+emptyText+'</div>';return}
  list.innerHTML='<div class="grid">'+stations.map((s,i)=>{
    const q=quality(s.bitrate);
    const tags=String(s.tags||s.genre||"").split(/[,;|]/).map(x=>x.trim()).filter(Boolean).slice(0,2);
    const genreText=tags.length?tags.join(" · "):"Radio musical";
    const codec=String(s.codec||"").toUpperCase().replace("AAC+","AAC")||"Formato no indicado";
    const bitrate=Number(s.bitrate)>0?Number(s.bitrate)+" kbps":"Calidad no indicada";
    const isLive=!!(current&&current.stationuuid===s.stationuuid);const hasMeta=stationHasLiveMeta(s);
    return `<article class="st${isLive?" live":""}" data-i="${i}" aria-label="Reproducir ${escapeHtml(s.name)}">
      <div class="station-art">
        <img src="${escapeHtml(secureFavicon(s.favicon||""))}" alt="Logo de ${escapeHtml(s.name)}" loading="lazy" onerror="this.style.display='none';this.nextElementSibling.style.display='flex'">
        <div class="fb">${escapeHtml((s.name||"R").trim().charAt(0).toUpperCase())}</div>
      </div>
      <div class="inf">
        <div class="nm">${escapeHtml(s.name)}</div>
        <div class="sb">${flag(s.countrycode)} ${escapeHtml(s.country||"País no indicado")} · ${escapeHtml(genreText)}</div>
        <div class="badges"><span class="bdg ${q[1]}">${escapeHtml(q[0])}</span><span class="bdg">${escapeHtml(codec)}</span><span class="bdg">${escapeHtml(bitrate)}</span>${isLive?' <span class="bdg live-bdg">● SONANDO</span>':''}<span class="bdg ${hasMeta?'meta-ok':'meta-no'}" title="${hasMeta?'Esta emisora publica titulo en vivo: OndaRadio muestra la cancion y busca su caratula':'Esta emisora no publica titulo en vivo: no hay cancion que mostrar ni caratula que buscar'}">${hasMeta?'♪ titulo + caratula':'sin titulo en vivo'}</span></div>
        <div class="eq"><i></i><i></i><i></i><i></i></div>
      </div>
      <button class="fav${favs[s.stationuuid]?" on":""}" data-fav="${escapeHtml(s.stationuuid)}" aria-label="Favorito">${favs[s.stationuuid]?"❤️":"🤍"}</button>
    </article>`;
  }).join("")+"</div>";
  list.querySelectorAll(".st").forEach(el=>{el.onclick=e=>{if(e.target.closest(".fav"))return;playStation(stations[+el.dataset.i],+el.dataset.i)}});
  list.querySelectorAll(".fav").forEach(b=>b.onclick=e=>{e.stopPropagation();toggleFav(b.dataset.fav)});
}
const _metaOk51=new Set(); /* Paso51: emisoras que ya dieron titulo en vivo esta sesion */
function stationHasLiveMeta(s){try{if(!s)return false;if(s.stationuuid&&_metaOk51.has(s.stationuuid))return true;const u=String(s.url_resolved||s.url||"").toLowerCase();if(u.indexOf("somafm.com")>=0||u.indexOf("radioparadise.com")>=0)return true;return false}catch(e){return false}}
function escapeHtml(s){return String(s||"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]))}
function toggleFav(uuid){/*stationLikeSync*/const st=stations.find(s=>s.stationuuid===uuid)||favs[uuid];if(!st)return;if(isNonMusicStation(st)){delete favs[uuid];stationState.saveFavorites(favs);toast("Esta emisora no cumple la política musical de OndaRadio.");return}if(favs[uuid]){delete favs[uuid];delete myLikes["radio:"+uuid];saveMyLikes();toast("Quitado de favoritos")}else{favs[uuid]=st;myLikes["radio:"+uuid]={kind:"station",ref:"radio:"+uuid,title:st.name,station:st.name,url:st.url_resolved||st.url,art:st.favicon||"",note:"",day:new Date().toISOString().slice(0,10)};saveMyLikes();toast("Añadido a favoritos ❤️")}store.set("or_favs",favs);if(shownOnlyFavs){stations=Object.values(favs);applyClientFilters();render()}else render();syncFavBtn()}
function syncFavBtn(){if(current){const s=$("#sheetFav");if(s)s.textContent=favs[current.stationuuid]?"❤️":"🤍"}syncFavIcon()}
function syncFavIcon(){/* Paso40: el corazon de emisora vive en la fila de iconos (sheetFav ya no existe en el HTML); funcion de compatibilidad */}
const _resolvedCache={};
function warmPlaylistVariants(list){
  const targets=(list||[]).filter(s=>s&&/\.(pls|m3u)([?#]|$)/i.test(s.url_resolved||s.url||"")).slice(0,64);
  let next=0;
  async function worker(){
    while(next<targets.length){
      const st=targets[next++],src=st.url_resolved||st.url,key=st.stationuuid||src;
      if(_resolvedCache[key])continue;
      try{const result=await resolveStreamUrl(src);if(result&&result.url)_resolvedCache[key]=result;}catch(e){}
    }
  }
  for(let i=0;i<Math.min(4,targets.length);i++)worker();
}
async function playStation(st,idx){
  st=window.OndaStationModel.normalizeStation(st);
  if(!st||isNonMusicStation(st)){toast("OndaRadio solo admite emisoras musicales y excluye contenido religioso.");return}
  const _selection=++stationSelectionGeneration;
  songLookupGeneration++;
  siblingList=null;variantsLoading=true;
  const _originalUrl=st.url_resolved||st.url||"",_cacheKey=st.stationuuid||_originalUrl;
  const _preResolved=_resolvedCache[_cacheKey]||_resolvedCache[_originalUrl];
  if(_preResolved&&_preResolved.url){
    const _base=Object.assign({},st,{url_resolved:_preResolved.url,url:_preResolved.url});
    if(_preResolved.alternates&&_preResolved.alternates.length){
      siblingList=window.OndaPlaybackCoordinator.buildPlaylistVariants(_base,_preResolved.url,_preResolved.alternates).map(v=>{const _m=/(?:-|_)(\d+)(?:-|\.)?(?:mp3|aac)/i.exec(v.url||"");return Object.assign(v,{bitrate:_m?parseInt(_m[1],10):(_base.bitrate||0)})});
      siblingList=filterQualityVariants(siblingList);
      const _chosen=qualityTarget>0?window.OndaQualityPolicy.pickClosest(siblingList,qualityTarget,effBitrate):null;
      st=_chosen||_base;
    }else st=_base;
  }
  st=applyPreferredStream(st);current=st;currentIdx=idx;
  stationState.recordStation(st);
  stationState.savePlaybackState(st,false);
  /* Paso34/35 motor interno (sin pegar URL): 1) GetRealLink de RadioDroid (/json/url/<uuid>)
     2) resolver de playlist Paso33/34. Cache por estacion. */
  /* Paso37: reproducir YA con la URL del escaneo y abrir el reproductor al instante.
     GetRealLink + resolver corren DESPUES, en segundo plano, y si devuelven otra señal
     cambian la fuente sin cortar lo que ya suena (si la resuelta falla, vuelve la original). */
  const _origSrc=st.url_resolved||st.url;
  current._metadataUrl=_origSrc;
  current._metadataUrlPending=/\.(pls|m3u)([?#]|$)/i.test(_origSrc);
  (async()=>{ try{
    const _real=await getRealLink36(st); if(_selection!==stationSelectionGeneration)return; let _want=_real||null;
    if(!_want){ const _ck=st.stationuuid||_origSrc; let _res=_resolvedCache[_ck];
      if(!_res){ _res=await resolveStreamUrl(_origSrc); if(_selection!==stationSelectionGeneration)return; if(_res) _resolvedCache[_ck]=_res; }
      if(_res&&_res.url) _want=_res.url;
      if(_res&&_res.alternates&&_res.alternates.length&&(!siblingList||siblingList.length<=1)&&current){ siblingList=window.OndaPlaybackCoordinator.buildPlaylistVariants(current,_res.url,_res.alternates).map(v=>{const _m=/-(\d+)-(mp3|aac)\b/i.exec(v.url||"");return Object.assign(v,{bitrate:_m?parseInt(_m[1],10):current.bitrate})}); renderQuality(); }
    }
    /* No sustituir la fuente de audio después del toque del usuario.
       El cambio asíncrono de URL podía reiniciar el reproductor fuera del gesto y
       dejar solo metadatos/carátula mientras el motor reintentaba la red. */
    if(_want&&_want!==_origSrc&&current&&streamKey(current.url_resolved||current.url)===streamKey(_origSrc)){
      const _wasPlaylist=/\.(pls|m3u)([?#]|$)/i.test(_origSrc);
      if(_wasPlaylist){
        current._metadataUrl=_want;
        current._metadataUrlPending=false;
        startIcyReader(_want);
        pollSong();
      }
      renderQuality();
    }
  }catch(e){} })();
  playWithModes39(st,_selection); /* Paso46: estacion completa — respeta hls===1 del directorio (como Dg en RB) */
  $("#mini").classList.remove("hide");$("#miniTitle").textContent=st.name;$("#miniSub").textContent=(flag(st.countrycode)+" "+(st.country||""))+" · "+(((st.codec||"AAC")+" "+(((st.bitrate||0)>0?st.bitrate:"—")+" kbps"))); /* Paso42: sin "MP3 0 kbps" inicial */
  setArt(secureFavicon(st.favicon||""),900);$("#stName").textContent="📻 "+st.name;$("#songTitle").textContent="En vivo";$("#songArtist").textContent="Buscando qué suena ahora…";songInfo=null;setSongSource("");songMisses=0;const _ss=$("#songSrc");if(_ss)_ss.textContent="";updateDownloadLinks();
  openSheet();qpAlways();renderLinks();
  /* Paso39b: reproduce playWithModes39 (timeout 15s + modos). playRescue ya no se llama: interrumpia a los 4s. */
  document.title="▶ "+st.name+" · OndaRadio";
  if("mediaSession"in navigator){navigator.mediaSession.metadata=new MediaMetadata({title:st.name,artist:"En vivo · "+(st.country||""),album:"OndaRadio",artwork:st.favicon?[{src:st.favicon,sizes:"512x512",type:"image/png"}]:[]});navigator.mediaSession.setActionHandler("play",()=>{const _a=rbActiveEl(); if(_a&&_a.play)_a.play().catch(()=>{})});navigator.mediaSession.setActionHandler("pause",()=>{const _a=rbActiveEl(); if(_a&&_a.pause)_a.pause()}) /* Paso46 */}
  startSongPoll();if(!current._metadataUrlPending)startIcyReader(current._metadataUrl||current.url_resolved||current.url);buildLinksPanel(); /* Paso34: lector sobre la senal ya resuelta */
  variantsLoading=true; renderQuality(); loadVariants(st,_selection).then(()=>{if(_selection!==stationSelectionGeneration)return;variantsLoading=false;renderQuality();/* No cambiar automáticamente de calidad tras el toque: la selección queda manual para no cortar audio. */renderQuality()}).catch(()=>{if(_selection!==stationSelectionGeneration)return;variantsLoading=false;renderQuality()});
  if(songInfo&&songInfo.art)setArt(songInfo.art);
}
function setArt(src,font){const img=$("#art"),m=$("#miniArt");if(src){img.src=src;m.src=src;$("#spinIcon").style.display="none"}else{img.removeAttribute("src");$("#spinIcon").style.display="flex";$("#spinIcon").textContent="📻"}img.onerror=()=>{$("#spinIcon").style.display="flex"};m.onerror=()=>{m.src=""}}
function qpAlways(){/* Paso24: calidades = fila bajo el volumen, siempre en el reproductor */}
function openSheet(){const _sh=$("#sheet");_sh.classList.add("open");_sh.setAttribute("aria-hidden","false");_sh.scrollTop=0}
function closeSheet(){$("#sheet").classList.remove("open");$("#sheet").setAttribute("aria-hidden","true")}
function startSongPoll(){clearInterval(songPoll);pollSong();songPoll=setInterval(pollSong,20000)}
/* ===== Captación de canción mejorada (Paso 11) =====
   Orden: 1) API propia de la emisora (SomaFM, Radio Paradise, laut.fm)
          2) ICY StreamTitle leído del propio flujo (fetch con Icy-Metadata)
          3) status-json.xsl / currentsong (SHOUTcast)
   Si una emisora no publica título por ninguna vía, NO se inventa:
   queda el buscador manual y el aviso honesto en pantalla.
   Verificado 2026-12-17 contra los flujos reales (ver GUIA Paso 11). */
let icyAbort=null, icyMetaInt=0, songSource="", songMisses=0, icyReaderGeneration=0;
function stationSlugFromUrl(u){ try{ const x=new URL(u); const seg=x.pathname.split("/").filter(Boolean); let slug=seg.length?seg[0]:""; if(x.hostname.toLowerCase().includes("somafm.com")) slug=slug.replace(/\.(pls|m3u8?)$/i,"").replace(/-(?:32|64|128|256)-(?:mp3|aac)$/i,""); return slug; }catch(e){ return ""; } }
function nowSourceLabel(src){
  if(src==="api") return "API de la emisora";
  if(src==="icy") return "Título del flujo (ICY)";
  if(src==="icecast") return "Servidor Icecast";
  if(src==="shoutcast") return "Servidor SHOUTcast";
  if(src==="playlist") return "Playlist (.pls/.m3u)";
  return "";
}
function setSongSource(src){ songSource=src; const el=$("#songSrc"); if(el) el.textContent = src ? ("♪ "+nowSourceLabel(src)) : ""; }

/* ===== Paso33: mecanica AIMP — resolver playlist PLS/M3U; mantener HLS .m3u8 intacto =====
   AIMP/BASS sigue playlists anidadas (BASS_CONFIG_NET_PLAYLIST+DEPTH). Aqui igual en web:
   si la URL termina en .pls/.m3u o el contenido es texto de playlist, se extraen las
   URLs FileN=/linea http y se devuelve la primera senal real (con su titulo de playlist). */
function parsePlaylistText(txt,base){
  return window.OndaPlaylistResolver
    ? window.OndaPlaylistResolver.parsePlaylistText(txt,base)
    : [];
}

/* ===== Paso35: GetRealLinkAndPlayTask de RadioDroid =====
   RadioDroid NO reproduce directo: primero pide json/url/<stationuuid> al directorio,
   que devuelve la URL REAL resuelta (sigue redirects de playlist del lado del servidor).
   Verificado: endpoint existe en RB (devuelve {ok,stationuuid,name,url}). Si falla, se sigue
   con url_resolved normal (nunca rompe la reproduccion). */
async function resolveStreamUrl(raw,depth){
  depth=depth||0; if(depth>3) return null;
  const u0=icyHttpsUrl(raw);
  // Un manifiesto .m3u8 es HLS para el reproductor, no una playlist PLS/M3U que debamos aplanar.
  if (/\.m3u8([?#]|$)/i.test(u0)) return {url:u0,title:""};
  const looksPl=/\.(pls|m3u)([?#]|$)/i.test(u0);
  let ct="",txt=null;
  try{ const _c3=("AbortController"in window)?new AbortController():null; const _h3=_c3?setTimeout(()=>_c3.abort(),4000):null; const r=await fetch(u0,_c3?{signal:_c3.signal}:undefined); if(_h3)clearTimeout(_h3); ct=(r.headers.get("content-type")||"").toLowerCase(); if(looksPl||/audio\/x-scpls|mpegurl|text\/(plain|x)/.test(ct)){ txt=await r.text(); } }
  catch(e){ return looksPl ? null : {url:u0,title:""}; }
  if(!txt) return looksPl ? null : {url:u0,title:""};
  const items=parsePlaylistText(txt,u0);
  if(!items.length) return looksPl ? null : {url:u0,title:""};
  const first=items[0];
  if(/\.(pls|m3u)([?#]|$)/i.test(first.url)){
    const sub=await resolveStreamUrl(first.url,depth+1);
    if(!sub) return null;
    sub.title=sub.title||first.title;
    sub.alternates=items.slice(1).map(i=>i.url);
    return sub;
  }
  first.alternates=items.slice(1).map(i=>i.url);
  return first;
}
async function pollSongViaApi(u){
  const host=u.hostname.toLowerCase();
  // SomaFM: channels.json -> lastPlaying (CORS *)
  if(host.includes("somafm.com")){
    const id=stationSlugFromUrl(u.href);
    const cj=await(await fetch("https://somafm.com/channels.json")).json();
    const ch=(cj.channels||[]).find(c=>c.id===id);
    if(ch&&ch.lastPlaying) return {song:ch.lastPlaying, src:"api"};
    return null;
  }
  // Radio Paradise: su API real es /api/now_playing?chan=N (verificado: devuelve artist/title/cover),
  // pero NO manda CORS, así que desde la web suele quedar bloqueada. La vía que SÍ funciona en web
  // es el ICY del flujo en https (el servidor expone icy-metaint y permite CORS). Se intenta la API
  // por si algún día manda CORS; el lector ICY (con https) es el que da el título aquí.
  if(host.includes("radioparadise.com")){
    try{
      const chan=(u.pathname.includes("mellow")||u.pathname.includes("world")||u.pathname.includes("rock")) ? "1" : "main";
      const j=await(await fetch("https://api.radioparadise.com/api/now_playing?chan="+chan)).json();
      if(j&&j.title) return {song:(j.artist?j.artist+" - ":"")+j.title, src:"api", art:(j.cover||"")};
    }catch(e){}
    return null;
  }
  // Radio Caroline: historial oficial de su web (acrcloud/songhistory.json).
  // Su servidor no manda CORS, así que desde la web puede bloquearlo; queda como intento
  // y el título real lo dará el ICY cuando el servidor lo permita / la app Android.
  if(host.includes("radiocaroline")){
    try{
      const j=await(await fetch("https://www.radiocaroline.co.uk/acrcloud/songhistory.json")).json();
      const songs=(j&&j.songs)||[];
      const cur=songs.find(s=>s&&s.display&&s.artist&&s.title);
      if(cur) return {song:cur.artist+" - "+cur.title, src:"api"};
    }catch(e){}
    return null;
  }
  // laut.fm: current_song SOLO manda CORS con ?format=json (verificado: ACAO * + titulo actual)
  if(host.includes("laut.fm")){
    const slug=stationSlugFromUrl(u.href);
    if(slug){
      const j=await(await fetch("https://api.laut.fm/station/"+encodeURIComponent(slug)+"/current_song?format=json")).json();
      if(j&&j.title) return {song:(((j.artist&&j.artist.name)?j.artist.name+" - ":"")+j.title), src:"api"};
    }
    return null;
  }
  return null;
}
async function pollSongViaIcecast(u){
  // status-json.xsl del mismo servidor; filtrar por mount exacto
  try{
    const _o=new URL(icyHttpsUrl(u.href)).origin; const j=await(await fetch(_o+"/status-json.xsl")).json();
    const srcs=(j&&j.icestats&&j.icestats.source)||[];
    const arr=Array.isArray(srcs)?srcs:[srcs];
    const _strip=s=>(s||"").replace(/^https?:\/\//,"").replace(/\/$/,""); const mine=arr.filter(s=>_strip(s.listenurl)===_strip(u.href)||_strip(s.listenurl)===_strip(icyHttpsUrl(u.href)));
    const pick=(mine[0]||arr[0]||{});
    if(pick&&pick.title&&!isJunkTitle(pick.title)) return {song:pick.title, src:"icecast"};
  }catch(e){}
  return null;
}
async function pollSongViaShoutcast(u){
  try{
    const t=await(await fetch(new URL(icyHttpsUrl(u.href)).origin+"/currentsong?sid=1")).text();
    const m=t.match(/<body[^>]*>([^<]+)/i);
    if(m&&m[1].trim()&&!isJunkTitle(m[1].trim())) return {song:m[1].trim(), src:"shoutcast"};
  }catch(e){}
  return null;
}
function icyHttpsUrl(raw){ try{ const x=new URL(raw); if(x.protocol==="http:"&&location.protocol==="https:") x.protocol="https:"; return x.href; }catch(e){ return raw; } }
let icyUrlNow="";
function startIcyReader(url){
  url=icyHttpsUrl(url);
  if(icyAbort&&icyUrlNow===url&&!icyAbort.signal.aborted) return;
  stopIcyReader();
  const _selection=stationSelectionGeneration;
  const _readerGeneration=++icyReaderGeneration;
  let ac=null;
  try{
    ac=new AbortController();
    icyAbort=ac;
    icyUrlNow=url;
    const isCurrentReader=()=>window.OndaPlaybackCoordinator.isCurrentReader(
      ac,icyAbort,_readerGeneration,icyReaderGeneration,_selection,stationSelectionGeneration
    )&&!ac.signal.aborted;
    (async()=>{
      let reader=null;
      try{
        const res=await fetch(url,{headers:{"Icy-Metadata":"1"},signal:ac.signal});
        if(!isCurrentReader()){
          if(res.body)try{await res.body.cancel()}catch(e){}
          return;
        }
        if(!res.ok){
          rbLog("ICY reader HTTP error",res.status);
          if(res.body)try{await res.body.cancel()}catch(e){}
          return;
        }
        const _ai=res.headers.get("icy-audio-info")||"";
        const _mAi=_ai.match(/ice-bitrate=(\d+)/);
        const hdrBr=res.headers.get("icy-br")||(_mAi?_mAi[1]:"");
        const _icyName=res.headers.get("icy-name")||"";
        const _icyGenre=res.headers.get("icy-genre")||"";
        if(!isCurrentReader())return;
        if(_icyName&&current&&!current._icyName){
          current._icyName=_icyName;
          const _sn=$("#stName");
          if(_sn&&_icyGenre)_sn.textContent="📻 "+current.name+" · "+_icyGenre;
        }
        if(hdrBr&&current){
          const n=parseInt(hdrBr,10);
          if(n>0&&effBitrate(current)!==n){
            current=Object.assign({},current,{bitrate:n});
            renderQuality();
            const _sm=$("#miniSub");
            if(_sm)_sm.textContent=(flag(current.countrycode)+" "+(current.country||""))+" · "+(current.codec||"")+" "+n+" kbps";
          }
        }
        const mi=res.headers.get("icy-metaint");
        if(!mi||!res.body||typeof res.body.getReader!=="function"){
          if(res.body)try{await res.body.cancel()}catch(e){}
          return;
        }
        const metaInt=parseInt(mi,10);
        if(!Number.isFinite(metaInt)||metaInt<=0){
          if(res.body)try{await res.body.cancel()}catch(e){}
          return;
        }
        icyMetaInt=metaInt;
        reader=res.body.getReader();
        let buf=new Uint8Array(0), sinceMeta=0, metaLeft=-1;
        const concat=(a,b)=>{
          const c=new Uint8Array(a.length+b.length);
          c.set(a);c.set(b,a.length);
          return c;
        };
        const onMeta=(arr)=>{
          if(!isCurrentReader())return;
          try{
            let mtxt="";
            try{mtxt=new TextDecoder("utf-8",{fatal:false}).decode(arr)}catch(e){mtxt=""}
            let mm=mtxt.match(/StreamTitle='([^']*)'/);
            if(!mm){
              let s1="";
              for(let i=0;i<arr.length;i++)s1+=String.fromCharCode(arr[i]);
              mm=s1.match(/StreamTitle='([^']*)'/);
            }
            if(mm&&mm[1].trim()&&!isJunkTitle(mm[1].trim())){
              const raw=mm[1].trim();
              if(!songInfo||songInfo.raw!==raw){
                setSongSource("icy");
                applySong(raw);
              }
            }
          }catch(e){}
        };
        while(isCurrentReader()){
          const {done,value}=await reader.read();
          if(done||!isCurrentReader())break;
          if(!value||!value.length)continue;
          buf=concat(buf,value);
          let guard=0;
          while(buf.length>0&&guard++<10000&&isCurrentReader()){
            if(metaLeft<0){
              const need=metaInt-sinceMeta;
              if(buf.length<need)break;
              buf=buf.subarray(need);
              sinceMeta=0;
              if(buf.length<1)break;
              const mlen=buf[0]*16;
              buf=buf.subarray(1);
              if(mlen===0)metaLeft=-1;
              else metaLeft=mlen;
            }else{
              if(buf.length<metaLeft)break;
              const mb=buf.subarray(0,metaLeft);
              buf=buf.subarray(metaLeft);
              metaLeft=-1;
              onMeta(mb);
            }
          }
        }
      }catch(e){
        if(!ac.signal.aborted&&isCurrentReader())rbLog("ICY reader error",e&&e.name||"unknown");
      }finally{
        if(reader)try{await reader.cancel()}catch(e){}
        if(icyAbort===ac){
          icyAbort=null;
          icyUrlNow="";
          icyMetaInt=0;
        }
      }
    })();
  }catch(e){
    if(icyAbort===ac){
      icyAbort=null;
      icyUrlNow="";
      icyMetaInt=0;
    }
    rbLog("ICY reader start error",e&&e.name||"unknown");
  }
}
function stopIcyReader(){
  icyReaderGeneration++;
  const active=icyAbort;
  icyAbort=null;
  icyUrlNow="";
  icyMetaInt=0;
  if(active)try{active.abort()}catch(e){}
}
async function pollSong(){
  if(!current) return;
  const _selection=stationSelectionGeneration;
  if(current._metadataUrlPending) return;
  const url=current._metadataUrl||current.url_resolved||current.url;
  let u; try{ u=new URL(url); }catch(e){ return; }
  let hit=null;
  try{ hit=await pollSongViaApi(u); }catch(e){}
  if(_selection!==stationSelectionGeneration)return;
  if(!hit){ try{ hit=await pollSongViaIcecast(u); }catch(e){} }
  if(_selection!==stationSelectionGeneration)return;
  if(!hit){ try{ hit=await pollSongViaShoutcast(u); }catch(e){} }
  if(_selection!==stationSelectionGeneration)return;
  if(hit&&hit.song&&hit.song!==current.name&&!isJunkTitle(hit.song)){
    songMisses=0; setSongSource(hit.src);
    if(!songInfo||songInfo.raw!==hit.song) applySong(hit.song);
    return;
  }
  // sin título por web: (re)arranca el lector ICY del flujo (forzado cada poll si sigue sin título)
  songMisses++;
  if(!songInfo) startIcyReader(url);
  if(!songInfo){const _el=$("#songArtist"); if(_el&&!/suena|no dice/i.test(_el.textContent)) _el.textContent="Buscando qué suena ahora…";}
  if(songMisses>=3&&!songInfo){
    const el=$("#songArtist");
    if(el&&!/buscador/i.test(el.textContent)) el.textContent="Buscando qué suena… si no aparece, usa 🔍 abajo";
  }
}
async function applySong(raw,termOverride){
  if(isJunkTitle(raw)&&!termOverride)return;
  const _selection=stationSelectionGeneration,_lookup=++songLookupGeneration;
  const isCurrentLookup=()=>_selection===stationSelectionGeneration&&_lookup===songLookupGeneration;
  const clean=raw.replace(/^\s*\d+\.\s*/,"").trim();const term=termOverride||clean;
  $("#songTitle").textContent=clean;
  let parsed=clean.split(/\s+-\s+/);let artist=parsed.length>1?parsed[0].trim():"",title=parsed.length>1?parsed.slice(1).join(" - ").trim():clean;
  $("#songArtist").textContent=artist?(artist+" · "+title):"Buscando carátula…";
  songInfo={raw:clean,artist,title};updateDownloadLinks();
  if(current&&current.stationuuid){_metaOk51.add(current.stationuuid);const _el=document.querySelector('.st[data-i="'+currentIdx+'"] .bdg.meta-no');if(_el){_el.className="bdg meta-ok";_el.textContent="♪ titulo + caratula";_el.title="Ya dio titulo en vivo en esta sesion";}}
  try{const j=await(await fetch("https://itunes.apple.com/search?term="+encodeURIComponent(term)+"&entity=song&limit=5")).json();if(!isCurrentLookup())return;const r=(j.results||[]).find(x=>x.previewUrl)||(j.results||[])[0];
    if(r){songInfo.art=r.artworkUrl100?r.artworkUrl100.replace("100x100bb.jpg","600x600bb.jpg"):"";songInfo.preview=r.previewUrl||"";songInfo.artist=r.artistName||artist;songInfo.title=r.trackName||title;songInfo.album=r.collectionName||"";if(songInfo.art)setArt(songInfo.art);$("#songArtist").textContent=songInfo.artist+" — "+songInfo.title;updateDownloadLinks();
    if("mediaSession"in navigator&&current){navigator.mediaSession.metadata=new MediaMetadata({title:songInfo.title,artist:songInfo.artist,album:songInfo.album||current.name,artwork:songInfo.art?[{src:songInfo.art,sizes:"600x600",type:"image/jpeg"}]:(current.favicon?[{src:secureFavicon(current.favicon),sizes:"512x512"}]:[])})}
    document.title="🎵 "+songInfo.artist+" — "+songInfo.title+" · OndaRadio";}
  }catch(e){}
  if(!songInfo||!songInfo.art){
    if(!isCurrentLookup())return;
    try{const dj=await(await fetch("https://api.deezer.com/search?q="+encodeURIComponent(term||clean)+"&limit=5")).json();if(!isCurrentLookup())return;const dr=((dj&&dj.data)||[]).find(x=>x.preview)||((dj&&dj.data)||[])[0];
      if(dr){songInfo=Object.assign({},songInfo,{artist:(dr.artist&&dr.artist.name)||songInfo.artist,title:dr.title||songInfo.title,art:(dr.album&&dr.album.cover_big)||"",preview:dr.preview||"",album:(dr.album&&dr.album.title)||""});if(songInfo.art)setArt(songInfo.art);if(songInfo.artist)$("#songArtist").textContent=songInfo.artist+" — "+songInfo.title;updateDownloadLinks();}
    }catch(e2){}
  }
}
function baseName(n){return (n||"").toLowerCase().replace(/\(.*?\)/g," ").replace(/\d+\s*k[a-z]*\b/gi," ").replace(/\b(320k?aac|aac\+|aacp|flac\+meta)\b/gi," ").replace(/\b(320|256|192|144|96|64|48|32|1441|1024|flac|aac|mp3|ogg|opus|hls|hd)\b/gi," ").replace(/\b(eu|us|uk|fm)\b/gi," ").replace(/[^a-z0-9 ]/gi," ").replace(/\s+/g," ").trim()} /* Paso43: quita bitrates pegados (128k, 320K) para agrupar variantes; conserva numeros de canal (2, 80s, 90s) */
function isJunkTitle(t){if(!t)return true;const s=String(t).trim();if(!s||s.length<3)return true;const l=s.toLowerCase();if(/^https?:\/\//i.test(s))return true;if(/tracklist/i.test(l))return true;if(/^\d+\s*kbps?\b/i.test(s)&&s.length<14)return true;if(!/[a-záéíóúñüàèìòù]{2,}/i.test(s)&&/[0-9]/.test(s))return true;return false}
function fibHost(u){try{const h=new URL(u).hostname;return !/\.|^localhost$/.test(h)||/^\d+\.\d+\.\d+\.\d+$/.test(h)}catch(e){return true}}
function fibPath(u){try{const p=new URL(u).pathname;return p==="/"||p===""||/\/$/.test(p)}catch(e){return false}}
function fibScore(s){let sc=0;const u=s.url_resolved||s.url||"";if(/^https:/i.test(u))sc+=3;if(!fibHost(u))sc+=10;if(!fibPath(u))sc+=5;sc+=(s.bitrate||0)/1000;return sc}
function sortByFib(a){return (a||[]).slice().sort((x,y)=>((fibScore(y)-fibScore(x))||(effBitrate(y)-effBitrate(x))))}
function streamKey(u){try{const x=new URL(u);return x.hostname+"|"+x.pathname.toLowerCase().replace(/\.(pls|m3u8?)$/,"")}catch(e){return u}} /* Paso45: la clave incluye bitrate+formato del path (128aac != 128mp3, /dance.mp3 != /dance.ogg); solo colapsa .pls/.m3u8 (la playlist y su master son la misma senal) */
function groupStations(list){const groups=new Map();(list||[]).forEach(s=>{if(!s.url_resolved)return;const key=baseName(s.name)||s.name;if(!groups.has(key))groups.set(key,[]);const g=groups.get(key);const k=streamKey(s.url_resolved);if(!g.some(x=>streamKey(x.url_resolved)===k))g.push(s)});groups.forEach(g=>{const best=new Map();g.forEach(s=>{const k=streamKey(s.url_resolved);const old=best.get(k);if(!old||fibScore(s)>fibScore(old))best.set(k,s)});const arr=Array.from(best.values());arr.sort((a,b)=>((fibScore(b)-fibScore(a))||(effBitrate(b)-effBitrate(a))));g.length=0;g.push(...arr)});return groups}
function findSiblings(st){if(!st)return null;const g=groupStations(stations||[]).get(baseName(st.name));if(g&&g.length>1)return g;if(g&&g.length===1)return g;return null}

/* Señales preferidas verificadas (https + título legible). La dirección por IP:puerto
   de Radio Caroline ya no responde y una página https no puede leer metadatos por http,
   así que se prefiere el dominio oficial https (verificado: suena y trae StreamTitle). */
const PREFERRED_STREAMS={
  "radiocaroline": {url:"https://stream.radiocaroline.net/stream", codec:"MP3", bitrate:128},
  "radio paradise": {url:"https://stream-uk1.radioparadise.com/aac-320", codec:"AAC", bitrate:320}
};
function applyPreferredStream(st){
  if(!st) return st;
  const key=baseName(st.name||"");
  const pref=PREFERRED_STREAMS[key];
  if(pref && pref.url && qualityInRange(pref) && (st.url_resolved||st.url)!==pref.url){
    return Object.assign({}, st, {url_resolved:pref.url, url:pref.url, codec:pref.codec, bitrate:pref.bitrate});
  }
  return st;
}
async function fetchIcecastVariants(st){
  const out=[];try{const u=new URL(st.url_resolved||st.url);const j=await(await fetch(u.origin+"/status-json.xsl")).json();
  const srcs=(j&&j.icestats&&j.icestats.source)||[];const arr=Array.isArray(srcs)?srcs:[srcs];
  const mine=arr.filter(s=>streamKey(s.listenurl||"")===streamKey(st.url_resolved||st.url));
  mine.forEach(s=>out.push({name:st.name,url_resolved:s.listenurl,url:s.listenurl,codec:(s.server_type||"").includes("Ogg")?"OGG":((s.audio_info||"").includes("samplerate")?"MP3":""),bitrate:s.bitrate||0,homepage:st.homepage||u.origin,favicon:st.favicon||"",votes:st.votes||0,lastcheckok:1}));
  }catch(e){}
  return out;
}

/* Variantes verificadas cuando el directorio devuelve solo una señal.
   Radio Paradise (EU) y Radio Caroline tienen varias calidades reales en https;
   sin esto el selector quedaba oculto porque el directorio solo traía 1. */
const BUILTIN_VARIANTS={
  "radio paradise main mix": [
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/aac-320",codec:"AAC",bitrate:320},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/mp3-320",codec:"MP3",bitrate:320},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/mp3-192",codec:"MP3",bitrate:192},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/aac-128",codec:"AAC",bitrate:128},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/mp3-128",codec:"MP3",bitrate:128},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/aac-64",codec:"AAC",bitrate:64}
  ],
  "radio paradise": [
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/aac-320",codec:"AAC",bitrate:320},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/mp3-320",codec:"MP3",bitrate:320},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/mp3-192",codec:"MP3",bitrate:192},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/aac-128",codec:"AAC",bitrate:128},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/mp3-128",codec:"MP3",bitrate:128},
    {name:"Radio Paradise Main Mix",url_resolved:"https://stream-uk1.radioparadise.com/aac-64",codec:"AAC",bitrate:64}
  ],
  "radio caroline": [
    {name:"Radio Caroline",url_resolved:"https://stream.radiocaroline.net/stream",codec:"MP3",bitrate:128},
    {name:"Radio Caroline",url_resolved:"https://radiocaroline.ice.infomaniak.ch/radiocaroline-128.mp3",codec:"MP3",bitrate:128}
  ]
};
function builtinVariants(st){
  const key=baseName(st&&st.name||""); const arr=BUILTIN_VARIANTS[key]; if(!arr||!arr.length)return null;
  const seen=new Set(); return arr.map(v=>Object.assign({},st,v,{url:v.url_resolved,homepage:st.homepage||"",favicon:st.favicon||"",votes:st.votes||0,lastcheckok:1,country:st.country||"",countrycode:st.countrycode||""})).filter(v=>{const k=streamKey(v.url_resolved);if(seen.has(k))return false;seen.add(k);return true});
}
function isLautStation(st){ try{ return /laut\.fm/i.test(st&&(st.url_resolved||st.url||"")); }catch(e){ return false; } }
async function loadVariants(st, selection){
  const isCurrentSelection=()=>selection==null||selection===stationSelectionGeneration;
  if(!isCurrentSelection()) return siblingList||[];
  if(isLautStation(st)){ siblingList=[st]; return siblingList; } /* lautUnaSola: 1 señal MP3, sin buscar en RB */
  let sibs=findSiblings(st);
  if(!sibs||sibs.length<=1){try{const q=encodeURIComponent(baseName(st.name)||st.name);const data=await api("/stations/search?hidebroken=true&limit=60&order=votes&reverse=true&name="+q);if(!isCurrentSelection())return siblingList||[];const g=groupStations(data).get(baseName(st.name));if(g&&g.length>1)sibs=g;}catch(e){}}
  if(!isCurrentSelection())return siblingList||[];
  if(!sibs||sibs.length<=1){const ice=await fetchIcecastVariants(st);if(!isCurrentSelection())return siblingList||[];if(ice.length>1)sibs=ice;}
  if(!isCurrentSelection())return siblingList||[];
  if(!sibs||sibs.length<=1){const bv=builtinVariants(st);if(bv&&bv.length>1)sibs=bv;}
  if(!sibs){sibs=[st];}
  if(st){const bv0=builtinVariants(st);if(bv0&&bv0.length>1){const have=new Set(sibs.map(s=>streamKey(s.url_resolved||s.url)));bv0.forEach(v=>{if(!have.has(streamKey(v.url_resolved||v.url)))sibs.push(v)})}}
  const playlistSiblings=Array.isArray(siblingList)&&siblingList.length>1?siblingList.slice():[];
  if(playlistSiblings.length){
    const playlistKeys=new Set(playlistSiblings.map(s=>streamKey(s.url_resolved||s.url)));
    sibs=playlistSiblings.concat(sortByFib(sibs).filter(s=>!playlistKeys.has(streamKey(s.url_resolved||s.url))));
  }else sibs=sortByFib(sibs);
  const seen=new Set();sibs=sibs.filter(s=>{const k=streamKey(s.url_resolved||s.url);if(seen.has(k))return false;seen.add(k);return true});
  if(!isCurrentSelection())return siblingList||[];
  siblingList=filterQualityVariants(sibs);
  return siblingList;
}
function wantCodec(u){try{const p=new URL(u).pathname.toLowerCase();if(/\.flac/.test(p))return"FLAC";if(/\.opus/.test(p))return"OPUS";if(/\.ogg$/.test(p))return"OGG";if(/\.aac/.test(p))return"AAC";if(/\.mp3/.test(p))return"MP3";return""}catch(e){return""}}
function effBitrate(s){const b=s.bitrate||0;if(b>0)return b;const wc=wantCodec(s.url_resolved||s.url||"");if(wc==="FLAC")return 1024;if(/dance\.ogg|retrodance\.ogg/.test(s.url_resolved||""))return 160;return 0}
function qualityLabel(s){const b=effBitrate(s);const wc=wantCodec(s.url_resolved||s.url||"");let c=wc||(s.codec||"").toUpperCase().replace("AAC+","AAC");if(!c)c=""; /* Paso43: sin formato, solo el numero */const known={"dancewave.online/dance.ogg":160,"dancewave.online/retrodance.ogg":160,"dancewave.online/dance.flac.ogg":1024,"dancewave.online/retrodance.flac.ogg":1024};let u="";try{const uu=new URL(s.url_resolved||s.url);u=uu.host+uu.pathname}catch(e){}const bb=b>0?b:(known[u]||0);if(bb>0)return (c?c+" \u00b7 ":"")+bb+" kbps";return c||"—"} /* Paso43 */
let variantsLoading=false;
function qualityNum(s){const b=effBitrate(s);if(b>0)return String(b);
  /* Paso42: nunca "?" en la fila de calidades. Sin bitrate aun, se muestra el formato real. */
  const wc=wantCodec((s&&s.url_resolved)||(s&&s.url)||""); if(wc) return wc;
  const c=((s&&s.codec)||"").toUpperCase().replace("AAC+","AAC"); if(c) return c;
  return "—";}
function renderQuality(){
  const box=$("#qbtns"); if(!box) return;
  let sibs=filterQualityVariants(siblingList||(current?[current]:[]));
  const curKey=current?window.OndaStationModel.qualityKey(current):"";
  const seen=new Set();
  const uniq=[];
  sibs.forEach(s=>{const l=window.OndaStationModel.qualityKey(s); if(!seen.has(l)){seen.add(l);uniq.push(s)}}); /* Un botón por formato+bitrate; servidores alternativos siguen en siblingList para failover. */
  if(uniq.length<=1){
    const s=uniq[0]||current||{};
    box.innerHTML=`<button type="button" class="qbtn on" disabled>${qualityNum(s)}</button><button type="button" class="qbtn" id="qReloadBtn" title="Buscar calidades">↻</button>`;
    const rb=$("#qReloadBtn"); if(rb&&!rb._w){rb._w=1; rb.onclick=async()=>{const _reloadSelection=stationSelectionGeneration,_reloadStation=current;rb.textContent="…"; variantsLoading=true; siblingList=null; try{await loadVariants(_reloadStation,_reloadSelection)}catch(e){} if(_reloadSelection!==stationSelectionGeneration)return; variantsLoading=false; renderQuality();}; }
    return;
  }
  box.innerHTML=uniq.map(s=>`<button type="button" class="qbtn${window.OndaStationModel.qualityKey(s)===curKey?" on":""}" data-qkey="${escapeHtml(window.OndaStationModel.qualityKey(s))}" title="${escapeHtml(qualityLabel(s))}">${qualityNum(s)}</button>`).join("");
  box.querySelectorAll("[data-qkey]").forEach(b=>b.onclick=()=>{
    const s=uniq.find(x=>window.OndaStationModel.qualityKey(x)===b.dataset.qkey); if(s)switchQuality(s);
  });
}
async function switchQuality(s){
  if(!s||!s.url_resolved||!qualityInRange(s))return;
  const _qualitySelection=++stationSelectionGeneration;
  songLookupGeneration++;
  s=applyPreferredStream(s);
  /* Paso44: reproducir YA la señal tocada. El resolver solo acteua si la URL es una playlist
     (.pls/.m3u, que playWithModes39 tampoco mete en <audio>); las demas senales directas van
     directas al motor de modos. Antes: un fetch de prueba de hasta 4 s bloqueaba el cambio y,
     si la senal vieja seguia sonando en ese rato, el intento nuevo nacia cortado. */
  const _qualityUrl=s.url_resolved||s.url;
  const _qualityIsPlaylist=/\.(pls|m3u8?)([?#]|$)/i.test(_qualityUrl);
  current=Object.assign({},current,s,{_metadataUrl:_qualityUrl,_metadataUrlPending:_qualityIsPlaylist});
  stopIcyReader();
  playWithModes39(current,_qualitySelection); /* Paso46: estacion completa (hls/bitrate reales) */
  if("mediaSession"in navigator){try{navigator.mediaSession.setPositionState&&navigator.mediaSession.setPositionState()}catch(e){}}
  /* Paso40: sin play duplicado — playWithModes39 ya reproduce si venia sonando */
  renderQuality();buildLinksPanel();
  if(!_qualityIsPlaylist){ startIcyReader(_qualityUrl); pollSong(); }
  else resolveStreamUrl(_qualityUrl).then(_resolved=>{
    if(current&&streamKey(current.url_resolved||current.url)===streamKey(_qualityUrl)&&_resolved&&_resolved.url){
      current._metadataUrl=_resolved.url; current._metadataUrlPending=false;
      startIcyReader(_resolved.url); pollSong();
    }
  }).catch(()=>{});
  toast("Señal: "+qualityLabel(s)+" 🔊"); /* Paso44: el motor confirma al sonar; si falla, el aviso de error manda */
}
async function maybePickBest(){
  if(!bestQualityPref||!siblingList||siblingList.length<=1||!current)return;
  const pool=filterQualityVariants(siblingList);
  const best=pool.slice().sort((a,b)=>effBitrate(b)-effBitrate(a))[0];if(best&&streamKey(best.url_resolved||best.url)!==streamKey(current.url_resolved||current.url))switchQuality(best);
}

/* Arranque en el reproductor: 128 kbps si existe; si no, la más alta <=128;
   si todas pasan de 128, la menor disponible. Luego el usuario elige libre con ⋮. */
function pickStartQuality(){
  if(!current||!siblingList||siblingList.length<=1) return;
  const pool=filterQualityVariants(siblingList);
  const want=qualityTarget>0
    ? window.OndaQualityPolicy.pickClosest(pool,qualityTarget,effBitrate)
    : pool.slice().sort((a,b)=>effBitrate(b)-effBitrate(a))[0];
  if(want&&streamKey(want.url_resolved||want.url)!==streamKey(current.url_resolved||current.url)) switchQuality(want);
}
function songQuery(){if(songInfo&&(songInfo.artist||songInfo.title))return((songInfo.artist?songInfo.artist+" ":"")+songInfo.title).trim();const q=$("#songQ").value.trim();if(q)return q;return current?current.name:""}
function updateDownloadLinks(){
  const q=songQuery(),eq=encodeURIComponent(q);
  $("#ytLink").href="https://www.youtube.com/results?search_query="+eq;
  $("#ytmLink").href="https://music.youtube.com/search?q="+eq;
  $("#scLink").href="https://soundcloud.com/search?q="+eq;
  $("#dzLink").href="https://www.deezer.com/search/"+eq;
  const tg=$("#tgSend");const bot=(botUser||"").replace("@","").trim();
  tg.href=bot?("https://t.me/"+bot+"?start="+encodeURIComponent(q.slice(0,60))):"#";
  tg.textContent=bot?("✈️ Enviar «"+q.slice(0,34)+"» a @"+bot):"✈️ Enviar a mi bot de Telegram (pon tu bot abajo)";
  $("#dlHint").textContent=songInfo?("Ahora suena: "+q+" · Toca Telegram para pedir el audio a tu bot, o descarga/busca en las plataformas."):"Busca una canción arriba si la emisora no dice el título.";
  const pv=$("#previewBtn");if(songInfo&&songInfo.preview){pv.style.display="";pv.dataset.url=songInfo.preview}else pv.style.display="none";
}
function buildLinksPanel(){if(!current)return;const s=current;const rows=[["Señal (stream)",s.url_resolved||s.url],["Enlace de la emisora",s.url],["Página web",s.homepage],["Logo",s.favicon]];
  $("#linkRows").innerHTML=rows.filter(r=>r[1]).map(r=>`<div class="linkrow"><code title="${escapeHtml(r[1])}">${escapeHtml(r[0])}: ${escapeHtml(r[1])}</code><button type="button" data-copy="${escapeHtml(r[1])}">Copiar</button></div>`).join("");
  document.querySelectorAll("#linkRows [data-copy]").forEach(b=>b.onclick=()=>copyText(b.dataset.copy));
  /* Paso40: reproductor externo (RB openInExternalPlayer) — ultimas opciones al agotar los modos */
  const _ext=$("#extPlayerBtn"); if(_ext&&!_ext._40){_ext._40=1;_ext.onclick=()=>{ const u=(current&&(current.url_resolved||current.url))||""; if(!u){toast("Abre una emisora primero");return;} const w=window.open(u,"_blank"); if(!w||w.closed||typeof w.closed==="undefined"){ toast("El navegador bloqueó la pestaña — toca de nuevo"); } else toast("Señal abierta en pestaña nueva ↗"); };}
}
function renderLinks(){buildLinksPanel();syncFavBtn()}
async function copyText(t){if(!t)return;try{await navigator.clipboard.writeText(t);toast("Copiado 📋")}catch(e){const ta=document.createElement("textarea");ta.value=t;document.body.appendChild(ta);ta.select();try{document.execCommand("copy");toast("Copiado 📋")}catch(_){toast(t)}ta.remove()}}
function exportM3U(){if(!stations.length){toast("No hay emisoras para exportar");return}const safeField=value=>String(value||"").replace(/[\r\n]+/g," ").replace(/"/g,"'");let out="#EXTM3U\n";stations.forEach(s=>{out+='#EXTINF:-1 tvg-logo="'+safeField(s.favicon)+'" group-title="'+safeField(s.country)+'",'+safeField(s.name)+"\n"+safeField(s.url_resolved||s.url)+"\n"});const a=document.createElement("a");a.href=URL.createObjectURL(new Blob([out],{type:"audio/x-mpegurl"}));a.download="onda-radio-lista.m3u";a.click();setTimeout(()=>URL.revokeObjectURL(a.href),4000);toast("Lista .m3u descargada 📻")}
/* events */
document.querySelectorAll("#sectionTabs [data-section]").forEach(button=>button.addEventListener("click",()=>setActiveSection(button.dataset.section)));
$("#searchForm").onsubmit=e=>{e.preventDefault();genre=genre==="fav"?"":genre;setActiveSection("explore",{load:false});shownOnlyFavs=false;buildGenres();load()};
let deb;$("#q").oninput=()=>{clearTimeout(deb);deb=setTimeout(()=>{if($("#q").value.trim()){setActiveSection("explore",{load:false});shownOnlyFavs=false;load()}},600)};
["countrySel","qualitySel","codecSel","sortSel"].forEach(id=>$("#"+id).onchange=()=>{if(id==="qualitySel"){qualityTarget=Number($("#qualitySel").value)||0;store.set("or_quality",qualityTarget)}setActiveSection("explore",{load:false});shownOnlyFavs=false;if(id==="countrySel")genre="";buildGenres();load()});
$("#exportBtn").onclick=exportM3U;
$("#closeSheet").onclick=closeSheet;
$("#playBtn").onclick=togglePlay;$("#miniPlay").onclick=e=>{e.stopPropagation();togglePlay()};
$("#miniInfo").onclick=openSheet;

/* Rescate de reproducción: si a los 4 s no hay audio (readyState<2 y pausado/parado),
   se limpia cualquier crossOrigin del EQ, se recarga la señal y, si sigue muda,
   se prueba la siguiente variante de la misma emisora. Nunca deja la app en silencio mudo. */
let rescueTimer=null, rescueTriedSrc="";
function playRescue(){ /* Paso46: retirado — el motor RB46 ya reintenta y salta de modo; #player no se toca. */ clearTimeout(rescueTimer); }
/* Paso46: sin listener playing de #player (el motor confirma con onSound46). */
function togglePlay(){
  /* Paso48-web: maquina de estados explicita (antes: en "conectando" cada toque relanzaba el
     mismo modo y abortaba el play() en curso — el boton parecia muerto).
     - sonando> pausa (marca _rbUserPaused). - pausado por el usuario con src> reanuda el MISMO elemento.
     - conectando/reintentando> el toque PARA de verdad (invalida intento, limpia timers y modos).
     - parado/error> arranca limpio desde current. Nunca queda un estado sin salida al tocar. */
  try{ rbLog("togglePlay userPaused="+_rbUserPaused+" modes="+((_rbModes&&_rbModes.length)||0)+" current="+(current?_rbDiagClean(current.name||""):"-")); }catch(e){}
  const el=rbActiveEl();
  const hasSrc = el && (el.currentSrc || el.src);
  const isLive = rbIsPlaying(); /* Paso54: sonando = datos reales (readyState>=2); mientras conecta, el 2o toque para (abajo) */
  const wasConnecting = el && !el.paused && !el.ended && !isLive;
  if(isLive){ _rbUserPaused=true; try{ el.pause(); }catch(e){} rbSyncUi46(false); if(stationState&&current)stationState.savePlaybackState(current,false); _rbE("Pausado — toca ▶ para seguir"); return; }
  if(_rbModes&&_rbModes.length){
    _rbAttempt++; clearRbTimers(); releaseMedia46(); _rbModes=[]; _rbModeIdx=0; _rbNetRetry=0; _rbUserPaused=false;
    rbSyncUi46(false); _rbE("Parado — toca ▶ para escuchar"); rbLog("togglePlay -> stop (estaba conectando)", wasConnecting?"readyState<2":"sin datos"); return;
  }
  if(_rbUserPaused && el && hasSrc && el.play){
    _rbUserPaused=false;
    const pr=el.play();
    if(pr&&pr.catch) pr.catch(err=>{ rbLog("togglePlay resume play() rechazado:",err&&err.name,err&&err.message); if(categorizePlay46(err)==="autoplay"){ rbSyncUi46(false); _rbE("Toca ▶ para escuchar"); } else { _rbUserPaused=false; rbSyncUi46(false); if(current) playWithModes39(current); } });
    rbLog("togglePlay -> resume mismo elemento"); return;
  }
  _rbUserPaused=false;
  if(current){ playWithModes39(current); return; }
  if(el&&el.play){ const pr=el.play(); if(pr&&pr.catch) pr.catch(err=>{ rbLog("togglePlay play() rechazado:",err&&err.name,err&&err.message); rbSyncUi46(false); }); }
}
/* Paso46: los play/pause de #player ya no gobiernan la UI (suena _rbAudio/_rbVideo y rbSyncUi46 manda). Se retiran a proposito. */
/* Paso46: error global de #player retirado — #player queda vacio; los errores de verdad llegan por failStep46 (red/codec/formato/timeout) y onSound46 confirma al sonar. */
/* Paso46: waiting de #player retirado (mismo motivo). */
$("#nextBtn").onclick=()=>{if(stations.length){const n=(currentIdx+1)%stations.length;playStation(stations[n],n)}};
$("#prevBtn").onclick=()=>{if(stations.length){const n=(currentIdx-1+stations.length)%stations.length;playStation(stations[n],n)}};
$("#vol").oninput=e=>{ const v=+e.target.value; try{audio.volume=v}catch(_){} const _a=rbActiveEl(); if(_a&&_a!==audio){try{_a.volume=v}catch(_){}} }; /* Paso46 */
const _sf=$("#sheetFav");if(_sf)_sf.onclick=()=>{if(current)toggleFav(current.stationuuid)};
/* Paso21 toggle buscador */
const _ssb=$("#songSearchIconBtn"); if(_ssb)_ssb.onclick=()=>{const f=$("#songForm"); f.classList.toggle("open"); _ssb.classList.toggle("on",f.classList.contains("open")); if(f.classList.contains("open")){const inp=$("#songQ"); if(inp)inp.focus()}};
$("#songForm").onsubmit=e=>{e.preventDefault();const q=$("#songQ").value.trim();if(q){songInfo=null;applySong(q,q);toast("Carátula buscada 🎨")}};
$("#previewBtn").onclick=()=>{const u=$("#previewBtn").dataset.url;if(!u)return;if(previewAudio&&!previewAudio.paused){previewAudio.pause();$("#previewBtn").textContent="▶ Escuchar preview";return}if(!previewAudio)previewAudio=new Audio();previewAudio.src=u;previewAudio.play().catch(()=>toast("Preview no disponible"));$("#previewBtn").textContent="⏸ Pausar preview";previewAudio.onended=()=>$("#previewBtn").textContent="▶ Escuchar preview"};
$("#botUser").value=botUser;
$("#botSave").onclick=()=>{botUser=$("#botUser").value.trim().replace("@","");store.set("or_bot",botUser);updateDownloadLinks();toast(botUser?("Bot guardado: @"+botUser):"Bot borrado")};
$("#tgSend").addEventListener("click",async e=>{const bot=(botUser||"").replace("@","").trim();const q=songQuery();if(!bot){e.preventDefault();$("#botUser").focus();toast("Escribe tu bot de Telegram abajo y guárdalo ✈️");return}await copyText("Descargar: "+q);toast("Título copiado. Pégalo en @"+bot+" 🎵")});
$("#copyAllSeq").onclick=()=>{if(current)copyText(current.url_resolved||current.url)};
document.querySelectorAll("#sleepRow button").forEach(b=>b.onclick=()=>{document.querySelectorAll("#sleepRow button").forEach(x=>x.classList.remove("on"));b.classList.add("on");clearInterval(sleepTimer);const m=+b.dataset.min;if(!m){toast("Apagado automático desactivado");return}sleepEnd=Date.now()+m*60000;toast("Se apagará en "+m+" min 🌙");sleepTimer=setInterval(()=>{const left=Math.max(0,Math.round((sleepEnd-Date.now())/1000));if(left<=0){const _a=rbActiveEl(); if(_a&&_a.pause)_a.pause(); rbSyncUi46(false); clearInterval(sleepTimer);toast("Buenas noches 🌙")}},1000)});
$("#recBtn").onclick=async()=>{
  const btn=$("#recBtn"),info=$("#recInfo");
  if(recorder&&recorder.state==="recording"){recorder.stop();return}
  if(!current){toast("Abre una emisora primero");return}
  try{
    const resp=await fetch(current.url_resolved||current.url);if(!resp.body)throw 0;
    recStream=resp.body.getReader();recChunks=[];btn.textContent="⏹ Deteniendo…";btn.classList.add("on");info.textContent="⏺ Grabando la señal en vivo…";
    (async function pump(){for(;;){const{done,value}=await recStream.read();if(done)break;if(value)recChunks.push(value)}})().catch(()=>{});
    recorder={state:"recording",stop(){recStream.cancel().catch(()=>{});recorder.state="stopped";const blob=new Blob(recChunks,{type:"audio/mpeg"});const a=document.createElement("a");a.href=URL.createObjectURL(blob);a.download="onda-radio-"+Date.now()+".mp3";a.click();setTimeout(()=>URL.revokeObjectURL(a.href),5000);btn.textContent="⏺ Grabar señal";btn.classList.remove("on");info.textContent="Grabación descargada ("+(blob.size/1048576).toFixed(1)+" MB) 🎧";toast("Grabación descargada 🎧")}};
    toast("Grabando… toca ⏹ para descargar");
  }catch(e){info.textContent="Esta emisora no permite grabar la señal directamente (su servidor no lo autoriza). Puedes pedir la canción con el bot de Telegram.";toast("Grabación no permitida por esta señal")}
};
const _br=document.querySelectorAll("#bestRow button");_br.forEach(b=>{b.classList.toggle("on",((b.dataset.best==="1")===bestQualityPref));b.onclick=()=>{_br.forEach(x=>x.classList.remove("on"));b.classList.add("on");bestQualityPref=(b.dataset.best==="1");store.set("or_bestq",bestQualityPref);maybePickBest();toast(bestQualityPref?"Siempre la mejor calidad \u2b50":"Calidad de la emisora")}});


/* ===== Ecualizador completo (estilo Poweramp) ===== */
const EQ_FREQS=[31,62,125,250,500,1000,2000,4000,8000,16000];
const EQ_LABS=["31","62","125","250","500","1K","2K","4K","8K","16K"];
const EQ_PRESETS={
 "Plano":[0,0,0,0,0,0,0,0,0,0],
 "Bass Boost":[6,5.5,4,2,0,-0.5,-1,-1,0,0],
 "Treble Boost":[-1,-0.5,0,0.5,1,2,3,4,5,6],
 "Pop":[ -1,1,2.5,2,0.5,-0.5,1,2.5,4,5],
 "Rock":[4,3,1.5,0,-1,-1.5,0.5,2.5,4,5],
 "Dance":[5,4.5,2.5,0.5,-1,-2,-0.5,1.5,3.5,4.5],
 "Jazz":[2.5,2,1,0.5,0,0.5,1,2,2.5,3],
 "Clásica":[1.5,1,0.5,0,0.5,1,1.5,2,2.5,3],
 "Vocal":[ -2,-1,0,1.5,3,3.5,3,1.5,0.5,-0.5],
 "Acústico":[2,1.5,1,0.5,0,0,0.5,1,1.5,2]
};
let eqState=store.get("or_eq",{on:true,preamp:0,gains:[0,0,0,0,0,0,0,0,0,0],bass:0,treble:0,balance:0,stereo:0,preset:"Plano"});
if(!eqState.gains||eqState.gains.length!==10)eqState.gains=[0,0,0,0,0,0,0,0,0,0];
let actx=null,eqNodes=[],eqInput=null,eqActive=false,eqFailed=false,panning=null;
function saveEq(){store.set("or_eq",eqState)}
function eqDbToLin(db){return Math.pow(10,db/20)}
function buildFaders(){
  const wrap=$("#faders");if(!wrap)return;
  const mk=(lab,val,min,max,idx)=>`<div class="fader" data-idx="${idx}"><div class="track"><div class="rail"></div><div class="fill"></div><div class="knob">—</div></div><div class="lab">${lab}</div><div class="val">${val.toFixed(1)}</div></div>`;
  wrap.innerHTML=mk("Preamp",eqState.preamp,-12,12,-1)+EQ_LABS.map((l,i)=>mk(l,eqState.gains[i],-15,15,i)).join("");
  wrap.querySelectorAll(".fader").forEach(f=>{
    const idx=+f.dataset.idx,knob=f.querySelector(".knob"),track=f.querySelector(".track");
    const place=()=>{const v=idx<0?eqState.preamp:eqState.gains[idx];const min=idx<0?-12:-15,max=idx<0?12:15;const pct=idx<0?((v-min)/(max-min)):((v-min)/(max-min));const y=(1-pct)*230;knob.style.top=y+"px";const fill=f.querySelector(".fill");fill.style.height=((230-y))+"px";f.querySelector(".val").textContent=v.toFixed(1)};
    place();f._place=place;
    const setFromY=clientY=>{const r=track.getBoundingClientRect();let pct=1-(clientY-r.top)/r.height;pct=Math.max(0,Math.min(1,pct));if(idx<0){eqState.preamp=Math.round((-12+pct*24)*10)/10}else{eqState.gains[idx]=Math.round((-15+pct*30)*10)/10}place();applyEqLive(false);drawCurve();drawMiniEq()};
    knob.addEventListener("pointerdown",e=>{e.preventDefault();knob.setPointerCapture&&knob.setPointerCapture(e.pointerId);const mv=ev=>setFromY(ev.clientY);const up=()=>{knob.removeEventListener("pointermove",mv);knob.removeEventListener("pointerup",up);saveEq()};knob.addEventListener("pointermove",mv);knob.addEventListener("pointerup",up);setFromY(e.clientY)});
    knob.addEventListener("click",e=>{e.stopPropagation()});
  });
}
function refreshFaders(){document.querySelectorAll("#faders .fader").forEach(f=>f._place&&f._place())}
function curvePoints(w,h){
  const pts=[];for(let x=0;x<=w;x+=4){const t=x/w;let db=0;for(let i=0;i<10;i++){const c=(Math.log(EQ_FREQS[i]/31)/Math.log(16000/31));const d=Math.abs(t-c);db+=eqState.gains[i]*Math.exp(-(d*d)/(2*0.045))}db+=eqState.preamp*0.6;const y=h/2-(db/16)*(h/2-6);pts.push([x,Math.max(4,Math.min(h-4,y))])}return pts;
}
function drawCurve(){
  const cv=$("#eqCurve");if(!cv)return;const ctx=cv.getContext("2d"),w=cv.width,h=cv.height;ctx.clearRect(0,0,w,h);
  ctx.strokeStyle="rgba(255,255,255,.12)";ctx.beginPath();ctx.moveTo(0,h/2);ctx.lineTo(w,h/2);ctx.stroke();
  const pts=curvePoints(w,h);ctx.beginPath();pts.forEach((p,i)=>i?ctx.lineTo(p[0],p[1]):ctx.moveTo(p[0],p[1]));
  ctx.strokeStyle=eqState.on?"#c6ff4d":"#666";ctx.lineWidth=3;ctx.shadowColor="rgba(140,255,60,.6)";ctx.shadowBlur=8;ctx.stroke();ctx.shadowBlur=0;
  ctx.lineTo(w,h);ctx.lineTo(0,h);ctx.closePath();ctx.fillStyle=eqState.on?"rgba(140,255,60,.10)":"rgba(255,255,255,.03)";ctx.fill();
  ctx.fillStyle="#ddd";for(let i=0;i<10;i++){const px=(Math.log(EQ_FREQS[i]/31)/Math.log(16000/31))*w;const py=pts[Math.min(pts.length-1,Math.round(px/4))][1];ctx.beginPath();ctx.arc(px,py,5,0,7);ctx.fill()}
  // fake spectrum bars behind
  ctx.fillStyle="rgba(255,255,255,.18)";for(let i=0;i<36;i++){const bh=18+Math.abs(Math.sin(i*1.7+Date.now()/9000))*(h*.5);ctx.fillRect(i*(w/36)+2,h-bh-8,w/36-5,bh)}
}
function drawMiniEq(){
  const cv=$("#miniEqCv");if(!cv)return;const ctx=cv.getContext("2d"),w=cv.width,h=cv.height;ctx.clearRect(0,0,w,h);
  const pts=curvePoints(w,h);ctx.beginPath();pts.forEach((p,i)=>i?ctx.lineTo(p[0],p[1]*(h/172)):ctx.moveTo(p[0],p[1]*(h/172)));
  ctx.strokeStyle=eqState.on?"#c6ff4d":"#777";ctx.lineWidth=3;ctx.stroke();
  ctx.lineTo(w,h);ctx.lineTo(0,h);ctx.closePath();ctx.fillStyle=eqState.on?"rgba(140,255,60,.12)":"rgba(255,255,255,.04)";ctx.fill();
  const lab=$("#miniEqLab");if(lab)lab.textContent=(eqState.on?"":"⏻ ")+"Ecualizador: "+(eqState.preset||"Plano")+" · toca para abrir 🎚️";
}
function buildPresets(){
  const box=$("#eqPresets");if(!box)return;
  box.innerHTML=Object.keys(EQ_PRESETS).map(n=>`<button type="button" data-preset="${n}" class="${eqState.preset===n?" on":""}">${n}</button>`).join("");
  box.querySelectorAll("[data-preset]").forEach(b=>b.onclick=()=>{const n=b.dataset.preset;eqState.gains=EQ_PRESETS[n].slice();eqState.preset=n;eqState.on=true;saveEq();refreshFaders();buildPresets();applyEqLive(true);drawCurve();drawMiniEq();toast("Preset: "+n+" 🎚️")});
}
/* Paso38 EQ WEB DESACTIVADO (prueba): el audio va directo, sin AudioContext ni crossOrigin. Se restaura en la APK. */
function ensureCtx(){ return false; /* Paso38 desactivado */ }
let sourceConnected=false;
function applyEqLive(resume){
  if(!actx)return; /* Paso38: sin cadena web, no-op */
  eqNodes.forEach(n=>{
    try{
      if(n.type==="preamp")n.node.gain.setTargetAtTime(eqState.on?eqDbToLin(eqState.preamp):1,actx.currentTime,0.03);
      if(n.type==="band")n.node.gain.setTargetAtTime(eqState.on?eqState.gains[n.idx]:0,actx.currentTime,0.03);
      if(n.type==="bass")n.node.gain.setTargetAtTime(eqState.on?eqState.bass*0.12:0,actx.currentTime,0.03);
      if(n.type==="treble")n.node.gain.setTargetAtTime(eqState.on?eqState.treble*0.12:0,actx.currentTime,0.03);
      if(n.type==="balance")n.node.pan.setTargetAtTime(eqState.balance,actx.currentTime,0.03);
    }catch(e){}
  });
  if(eqState.on){const d=Math.abs(eqState.bass)+Math.abs(eqState.treble);if(d>0&&eqNodes.length){}}
  if(resume&&actx.state==="suspended")actx.resume().catch(()=>{});
}
/* diales */
const DIALS={
  bass:{min:-100,max:100,val:()=>eqState.bass,set:v=>{eqState.bass=Math.round(v)},lab:v=>Math.round(v)+"%",color:"#7ee82a"},
  treble:{min:-100,max:100,val:()=>eqState.treble,set:v=>{eqState.treble=Math.round(v)},lab:v=>Math.round(v)+"%",color:"#22d3ee"},
  balance:{min:-1,max:1,val:()=>eqState.balance,set:v=>{eqState.balance=Math.round(v*100)/100},lab:v=>v.toFixed(2),color:"#c6ff4d"},
  stereo:{min:0,max:100,val:()=>eqState.stereo,set:v=>{eqState.stereo=Math.round(v)},lab:v=>Math.round(v)+"%",color:"#4ade80"},
  volume:{min:0,max:100,val:()=>Math.round(audio.volume*100),set:v=>{const _vv=Math.max(0,Math.min(1,v/100));try{audio.volume=_vv}catch(e){} const _a=rbActiveEl(); if(_a&&_a!==audio){try{_a.volume=_vv}catch(e){}} const s=$("#vol");if(s)s.value=_vv} /* Paso46 */,lab:v=>Math.round(v)+"%",color:"#38bdf8"}
};
function angleFor(d,v){const t=(v-d.min)/(d.max-d.min);return (-135+t*270)*Math.PI/180}
function drawDial(cv,key){
  const d=DIALS[key];if(!d||!cv)return;const ctx=cv.getContext("2d"),w=cv.width,h=cv.height,cx=w/2,cy=h/2,r=w*0.36;
  ctx.clearRect(0,0,w,h);
  ctx.beginPath();ctx.arc(cx,cy,r,Math.PI*0.75,Math.PI*2.25);ctx.strokeStyle="#2b2b2e";ctx.lineWidth=14;ctx.stroke();
  const a=angleFor(d,d.val());ctx.beginPath();ctx.arc(cx,cy,r,Math.PI*0.75,a);ctx.strokeStyle=d.color;ctx.lineWidth=14;ctx.lineCap="round";ctx.shadowColor=d.color;ctx.shadowBlur=12;ctx.stroke();ctx.shadowBlur=0;
  ctx.beginPath();ctx.arc(cx,cy,r*0.74,0,7);ctx.fillStyle="#1c1c1e";ctx.fill();ctx.strokeStyle="#3a3a3c";ctx.lineWidth=2;ctx.stroke();
  const px=cx+Math.sin(a)*r*0.55,py=cy-Math.cos(a)*r*0.55;ctx.fillStyle="#eee";ctx.beginPath();ctx.arc(px,py,7,0,7);ctx.fill();
}
function refreshDials(){
  document.querySelectorAll(".dialCv").forEach(cv=>drawDial(cv,cv.dataset.dial));
  const set=(id,txt)=>{const e=$(id);if(e)e.textContent=txt};
  set("#dialBassVal",DIALS.bass.lab(eqState.bass));set("#dialTrebleVal",DIALS.treble.lab(eqState.treble));
  set("#dialBalVal",DIALS.balance.lab(eqState.balance));set("#dialSteVal",DIALS.stereo.lab(eqState.stereo));
  set("#dialVolVal",DIALS.volume.lab(audio.volume*100));
}
function dialFromEvent(cv,key,ev){
  const d=DIALS[key],r=cv.getBoundingClientRect(),cx=r.left+r.width/2,cy=r.top+r.height/2;
  let a=Math.atan2(ev.clientX-cx,-(ev.clientY-cy))*180/Math.PI; // -180..180, 0=up
  let t=(a+135)/270;if(t<0)t+=1;if(t>1)t=1;
  // map: up(-135..135 sweep) bottom gap
  let tt;if(a>=135||a<=-135)tt=(a>=135?1:0);else tt=(a+135)/270;
  const v=d.min+tt*(d.max-d.min);d.set(v);drawDial(cv,key);refreshDialsLabelsOnly();applyEqLive(false);saveEq();
}
function refreshDialsLabelsOnly(){const set=(id,txt)=>{const e=$(id);if(e)e.textContent=txt};set("#dialBassVal",DIALS.bass.lab(eqState.bass));set("#dialTrebleVal",DIALS.treble.lab(eqState.treble));set("#dialBalVal",DIALS.balance.lab(eqState.balance));set("#dialSteVal",DIALS.stereo.lab(eqState.stereo));set("#dialVolVal",DIALS.volume.lab(audio.volume*100))}
function bindDial(cv){
  const key=cv.dataset.dial;
  cv.addEventListener("pointerdown",e=>{e.preventDefault();cv.setPointerCapture&&cv.setPointerCapture(e.pointerId);panning=key;dialFromEvent(cv,key,e);
    const mv=ev=>dialFromEvent(cv,key,ev);const up=()=>{panning=null;cv.removeEventListener("pointermove",mv);cv.removeEventListener("pointerup",up);saveEq()};
    cv.addEventListener("pointermove",mv);cv.addEventListener("pointerup",up);});
}
function openEq(){
  buildFaders();buildPresets();drawCurve();drawMiniEq();refreshDials();
  document.querySelectorAll(".dialCv").forEach(bindDial);
  $("#eqSheet").classList.add("open");$("#eqSheet").setAttribute("aria-hidden","false");
  /* Paso38: abrir el EQ ya NO conecta el audio (sin AudioContext). La curva se guarda; sonará en la APK. */
  try{ if(audio.crossOrigin) audio.crossOrigin=null; }catch(e){}
}
function closeEq(){$("#eqSheet").classList.remove("open");$("#eqSheet").setAttribute("aria-hidden","true");drawMiniEq()}


$("#openEqBtn").onclick=openEq;$("#miniEq").onclick=openEq;
$("#eqBack").onclick=closeEq;
document.querySelectorAll("#eqTabs button").forEach(b=>b.onclick=()=>{document.querySelectorAll("#eqTabs button").forEach(x=>x.classList.remove("on"));b.classList.add("on");["band","tone","fx"].forEach(k=>{const el=$("#eqTab-"+k);if(el)el.style.display=(k===b.dataset.tab?"":"none")});if(b.dataset.tab!=="band"){refreshDials()}else{drawCurve()}});
$("#eqResetBtn").onclick=()=>{eqState.preamp=0;eqState.gains=[0,0,0,0,0,0,0,0,0,0];eqState.preset="Plano";saveEq();refreshFaders();buildPresets();applyEqLive(false);drawCurve();drawMiniEq();toast("EQ restablecido ↺")};
$("#eqOffBtn").onclick=()=>{eqState.on=!eqState.on;saveEq();applyEqLive(false);drawCurve();drawMiniEq();toast(eqState.on?"EQ encendido 🎚️":"EQ apagado (guardado)")};
$("#eqSaveBtn").onclick=()=>{saveEq();toast("Ajuste guardado 💾")};
$("#dialReset").onclick=()=>{eqState.bass=0;eqState.treble=0;saveEq();refreshDials();applyEqLive(false)};
$("#fxReset").onclick=()=>{eqState.balance=0;eqState.stereo=0;{const _a=rbActiveEl(); if(_a){try{_a.volume=0.9}catch(e){}} try{audio.volume=0.9}catch(e){} const s=$("#vol");if(s)s.value=0.9;} /* Paso46 */saveEq();refreshDials();applyEqLive(false)};
document.querySelectorAll(".dialMinus").forEach(b=>b.onclick=()=>{eqState.bass=Math.max(-100,eqState.bass-5);eqState.treble=Math.max(-100,eqState.treble-5);saveEq();refreshDials();applyEqLive(false)});
document.querySelectorAll(".dialPlus").forEach(b=>b.onclick=()=>{eqState.bass=Math.min(100,eqState.bass+5);eqState.treble=Math.min(100,eqState.treble+5);saveEq();refreshDials();applyEqLive(false)});
$("#vol").addEventListener("input",()=>{refreshDialsLabelsOnly()});
setInterval(()=>{if($("#eqSheet").classList.contains("open"))drawCurve()},600);

/* ===== Visualización estilo Poweramp ===== */
let vizOn=store.get("or_viz",true),vizRaf=null,vizAnalyser=null,vizData=null,vizBars=[],repeatOn=false,startAt=Date.now(),lastSrc="";
function vizEnsureAnalyser(){
  if(vizAnalyser||!actx)return vizAnalyser;
  try{const dest=actx.destination;
    // analyser tap: create a parallel analyser fed from eqInput output chain tail
    vizAnalyser=actx.createAnalyser();vizAnalyser.fftSize=256;vizAnalyser.smoothingTimeConstant=0.75;
    const tail=eqNodes.length?eqNodes[eqNodes.length-1].node:eqInput;
    try{tail.connect(vizAnalyser)}catch(e){}
    vizData=new Uint8Array(vizAnalyser.frequencyBinCount);
  }catch(e){}
  return vizAnalyser;
}
function vizLevels(){
  const a=vizAnalyser;
  if(a&&vizData&&rbIsPlaying()){a.getByteFrequencyData(vizData);const out=[];const N=28;for(let i=0;i<N;i++){const idx=Math.floor(Math.pow(i/N,1.7)*vizData.length*0.72);out.push((vizData[idx]||0)/255)}return out}
  const N=28,out=[];const t=Date.now()/260;
  for(let i=0;i<N;i++){const base=0.25+0.2*Math.sin(t+i*0.7)+0.12*Math.sin(t*1.7+i*1.9);out.push(rbIsPlaying()?Math.max(0.05,Math.min(1,base)):0.12)}
  return out;
}
function vizFit(){const cv=$("#vizCv");if(cv&&cv.clientWidth){cv.width=Math.max(320,cv.clientWidth);cv.height=300}}
function drawViz(){
  const cv=$("#vizCv");if(!cv)return;const ctx=cv.getContext("2d"),w=cv.width,h=cv.height;
  ctx.clearRect(0,0,w,h);
  const lv=vizLevels();const N=lv.length,bw=w/N;
  const grad=ctx.createLinearGradient(0,h,0,0);grad.addColorStop(0,"rgba(124,58,237,.0)");grad.addColorStop(.55,"rgba(124,58,237,.85)");grad.addColorStop(1,"rgba(255,45,120,.95)");
  ctx.fillStyle=grad;
  lv.forEach((v,i)=>{
    const bh=8+v*(h*0.82);const x=i*bw+bw*0.22,ww=bw*0.56;
    ctx.beginPath();ctx.roundRect?ctx.roundRect(x,h-bh,ww,bh,6):ctx.rect(x,h-bh,ww,bh);ctx.fill();
  });
  // glow line
  ctx.fillStyle="rgba(255,255,255,.85)";
  lv.forEach((v,i)=>{const bh=8+v*(h*0.82);ctx.fillRect(i*bw+bw*0.22,h-bh,bw*0.56,2)});
}
function vizLoop(){drawViz();vizRaf=requestAnimationFrame(vizLoop)}
function vizStart(){if(!vizOn)return;vizFit();vizEnsureAnalyser();if(!vizRaf)vizLoop()}
function fmtTime(s){s=Math.max(0,Math.floor(s));return Math.floor(s/60)+":"+String(s%60).padStart(2,"0")}
function tickPills(){const c=$("#pillCur");if(c)c.textContent=fmtTime((Date.now()-startAt)/1000)}
setInterval(tickPills,1000);
function tintFromArt(src,generation){
  if(!src)return;
  const _artGeneration=generation==null?artworkGeneration:generation;
  try{
    const im=new Image();im.crossOrigin="anonymous";
    im.onload=()=>{if(_artGeneration!==artworkGeneration)return;try{
      const cv=document.createElement("canvas");cv.width=24;cv.height=24;const cx=cv.getContext("2d");cx.drawImage(im,0,0,24,24);
      const d=cx.getImageData(0,0,24,24).data;let R=0,G=0,B=0,n=0;
      for(let i=0;i<d.length;i+=16){R+=d[i];G+=d[i+1];B+=d[i+2];n++}
      R=Math.round(R/n);G=Math.round(G/n);B=Math.round(B/n);
      const sheet=$("#sheet");if(sheet)sheet.style.background=`linear-gradient(180deg,rgb(${Math.round(R*.45)},${Math.round(G*.45)},${Math.round(B*.55)}) 0%,#0b0a14 62%)`;
      document.body.style.background=`radial-gradient(900px 500px at 15% -10%,rgba(${R},${G},${B},.38),transparent 60%),radial-gradient(800px 500px at 90% 0%,rgba(${B},${R},${Math.round((R+B)/2)},.22),transparent 60%),#0b0a14`;
    }catch(e){}};
    im.onerror=()=>{};
    im.src=src;
  }catch(e){}
}


if(!window.__orVizInit){window.__orVizInit=1;
$("#vizBtn").classList.toggle("on",vizOn);
$("#vizBtn").onclick=()=>{vizOn=!vizOn;store.set("or_viz",vizOn);$("#vizBtn").classList.toggle("on",vizOn);const z=$("#vizCv");if(z)z.style.display=vizOn?"":"none";if(vizOn)vizStart();toast(vizOn?"Visualización encendida ≈":"Visualización apagada")};
if(!vizOn){const z=$("#vizCv");if(z)z.style.display="none"}
$("#sleepQuickBtn").onclick=()=>{document.querySelectorAll("#sleepRow button").forEach(x=>x.classList.toggle("on",x.dataset.min==="30"));const b30=document.querySelector('#sleepRow button[data-min="30"]');if(b30)b30.click();$("#sleepQuickBtn").classList.add("on");toast("Se apaga en 30 min 🌙")};
audio.addEventListener("play",()=>{startAt=Date.now();tickPills();vizEnsureAnalyser();vizStart()});
/* Paso46: ended de #player retirado (las radios no terminan; el motor confirma con onSound46). */
const __setArt=setArt;
setArt=function(src,font){__setArt(src,font);const _artGeneration=++artworkGeneration;if(src&&src!==lastSrc){lastSrc=src;tintFromArt(src,_artGeneration)}};
vizStart();

}
try{stations=[];$("#count").textContent="Escaneando emisoras…"}catch(e){try{$("#count").textContent="Toca Buscar"}catch(e2){}}

/* ===== Mis gustos (en este teléfono, sincronizables a tu servidor Zapia) ===== */
let myLikes = store.get("or_mylikes", {}); // ref -> {kind,ref,title,artist,station,url,art,note,day}
function likeRefForSong(info){ if(!info) return ""; const a=(info.artist||"").trim().toLowerCase(), t=(info.title||"").trim().toLowerCase(); return a&&t ? (a+" — "+t) : ""; }
function likeRefForStation(st){ return st ? ("radio:"+st.stationuuid) : ""; }
function saveMyLikes(){ store.set("or_mylikes", myLikes); drawMyLists(); }
function songLikeFields(note){
  return {kind:"song", ref:likeRefForSong(songInfo), title:songInfo.title||"", artist:songInfo.artist||"", station:(current&&current.name)||"", url:(current&&(current.url_resolved||current.url))||"", art:songInfo.art||"", note:note||"", day:new Date().toISOString().slice(0,10)};
}
function toggleSongLike(){
  const ref=likeRefForSong(songInfo);
  if(!ref){ toast("Espera a que se vea el título de la canción 🎵"); return; }
  if(myLikes[ref] && myLikes[ref].note!=="no-me-gusta"){ delete myLikes[ref]; toast("Canción quitada de tus gustos"); }
  else{ myLikes[ref]=songLikeFields(""); toast("Canción guardada en Mis gustos ❤️"); }
  saveMyLikes(); syncLikeButtons();
}
function syncLikeButtons(){
  const refS=likeRefForSong(songInfo);
  const bS=$("#songFavBtn"); if(bS){ const on=refS&&myLikes[refS]; bS.textContent=on?"❤️":"🤍"; bS.classList.toggle("on",!!on); }
  const bR=$("#favIconBtn"); if(bR&&current){ const refR=likeRefForStation(current); const on=myLikes[refR]||favs[current.stationuuid]; bR.textContent=on?"❤️":"🤍"; bR.classList.toggle("on",!!on); }
}
function drawMyLists(){
  const box=$("#myLists"); if(!box) return;
  while(box.firstChild) box.removeChild(box.firstChild);
  const songs=[],radios=[];
  Object.keys(myLikes).forEach(ref=>{ const v=myLikes[ref]; (v.kind==="song"?songs:radios).push(v); });
  const favStations=Object.values(favs||{});
  const mkRow=(title,sub,btnTxt,btnFn)=>{
    const row=document.createElement("div"); row.className="linkrow";
    const code=document.createElement("code"); code.textContent=title+(sub?" · "+sub:""); code.title=title;
    const btn=document.createElement("button"); btn.type="button"; btn.textContent=btnTxt; btn.onclick=btnFn;
    row.appendChild(code); row.appendChild(btn); return row;
  };
  const h1=document.createElement("h3"); h1.textContent="❤️ Mis canciones ("+songs.length+")"; box.appendChild(h1);
  if(!songs.length){ const p=document.createElement("p"); p.textContent="Todavía no marcaste ninguna canción. Toca 🤍 en la carátula cuando suene una que te guste."; box.appendChild(p); }
  songs.forEach(v=>{ const dis=v.note==="no-me-gusta"; box.appendChild(mkRow((dis?"👎 ":"")+(v.artist?v.artist+" — ":"")+(v.title||v.ref), v.station||"", "✕ Quitar", ()=>{ delete myLikes[v.ref]; saveMyLikes(); syncLikeButtons(); })); });
  const h2=document.createElement("h3"); h2.textContent="📻 Mis emisoras ("+(radios.length+favStations.length)+")"; box.appendChild(h2);
  if(!radios.length&&!favStations.length){ const p=document.createElement("p"); p.textContent="Sin emisoras marcadas todavía. Toca el corazoncito de una emisora."; box.appendChild(p); }
  radios.forEach(v=>{ box.appendChild(mkRow(v.title||v.station||v.ref, "", "▶ Escuchar", ()=>{ if(v.url) playStation({name:v.title||v.station||"Emisora", url_resolved:v.url, url:v.url, favicon:v.art||"", codec:"", bitrate:0, country:"", countrycode:""}, -1); })); });
  favStations.forEach(st=>{ if(radios.some(r=>r.url===(st.url_resolved||st.url))) return; box.appendChild(mkRow(st.name, (st.country||"")+" · ❤️ local", "▶ Escuchar", ()=>playStation(st, stations.indexOf(st)))); });
}


const _sb=$("#songFavBtn"); if(_sb) _sb.onclick=e=>{e.stopPropagation(); toggleSongLike();};
drawMyLists();


/* ===== Menú ⋮ del reproductor y Ajustes (solo por botón) ===== */
function openSettings(){$("#settingsSheet").classList.add("open");$("#settingsSheet").setAttribute("aria-hidden","false");$("#settingsSheet").scrollTop=0;rbDiagRender()} /* Paso48-web v13: refrescar el log al abrir Ajustes */
function closeSettings(){$("#settingsSheet").classList.remove("open");$("#settingsSheet").setAttribute("aria-hidden","true")}
function closeDotsMenu(){$("#dotsMenu").classList.remove("open")}
const _dotsBtn=$("#dotsBtn"); if(_dotsBtn) _dotsBtn.onclick=e=>{e.stopPropagation();$("#dotsMenu").classList.toggle("open")};
const _dmS=$("#dmSettings"); if(_dmS) _dmS.onclick=()=>{closeDotsMenu();openSettings()};
const _dmC=$("#dmClose"); if(_dmC) _dmC.onclick=closeDotsMenu;
const _dmE=$("#dmEq"); if(_dmE) _dmE.onclick=()=>{closeDotsMenu();openEq()};
const _dmSong=$("#dmSong"); if(_dmSong) _dmSong.onclick=()=>{closeDotsMenu();const el=document.querySelector('[data-zid="download-panel"]');if(el){openSettings();setTimeout(()=>el.scrollIntoView({behavior:"smooth",block:"start"}),60)}};
const _dmL=$("#dmLinks"); if(_dmL) _dmL.onclick=()=>{closeDotsMenu();const el=document.querySelector('[data-zid="links-panel"]');if(el){openSettings();setTimeout(()=>el.scrollIntoView({behavior:"smooth",block:"start"}),60)}};
const _cs=$("#closeSettings"); if(_cs) _cs.onclick=closeSettings;
/* Paso48-web: botones del panel de Diagnostico (web) */
try{ const _dS=$("#diagShareBtn"); if(_dS) _dS.onclick=rbDiagShare; const _dC=$("#diagCopyBtn"); if(_dC) _dC.onclick=()=>{ try{ navigator.clipboard.writeText(rbDiagText()).then(()=>toast("Log copiado — pegalo en el chat 📋")).catch(()=>toast("Toca Compartir log")); }catch(e){ toast("Toca Compartir log"); } }; const _dV=$("#diagView"); if(_dV) _dV.textContent=_rbDiag.length?_rbDiag.join("\n"):"Todavía no hay eventos de reproducción en esta sesión."; }catch(e){}
document.addEventListener("click",e=>{const m=$("#dotsMenu");if(m&&m.classList.contains("open")&&!e.target.closest("#dotsMenu")&&!e.target.closest("#dotsBtn"))closeDotsMenu()});


if(window.OndaPwaUi)window.OndaPwaUi.init({load,toast,getActiveSection:()=>activeSection});

buildGenres();loadCountries().then(load);updateDownloadLinks();setTimeout(()=>{try{if(!document.querySelector(".st")&&!shownOnlyFavs)load()}catch(e){}},4000);
