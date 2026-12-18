const test=require("node:test");
const assert=require("node:assert/strict");
const {createDirectAudio}=require("../web-playback-engine.js");

function fakeAudio(){
 const calls=[];
 return {calls,preload:"",src:"",error:{code:2},play(){calls.push("play");return Promise.resolve();},pause(){calls.push("pause");},removeAttribute(k){calls.push("remove:"+k);},load(){calls.push("load");}};
}

test("direct audio configures CORS before source and starts playback",()=>{
 const audio=fakeAudio();
 const attempt=createDirectAudio({url:"https://radio.example/live",cors:true,createAudio:()=>audio});
 assert.equal(audio.crossOrigin,"anonymous");
 assert.equal(audio.src,"https://radio.example/live");
 assert.equal(audio.preload,"none");
 attempt.start();
 assert.ok(audio.calls.includes("play"));
});

test("direct audio routes playback events and disposes its resource",()=>{
 const audio=fakeAudio(),events=[];
 const attempt=createDirectAudio({url:"https://radio.example/live",createAudio:()=>audio,onPlaying:()=>events.push("playing"),onPause:()=>events.push("pause"),onWaiting:()=>events.push("waiting"),onError:()=>events.push("error")});
 audio.onplaying();audio.onpause();audio.onwaiting();audio.onerror();
 assert.deepEqual(events,["playing","pause","waiting","error"]);
 attempt.dispose();
 assert.ok(audio.calls.includes("pause"));
 assert.ok(audio.calls.includes("remove:src"));
 assert.equal(audio.onplaying,null);
});
