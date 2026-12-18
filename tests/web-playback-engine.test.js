const test=require("node:test");
const assert=require("node:assert/strict");
const {createDirectAudio,createHlsPlayback}=require("../web-playback-engine.js");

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

test("HLS attaches, loads source, retries media errors and starts video",()=>{
 const handlers={},calls=[];
 class FakeHls{
  static Events={ERROR:"error",MANIFEST_PARSED:"manifest",MEDIA_ATTACHED:"attached"};
  static ErrorTypes={MEDIA_ERROR:"media",NETWORK_ERROR:"network"};
  static isSupported(){return true;}
  constructor(){this.recovered=0;}
  on(name,fn){handlers[name]=fn;}
  attachMedia(video){calls.push("attach");handlers.attached();}
  loadSource(url){calls.push("source:"+url);}
  recoverMediaError(){this.recovered++;}
  destroy(){calls.push("destroy");}
 }
 const video={parentNode:{removeChild(){calls.push("remove");}},play(){calls.push("play");return Promise.resolve();},pause(){calls.push("pause");},removeAttribute(k){calls.push("remove:"+k);},load(){calls.push("load");}};
 const events=[];
 const attempt=createHlsPlayback({Hls:FakeHls,video,url:"https://radio.example/live.m3u8",onPlaying:()=>events.push("playing"),onError:d=>events.push(d)});
 assert.deepEqual(calls.slice(0,2),["attach","source:https://radio.example/live.m3u8"]);
 handlers.error("error",{fatal:true,type:"media"});assert.equal(attempt.controller.recovered,1);
 handlers.manifest();assert.ok(calls.includes("play"));
 video.onplaying();assert.deepEqual(events,["playing"]);
 attempt.destroy();assert.ok(calls.includes("destroy"));assert.equal(video.onplaying,null);
});
test("HLS network fatal errors are surfaced and stale callbacks ignored",()=>{
 const handlers={};
 class FakeHls{static Events={ERROR:"error",MANIFEST_PARSED:"manifest",MEDIA_ATTACHED:"attached"};static ErrorTypes={MEDIA_ERROR:"media",NETWORK_ERROR:"network"};static isSupported(){return true;}on(n,f){handlers[n]=f;}attachMedia(){}loadSource(){}recoverMediaError(){}destroy(){}}
 const video={play(){return Promise.resolve();},pause(){},removeAttribute(){},load(){}};
 let current=true;const events=[];
 const attempt=createHlsPlayback({Hls:FakeHls,video,url:"https://radio.example/a.m3u8",isCurrent:()=>current,onError:d=>events.push(d)});
 handlers.error("error",{fatal:true,type:"network"});assert.deepEqual(events,["red"]);
 current=false;handlers.error("error",{fatal:true,type:"network"});assert.deepEqual(events,["red"]);
 attempt.destroy();
});

test("HLS limits media recovery and escalates after the configured retries",()=>{
 const handlers={},events=[];
 class FakeHls{static Events={ERROR:"error",MANIFEST_PARSED:"manifest",MEDIA_ATTACHED:"attached"};static ErrorTypes={MEDIA_ERROR:"media",NETWORK_ERROR:"network"};static isSupported(){return true;}constructor(){this.recovered=0;}on(n,f){handlers[n]=f;}attachMedia(){}loadSource(){}recoverMediaError(){this.recovered++;}destroy(){}}
 const video={play(){return Promise.resolve();},pause(){},removeAttribute(){},load(){}};
 const attempt=createHlsPlayback({Hls:FakeHls,video,url:"https://radio.example/a.m3u8",maxMediaRetries:2,onError:d=>events.push(d)});
 for(let i=0;i<3;i++)handlers.error("error",{fatal:true,type:"media"});
 assert.equal(attempt.controller.recovered,2);
 assert.deepEqual(events,["formato no soportado"]);
 attempt.destroy();
});
