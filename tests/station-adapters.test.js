const test=require("node:test");
const assert=require("node:assert/strict");
const {fetchFallbackStations}=require("../station-adapters.js");

test("laut.fm stations are normalized with music/location tags",async()=>{
 const calls=[];
 const result=await fetchFallbackStations({fetchJson:async(url)=>{calls.push(url);if(url.includes("laut.fm"))return [{name:"jazz",display_name:"Jazz FM",active:true,stream_url:"https://laut.fm/jazz",genres:["Jazz"],position:2,location:"Berlin"}];return {channels:[]};}});
 assert.equal(result.length,1);
 assert.equal(result[0].stationuuid,"laut-jazz");
 assert.equal(result[0].url_resolved,"https://laut.fm/jazz");
 assert.match(result[0].tags,/music berlin/);
 assert.ok(calls[0].includes("api.laut.fm/stations"));
});

test("SomaFM retains its official playlist URL without synthesizing hosts",async()=>{
 const result=await fetchFallbackStations({fetchJson:async url=>url.includes("laut.fm")?[]:{channels:[{id:"groovesalad",title:"Groove Salad",genre:"Ambient",playlists:[{format:"mp3",url:"https://somafm.com/groovesalad.pls"}]}]}});
 assert.equal(result.length,1);
 assert.equal(result[0].url,"https://somafm.com/groovesalad.pls");
 assert.equal(result[0].url_resolved,result[0].url);
});

test("fallback applies query and shared music policy before returning stations",async()=>{
 const result=await fetchFallbackStations({query:"jazz",isPlayableStation:s=>!s.name.includes("Blocked"),fetchJson:async url=>url.includes("laut.fm")?[
 {name:"jazz",display_name:"Jazz FM",active:true,stream_url:"https://laut.fm/jazz",genres:["Jazz"],location:"Berlin"},
 {name:"blocked",display_name:"Blocked Jazz",active:true,stream_url:"https://laut.fm/blocked",genres:["Jazz"],location:"Berlin"},
 {name:"rock",display_name:"Rock",active:true,stream_url:"https://laut.fm/rock",genres:["Rock"],location:"Berlin"}
 ]:{channels:[]}});
 assert.deepEqual(result.map(s=>s.name),["Jazz FM"]);
});
