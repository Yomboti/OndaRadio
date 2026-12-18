const test = require("node:test");
const assert = require("node:assert/strict");
const policy = require("../content-policy.js");
const model = require("../station-model.js");
const service = require("../catalog-service.js");
globalThis.OndaContentPolicy = policy;
globalThis.OndaStationModel = model;

const jazz = {
  stationuuid: "jazz-1", name: "Jazz FM", tags: "jazz blues",
  url: "https://radio.example/live", lastcheckok: 1, bitrate: 192
};

test("loads and normalizes primary Radio Browser results", async () => {
  const result = await service.loadCatalog({
    fetchPrimary: async () => [jazz],
    delay: async () => {}
  });
  assert.equal(result.source, "radio-browser");
  assert.equal(result.stations.length, 1);
  assert.equal(result.stations[0].streamUrl, jazz.url);
});

test("retries primary source and reports retry", async () => {
  let calls = 0;
  const retries = [];
  const result = await service.loadCatalog({
    fetchPrimary: async () => {
      calls++;
      if (calls === 1) throw new Error("temporary");
      return [jazz];
    },
    onRetry: attempt => retries.push(attempt),
    delay: async () => {}
  });
  assert.equal(calls, 2);
  assert.deepEqual(retries, [1]);
  assert.equal(result.stations.length, 1);
});

test("uses fallback only after primary source fails", async () => {
  let fallbackCalls = 0;
  const result = await service.loadCatalog({
    fetchPrimary: async () => { throw new Error("offline"); },
    fetchFallback: async () => {
      fallbackCalls++;
      return [Object.assign({}, jazz, {stationuuid: "soma-jazz"})];
    },
    attempts: 1,
    delay: async () => {}
  });
  assert.equal(fallbackCalls, 1);
  assert.equal(result.source, "fallback");
  assert.equal(result.stations[0].source, "SomaFM");
});

test("rejects non-musical and unverified primary stations", async () => {
  const result = await service.loadCatalog({
    fetchPrimary: async () => [
      jazz,
      Object.assign({}, jazz, {stationuuid: "religious", name: "Christian Rock Radio", tags: "rock christian"}),
      Object.assign({}, jazz, {stationuuid: "unchecked", lastcheckok: 0})
    ],
    delay: async () => {}
  });
  assert.deepEqual(result.stations.map(s => s.stationuuid), ["jazz-1"]);
});

test("does not invoke fallback for an empty successful primary response", async () => {
  let fallbackCalls = 0;
  const result = await service.loadCatalog({
    fetchPrimary: async () => [],
    fetchFallback: async () => { fallbackCalls++; return [jazz]; },
    delay: async () => {}
  });
  assert.equal(result.source, "radio-browser");
  assert.equal(result.stations.length, 0);
  assert.equal(fallbackCalls, 0);
});
