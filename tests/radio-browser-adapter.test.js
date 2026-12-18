const test=require("node:test");
const assert=require("node:assert/strict");
const {createRadioBrowserAdapter}=require("../radio-browser-adapter.js");

function storageMock(){
  const values=new Map();
  return {getItem:key=>values.has(key)?values.get(key):null,setItem:(key,value)=>values.set(key,String(value)),removeItem:key=>values.delete(key)};
}

test("restores cached live mirrors and keeps the known fallback servers",()=>{
  const storage=storageMock();
  storage.setItem("or_mpd36",JSON.stringify({alive:["nl1.api.radio-browser.info"],dead:["de2.api.radio-browser.info"]}));
  const adapter=createRadioBrowserAdapter({fetch:async()=>{throw new Error("not expected")},storage});
  assert.equal(adapter.getBases()[0],"https://nl1.api.radio-browser.info/json");
  assert.ok(adapter.getBases().includes("https://de1.api.radio-browser.info/json"));
});

test("refreshes and persists live mirrors after probing the server list",async()=>{
  const storage=storageMock(),calls=[];
  const fetch=async url=>{
    calls.push(url);
    if(url.endsWith("/servers"))return {ok:true,json:async()=>[{name:"a.api.radio-browser.info"},{name:"b.api.radio-browser.info"}]};
    return {ok:url.includes("a.api-radio-browser")||url.includes("a.api.radio-browser.info"),json:async()=>[]};
  };
  const adapter=createRadioBrowserAdapter({fetch,storage});
  const bases=await adapter.refreshMirrors();
  assert.equal(bases[0],"https://a.api.radio-browser.info/json");
  assert.ok(calls.some(url=>url.includes("/stations/topvote/1")));
  assert.ok(JSON.parse(storage.getItem("or_mpd36")).alive.includes("a.api.radio-browser.info"));
});

test("request tries the next mirror and returns parsed JSON",async()=>{
  const calls=[];
  const fetch=async url=>{
    calls.push(url);
    if(url.startsWith("https://de1."))return {ok:false,status:503};
    return {ok:true,json:async()=>[{stationuuid:"jazz"}]};
  };
  const adapter=createRadioBrowserAdapter({fetch});
  const result=await adapter.request("/stations/topvote/1",50);
  assert.equal(result[0].stationuuid,"jazz");
  assert.equal(calls.length,2);
  assert.ok(calls[1].startsWith("https://de2."));
});

test("resolves a Radio Browser station URL once and skips alternate providers",async()=>{
  const calls=[];
  const adapter=createRadioBrowserAdapter({fetch:async url=>{
    calls.push(url);
    return {ok:true,json:async()=>({ok:true,url:"https://stream.example/live"})};
  }});
  const station={stationuuid:"rb-123"};
  assert.equal(await adapter.getRealLink(station),"https://stream.example/live");
  assert.equal(await adapter.getRealLink(station),"https://stream.example/live");
  assert.equal(calls.length,1);
  assert.equal(await adapter.getRealLink({stationuuid:"soma-channel"}),null);
  assert.equal(calls.length,1);
});
