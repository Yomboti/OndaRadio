(function(root){
  "use strict";
  async function fetchFallbackStations(options){
    const o=options||{}, fetchJson=o.fetchJson;
    if(typeof fetchJson!=="function") throw new TypeError("fetchJson es obligatorio");
    const query=String(o.query||"").trim().toLowerCase();
    const genre=String(o.genre||"").trim().toLowerCase();
    const country=String(o.country||"").trim().toLowerCase();
    const playable=typeof o.isPlayableStation==="function"?o.isPlayableStation:()=>true;
    const out=[];
    try{
      const data=await fetchJson("https://api.laut.fm/stations",12000);
      let stations=Array.isArray(data)?data.filter(x=>x&&x.active&&x.stream_url):[];
      if(query) stations=stations.filter(x=>((x.name||"")+" "+(x.display_name||"")+" "+((x.genres||[]).join(" "))+" "+(x.location||"")).toLowerCase().includes(query));
      stations.sort((a,b)=>(a.position||9999)-(b.position||9999));
      stations.slice(0,150).forEach(x=>{
        const genres=(x.genres||[]).join(",");
        const location=(x.location||"").toLowerCase();
        if(genre&&genre!=="fav"&&!genres.toLowerCase().includes(genre)) return;
        if(country&&!location.includes(country)) return;
        const station={stationuuid:"laut-"+x.name,name:x.display_name||x.name,url:x.stream_url,url_resolved:x.stream_url,homepage:x.page_url||"",favicon:(x.images&&(x.images.station_120x120||x.images.station))||"",tags:genres.toLowerCase(),country:x.location||"",countrycode:"",language:"",votes:100000-(x.position||0),codec:"MP3",bitrate:128,hls:0,lastcheckok:1,altSource:"laut.fm (2º por cantidad)"};
        if(playable(station)) out.push(station);
      });
    }catch(e){}
    try{
      const data=await fetchJson("https://somafm.com/channels.json",9000);
      const channels=(data&&data.channels)||[];
      channels.forEach(c=>{
        if(!c||!c.id) return;
        const searchable=((c.title||c.id)+" "+(c.genre||"")+" "+(c.description||"")).toLowerCase();
        if(query&&!searchable.includes(query)) return;
        const tags=((c.genre||"")+" "+(c.description||"")).toLowerCase();
        if(genre&&genre!=="fav"&&!tags.includes(genre)) return;
        if(country&&!["us","usa","united states","united states of america","estados unidos","eeuu"].includes(country)) return;
        const pl=(c.playlists||[]).find(x=>/mp3/i.test(x.format||""))||(c.playlists||[])[0]||{};
        const fmt=((pl.format||"mp3")+"").toUpperCase().replace("AACP","AAC+");
        const br=/128/.test(pl.url||"")?128:(/256/.test(pl.url||"")?256:128);
        const station={stationuuid:"soma-"+c.id,name:"SomaFM · "+(c.title||c.id),url:(pl&&pl.url)||"",url_resolved:(pl&&pl.url)||"",homepage:"https://somafm.com/"+c.id+"/",favicon:c.image||c.largeimage||"",tags,country:"EEUU (SomaFM)",countrycode:"US",language:"english",votes:c.listeners||0,codec:fmt==="AAC+"?"AAC":fmt,bitrate:br,hls:0,lastcheckok:1,altSource:"SomaFM (3º por cantidad)"};
        if(playable(station)) out.push(station);
      });
    }catch(e){}
    return out;
  }
  const api={fetchFallbackStations};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaStationAdapters=api;
})(typeof globalThis!=="undefined"?globalThis:this);
