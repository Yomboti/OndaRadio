(function(root){
  "use strict";
  const RELIGIOUS_TERMS = [
    "religion","religious","religiosa","religioso","religiosas","religiosos",
    "christian","christianity","christian radio","cristiano","cristiana","cristianismo",
    "iglesia","iglesias","church","churches","gospel","evangelio","evangelical","evangelica","evangelico",
    "worship","adoracion","adoration","alabanza","praise","hymn","hymns","himno","himnos",
    "sacred music","musica sacra","liturgical","liturgia","liturgico","liturgica",
    "sermon","sermons","sermones","predica","predicas","predicacion","preaching",
    "prayer","prayers","oracion","oraciones","rezos","pray","bible","biblia","biblical",
    "quran","koran","islam","islamic","muslim","musulman","musulmana","mezquita","mosque",
    "judaism","jewish","judio","judia","judaismo","torah","tora","sinagoga","synagogue",
    "hindu","hinduism","hinduismo","buddhist","buddhism","budista","budismo",
    "sikh","sikhism","sijismo","mormon","mormonism","jehovah","testigos de jehova",
    "adventist","adventista","pentecostal","pentecostes","catholic","catolico","catolica",
    "protestant","protestante","orthodox christian","ortodoxo cristiano","religious music"
  ];
  const NON_MUSIC_TERMS = [
    "talk","talk radio","news","noticias","sport","sports","deportes","podcast","podcasts",
    "comedy","comedia","spoken word","radio talk","debate","debates","interview","interviews",
    "entrevista","entrevistas","current affairs","actualidad","serious talk"
  ];
  function normalize(value){
    return String(value == null ? "" : value).toLowerCase()
      .normalize("NFD").replace(/[\\u0300-\\u036f]/g,"")
      .replace(/[_/|]+/g," ").replace(/[^a-z0-9]+/g," ").trim();
  }
  function containsTerm(haystack, terms){
    const padded = " " + normalize(haystack) + " ";
    return terms.some(term => padded.includes(" " + normalize(term) + " "));
  }
  function isAllowedMusicStation(station){
    if(!station) return false;
    const fields = [
      station.name, station.tags, station.genre, station.description,
      station.homepage, station.program, station.category
    ].filter(Boolean).join(" ");
    if(!normalize(fields)) return false;
    return !containsTerm(fields, RELIGIOUS_TERMS) && !containsTerm(fields, NON_MUSIC_TERMS);
  }
  const api = { isAllowedMusicStation, normalize };
  if(typeof module !== "undefined" && module.exports) module.exports = api;
  root.OndaContentPolicy = api;
})(typeof globalThis !== "undefined" ? globalThis : this);
