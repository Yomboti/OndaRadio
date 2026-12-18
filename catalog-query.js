(function(root){
  "use strict";
  function buildCatalogQuery(options){
    const o=options||{};
    const params=new URLSearchParams();
    params.set("hidebroken","true");
    params.set("limit","80");
    params.set("order",o.sort||"votes");
    if((o.sort||"votes")!=="name") params.set("reverse","true");
    const query=String(o.query||"").trim();
    const country=String(o.country||"").trim();
    const genre=String(o.genre||"").trim();
    let mode="topvote";
    if(query||country||(genre&&genre!=="fav")){
      mode="search";
      if(query) params.set("name",query);
      if(country) params.set("country",country);
      if(genre&&genre!=="fav"){
        params.set("tag",genre);
        params.set("tagExact","false");
      }
    }
    const target=Number(o.qualityTarget)||0;
    if(target>0){
      mode="search";
      params.set("bitrateMin",String(target-10));
      params.set("bitrateMax",String(target+10));
    }
    return {mode,qs:params.toString()};
  }
  const api={buildCatalogQuery};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaCatalogQuery=api;
})(typeof globalThis!=="undefined"?globalThis:this);
