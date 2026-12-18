"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const recovery=require("../playback-recovery.js");

test("clasifica errores de Media y play",()=>{
  assert.equal(recovery.categorizeMediaError(2),"red");
  assert.equal(recovery.categorizeMediaError(4),"formato no soportado");
  assert.equal(recovery.categorizePlayError({name:"NotAllowedError"}),"autoplay");
  assert.equal(recovery.categorizePlayError({name:"AbortError"}),"red");
});
test("plan directo prioriza audio sin CORS y conserva CORS como alternativa",()=>{
  assert.deepEqual(recovery.createModePlan({url:"https://radio.example/live"},false),[
    {kind:"direct",url:"https://radio.example/live",cors:false,https:false},
    {kind:"direct",url:"https://radio.example/live",cors:true,https:false}
  ]);
});
test("plan HLS y alternativa HTTPS no fabrican hosts",()=>{
  const modes=recovery.createModePlan({url_resolved:"http://radio.example/live.m3u8",hls:1},true);
  assert.deepEqual(modes.map(x=>x.url),[
    "http://radio.example/live.m3u8","http://radio.example/live.m3u8",
    "https://radio.example/live.m3u8","https://radio.example/live.m3u8"
  ]);
  assert.equal(modes[0].kind,"hls");
  assert.equal(modes[1].kind,"direct");
});
test("decisión de recuperación mantiene orden y límite",()=>{
  assert.equal(recovery.getFailureAction("autoplay",0,3,0,2),"stop");
  assert.equal(recovery.getFailureAction("timeout 15s",0,3,0,2),"retry");
  assert.equal(recovery.getFailureAction("red",3,3,0,2),"next-mode");
  assert.equal(recovery.getFailureAction("formato no soportado",0,3,1,2),"next-variant");
});
