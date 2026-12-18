const test=require("node:test");
const assert=require("node:assert/strict");
const {createJsonStore}=require("../state-store.js");
const {createStationState}=require("../station-state.js");

test("favorites, bounded history and playback snapshot persist through the JSON store",()=>{
 const data=new Map(),store=createJsonStore({getItem:k=>data.has(k)?data.get(k):null,setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)});
 const state=createStationState(store),a={stationuuid:"a",name:"Jazz",url:"https://radio.test/a",codec:"MP3",bitrate:128};
 assert.deepEqual(state.loadFavorites(),{});
 assert.equal(state.saveFavorites({a}),true);
 assert.equal(state.loadFavorites().a.name,"Jazz");
 state.recordStation(a,2);
 state.recordStation({stationuuid:"b",name:"Rock",url:"https://radio.test/b"},2);
 state.recordStation(a,2);
 assert.deepEqual(state.loadHistory().map(x=>x.stationuuid),["a","b"]);
 assert.equal(state.loadHistory()[0].playedAt>0,true);
 assert.equal(state.savePlaybackState(a,true),true);
 const snapshot=state.loadPlaybackState();
 assert.equal(snapshot.station.stationuuid,"a");
 assert.equal(snapshot.playing,true);
});

test("invalid stations are not added to history or playback state",()=>{
 const data=new Map(),store=createJsonStore({getItem:k=>data.get(k)||null,setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)});
 const state=createStationState(store);
 assert.deepEqual(state.recordStation(null),[]);
 assert.equal(state.savePlaybackState(null,true),false);
});
