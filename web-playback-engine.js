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
  const api={createDirectAudio};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaWebPlaybackEngine=api;
})(typeof globalThis!=="undefined"?globalThis:this);
