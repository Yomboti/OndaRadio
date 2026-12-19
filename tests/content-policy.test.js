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
  [{name:"Rock clásico",tags:"rock"}, true],
  [{name:"Radio sin clasificar",tags:""}, false],
  [{name:"Station X",tags:"top 40 hits"}, true],
  [{name:"Station X",tags:"soul church choir"}, false],
  [{name:"Radio de música",tags:"musica instrumental"}, true],
  [{name:"Bhajan Radio",tags:"classical"}, false],
  [{name:"Radio de actualidad",tags:"pop"}, false],
  [{name:"India Pop FM",countrycode:"IN",country:"India",tags:"pop music"}, false],
  [{name:"Seoul Dance",countrycode:"KR",country:"South Korea",tags:"dance music"}, false],
  [{name:"Pyongyang Radio",countrycode:"KP",country:"North Korea",tags:"pop music"}, false],
  [{name:"Korean Pop Radio",country:"Republic of Korea",tags:"k-pop"}, false],
  [{name:"Havana Salsa",countrycode:"CU",country:"Cuba",tags:"salsa music"}, true]
];

for (const [station, expected] of cases) {
  assert.equal(isAllowedMusicStation(station), expected, station.name);
}
process.stdout.write("Content policy: " + cases.length + " cases passed\n");
