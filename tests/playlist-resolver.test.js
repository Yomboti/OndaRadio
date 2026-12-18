const test = require("node:test");
const assert = require("node:assert/strict");
const {
  parsePlaylistText,
  isPlaylistUrl,
  isHlsManifest
} = require("../playlist-resolver.js");

test("PLS entries are sorted by File index and keep titles", () => {
  const input = [
    "[playlist]",
    "File2=https://radio.example/second.mp3",
    "Title2=Second",
    "File1=https://radio.example/first.mp3",
    "Title1=First",
    "NumberOfEntries=2",
    "Version=2"
  ].join("\n");
  assert.deepEqual(parsePlaylistText(input, "https://radio.example/list.pls"), [
    { url: "https://radio.example/first.mp3", title: "First" },
    { url: "https://radio.example/second.mp3", title: "Second" }
  ]);
});

test("M3U EXTINF titles and relative URLs are resolved", () => {
  const input = [
    "#EXTM3U",
    "#EXTINF:-1,Station One",
    "/stream/one.mp3",
    "#EXTINF:-1,Station Two",
    "https://cdn.example/two.aac"
  ].join("\n");
  assert.deepEqual(parsePlaylistText(input, "https://radio.example/lists/channels.m3u"), [
    { url: "https://radio.example/stream/one.mp3", title: "Station One" },
    { url: "https://cdn.example/two.aac", title: "Station Two" }
  ]);
});

test("invalid lines are ignored without producing non-http targets", () => {
  const input = "#EXTM3U\nnot a URL\njavascript:alert(1)\nhttps://ok.example/live";
  assert.deepEqual(parsePlaylistText(input, "https://radio.example/list.m3u"), [
    { url: "https://ok.example/live", title: "" }
  ]);
});

test("HLS manifests are not treated as ordinary M3U playlists", () => {
  assert.equal(isPlaylistUrl("https://radio.example/list.pls"), true);
  assert.equal(isPlaylistUrl("https://radio.example/list.m3u?x=1"), true);
  assert.equal(isPlaylistUrl("https://radio.example/live.m3u8"), false);
  assert.equal(isHlsManifest("https://radio.example/live.m3u8?token=1"), true);
  assert.equal(isHlsManifest("https://radio.example/list.m3u"), false);
});
