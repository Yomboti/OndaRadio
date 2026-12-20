"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const vm=require("node:vm");
const html=fs.readFileSync("index.html","utf8");
const sw=fs.readFileSync("sw.js","utf8");
const app=fs.readFileSync("app.js","utf8");
const pwa=fs.readFileSync("pwa-ui.js","utf8");
const build=fs.readFileSync("scripts/build-web.mjs","utf8");

test("scripts inline de la web tienen sintaxis válida",()=>{
  const scripts=[...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)].filter(m=>!/\bsrc\s*=/.test(m[1]));
  assert.ok(scripts.length>=1);
  assert.doesNotThrow(()=>new vm.Script(app,{filename:"app.js"}));
  assert.doesNotThrow(()=>new vm.Script(pwa,{filename:"pwa-ui.js"}));
  scripts.forEach((m,i)=>assert.doesNotThrow(()=>new vm.Script(m[2],{filename:"index.inline-"+(i+1)+".js"})));
});
test("navegación web ofrece Explorar, Favoritos y Recientes",()=>{
  for(const section of ["explore","favorites","recent"]) assert.ok(html.includes('data-section="'+section+'"'),section);
  assert.match(app,/function setActiveSection\(section,options\)/);
  assert.match(app,/stationState\.loadHistory\(\)/);
});
test("build y service worker incluyen los módulos web necesarios",()=>{
  for(const file of ["index.html","manifest.webmanifest","station-state.js","catalog-query.js","playback-recovery.js","quality-policy.js","playback-coordinator.js","pwa-ui.js","app.js","icon-192.png","icon-512.png"]) assert.ok(build.includes('"'+file+'"'),file);
  assert.match(sw,/playback-recovery\.js/);
  assert.ok(sw.includes("ondaradio-shell-v16"));
  assert.ok(sw.includes("./playback-coordinator.js"));
  assert.ok(sw.includes("./apple-touch-icon.png"));
});
