const test=require("node:test");
const assert=require("node:assert/strict");
const {createJsonStore}=require("../state-store.js");

test("JSON store reads and writes structured values",()=>{
 const data=new Map(),storage={getItem:k=>data.has(k)?data.get(k):null,setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)};
 const store=createJsonStore(storage);
 assert.deepEqual(store.get("favorites",{}),{});
 assert.equal(store.set("favorites",{a:1}),true);
 assert.deepEqual(store.get("favorites",{}),{a:1});
 assert.equal(store.remove("favorites"),true);
 assert.deepEqual(store.get("favorites",{}),{});
});

test("JSON store safely handles malformed JSON and unavailable storage",()=>{
 const store=createJsonStore({getItem:()=>"{" ,setItem(){throw Error("quota")},removeItem(){throw Error("denied")}});
 assert.deepEqual(store.get("bad",[]),[]);
 assert.equal(store.set("x",1),false);
 assert.equal(store.remove("x"),false);
});
