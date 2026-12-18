"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const {buildCatalogQuery}=require("../catalog-query.js");

test("default catalog query keeps top-voted ordering and legacy parameters",()=>{
  assert.deepEqual(buildCatalogQuery({sort:"votes"}),{
    mode:"topvote",
    qs:"hidebroken=true&limit=80&order=votes&reverse=true"
  });
});
test("search combines query, country and non-exact music genre",()=>{
  assert.deepEqual(buildCatalogQuery({query:"salsa",country:"Cuba",genre:"latin",sort:"clickcount"}),{
    mode:"search",
    qs:"hidebroken=true&limit=80&order=clickcount&reverse=true&name=salsa&country=Cuba&tag=latin&tagExact=false"
  });
});
test("name sorting omits reverse and favorite pseudo-genre is not sent to directory",()=>{
  assert.deepEqual(buildCatalogQuery({sort:"name",genre:"fav"}),{
    mode:"topvote",
    qs:"hidebroken=true&limit=80&order=name"
  });
});
test("query parameters are safely encoded",()=>{
  const result=buildCatalogQuery({query:"rock & roll",genre:"classic rock"});
  assert.match(result.qs,/name=rock\+%26\+roll/);
  assert.match(result.qs,/tag=classic\+rock/);
});

test("adds inclusive Radio Browser bitrate bounds for the selected quality",()=>{
  const q=buildCatalogQuery({qualityTarget:128});
  const p=new URLSearchParams(q.qs);
  assert.equal(p.get("bitrateMin"),"118");
  assert.equal(p.get("bitrateMax"),"138");
  assert.equal(q.mode,"search");
});
test("does not add bitrate bounds for any quality",()=>{
  const q=buildCatalogQuery({qualityTarget:0});
  const p=new URLSearchParams(q.qs);
  assert.equal(p.has("bitrateMin"),false);
  assert.equal(p.has("bitrateMax"),false);
});
