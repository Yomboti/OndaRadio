(function(root){
  "use strict";
  function createJsonStore(storage){
    if(!storage) throw new TypeError("storage es obligatorio");
    return {
      get(key,fallback){
        try{const raw=storage.getItem(key);return raw?JSON.parse(raw):fallback;}
        catch(e){return fallback;}
      },
      set(key,value){
        try{storage.setItem(key,JSON.stringify(value));return true;}
        catch(e){return false;}
      },
      remove(key){
        try{storage.removeItem(key);return true;}
        catch(e){return false;}
      }
    };
  }
  const api={createJsonStore};
  if(typeof module!=="undefined"&&module.exports) module.exports=api;
  root.OndaStateStore=api;
})(typeof globalThis!=="undefined"?globalThis:this);
