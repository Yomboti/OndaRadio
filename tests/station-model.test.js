const test = require("node:test");
const assert = require("node:assert/strict");
const policy = require("../content-policy.js");
const model = require("../station-model.js");
globalThis.OndaContentPolicy = policy;

test("normalizes Radio Browser station without losing source fields", () => {
  const raw = {
    stationuuid: "abc-123",
    name: " Jazz FM ",
    url: "http://radio.example/list.pls",
    url_resolved: "http://radio.example/live.mp3",
    countrycode: "us",
    bitrate: "192",
    codec: "mp3",
    tags: "jazz blues",
    lastcheckok: 1
  };
  const station = model.normalizeStation(raw);
  assert.equal(station.stationuuid, "abc-123");
  assert.equal(station.name, "Jazz FM");
  assert.equal(station.streamUrl, "http://radio.example/live.mp3");
  assert.equal(station.countrycode, "US");
  assert.equal(station.bitrate, 192);
  assert.equal(station.lastcheckok, 1);
});

test("normalizes alternative source identity and stream URL", () => {
  const station = model.normalizeStation({
    stationuuid: "soma-underground80s",
    name: "SomaFM Underground 80s",
    url: "https://somafm.com/u80s.pls",
    tags: "80s alternative new wave"
  });
  assert.equal(station.source, "SomaFM");
  assert.equal(station.streamUrl, "https://somafm.com/u80s.pls");
});

test("only HTTP(S) streams with admitted musical metadata are playable", () => {
  assert.equal(model.isPlayableStation({
    name: "Jazz FM", tags: "jazz blues", url: "https://radio.example/live"
  }), true);
  assert.equal(model.isPlayableStation({
    name: "Christian Rock Radio", tags: "rock music christian",
    url: "https://radio.example/live"
  }), false);
  assert.equal(model.isPlayableStation({
    name: "Jazz FM", tags: "jazz", url: "javascript:alert(1)"
  }), false);
  assert.equal(model.isPlayableStation({
    name: "Unknown Station", tags: "", url: "https://radio.example/live"
  }), false);
});

test("invalid records normalize to null", () => {
  assert.equal(model.normalizeStation(null), null);
  assert.equal(model.normalizeStation("not a station"), null);
});

test("sanitizes homepage and artwork URLs to HTTP(S)", () => {
  const station = model.normalizeStation({
    name: "Jazz FM", tags: "jazz", url: "https://radio.example/live",
    homepage: "javascript:alert(1)", favicon: "data:text/html,<script>alert(1)</script>"
  });
  assert.equal(station.homepage, "");
  assert.equal(station.favicon, "");
  const safe = model.normalizeStation({
    name: "Jazz FM", tags: "jazz", url: "https://radio.example/live",
    homepage: "https://radio.example/", favicon: "https://radio.example/logo.png"
  });
  assert.equal(safe.homepage, "https://radio.example/");
  assert.equal(safe.favicon, "https://radio.example/logo.png");
});

test("groups duplicate PLS servers by real format and bitrate, not host", () => {
  const first = {name:"SomaFM Groove Salad",tags:"ambient",codec:"MP3",bitrate:128,url:"https://ice4.somafm.com/groovesalad-128-mp3"};
  const second = {...first,url:"https://ice5.somafm.com/groovesalad-128-mp3"};
  const aac = {...first,codec:"AAC",url:"https://ice4.somafm.com/groovesalad-128-aac"};
  const higher = {...first,bitrate:256,url:"https://ice4.somafm.com/groovesalad-256-mp3"};
  assert.equal(model.qualityKey(first),model.qualityKey(second));
  assert.notEqual(model.qualityKey(first),model.qualityKey(aac));
  assert.notEqual(model.qualityKey(first),model.qualityKey(higher));
});

test("derives codec and bitrate from official SomaFM PLS stream paths", () => {
  const base = {name:"SomaFM Groove Salad",tags:"ambient",url:"https://ice4.somafm.com/groovesalad-128-aac"};
  assert.equal(model.qualityKey(base), "AAC|128|direct");
});
