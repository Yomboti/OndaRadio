const assert = require("node:assert/strict");
const { isAllowedMusicStation } = require("../content-policy.js");

const cases = [
  [{name:"SomaFM Underground 80s",tags:"80s alternative new wave"}, true],
  [{name:"Radio Salsa",tags:"salsa tropical latin music"}, true],
  [{name:"Jazz FM",tags:"jazz blues instrumental"}, true],
  [{name:"Christian Rock Radio",tags:"rock christian music"}, false],
  [{name:"Radio Gospel",tags:"gospel soul"}, false],
  [{name:"Emisora La Iglesia",tags:"salsa"}, false],
  [{name:"Radio Islam",tags:"music"}, false],
  [{name:"Jewish Music Radio",tags:"traditional"}, false],
  [{name:"Radio Noticias",tags:"pop"}, false],
  [{name:"Sports Talk",tags:"music"}, false],
  [{name:"Podcast de Rock",tags:"rock"}, false],
  [{name:"Radio de Oración",tags:"musica latina"}, false],
  [{name:"Rock clásico",tags:"rock"}, true]
];

for (const [station, expected] of cases) {
  assert.equal(isAllowedMusicStation(station), expected, station.name);
}
process.stdout.write("Content policy: " + cases.length + " cases passed\\n");
