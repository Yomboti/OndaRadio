(function(root){
  "use strict";
  function createDirectAudio(options){
    const o=options||{};
    if(!o.url) throw new TypeError("url es obligatorio");
    const audio=(o.createAudio||(()=>new Audio()))();
    if(o.cors) audio.crossOrigin="anonymous";
    audio.preload="none";
    audio.onplaying=()=>o.onPlaying&&o.onPlaying(audio);
    audio.onpause=()=>o.onPause&&o.onPause(audio);
    audio.onwaiting=()=>o.onWaiting&&o.onWaiting(audio);
    audio.onerror=()=>o.onError&&o.onError(audio.error,audio);
    audio.src=o.url;
    return {
      element:audio,
      start(){
        const promise=audio.play();
        if(promise&&typeof promise.catch==="function") promise.catch(error=>o.onPlayRejected&&o.onPlayRejected(error,audio));
        return promise;
      },
      dispose(){
        audio.onplaying=audio.onpause=audio.onwaiting=audio.onerror=null;
        try{audio.pause();}catch(e){}
        try{audio.removeAttribute("src");audio.load();}catch(e){}
      }
    };
  }

  function createHlsPlayback(options){
    const o=options||{},Hls=o.Hls,video=o.video;
    if(!Hls||!video||!o.url) throw new TypeError("Hls, video y url son obligatorios");
    if(typeof Hls.isSupported==="function"&&!Hls.isSupported()) throw new Error("HLS no soportado");
    const hls=new Hls(o.config||{maxBufferLength:30,maxMaxBufferLength:600,maxBufferSize:6e7,maxBufferHole:.5,fragLoadingMaxRetry:6,manifestLoadingMaxRetry:6,levelLoadingMaxRetry:6});
    let mediaRetries=0,destroyed=false;
    const current=()=>!destroyed&&(!o.isCurrent||o.isCurrent());
    const onError=(ev,data)=>{
      if(!current()||!data||!data.fatal)return;
      if(data.type===Hls.ErrorTypes.MEDIA_ERROR&&mediaRetries<(o.maxMediaRetries==null?2:o.maxMediaRetries)){
        mediaRetries++;
        try{hls.recoverMediaError()}catch(error){o.onError&&o.onError("formato no soportado",error);}
        return;
      }
      o.onError&&o.onError(data.type===Hls.ErrorTypes.NETWORK_ERROR?"red":"formato no soportado",data);
    };
    const onManifest=()=>{
      if(!current())return;
      const promise=video.play();
      if(promise&&typeof promise.catch==="function")promise.catch(error=>{if(current())o.onPlayRejected&&o.onPlayRejected(error);});
    };
    const onAttached=()=>{if(current()){try{hls.loadSource(o.url);}catch(error){o.onError&&o.onError("formato no soportado",error);}}};
    hls.on(Hls.Events.ERROR,onError);
    hls.on(Hls.Events.MANIFEST_PARSED,onManifest);
    hls.on(Hls.Events.MEDIA_ATTACHED,onAttached);
    video.onplaying=()=>{if(current()&&o.onPlaying)o.onPlaying(video);};
    video.onpause=()=>{if(current()&&o.onPause)o.onPause(video);};
    video.onwaiting=()=>{if(current()&&o.onWaiting)o.onWaiting(video);};
    video.onerror=()=>{if(current()&&o.onError)o.onError(o.categorizeMediaError?o.categorizeMediaError(video.error?video.error.code:0):"desconocido",video.error);};
    hls.attachMedia(video);
    return {
      element:video,
      controller:hls,
      destroy(){
        if(destroyed)return;
        destroyed=true;
        video.onplaying=video.onpause=video.onwaiting=video.onerror=null;
        try{hls.destroy();}catch(error){}
        try{video.pause();video.removeAttribute("src");video.load();}catch(error){}
        if(video.parentNode)try{video.parentNode.removeChild(video);}catch(error){}
      }
    };
  }
  const api={createDirectAudio,createHlsPlayback};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaWebPlaybackEngine=api;
})(typeof globalThis!=="undefined"?globalThis:this);
