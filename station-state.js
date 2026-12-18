(function(root){
  "use strict";
  function createStationState(store){
    if(!store||typeof store.get!=="function"||typeof store.set!=="function") throw new TypeError("store JSON requerido");
    const stationKey=s=>String((s&&s.stationuuid)||((s&&(s.url_resolved||s.url))||"")).trim();
    const snapshot=s=>{
      if(!s||!stationKey(s)) return null;
      return {stationuuid:s.stationuuid||"",name:s.name||"Radio",url:s.url||s.url_resolved||"",url_resolved:s.url_resolved||s.url||"",homepage:s.homepage||"",favicon:s.favicon||"",tags:s.tags||"",country:s.country||"",countrycode:s.countrycode||"",language:s.language||"",codec:s.codec||"",bitrate:Number(s.bitrate)||0,hls:Number(s.hls)||0};
    };
    return {
      loadFavorites(){const value=store.get("or_favs",{});return value&&typeof value==="object"&&!Array.isArray(value)?value:{};},
      saveFavorites(value){return store.set("or_favs",value&&typeof value==="object"&&!Array.isArray(value)?value:{});},
      loadHistory(){const value=store.get("or_history",[]);return Array.isArray(value)?value:[];},
      recordStation(station,limit){
        const item=snapshot(station);if(!item)return this.loadHistory();
        const key=stationKey(item),history=this.loadHistory().filter(x=>stationKey(x)!==key);
        history.unshift(Object.assign(item,{playedAt:Date.now()}));
        const bounded=history.slice(0,Math.max(1,Number(limit)||50));
        store.set("or_history",bounded);return bounded;
      },
      loadPlaybackState(){const value=store.get("or_playback_state",{});return value&&typeof value==="object"&&!Array.isArray(value)?value:{};},
      savePlaybackState(station,playing){
        const item=snapshot(station);if(!item)return false;
        return store.set("or_playback_state",{station:item,playing:!!playing,updatedAt:Date.now()});
      }
    };
  }
  const api={createStationState};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaStationState=api;
})(typeof globalThis!=="undefined"?globalThis:this);
