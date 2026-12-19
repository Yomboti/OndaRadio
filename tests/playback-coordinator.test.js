"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const coordinator=require("../playback-coordinator.js");
const recovery=require("../playback-recovery.js");

test("ignora callbacks de intentos anteriores",()=>{
  assert.equal(coordinator.isStale(4,5),true);
  assert.equal(coordinator.isStale(5,5),false);
});
test("calcula backoff exponencial acotado al flujo actual",()=>{
  assert.equal(coordinator.retryDelay(0),2000);
  assert.equal(coordinator.retryDelay(1),2000);
  assert.equal(coordinator.retryDelay(2),4000);
  assert.equal(coordinator.retryDelay(3),8000);
});
test("coordina stop, retry, siguiente modo y siguiente variante",()=>{
  assert.equal(coordinator.decideFailure(recovery,"autoplay",0,3,0,2),"stop");
  assert.equal(coordinator.decideFailure(recovery,"red",0,3,0,2),"retry");
  assert.equal(coordinator.decideFailure(recovery,"red",3,3,0,2),"next-mode");
  assert.equal(coordinator.decideFailure(recovery,"formato no soportado",0,3,1,2),"next-variant");
});
test("genera un error final comprensible cuando no quedan variantes",()=>{
  assert.match(coordinator.exhaustedMessage({name:"SomaFM"}, "formato no soportado"),/SomaFM.*formato no soportado/);
});

test("solo avanza a una variante cuando la emisora actual pertenece a la lista",()=>{
  const pool=[{url:"https://radio.example/128.mp3"},{url:"https://radio.example/256.mp3"}];
  const key=item=>item.url;
  assert.equal(coordinator.nextVariant(pool,pool[0].url,key),pool[1]);
  assert.equal(coordinator.nextVariant(pool,pool[1].url,key),null);
  assert.equal(coordinator.nextVariant(pool,"https://other.example/live",key),null);
});

test("conserva el primer stream PLS y todos sus servidores alternativos reales",()=>{
  const station={stationuuid:"soma-groovesalad",name:"SomaFM Groove Salad",url:"https://somafm.com/groovesalad.pls",bitrate:128};
  const variants=coordinator.buildPlaylistVariants(
    station,
    "https://ice4.somafm.com/groovesalad-128-mp3",
    ["https://ice5.somafm.com/groovesalad-128-mp3","https://ice4.somafm.com/groovesalad-128-mp3","javascript:alert(1)"]
  );
  assert.deepEqual(variants.map(item=>item.url),[
    "https://ice4.somafm.com/groovesalad-128-mp3",
    "https://ice5.somafm.com/groovesalad-128-mp3"
  ]);
  assert.equal(variants[0].stationuuid,station.stationuuid);
  assert.equal(variants[0]._metadataUrl,variants[0].url);
  assert.equal(variants[0]._metadataUrlPending,false);
});

test("un lector ICY antiguo no puede limpiar ni publicar sobre el lector actual",()=>{
  const oldReader={id:"old"}, activeReader={id:"active"};
  assert.equal(coordinator.isCurrentReader(oldReader,activeReader,4,5,8,8),false);
  assert.equal(coordinator.isCurrentReader(activeReader,activeReader,5,5,8,8),true);
  assert.equal(coordinator.isCurrentReader(activeReader,activeReader,5,5,7,8),false);
  assert.equal(coordinator.isCurrentReader(null,activeReader,5,5,8,8),false);
});
