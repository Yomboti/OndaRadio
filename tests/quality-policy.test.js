"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const q=require("../quality-policy.js");
test("128 kbps acepta solo 118 a 138 inclusive",()=>{
  for(const n of [118,120,128,135,138])assert.equal(q.matches(n,128),true);
  for(const n of [0,117,139,160])assert.equal(q.matches(n,128),false);
});
test("64, 192 y 256 usan margen simétrico de 10",()=>{
  assert.equal(q.matches(54,64),true);assert.equal(q.matches(74,64),true);assert.equal(q.matches(53,64),false);
  assert.equal(q.matches(182,192),true);assert.equal(q.matches(202,192),true);assert.equal(q.matches(203,192),false);
  assert.equal(q.matches(246,256),true);assert.equal(q.matches(266,256),true);assert.equal(q.matches(267,256),false);
});
test("cualquier calidad no filtra y bitrate desconocido solo pasa en cualquier calidad",()=>{
  assert.equal(q.matches(0,0),true);assert.equal(q.matches(128,0),true);assert.equal(q.matches(0,128),false);
});
test("filter removes all variants outside selected interval",()=>{
  const xs=[{bitrate:96},{bitrate:120},{bitrate:135},{bitrate:160}];
  assert.deepEqual(q.filter(xs,128,x=>x.bitrate),[{bitrate:120},{bitrate:135}]);
});
test("closest chooses only within the accepted range",()=>{
  const xs=[{bitrate:96},{bitrate:120},{bitrate:135},{bitrate:160}];
  assert.deepEqual(q.pickClosest(q.filter(xs,128,x=>x.bitrate),128,x=>x.bitrate),{bitrate:135});
  assert.deepEqual(q.pickClosest(q.filter(xs,128,x=>x.bitrate).filter(x=>x.bitrate>130),128,x=>x.bitrate),{bitrate:135});
});
