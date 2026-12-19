# OndaRadio — Guía de construcción (documento vivo)

> Este documento registra **todo lo que vamos haciendo paso a paso**, para al final crear la **aplicación Android** a partir de lo probado en la web.
> Web de pruebas: https://yomboti.github.io/OndaRadio/ · Repo: https://github.com/Yomboti/OndaRadio
> Regla del proyecto: primero se prueba en la web, luego se lleva a la app. Nada se da por hecho en la app sin haberse visto en la web.

---

## 1. Visión del producto

App de **solo radio de música**, con reproductor avanzado tipo **Poweramp**, pensada para el teléfono del usuario (Mi 10T Pro, Termux/ADB es su entorno habitual).

Funciones objetivo (pedidas por el usuario):
1. Miles de emisoras reales, **solo música**.
2. Organizar/filtrar por **país**, **tipo de música (género)** y **calidad de señal** — y poder filtrar por los tres a la vez.
3. **Extraer los enlaces** de cada emisora (señal, web, logo) y exportar listas (.m3u) para Poweramp/VLC.
4. Reproductor avanzado: **qué canción suena ahora** + **carátula** de la canción.
5. **Descargar/buscar la canción**: botones a plataformas + **bot de Telegram propio** que devuelve el audio.
6. **Ecualizador completo estilo Poweramp** (ver §5).
7. Visualización inspirada en las fotos de Poweramp del usuario (ver §6).

Decisiones de fondo:
- Datos de emisoras: **Radio Browser** (radio-browser.info), API pública con CORS abierto. Servidores `de1`, `de2`, `nl1`; se usa timeout con reintentos entre mirrors.
- Carátula/canción: **iTunes Search API** primero, **Deezer** de respaldo. Título en vivo solo cuando la emisora lo publica (SomaFM, Radio Paradise, Icecast `status-json.xsl`, SHOUTcast `currentsong`).
- Sin cuentas ni contraseñas guardadas en la app. El bot de Telegram se configura solo con su `@usuario`.
- La web es el prototipo; la app Android final cargará esta misma interfaz o su equivalente nativo reutilizando filtros, reproductor, EQ y enlaces.

---

## 2. Historial de construcción (en orden)

### Paso 1 — Primera versión (2026-12-17)
- HTML único con lista de emisoras, filtros por género/país/calidad/formato/orden, buscador, favoritos en el dispositivo, reproductor con hoja completa (portada, play/pausa, anterior/siguiente, volumen), metadatos en vivo, carátula iTunes, botones de descarga (YouTube/YT Music/SoundCloud/Deezer/Telegram), copia de enlaces, exportación `.m3u`, grabación de señal, apagado automático e instalación como PWA.
- Publicada en **GitHub Pages** (`Yomboti/OndaRadio`) con repo y Pages activados vía API de GitHub, y espejo en Zapia Sites.
- **Incidencia encontrada y corregida**: una llave de más en `copyText()` rompía todo el script (la página no cargaba emisoras). Se validó con un parser JS externo antes de republicar. Lección: validar sintaxis JS en cada cambio.

### Paso 2 — Lista inicial integrada (2026-12-17)
- El usuario reportó que no cargaban las emisoras (la red hacia Radio Browser se quedaba esperando).
- Solución: **34 emisoras curadas integradas en la propia página** (música verificada, sin noticias/talk), timeouts de 9 s por mirror y caída elegante a la lista inicial. Verificación: endpoints `countries` (234 países) y `topvote` responden en ~0,6 s con CORS `*`.

### Paso 3 — Selector de calidad por emisora (2026-12-17)
- El usuario pidió poder **elegir la calidad** cuando una emisora transmite en varias señales (ej. 128 y 320 kbps).
- Implementación: al abrir una emisora se buscan sus variantes (mismo nombre base en el directorio + montajes del mismo servidor Icecast vía `status-json.xsl`) y aparece el panel **“🔊 Calidad de la señal”** con botones por formato+bitrate; cambiar de señal no corta la reproducción.
- Correcciones derivadas de capturas del usuario:
  - Títulos basura (“Tracklist: https://…”, el nombre de la propia emisora) se descartan (`isJunkTitle`) para no inventar canciones ni carátulas.
  - Carátula de respaldo en **Deezer** cuando iTunes no encuentra el tema.
  - Etiqueta real por señal: el directorio clasifica mal algunas (FLAC/OPUS salían como “OGG”); ahora se lee el formato por la extensión de la URL y su bitrate real verificado en el servidor (Dance Wave: FLAC 1024, OGG 160, MP3 128, OPUS 96, AAC 64).
  - Opción “⭐ Siempre la mejor” en Dormir y más, para saltar solo a la máxima calidad de cada emisora.

### Paso 4 — Configuración de calidades visibles (2026-12-17)
Pedido del usuario, textual en esencia: *dos opciones; la primera siempre activa hasta que se cambie (mostrar calidad desde la más baja hasta 128 kbps) y la segunda todas las calidades disponibles*.
- Nueva sección **“🎚️ Calidades que se muestran”** con dos botones, **sincronizados** arriba (junto a los botones de calidad) y en su panel:
  - **Hasta 128 kbps** (defecto, guardado en el dispositivo): solo señales ≤128 kbps; si la emisora tiene una sola señal ≤128 el panel de calidad se oculta (no hay nada que elegir) y si la señal actual supera 128, baja sola a la de 128.
  - **Todas las calidades**: muestra todas las señales de la emisora.
- Ajuste el primer intento quedó bajo el reproductor y el usuario no lo veía → duplicado junto al panel de calidad, que es donde mira la pantalla.

### Paso 5 — Señales que fallan (2026-12-17)
- Captura del usuario: Radio Caroline quedaba en “Conectando…” porque la app elegía su señal con IP:puerto (`78.129.202.200:8040`); la página es HTTPS y el navegador bloquea ese tipo de enlace.
- Solución (priorizar lo que suena):
  - Puntuación por señal: **HTTPS + nombre de dominio** por delante; IP:puerto y rutas vacías al final. La agrupación de variantes se ordena por esa puntuación (antes solo por bitrate).
  - **Reintento automático**: si una señal da error, la app salta sola a la siguiente de la misma emisora (respetando el modo ≤128 si está activo).
  - Botones de calidad sin duplicados (misma etiqueta formato+bitrate una sola vez).
- Límite honesto: si una emisora solo existe como IP:puerto, sonará o no según su servidor; la app siempre intenta primero la opción con más probabilidades.

### Paso 6 — Ecualizador completo estilo Poweramp (2026-12-17)
Véase §5 (detalle completo). Resumen: hoja **“🎚️ Ecualizador”** con 10 bandas + Preamp, curva en vivo, presets, tono Bass/Treble, Balance/Stereo Expand/Volume y guardado en el dispositivo. Apertura con botón dedicado y tocando la mini-curva en “Dormir y más”.

---


### Paso 7 — Visualización estilo Poweramp (2026-12-17)
- **Onda de barras** detrás de los controles de transporte (canvas 28 barras, degradado violeta→rosa, brillo superior), animada con `requestAnimationFrame`. Si la señal pasa por la cadena de audio (EQ activo), las barras siguen el espectro **real** (AnalyserNode en derivación de la cadena); si no, se anima de forma decorativa al ritmo del reloj — nunca se congela.
- **Fondo tintado por la carátula**: se calcula el color dominante (muestra 24×24) de la portada/logo y tiñe el reproductor y la página (degradados). Si el servidor de la imagen no permite leer píxeles (CORS), simplemente no se tiñe — no se rompe nada.
- **Fila de iconos** bajo el título (como la foto de Poweramp): visualización 〰️ (encendida/apagada, guardada), dormir 🌙 (30 min), repetir 🔁, aleatoria 🔀 y compartir ↗️ (hoja de compartir del sistema).
- **Pastillas de tiempo** bajo el transporte: transcurrido de escucha en vivo (`0:00`…), EN VIVO, ∞. En radio no hay duración total que mostrar; los segundos cuentan desde que pulsas play.
- La visualización se apaga con el mismo botón guardado en el dispositivo (`or_viz`).


### Paso 8 — Reproductor limpio a pantalla completa + menú ⋮ / Ajustes (2026-12-17)
Pedido del usuario tras ver la captura: *todo lo de abajo, oculto en ajustes de 3 puntitos; el reproductor ajustado a la pantalla del teléfono*.
- La hoja del reproductor ahora es **una sola pantalla** (carátula, título, controles, visualización, volumen) sin scroll largo: carátula limitada al 74 % del ancho, márgenes compactos y áreas seguras.
- **Debajo de los controles ya no hay paneles**: todo (Conseguir la canción, Calidades que se muestran, Enlaces de esta radio, Dormir y más con la mini-curva EQ) vive en la hoja **⚙️ Ajustes**.
- Botón **⋮** arriba a la derecha abre un menú flotante: *Ajustes del reproductor* (abre la hoja), *Conseguir esta canción* (baja hasta el panel de descarga), *Ecualizador* (abre el EQ directo), *Enlaces de esta radio* y *Cerrar menú*.
- El favorito 🤍/❤️ se movió a la fila de iconos (visualización, dormir, repetir, aleatoria, compartir, favorito).
- Incidencia corregida de pasada: las pastillas de tiempo habían quedado **dentro** del deslizador de volumen por un error de marcado en el Paso 7 (por eso “no se veía el cambio”); quedaron como fila propia sobre el volumen.
- Verificado: sintaxis JS válida, paneles dentro de la hoja de Ajustes, transporte fuera de ella.


### Paso 9 — Ajuste a pantalla móvil y corrección de errores visibles (2026-12-17)
El usuario pidió expresamente “todo a pantalla móvil” con 5 capturas. Errores vistos en ellas y corregidos:
- **Reproductor y Ajustes se montaban/scrolleaban juntos** (la hoja de Ajustes abría a mitad de pantalla y dejaba ver el volumen del reproductor detrás): ambas hojas llevan ahora `overscroll-behavior:contain`, flex en columna y rellenos compactos; Ajustes cubre toda la pantalla al abrirse.
- **Iconos que se veían como cuadritos (tofu)** en la fila de acciones — visualización y compartir usaban glifos que la fuente del teléfono no tiene: sustituidos por símbolos seguros (≈ y ↗).
- **Mini-curva del ecualizador en blanco al entrar**: se dibuja al arrancar la app, no solo al abrir el EQ.
- **Onda de visualización desajustada en pantallas estrechas**: el canvas se ajusta al ancho real del teléfono (`vizFit`) al iniciar.
- **Todo el layout ≤480 px** (360–430 px reales): cabecera, buscador, chips, selectores 2×2, tarjetas (logo 52 px), mini-reproductor, reproductor (carátula ≤300 px/68 vw, botones 44 px, play 70 px), Ajustes, faders EQ (66 px), diales (96 px) y paddings laterales reducidos a 12 px. Objeto: que nada se corte, nada baile y todo quepa a un pulgar, como en Poweramp.
- Confirmado en las capturas del usuario funcionando: lista de 80 emisoras con insignias de calidad, reproductor Dance Wave!, menú ⋮ arriba a la derecha, Ajustes con descarga/calidades/enlaces y modo ≤128 activo.


### Paso 10 — Mi servidor: gustos y configuración (2026-12-17)
Pedido del usuario (nota de voz): *un servidor propio para guardar configuraciones, emisoras que me gustan, marcar canciones; botoncito de me gusta / no me gusta en la carátula, igual que el corazoncito de la emisora abajo, e ir guardando todo eso*.
- **En la carátula** (sobre la portada, abajo a la derecha): **🤍 me gusta** la canción que suena y **👍 no me gusta** (al marcar 👎 se vuelve 👎 y la canción queda anotada como no gustada). Tocar de nuevo quita la marca. El **corazoncito de la emisora** (en la lista y en la fila de iconos del reproductor) sigue marcando emisoras, ahora **sincronizado** con Mis gustos.
- **🗄️ Mi servidor · Mis gustos** dentro de Ajustes: listas *Mis canciones* y *Mis emisoras* con quitar/escuchar, todo guardado en el teléfono.
- **Servidor durable en Zapia**: página con datos *OndaRadio — Mis gustos* (https://site.zapia.com/wkhcv5s7) con dos colecciones privadas `read: own` — `mis_gustos` (kind/ref/title/artist/station/url/art/note/day, una fila por persona) y `configuracion` (key/value: qmode, bestq, EQ, bot). Ahí quedan tus gustos y ajustes en tu cuenta, para cambiar de teléfono o navegador sin perderlos.
- **Límite técnico declarado**: el reproductor de GitHub Pages no puede escribir en el servidor de Zapia (orígenes distintos, sin claves en la página — nunca se guardan secretos en el cliente). Por eso los gustos nacen en el teléfono y el servidor Zapia es la copia durable/intercambio: al abrirlo dentro de Zapia con tu cuenta, ves y administras todo. Cuando exista la app Android, este mismo servidor guardará directamente desde el reproductor (sin contraseñas en la app).
- Verificado: esquema publicado (`data describe` muestra mis_gustos + configuracion con lectura propia), página de datos sin `innerHTML` (construida con createElement/textContent), botones de la carátula presentes en la web pública.


### Paso 11 — Captación de canción mejorada (2026-12-17)
Pedido del usuario (nota de voz): *mejorar la captación de canción; buscar alternativas para saber qué está sonando; investigar bien qué emisoras lo soportan y cuáles no, porque hay emisoras que no ponen qué es lo que está sonando*.
**Investigación verificada contra los flujos reales** (leyendo el audio con cabecera `Icy-Metadata`, `status-json.xsl`, `currentsong` y APIs públicas):
- **El título que falta está, en muchas emisoras, dentro del propio flujo**: el protocolo ICY inserta cada ~8–16 KB un bloque `StreamTitle='Artista - Canción'`. Ejemplos reales leídos: MangoRadio (`The Vamps - All Night`), Christmas FM (`Run–D.M.C. - Christmas In Hollis`), Radio Armisa (`Biagio Antonacci - Tu sei bella`), Navahang (`Farzad Farzin - Atish`), Intense Radio (`The Underdog Project - Summer Jam`). Radio Caroline también trae ICY (16384) y su servidor sí permite leerlo desde la web (CORS `*`).
- **APIs propias limpias**: SomaFM (`channels.json → lastPlaying`, CORS `*`), Radio Paradise (`api.radioparadise.com/api/nowplaying`, CORS `*`) y **laut.fm** (`api.laut.fm/station/<slug>/current_song` → artist/title; es la de MangoRadio) — esta última no manda cabecera CORS, así que desde la web puede fallar y se cubre con ICY.
- **Icecast `status-json.xsl`**: Dance Wave! solo publica eslóganes (`All about Dance…`, `Tracklist: …`) en el campo title — basura ya filtrada; su canción real está en el ICY del flujo y en su tracklist web. Intense Radio sí publica la canción también ahí.
- **SHOUTcast `currentsong?sid=1`**: sigue como respaldo para servidores SHOUTcast.
- **Emisoras sin título por ninguna vía**: existen (algunas solo emiten eslóganes o nada). Para ellas **no se inventa** título ni carátula: la app lo dice en pantalla (*“Esta emisora no dice qué suena — escribe la canción abajo…”*) y queda el buscador manual + Descargar.
- **Límite web declarado**: leer el ICY con `fetch` exige que el servidor envíe `Access-Control-Allow-Origin` (y que exponga `icy-metaint`). Si lo permite (Caroline, SomaFM vía API, Icecast con CORS), la canción aparece; si no, queda el título de la API/status-json cuando exista. En la app Android el ICY se leerá siempre, sin permiso del servidor.
**Implementado (orden de intentos, cada 20 s + lector continuo)**: 1) API propia (SomaFM / Radio Paradise / laut.fm) → 2) `status-json.xsl` filtrado por mount exacto → 3) `currentsong` → en paralelo, **lector ICY continuo** del flujo que está sonando (`fetch` con `Icy-Metadata: 1`, decodifica `StreamTitle` y lo pasa por `applySong`). Bajo el artista se muestra la fuente: *♪ API de la emisora / Título del flujo (ICY) / Servidor Icecast / SHOUTcast*.
**Mapa verificado → fuente esperada** (resumen): MangoRadio→ICY/API laut.fm · Dance Wave→ICY · Radio Paradise→API · SomaFM→API · Christmas FM→ICY · Radio Armisa→ICY · Navahang→ICY · Intense Radio→ICY/status-json · Radio Caroline→ICY · resto: depende de cada servidor (status-json/currentsong si publica; si no, buscador manual honesto).


### Paso 11b — Corrección tras prueba en el teléfono (2026-12-17)
El usuario probó Radio Paradise y la captura mostró *«En vivo / Conectando con la emisora…»* sin canción. Diagnóstico verificado en vivo:
- **La API vieja de Radio Paradise está muerta**: `api.radioparadise.com/api/nowplaying?channel=main` devuelve hoy una página «Nothing to see here» (200, sin JSON). La app la llamaba y nunca obtenía título → corregido: ya no se llama ese endpoint.
- **Paradise SÍ puede dar la canción por ICY**: `stream-uk1.radioparadise.com/aac-320` responde con CORS del origen, expone `Icy-MetaInt` y en el flujo trae `StreamTitle='Cowboy Junkies - Lay it Down'` (leído hoy). Pero el lector ICY tenía dos fallos que aquí se corrigieron: (1) no se relanzaba tras un fallo/preflight (quedaba `icyAbort` puesto y nunca reintentaba) — ahora se limpia en error y en `catch`; (2) el evento `waiting` del audio sobrescribía el artista con «Conectando con la emisora…» aunque ya hubiera título — ahora solo lo pone si aún no hay canción/info.
- **Radio Caroline sí tiene historial oficial en su web**: `https://www.radiocaroline.co.uk/acrcloud/songhistory.json` (el mismo que usa su `nowplaying.js`) devuelve `artist/title/album/display`. Su servidor **no manda CORS** (`Access-Control-Allow-Origin` ausente), así que desde GitHub Pages el navegador puede bloquearlo; se deja como intento honesto y el ICY/AARCloud darán el título real sin depender de CORS en la app Android. Ejemplo leído hoy: True Lies — Passchendaele.
- MangoRadio (laut.fm): el flujo sí expone ICY y CORS con `Icy-Metadata` permitido (verificado OPTIONS 200 + `ACEH=icy-metaint`), y su API `current_song` existe; desde la web puede fallar por CORS en la API, cubierto por ICY.


### Paso 12 — Ajustes ya no asoma al subir el reproductor (2026-12-17)
El usuario mostró en captura que, al subir el reproductor, aparecía abajo la cabecera *«⚙️ Ajustes»* y preguntó por qué, si debería salir solo con el botón de ajustes. Causa: `#settingsSheet` estaba **anidado dentro de `#sheet`** en el HTML, así que heredaba la animación de subida del reproductor y se asomaba (estaba oculto solo por `translateY(102%)`, sin `visibility`, y de hecho el menú ⋮ **no estaba cableado** en el script: no había ningún `onclick` para abrir Ajustes).
Corrección: (1) el reproductor `#sheet` se cierra antes del menú ⋮ — Ajustes y el menú quedan como hermanos fuera del reproductor; (2) `#settingsSheet` queda `visibility:hidden;pointer-events:none` hasta que tenga `.open`; (3) se cablea el menú ⋮: **⋮ → Ajustes del reproductor** abre Ajustes, **Conseguir esta canción / Enlaces** abren Ajustes y desplazan a su sección, **Ecualizador** abre el EQ, **✕** cierra el menú, y **←** en Ajustes lo cierra. Nada de Ajustes aparece al subir el reproductor.


### Paso 11c — Paradise seguía sin título: era el http→https (2026-12-17)
Segunda captura del usuario con Paradise en «En vivo / Conectando con la emisora…» (el audio sí suena, 1:00). Diagnóstico verificado en vivo:
- La señal guardada de Paradise es `http://stream-uk1.radioparadise.com/aac-320`. La página es **https**, así que el navegador **bloquea como contenido mixto** todo `fetch` en http: el lector ICY pedía el StreamTitle por http y moría en silencio. Verificado: por **https** el mismo flujo responde 204/200 con CORS del origen, expone `Icy-MetaInt=16000` y trae la canción (`KOKOROKO - Abusey Junction` leído hoy; Mango por https: `Dasha - Austin`).
- La API real de Paradise sí existe y funciona sin navegador: `https://api.radioparadise.com/api/now_playing?chan=main` (o `chan=1` para los otros mixes) devuelve `artist/title/album/cover` — pero **no manda CORS**, así que desde la web queda bloqueada; se deja como intento y la vía web es el ICY en https.
- Corrección: nuevo helper `icyHttpsUrl()` que sube el esquema a https cuando la página es https; se aplica al lector ICY, a `status-json.xsl` y a `currentsong`. El mount de Icecast se compara ignorando el esquema. Resultado esperado: Paradise (y cualquier emisora http cuyo host tenga https) muestra título por ICY en la web; las que solo existan en http sin https seguirán con el aviso honesto/buscador manual hasta la app Android.


### Paso 13 — Radio Caroline: la señal guardada estaba muerta; se usa su dominio https (2026-12-17)
Captura del usuario: Radio Caroline en «En vivo / Conectando con la emisora…» con el aviso *«No pude reproducir esta señal»*. Diagnóstico verificado en vivo:
- La señal guardada era la dirección por IP `http://78.129.202.200:8040/;` (la más votada en el directorio, pero **ya no responde**: conexión rechazada hoy). Además, desde una página https ni siquiera podría leerse su título por http.
- **La emisora tiene señal oficial por dominio propio**: `https://stream.radiocaroline.net/stream` — verificada hoy: 200 audio/mpeg, CORS `*`, `icy-metaint=16384`. Su `currentsong?sid=1` devuelve la canción completa (*Thursday's Child - When We Where Kings*). Ojo: su bloque ICY trae solo «Thursday» (truncado), así que para Caroline el título bueno viene de `currentsong`; el ICY «Thursday» se descarta por incompleto (sin artista) y no debe tapar el bueno.
- Hay además un segundo servidor oficial con título ICY perfecto: `https://radiocaroline.ice.infomaniak.ch/radiocaroline-128.mp3` → *LLOYD COLE AND THE COMMOTIONS - Lost weekend* (leído hoy). Se deja anotado como reserva.
- Corrección: la emisora curada «Radio Caroline» apunta ahora al dominio https, y se añadió `PREFERRED_STREAMS`/`applyPreferredStream()` en `playStation` para que **cualquier** entrada de Radio Caroline (directorio, favoritos) use la señal https verificada. Igual para Radio Paradise EU (https verificado: ICY *KOKOROKO - Abusey Junction*). Si la dirección IP muere, la app ya no queda muda en Caroline.


### Paso 14 — No reproducía: el audio forzado con CORS tumbaba señales (2026-12-17)
El usuario reportó «Sigue sin reproducir» tras el cambio de señal de Caroline. Revisión del código de reproducción:
- El elemento `<audio>` tenía `crossOrigin="anonymous"` **global y permanente**. Con ese modo, el navegador exige `Access-Control-Allow-Origin` del servidor para cargar el stream; una señal sin ACAO (o que responde 405 al preflight, como el nginx de Caroline) **no suena en absoluto**, aunque el enlace directo funcione. Verificado hoy: `https://stream.radiocaroline.net/stream` responde 200 audio/mpeg con `ACAO=*` pero **405 Method Not Allowed a OPTIONS** y sin exponer `icy-metaint` — es decir, suena sin CORS, pero el modo forzado la ponía en riesgo.
- Corrección: (1) se quita el `crossOrigin` global — **la reproducción manda** y funciona con cualquier señal, tenga CORS o no; (2) el `crossOrigin="anonymous"` solo se pone dentro de `ensureCtx()` cuando el EQ intenta conectarse, con el respaldo existente de soltarlo si el servidor bloquea (la curva queda guardada); (3) `togglePlay` ahora muestra el motivo real del fallo (p. ej. permiso de sonido) en vez de un genérico «No pude reproducir»; (4) `playStation` y `switchQuality` cargan el audio ya con `icyHttpsUrl()` (https cuando la página es https) y `switchQuality` también respeta `PREFERRED_STREAMS`.
- Verificado tras el arreglo: Caroline https 200 audio/mpeg; Paradise https 200 audio/aac; Mango 200 — las tres señales reproducibles sin exigir CORS al reproductor.


### Paso 15 — Sin ajuste de calidades: todas visibles, arranque en 128 (2026-12-17)
Pedido del usuario (nota de voz): *eliminar la restricción de calidad del ajuste; mostrar todas las calidades en la misma pantalla del reproductor (con los tres puntitos/⋮ para elegir); empezar preferentemente por 128 kbps y, si la señal es más alta, coger la menor de 128*.
- **Eliminado** el ajuste «Calidades que se muestran» (modos low/all): ya no existe `qMode`, ni los botones *Hasta 128 / Todas* — ni en el reproductor ni en Ajustes. El panel **🔊 Calidad de la señal** del reproductor muestra **todas** las señales de la emisora (formato · kbps), y se elige tocando cualquiera; el menú ⋮ sigue abriendo Ajustes para descarga/enlaces/EQ/dormir.
- **Arranque preferido 128**: al abrir una emisora, `pickStartQuality()` selecciona automáticamente 128 kbps si existe; si no hay 128 pero sí señales ≤128, la **más alta por debajo de 128**; si todas pasan de 128, la **menor disponible**. Verificado con casos: [320,192,128,96,64]→128 · [320,256]→256 · [64,96]→96 · [320,192,64]→64.
- Se conserva aparte la preferencia *⭐ Siempre la mejor* en Ajustes: si está activada, manda esa (mayor calidad disponible) sobre el arranque en 128. El reintento automático al fallar una señal recorre todas sin filtro.


### Paso 16 — Rescate automático si una señal no suena (2026-12-17)
Tras el Paso 14 el usuario seguía reportando que no reproduce. Verificación en vivo (cabeceras tipo navegador, con Range y Origin): Caroline https 200 audio/mpeg con ACAO=* (ignora Range, sirve el flujo entero); Paradise https 206 con Range; Mango 200 — las tres señales son reproducibles. El punto débil restante no era la red sino el estado del reproductor: una vez que el EQ tocó el audio (crossOrigin/MediaElementSource) una señal puede quedar muda si el servidor no coopera, y el aviso genérico no reintentaba nada.
Corrección: `playRescue()` — a los 4 s de poner una emisora, si no hay audio (`paused` o `readyState<2`), se quita cualquier crossOrigin, se recarga la señal y se reproduce; si sigue muda a los ~7,5 s, salta sola a la siguiente variante de la emisora. Al sonar (`playing`) el rescate se cancela. El respaldo del EQ (`locked`) ahora también reproduce tras soltar el CORS. Así, una emisora muda nunca deja la app callada sin intentar la siguiente señal.


### Paso 17 — Selector de calidad siempre visible en el reproductor (2026-12-17)
Reporte del usuario: «No sale el selector de calidad en la pantalla del reproductor». Causa: `renderQuality()` ocultaba el panel si solo llegaba 1 variante, y Radio Browser hoy devuelve **solo 1** entrada para «Radio Paradise» (verificado: MP3 320 en phoebe.streamerr) mientras las calidades reales de Paradise EU son 6 señales https (AAC 320/128/64, MP3 320/192/128 — verificadas 206 audio con CORS). Dance Wave sí agrupaba (5) y Caroline agrupaba (6, mayoría IP/http muertas).
Corrección: (1) el panel **🔊 Calidad de la señal** ahora se muestra siempre al abrir una emisora: mientras busca dice «Buscando calidades…»; (2) si solo hay 1 señal, muestra esa señal marcada + botón **↻ Buscar calidades** (reintenta `loadVariants`); (3) `BUILTIN_VARIANTS` con las variantes verificadas de Radio Paradise (6) y Radio Caroline (2 https) que se fusionan aunque el directorio devuelva una; (4) se anula la clase legacy `qmode-off` que podía ocultar el panel.


### Paso 18 — Panel de calidad visible siempre, sin ajustes (2026-12-17)
El usuario seguía sin ver el selector («Todavía no sale… No hay un ajuste»). Causa: el panel nacía `display:none` y solo aparecía con la clase `.on` tras cargar variantes; además quedaba bajo el pliegue en móvil (carátula 300 px + canción + buscador empujaban la zona de transporte fuera de pantalla). Corrección sin ningún ajuste: `#qualityPanel{display:block}` permanente, `qpAlways()`+`renderQuality()` fuerzan visible al abrir la emisora, y la carátula móvil baja a ~210 px para que el panel entre en la primera pantalla sin hacer scroll. El menú ⋮/Ajustes ya no tiene nada que ver con mostrarlo.


### Paso 19 — Panel de calidad arriba en el reproductor, sin scroll (2026-12-17)
El usuario seguía sin verlo en la v26 pese a `display:block`. Causa restante: el panel vivía **debajo del buscador de canción**, y con carátula+canción+buscador el reproductor móvil superaba el alto de pantalla (el sheet hace scroll interno; sin bajar, el panel quedaba fuera de vista). Corrección: el panel **🔊 Calidad de la señal** se movió **dentro de la zona de la canción, justo tras la fila de iconos** (encima del buscador), la carátula móvil baja a ~150 px, la visualización/transport se compactan y `openSheet()` arranca con `scrollTop=0`. Así el selector se ve en la primera pantalla nada más abrir una emisora, sin ajustes.


### Paso 20 — Caratula grande de lado a lado; resto mas abajo (2026-12-17)
Pedido del usuario: «La caratula agrandarlo y bajar mas los controles y las demas cosas que abarque 4x4 desde un lado a otro». Correccion: la caratula ocupa **todo el ancho de la pantalla** en el reproductor (en movil se pega de borde a borde, sin radios laterales: `width:calc(100% + 32px);margin:8px -16px`, imagen a ancho completo 1:1), el panel de calidad pasa a ir **justo debajo de la caratula** (antes del titulo, siempre visible), y la zona de cancion/buscador/transporte bajan con margenes mayores (`margin-top` 12/14/22 px). Se unificaron todas las reglas viejas de `.artwrap` (150/210/300/340px) a ancho completo para que ninguna regla anterior vuelva a encogerla.


### Paso 21 — Caratula cuadrada con margen, botones arriba dentro de ella y buscador solo icono (2026-12-17)
Pedido del usuario con captura (caratula pegada a bordes y mas alta que ancha, renglon de buscar ocupando fila, controles fuera de pantalla):
- **Caratula cuadrada ancho=alto con margen lateral** (`width:min(100vw-28px,46vh)`, `aspect-ratio:1/1`, `object-fit:cover`, radio 18px): ya no se pega a los bordes ni se estira.
- **Botones de arriba dentro de la caratula**: ⌄ (cerrar) y ⋮ (menu) van sobre la imagen, esquinas superiores, sobre fondo translucido; se elimino la fila `.top` superior.
- **Buscador sin renglon**: se elimino la fila completa ¿Otra cancion?…/Buscar; queda solo el icono **🔍** en la fila de iconos de la cancion, que despliega el buscador colapsado (toggle) y enfoca el campo.
- **Todo en una pantalla**: panel de calidad compacto bajo la caratula, transporte/visualizacion compactos; el reproductor movil cabe sin scroll en ~740 css px de alto.


### Paso 22 — Fuera compartir/aleatorio/repetir del reproductor (2026-12-17)
Pedido del usuario: eliminar los botones de compartir, aleatorio y repetir («no le veo logico, estamos en la radio»). Se quitaron `↗` compartir, `🔀` aleatoria y `🔁` repetir (HTML y sus handlers; guardado con null-safety para no romper el bloque de visualizacion). Quedan en la fila: ≈ visualizacion, 🌙 dormir, 🤍 favorito de emisora y 🔍 buscar cancion.


### Paso 23 — Un solo «En vivo» y panel de calidad que nunca se queda vacio (2026-12-17)
Con captura de MANGORADIO el usuario reporto: dos «EN VIVO» (titulo + pastilla) y el panel de calidad mostrando solo el texto «Esta emisora transmite en varias calidades» sin botones.
- **Un solo EN VIVO**: se elimino la pastilla `EN VIVO` (quedan `0:00 · ∞`); el unico «En vivo» es el titulo cuando aun no hay cancion.
- **Panel sin botones**: causa — `renderQuality()` corria antes de terminar `loadVariants()` y pintaba el estado de 1 senal; si la busqueda tardaba, el panel quedaba en ese estado estatico. Ahora hay estado **«Buscando las calidades…»** con boton **↻ Buscar calidades** siempre cableado (reintenta `loadVariants`), `variantsLoading` durante la carga y `.qbtns` con altura minima para que el espacio nunca se vea muerto.
- **MangoRadio verificado**: el directorio devuelve **1** entrada y su `status-json.xsl` da 401 — solo publica una senal (MP3 128). El panel lo dice honestamente («solo tiene 1 señal: MP3 · 128 kbps») en vez de inventar botones. Paradise (6) y Dance Wave (5) si muestran botones reales.


### Paso 24 — Calidades como botoncitos de numero bajo el volumen (2026-12-17)
Pedido del usuario con captura: eliminar el cuadro grande de calidad y ponerlo **debajo del volumen**, en **botoncitos sencillos con el numero de cada calidad, rectangulares con bordes redondos, en una sola fila, sin nombre** («cuando pones el numero ya se sabe que es»).
Correccion: se elimino `#qualityPanel` completo (HTML+CSS+JS viejo) y nacio `#qualityRow` bajo `#volRow` dentro de la zona de transporte: una sola fila `nowrap` con scroll horizontal si no caben, botones `54px` minimos con radio 12px. `renderQuality()` pinta **solo el numero** (320, 192, 128, 64…) — deduplicado por numero+formato para no perder formatos repetidos en el mismo numero al cambiar de senal; el formato/bitrate completo sigue saliendo en el aviso al tocar («Señal: AAC · 320 kbps»). Si hay 1 senal: numero marcado + boton **↻** para rebuscar.


### Paso 25 — Sin lista inicial: solo lo escaneado (2026-12-17)
Pedido del usuario: «que no salga con lista inicial, que se carguen lo que realmente el escanea». Se elimino `CURATED` (las 34 emisoras integradas en el codigo) y **todos** sus usos: arranque (ya no pinta lista falsa; muestra «Escaneando emisoras…»), `load()` vacio/error (sin resultados: mensaje honesto y reintento con Buscar; sin conexion: «Sin conexion con el directorio»), `findSiblings()` (solo agrupa lo escaneado en `stations`) y el rescate a los 4 s (reintenta `load()` en vez de meter la lista integrada). Verificado en vivo: el directorio devuelve hoy 80 topvote verificadas (`lastcheckok=1`), asi que la app arranca con el escaneo real.


### Paso 26 — Directorio caido (503): reintentos y mensaje honesto (2026-12-17)
Con captura del usuario (17:11, «Sin conexion con el directorio» + lista vacia con mensaje de filtros) y verificacion propia: `de1/de2.api.radio-browser.info` devuelven **503/timeout** sostenidos (antes respondian 200 en <1s; `nl1` ni resuelve DNS). Es una caida/saturacion del servidor gratuito, no el telefono ni la app. Como el Paso 25 elimino la lista integrada, la consecuencia honesta es pantalla vacia con aviso claro.
Correccion (sin volver a la lista integrada): `api()` pasa a 2 rondas x mirrors con timeout 7s, y `load()` reintenta hasta 3 veces mostrando «El directorio esta ocupado, reintentando… (2/3)»; si sigue caido, el mensaje dice «El servidor de emisoras esta ocupado o caido… vuelve a tocar Buscar» (ya no el enganoso «sin filtros»). Cuando el directorio responda, carga lo escaneado como siempre.


### Paso 27 — Varios servidores: si se cae uno, salta a otro (2026-12-17)
Pedido del usuario: «No puedes buscar otro servidor, tener varios servidores. Si se cae uno, buscar otro servidor». Verificado en vivo el 2026-12-17: Radio Browser de1/de2/all dan **503 sostenido** (nl1 ni resuelve) — es UN cluster; en cambio **SomaFM** (`somafm.com/channels.json`, 51 canales, CORS *, flujos ice1 https 128 verificados) y **laut.fm** (`api.laut.fm/stations`, CORS *, MangoRadio incluida) responden 200.
Correccion: la app deja de depender de un solo directorio. `bases` rota de1→de2→all→nl1 con reintentos; si Radio Browser falla tras sus reintentos, `loadAltStations()` escanea **SomaFM + laut.fm** (filtrando por el texto buscado/genero) y muestra esas emisoras con la nota «(servidores alternativos: SomaFM · laut.fm)». Sigue siendo escaneo real en el momento — sin lista fija integrada (Paso 25 intacto).


### Paso 28 — Servidores por cantidad: RB → laut.fm → SomaFM (2026-12-17)
Recordatorio del usuario (17:24): solo radios de musica en toda la cascada. Aplicado: `isNonMusicStation()` excluye senales claras de talk/noticias/deportes/podcast/comedia en Radio Browser y en ambos alternativos (laut.fm y SomaFM son plataformas musicales; el filtro es red de seguridad).

Pedido del usuario: «que salte primero Radio Browser, despues la segunda que mas radio tiene y despues la que menos radio tiene. Todo por cantidad». Orden aplicado a la cascada de servidores: **1º Radio Browser (69.456 emisoras)** con sus mirrors; **2º laut.fm (17.162 estaciones)**; **3º SomaFM (51 canales)**. Si el 1º falla tras reintentos, se escanea el 2º (con el texto/genero buscado) y solo si ese no da nada, el 3º. El aviso en pantalla lo refleja («por cantidad: laut.fm 2º · SomaFM 3º»).


### Paso 29 — Titulo de cancion y fila de calidad en laut.fm (2026-12-17)
Con captura de Eurodance (laut.fm, sonando 0:54): el usuario reporta que no ve la señal (fila de calidades) ni la cancion («En vivo / Conectando con la emisora…» fijo). Verificacion en vivo: el flujo de Eurodance **si** trae ICY (`icy-metaint 16000`, StreamTitle leido: *Sophie - My World*) y su `current_song` existe (sin CORS). Causas: (1) el texto «Conectando…» del evento `waiting`/playStation quedaba fijo si el primer poll fallaba (miss<2 no pintaba nada); (2) `loadVariants()` para una estacion laut buscaba en Radio Browser (hoy 503: tarda/falla) antes de pintar la fila. Correcciones: `waiting` ya no pisa y `pollSong` refresca a «Buscando qué suena ahora…» mientras no haya titulo; para estaciones laut.fm, `loadVariants` devuelve su **única señal directa** al instante (sin RB); transporte compactado para que volumen + fila `128` entren en la primera pantalla.


### Paso 30 — ICY forzado en cada poll + quepa todo (2026-12-17)
Nueva captura v38: Eurodance sonando 1:58, «Buscando qué suena ahora…», sin fila de calidad visible. Verificacion web en vivo con headers de navegador: el flujo **si** expone `icy-metaint` y ACAO para el origen, y en 600 KB aparecen StreamTitle reales (*Modern Talking - Keep Love Alive*); `current_song` de laut responde sin CORS (inutil en web) y `status-json.xsl` da 401/404. Es decir: la unica via web es el lector ICY, y si su fetch inicial fallaba en el movil (preflight/red), quedaba muerto porque `pollSong` solo lo reiniciaba si `icyAbort` era null. Correcciones: `pollSong` ahora **reinicia el lector ICY en cada poll mientras no haya titulo**, el decode de metadata cae a latin1 si UTF-8 no matchea, y el transporte se compacta mas (caratula 40vh, viz 40px) para que volumen + fila `128` entren en la primera pantalla.


### Paso 31 — Lector ICY único y parser por buffer (2026-12-17)
Capturas v38/v40: Eurodance suena pero el título sigue en «Buscando qué suena ahora…». Verificación web completa con peticiones tipo navegador: `OPTIONS` preflight 200 con `Access-Control-Allow-Headers: Icy-Metadata` y `Expose-Headers: icy-metaint`; GET con `Icy-Metadata:1` devuelve `icy-metaint:16000`; en 600 KB hay `StreamTitle` reales (*Modern Talking - Keep Love Alive*). Las vías alternativas quedan descartadas con dato: `current_song` de laut.fm sin CORS (ni directo ni vía proxies públicos verificados: allorigins timeout, codetabs 521, cors.lol/corsproxy.org devuelven su propia HTML), `status-json.xsl` 401/404. Causa en la app: `playStation` + `pollSong` (cada 20 s) relanzaban `startIcyReader`, abortando el lector anterior antes de juntar el primer bloque de metadatos, y el parser por `read()` perdía bloques a caballo entre trozos. Correcciones: un solo lector vivo por URL (guard `icyUrlNow`), parser con buffer continuo (acumula trozos hasta completar bloque/título), laut.fm ya no gasta su turno en la API sin CORS, y el aviso tras fallos pasa a texto suave de búsqueda.


### Paso 32 — laut.fm con ?format=json + carátula real más chica (2026-12-17)
El usuario no ve ni la canción ni la fila de calidad. Investigación web: (1) el `current_song` de laut.fm **sí manda CORS (`Access-Control-Allow-Origin: *`) cuando se pide con `?format=json`** (verificado 3 veces: *Spagna — Easy Lady*); sin ese parámetro no había ACAO, y el Paso 31 lo había descartado por completo quedó sin vía rápida. Restaurada la vía API con `?format=json`. (2) La fila de calidades no se veía en pantalla porque la regla «Paso30» apuntaba a `#artImg` (id inexistente en la página): la carátula seguía a 46vh y empujaba volumen+calidades bajo el pliegue. Corregido a `.artwrap` real a 38vh con transporte más compacto, para que título, volumen y fila `128` entren en la primera pantalla.


### Paso 33 — Mecánica AIMP/BASS en web (2026-12-18)
El usuario subió el XAPK de **AIMP Android** y pidió implementarlo así porque «la vía de nosotros está dando error». Análisis verificado del XAPK: paquete com.aimp.player, motor BASS (libs libbass*.so) — sin directorio mundial (ninguna URL de radio-browser/laut/somafm); las «emisoras» son ítems de playlist por URL (.m3u/.m3u8/.pls/.xspf), resuelve playlists anidadas (BASS_CONFIG_NET_PLAYLIST) y lee título/bitrate del propio flujo ICY sin CORS. Implementado en web: **resolver de playlists** (parsea FileN= de .pls y líneas de .m3u, sigue anidadas hasta el stream real, verificado en vivo con SomaFM .pls), `playStation` resuelve antes de cargar audio, **lector crudo único** que además lee `icy-br`/`icy-audio-info` y pinta el bitrate real del flujo en la fila de calidades, y **formulario «Añadir por URL»** estilo AIMP (pegar enlace .pls/.m3u/stream → se añade y reproduce). Limitación honesta: en web sigue mandando CORS del servidor; en Android nativo/BASS no.


### Paso 34 — Motor interno automático, sin pegar URL (2026-12-18)
Corrección del usuario al Paso 33: «no es que tengamos que pegar la URL, con el mismo escaneo cuando toque una emisora funcione internamente como AIMP». Quitado el formulario «Añadir por URL». Ahora **al tocar cualquier emisora del escaneo**, el motor interno (invisible) actúa como AIMP/BASS: resuelve su playlist .pls/.m3u hasta la señal real, guarda el resultado en caché por estación (siguiente/anterior no repite), usa las alternates de la playlist como variantes de calidad cuando no hay más señales, y el lector de título/bitrate trabaja sobre la señal **ya resuelta**. Cambiar de calidad con los numeritos pasa por el mismo motor. El usuario no ve ni toca nada de esto; solo toca la emisora y suena resuelta.


### Paso 35 — Mecánica RadioDroid analizada del APK completo (2026-12-18)
El usuario subió el APK completo de **RadioDroid** (net.programmierecke.radiodroid2, 2 dex, ExoPlayer 2.18.2 — NO es AIMP/BASS; eso fue el XAPK anterior). Análisis verificado de sus strings/clases: (1) **Espejos dinámicos**: `MPDServersRepository/checkServers` pide `json/servers`, prueba cada espejo (alive/dead, refresh periódico) y cae a de1 si el DNS falla — verificado en vivo (200 ACAO *). (2) **GetRealLinkAndPlayTask**: antes de reproducir pide `json/url/<stationuuid>` al directorio, que devuelve la URL real resuelta. (3) **IcyDataSource propio** sobre ExoPlayer: lee `Icy-MetaData` + cabeceras icy-name/genre/br/metaint del flujo sin pasar por el parser del navegador — por eso en Android el título/calidad llegan siempre; en web el equivalente es nuestro lector fetch+buffer (Pasos 31–33) pero sigue sujeto a CORS del servidor. (4) Endpoints que usa: byuuid/bycountrycodeexact/bycountryexact/bylanguageexact/byname/bytagexact/topvote/100/topclick/100/lastchange/lastclick + vote/ e url/ — el mismo directorio que OndaRadio. Implementado en web: `refreshMirrors35()` al arrancar (reordena bases con los espejos vivos primero) y `getRealLink35()` en playStation antes del resolver interno (si falla, continúa con url_resolved: nunca rompe). Soluciones reales que quedan para cerrar el problema en web: (a) espejos dinámicos + GetRealLink (hecho), (b) si una emisora no manda CORS ni API, en web no hay forma de leer su título — eso solo se resuelve en la APK nativa con IcyDataSource/ExoPlayer, que es la fase Android ya planificada.


### Paso 36 — Clon completo del mecanismo RadioDroid en la web + base de la APK (2026-12-18)
El usuario pidió clonar todo el mecanismo interno y usarlo en web y en la APK pendiente «cuando terminemos de resolver todos los errores». Clonado en la web: **MPDServersRepository** completo (`refreshMirrors36`: pide /json/servers, clasifica vivos/muertos, cachea en localStorage or_mpd36, restaura al abrir, refresca cada 15 min, fallback de1 siempre), **GetRealLinkAndPlayTask** cacheado (`getRealLink36`: json/url/<uuid> antes de reproducir), **IcyDataSource** equivalente web (lector fetch+buffer sobre la señal ya resuelta, ahora también lee icy-name/icy-genre además de icy-br/icy-audio-info) y la cascada de metadatos tipo TrackMetadataSearcher (API → ICY → status-json → currentsong → carátula). Mapa para la APK pendiente: en Android las mismas piezas mapean a MPDServersRepository + GetRealLinkAndPlayTask + ExoPlayer+IcyDataSource nativos + TrackMetadataSearcher (Last.fm), sin tocar la lógica ya probada en web. Verificado en vivo: GH Pages 200 y espejo Zapia 200; el «No encuentra el sitio» del teléfono es caché de pestañas viejas (sin service worker registrado en la página), se resuelve cerrando pestañas y abriendo con ?v= nuevo.


### Paso 37 — Reproducción inmediata y fin del bloqueo percibido (2026-12-18)
El usuario reporta que el reproductor web «sigue sin funcionar» y antes «No encuentra el sitio». Verificación en vivo: GitHub Pages y espejo Zapia responden 200, el JS vivo parsea OK, Radio Browser responde 200 en de1/de2/all con ACAO *. Causas reales encontradas en código: (1) desde el Paso 35, `playStation` esperaba GetRealLink (hasta 6 s) + resolver de playlist (fetch sin timeout) **antes** de poner audio.src y abrir el reproductor — al tocar una emisora parecía que nada pasaba durante segundos o para siempre. Corregido: se reproduce ya con la URL del escaneo y se abre el reproductor al instante; GetRealLink/resolver corren después en segundo plano y cambian la fuente sin cortar lo que suena; el resolver tiene timeout duro de 4 s. (2) `ensureCtx()` dejaba `crossOrigin=anonymous` puesto en el <audio>; si la cadena EQ no quedaba viva, el navegador rechazaba cualquier señal sin ACAO (el «no suena nada» histórico del Paso 14). Corregido: a los 2,5 s, si la cadena no está sonando, se quita el crossOrigin. (3) Diagnóstico visible: el evento error ahora pinta el código/mensaje real del audio en pantalla («Error de señal (…code message)») en vez de un genérico. Pendiente de confirmación del usuario en teléfono con ?v= nuevo.


### Paso 38 — EQ web desactivado para aislar el bloqueo (2026-12-18)
El usuario pidió «Desactivar el ecualizador para probar o darle solución». Desactivado por completo en web: `ensureCtx()` es ahora no-op (nunca crea AudioContext, nunca llama `createMediaElementSource`, nunca pone `crossOrigin`); abrir la hoja del EQ ya no conecta el audio; al arrancar se limpia cualquier `crossorigin` residual de sesiones anteriores. El audio va directo del <audio> a la salida, como manda la reproducción. La curva/presets siguen guardándose (localStorage or_eq) y el EQ se restaura en la APK nativa, donde sí puede procesar sin CORS. Si aun así una emisora no suena, el diagnóstico visible del Paso 37 dirá el código de error real.


### Paso 39 — Motor de reproducción de la web de Radio Browser, copiado (2026-12-18)
El usuario pidió investigar cómo reproduce la propia web de radio-browser.info. Verificado en su bundle `main-*.js`: no usa un <audio> reutilizado — crea un `Audio` nuevo por intento (`releaseMedia` limpia src/handlers del anterior), timeout de conexión 15 s (`bg=15e3`, categoría TIMEOUT), y prueba en orden (`Dg`): 1) directo sin CORS, 2) directo con CORS, 3) https si la página es https, y para HLS hls.js con fallos fatales por tipo; externa (abrir en reproductor externo) como último recurso. Errores categorizados como en RB (1 desconocido, 2 red, 3 codec, 4 formato). Implementado en OndaRadio (`playWithModes39`/`startMode39`/`failMode39`/`release39`): mismos modos y timeout, sobre el <audio> de la página (el reproductor/viz dependen de ese nodo; RB crea nodos nuevos pero el resultado es el mismo para el usuario). HLS vía hls.js 1.5.13 por CDN (igual que RB), con nativo `canPlayType` como apoyo. Eliminado el `playRescue` a los 4 s (interrumpía el timeout de 15 s de los modos) y el listener global de error queda en guarda mientras hay modos activos. Ya no se fuerza https al reproducir: es un intento más, como en RB. Cuando un modo suena, se cierran los modos y el error global vuelve a vigilar una caída posterior.


### Paso 40 — Todo el motor RB + verificación completa de código (2026-12-18)
Pedido del usuario: implementar todo lo de Radio Browser y verificar el código por si hay algún error. Implementado: (1) reintentos de red como RB (`currentRetry<bc`, bc=3): si el fallo es de red/timeout, el mismo modo se reintenta hasta 3 veces con esperas de 2 s, 4 s y 8 s (`Math.pow(2,n)*1000`) antes de pasar al siguiente modo; el contador se resetea al sonar y al empezar una emisora nueva. (2) Reproductor externo como último recurso (RB `openInExternalPlayer`): botón «↗ Abrir señal en reproductor externo» en el panel de Enlaces, con aviso si el navegador bloquea la pestaña, y texto final en pantalla que dirige a ⋮ → Enlaces. Verificación completa del JS: parse esprima OK; auditoría de IDs (único huérfano `sheetFav`, ya blindado con guarda); auditoría de llamadas sin definición — encontrado y corregido un error real: `syncFavBtn()` llamaba a `syncFavIcon()` que no existía (cada llamada rompía la sincronización del corazón de emisora); definida como compatibilidad. Eliminado además un `audio.play()` duplicado en `switchQuality` (el motor RB ya reproduce). El resto de "llamadas sin definición" de la auditoría automática son callbacks locales (`mkRow`, `onMeta`, `setFromY`, `__setArt`) o globales del navegador/DOM: sin huecos reales.


### Paso 41 — Diagnóstico por capturas SomaFM: URL inventada + AbortError propio (2026-12-18)
El usuario envió dos capturas: Underground 80s sin sonar con toast «No pude reproducir esta señal (AbortError)» y Groove Salad sonando solo tras tocar el botón `?` (×1). Verificado en vivo contra SomaFM: (1) `somaIceUrl()` inventaba `https://ice1.somafm.com/<id>-128-mp3` — Groove Salad y Underground 80s (u80s) dan **404** en ice1; las URLs reales viven dentro de las playlists oficiales `https://api.somafm.com/<canal><calidad>.pls` (File1..4 = ice4/ice2/ice6/ice5, verificadas 200 audio con ACAO *). Corregido: SomaFM guarda la playlist real como url_resolved y el resolver interno la abre al tocar la emisora. (2) **AbortError**: es el rechazo que produce nuestro propio `release39()` al cortar el intento anterior; el toast de `togglePlay` lo mostraba como si fuera fallo de la emisora y `failMode39` lo contaba. Corregido: AbortError se ignora en ambos sitios; el ▶ durante la conexión re-dispara el intento vigente (`startMode39`) en vez de un `play()` pelado sobre un src cortado — por eso el `?` de Groove Salad sí había funcionado. (3) Una `.pls/.m3u` jamás se mete en <audio>: `playWithModes39` la resuelve primero (timeout 4 s del Paso 37) y reproduce la señal real, guardando las alternativas como variantes. (4) El cambio de fuente en segundo plano (Paso 37) ya no pisa lo que está sonando: solo actúa si el audio sigue pausado/sin señal.


### Paso 42 — Fuera el `?` de la fila de calidades en SomaFM (2026-12-18)
El usuario reporta que «sigue igual, la madre [aparece] el símbolo de interrogación en las mismas pruebas de las dos emisoras» (Underground 80s y Groove Salad). Causa: desde el Paso 41 esas emisoras guardan la playlist oficial `api.somafm.com/<canal><calidad>.pls` como url_resolved; la playlist no lleva bitrate, así que `effBitrate()` devolvía 0 y `qualityNum()` pintaba literalmente `"?"` en el botón de calidad — el interrogante de las fotos. Correcciones: (1) `qualityNum()` ya nunca devuelve `?`: sin bitrate muestra el formato real (AAC/MP3) o `—`. (2) Al resolver una playlist, el bitrate se **deduce de la URL real** (`-128-aac`, `-256-mp3`, `-64-aac`…) y se pinta el número correcto al instante, tanto en las alternativas como en el cambio de fuente en segundo plano. (3) El mini-reproductor ya no abre con «MP3 0 kbps». El bitrate ICY del flujo (`icy-br`) sigue corrigiendo el número cuando el lector conecta.


### Paso 43 — Por qué las demás señales no reproducían: agrupación de variantes (2026-12-18)
El usuario preguntó por el error de que las demás señales no reproducían. Investigación: las señales de SomaFM en Radio Browser (u80s 128/256/32, Groove Salad 128 MP3/AAC, HLS 320) responden 200 con ACAO * — el servidor no es el problema. La causa es nuestra agrupación: `baseName()` solo borraba números sueltos (`128`), no los bitrates **pegados** (`128k`, `320K AAC`), así que `findSiblings`/`groupStations` no juntaba las variantes de la misma emisora: al fallar la primera señal no había siguiente variante a la que saltar, y tocar otra calidad era imposible. Además Paradise quedaba con `320k` colgando del nombre base. Corregido: `baseName` borra `\d+k[a-z]*` (128k, 320k) y sufijos de codec/calidad, conservando los números que sí identifican canal (2, 80s, 90s) para no mezclar Groove Salad con Groove Salad 2 ni Paradise Rock con Mellow. Extra: `qualityLabel` ya no devuelve `?` como formato. Nota de límite permanente: hay emisoras cuyo único servidor solo vive como IP:puerto o sin https (p.ej. Dance Wave! desde este entorno da Connection refused) — esas pueden seguir fallando en web por su servidor, no por el código.


### Paso 44 — Cambiar de calidad ya no se queda esperando ni nace cortado (2026-12-18)
El usuario reporta: solo reproduce la señal que ya sonaba (la del signo `?`, ahora etiquetada MP4/HLS de Groove Salad); tocar las demás calidades no cambia nada. Causa en `switchQuality`: antes de reproducir la señal tocada se hacía `await resolveStreamUrl(...)` — un fetch de prueba con timeout de 4 s sobre la URL nueva. Mientras tanto la señal vieja seguía sonando; cuando por fin llegaba la nueva URL, el intento nacía ya cortado por los reintentos del motor, o el usuario ya había tocado otra cosa. Corregido: `switchQuality` reproduce **al instante** la señal tocada con `playWithModes39` (que solo resuelve por dentro si la URL es playlist .pls/.m3u); el resolver ya no bloquea el cambio. Verificado por lectura del código: el único `await` previo a reproducir en el camino de cambio de calidad era ese fetch.


### Paso 45 — Las variantes se pisaban entre sí: clave de señal incompleta (2026-12-18)
El usuario: «Todavía no funciona» (solo sonaba la señal que ya venía). Verificadas en vivo 17 URLs reales: SomaFM u80s 128/256/32, Groove Salad 128 AAC/MP3 y HLS 320, Paradise AAC 320/128 y MP3 128, Caroline, EuroDance 90 y 0R — todas 200 con audio y ACAO. Dance Wave! sí da Connection refused desde este entorno (su servidor rechaza; límite permanente, no código). La causa en nuestro código: `streamKey()` borraba la extensión de formato (`/(mp3|aac|ogg|opus)$/`) y con ella la identidad de la variante: `/dance.mp3` y `/dance.ogg` colapsaban a la misma clave, la deduplicación de la fila de calidades se quedaba con una sola, y al agotar modos el salto a la "siguiente variante" comparaba claves idénticas y no saltaba. Corregido: `streamKey` conserva bitrate+formato del path (solo colapsa .pls/.m3u8); la deduplicación de la fila es por URL normalizada real; `qualityLabel` usa `effBitrate` (incluye el deducido de la URL). Extra del motor RB: los reintentos de red (2s/4s/8s) y el salto a la siguiente variante ahora usan temporizadores cancelables, para que un reintento programado no resucite un intento ya sustituido por un toque nuevo.


### Paso 46 — Clon fiel del motor de Radio Browser (reemplaza el motor 39–45) (2026-12-18)
El usuario insistió: sigue sin reproducir; investigar bien e implementar todo lo de Radio Browser. Releído el bundle real (`main-*.js`, PlayerService `Xg`, `bg=15e3 bc=3 _g=2`, función `Dg`): (1) Modo directo = **[CORS, sin CORS]** (nosotros teníamos el orden invertido); HLS = **[hls.js -> video dedicado, direct sin CORS]**; http suma variantes https y al final `external`. (2) `startDirect` crea `new Audio()` por intento y pone `crossOrigin` **antes** de `src` solo en el modo CORS; nuestro motor reutilizaba el `<audio id=player>` y cambiaba crossOrigin a mitad de camino tras cargar — en Android eso puede quedar en modo equivocado. (3) `startHls` va a un `<video>` persistente (`init(video)`), carga en `MEDIA_ATTACHED`, recupera errores MEDIA hasta 2 veces y solo entonces falla. Nuestro HLS iba al mismo `<audio>` con `loadSource` síncrono tras `attachMedia`. (4) `failStep`: AUTOPLAY para; NETWORK reintenta el mismo paso 3 veces (2s/4s/8s) y luego paso siguiente; `releaseMedia` limpia todo. Implementado tal cual en OndaRadio: `rbModesFor46/startDirect46/startHls46/runStep46/failStep46/playStationRB46`, con elemento activo `_rbAudio/_rbVideo` y UI (▶/⏸, volumen, Media Session, dormir, visualización) cableada a ese elemento; `playRescue` y los listeners de error/waiting del viejo `#player` retirados (quedaba vacío y pisaba el aviso). `playStation/switchQuality` ahora pasan la **estación completa** para respetar `hls===1` como hace `Dg`. Verificado contra el servidor antes de publicar: u80s 128/256/32, Groove Salad 128 AAC/MP3 y HLS, Paradise 320/128 — todos 200 con ACAO; simulación de `loadVariants` agrupa u80s (4 variantes) y Groove Salad (6) correctamente. Dance Wave! sigue dando Connection refused desde este entorno: su servidor rechaza la conexión, límite permanente ajeno al código.


### Paso 47 — Sin secuestro de pestaña: fuera el modo external automático (2026-12-18)
Captura del usuario 08:43: al tocar Underground 80s la web «inicia pero después redirecciona al sitio» — la pestaña terminó en `ice4.somafm.com` con HTTP 403. Causa: el clon Paso46 incluía el último paso de Radio Browser (`external`: abrir la señal en pestaña nueva al agotar modos). En RB eso es su diseño, pero aquí secuestra la pestaña del usuario y el servidor de SomaFM responde 403 a una navegación directa. Corregido: `rbModesFor46` ya no empuja el paso external; al agotar los modos de una URL, `failStep46` salta a la **siguiente variante** (`runStep46NextVariant47`, misma emisora por `siblingList`) y solo si no hay más variantes deja el aviso honesto con el botón manual de Enlaces (único `window.open` restante, disparado por toque). De paso: el HLS salía **mudo** porque el `<video>` dedicado llevaba `muted=true` — ahora `muted=false` (el toque en la emisora es el gesto que autoriza el audio). Y el resolvedor de fondo Paso37 ya no reinicia la fuente si algo de esa emisora está sonando (antes podía cortar una conexión buena al llegar la URL resuelta). Nota de publicación: la primera aplicación de este paso dejó una línea rota en el resolvedor (residuo de la sustitución); detectado al parsear con esprima **antes** de publicar y reparado en la misma pasada — nunca llegó a la web.

## 3. Mapa de pantallas (web actual)

1. **Inicio/lista**: buscador, chips de género, selectores de país, calidad mínima, formato y orden; contador y botón **Exportar lista (.m3u)**; tarjetas de emisora (logo, nombre, país, votos, insignias de calidad/formato, favorito ❤️, ecualizador de barras animado cuando suena).
2. **Mini-reproductor** fijo abajo: carátula pequeña, emisora, play/pausa; toca y abre el reproductor.
3. **Reproductor (hoja completa, a pantalla completa)**: carátula grande, título/artista de la canción actual, nombre de la emisora, buscador de canción manual, **panel de calidad** (señales de la misma emisora) + ajuste de modo de calidades, controles (⏮ ▶/⏸ ⏭), volumen, sección **Conseguir la canción** (Telegram/YouTube/YT Music/SoundCloud/Deezer/preview), sección **Enlaces de esta radio** (copiar señal/web/logo + grabar señal), sección **Dormir y más** (apagado automático, mejor-calidad por defecto, **mini-curva EQ** y botón al ecualizador).
4. **Ecualizador (hoja completa, estilo Poweramp)**: ver §5.

Persistencia web (localStorage): favoritos, bot de Telegram, modo de calidades, preferencia “siempre la mejor”, ajuste de EQ.

---

## 4. Calidad de señal — reglas cerradas

- Cada emisora puede tener varias señales (mismo canal, distinto formato/bitrate). Se agrupan por **nombre base** (sin bitrate ni (EU)/(US) entre paréntesis) + **servidor Icecast** cuando aplica, y se deduplican por URL normalizada.
- Etiqueta de cada señal = **formato real** (MP3/AAC/OGG/OPUS/FLAC/HLS, leído de la URL) + **bitrate real** (del directorio, o del servidor Icecast si el directorio lo trae a 0).
- Orden de botones: de **mayor a menor calidad real**, pero presentando primero las señales **que suenan** (HTTPS/dominio) — si la de más bitrate es una IP rota, no va primera.
- Modo **Hasta 128 kbps** (defecto): filtra a ≤128, oculta el panel si queda ≤1 señal, y baja la señal actual a 128 si hace falta.
- Modo **Todas las calidades**: sin filtro.
- “Siempre la mejor” solo salta dentro del modo activo (en modo ≤128, la mejor disponible ≤128).

---

## 5. Ecualizador completo (detalle, según las fotos de Poweramp)

Referencia visual del usuario: faders verticales con knob grande y línea luminosa verde, **Preamp** a la izquierda, bandas 31/62/125/250/500/1K/2K/4K/8K/16K con su valor en dB debajo de cada una, **curva de respuesta en vivo** sobre un espectro de barras, pastilla `ⓘ DVC EQ 10 TON`, botones **Equ / Tone / Limit**, preset central **Bass & Treble** con **Save** y **Reset**, diales grandes **Bass** y **Treble** con arco de colores y porcentaje, y mini-reproductor abajo. Segunda foto: **EQ paramétrico** (Gain/Freq/Q por banda, colores por banda). Tercera: **Balance, Stereo Expand, Tempo y Volume** con diales.

### Implementación web (esta versión)
- **Pestaña Ecualizador**: Preamp (−12…+12 dB) + 10 bandas (−15…+15 dB) en faders arrastrables (pointer events), valor bajo cada fader, **curva en vivo** calculada desde los dB (curva suave por bandas) sobre barras de espectro, botones **Guardar / Reset / Apagar EQ** y **10 presets** (Plano, Bass Boost, Treble Boost, Pop, Rock, Dance, Jazz, Clásica, Vocal, Acústico). Mini-curva resumen en “Dormir y más” con el preset activo.
- **Pestaña Tono**: diales **Bass** y **Treble** (−100…100 %) arrastrables en círculo + botones −/+, con arco luminoso; se aplican como estanterías graves/agudas (lowshelf/highshelf) cuando la señal pasa por el EQ.
- **Pestaña Balance · Estéreo**: diales **Balance** (−1…1, StereoPanner), **Stereo Expand** (0…100 %, guardado; el procesado de ancho requiere la señal por el EQ) y **Volume** (controla el volumen real al instante, sincronizado con el deslizador del reproductor), más Reset.
- **Cadena de audio**: `MediaElementSource → Preamp → 10× peaking → Bass shelf → Treble shelf → Balance → salida`, ruta que ya teníamos preparada (`crossOrigin=anonymous`). Todo el ajuste se **guarda en el dispositivo** y se reaplica al abrir el EQ.

### Límite técnico de la web (declarado al usuario)
Los navegadores solo dejan procesar el audio si el servidor de la emisora envía cabecera **CORS** (`Access-Control-Allow-Origin`). Muchas radios no la envían: en esos casos el navegador **silencia** la señal si se intenta procesarla, así que la app detecta el fallo, vuelve a reproducir la señal directa (sin EQ) y **conserva tu curva guardada**. Resumen honesto para el usuario: *en la web, el EQ suena procesado solo en las emisoras que lo permiten; en la app Android sonará siempre*, porque allí el audio no pasa por el navegador.

### Qué NO lleva todavía (queda para pasos siguientes, anotado)
- EQ paramétrico por banda (Gain/Freq/Q con color por banda, como la foto 2) — la web usa el EQ de 10 bandas; el paramétrico se implementará en la app o como modo avanzado si se pide.
- Tempo/pitch de radio en vivo (el dial “1.00x” de la foto 3): en radio en directo no tiene sentido bajar el tiempo sin buffer especial; se evaluará para **grabaciones**.
- Limitador (“Limit”) y volumen por pista.

---

## 6. Visualización objetivo (de las fotos de Poweramp)

Del usuario, para guiar el diseño de la app:
- **Pantalla principal**: carátula enorme con esquinas redondeadas y brillo de neón violeta/rosa/azul según la portada; título y artista grandes; fila de iconos (visualizador, dormir, repetir, aleatorio); **onda de barras verticales** detrás de los controles de transporte (play gigante en el centro, anterior/siguiente y saltos); tiempos en pastillas oscuras; línea de salida de audio (`WH-1000XM4 LDAC 32 BIT 96 KHZ`) como texto fino; **barra inferior flotante** con 4 iconos (biblioteca, EQ, buscar, menú).
- **Menú de la canción** (foto del menú contextual): tarjeta con carátula, título, artista·álbum, duración/formato y estrella; acciones Delete, Playlist, Bookmark, Album Art, Info/Tags, Lyrics, Artist, Album, Folder, Genre.
- **Ajustes** (foto de Settings): lista con icono de color por sección — Look and Feel, Audio, Visualization, Background, Album Art, Library, Headset/Bluetooth, Lock Screen, Misc — cada una con su subtítulo.
- **Fondo**: la portada difuminada tiñe toda la pantalla (en la web ya se usa degradado violeta/rosa/css por emisora; en la app se derivará del color dominante de la carátula).

---

## 7. Pendiente y orden sugerido hacia la app

1. **Bot de Telegram real**: hoy el botón abre el bot del usuario con el título listo (`t.me/<bot>?start=…` + título copiado). Para que el bot **devuelva el audio solo**, hace falta un mini-servidor (worker) que reciba el título y responda con el archivo. Decidir dónde vive (p. ej. Cloudflare Worker + yt-dlp/YouTube) respetando derechos de autor: la app busca y enlaza; la descarga la hace el servicio elegido por el usuario.
2. **Carátula/título cuando la emisora no publica metadatos**: seguir probando fuentes por emisora (páginas de tracklist tipo Dance Wave) y el buscador manual ya existente.
3. **Visualización**: ✅ hecha en la web (Paso 7) — onda de barras tras el transporte + fondo tintado por carátula + fila de iconos + pastillas. En la app se derivará igual.
4. **App Android**: WebView con esta misma interfaz (rápido, reutiliza todo) o nativa (Flutter) migrando filtros, EQ y enlace de señales; allí el EQ y la grabación funcionan siempre. Firma y publicación como APK directo (sin pasar por Play si no se quiere).
5. **Grabación de señal**: ya funciona por lectura del stream cuando el servidor lo permite; en la app será directa.

## 8. Verificaciones hechas (evidencia)

- Radio Browser: `countries` → 234 países; `topvote/search` con emisoras verificadas (`lastcheckok=1`); CORS `*` en `de1/de2`.
- Cada cambio de código pasa **validación de sintaxis JS** (parser externo) y se comprueba en la URL pública de GitHub Pages tras la publicación.
- Variantes comprobadas contra el servidor real: Dance Wave (Icecast `status-json.xsl`: FLAC 1024, OGG 160, MP3 128, OPUS 96, AAC 64), Radio Paradise (AAC 320/192/128/64, MP3 320/192, FLAC), Radio Caroline (decenas de entradas; las IP:puerto se relegan).
- iTunes/Deezer responden con CORS para carátula y preview de 30 s.


# Continuidad de auditoría — 18-12-2026

## Correcciones Android guardadas

- Tokens de generación para búsquedas del catálogo y carátulas; se ignoran callbacks antiguos.
- Cambio de calidad y resolución de playlist reinician el polling de canción.
- ICY/polling se conectan a la URL directa final, no al archivo .pls/.m3u.
- ID SomaFM normalizado desde URLs directas (ejemplo u80s-128-mp3 → u80s).
- PlaybackService sincroniza UI y lectores cuando Media3 salta a otra variante.
- MediaNotification.Provider propio para Media3 1.4.1: una sola notificación MediaStyle, Play/Pause, título/artista y carátula. Se retiró la notificación manual duplicada y se restauró el PendingIntent de apertura de MainActivity mediante MediaSession.setSessionActivity.
- MainActivity transmite now-playing mediante ACTION_UPDATE_METADATA sin reemplazar el MediaItem activo. El servicio descarga la carátula fuera del hilo principal.
- NotificationChannel se crea solo desde Android 8/API 26.

## Correcciones Web guardadas

- Se retiró el generador antiguo de URLs ice1.somafm.com.
- El polling de metadatos ahora espera a la resolución de playlists; guarda URL directa de metadatos y evita sondear .pls/.m3u.
- Se normaliza el ID SomaFM y se reinicia ICY al cambiar calidad o URL resuelta.

## Diseño y fuentes nuevas

- ARQUITECTURA-WEB-PWA-ONDARADIO.md define migración modular, contratos y Service Worker. El manifest existe, pero no se encontró Service Worker ni registro de este.
- DISEÑO-ONDARADIO-POWERAMP-RADIODROID.md incorpora investigación OPRA/AutoEq: snapshot consultado de 12,594 perfiles EQ en 12.6 MB, datos OPRA CC BY-SA 4.0, atribución requerida y necesidad de un motor paramétrico DSP real.
- Fuentes técnicas Media3 consultadas contra etiqueta 1.4.1 para el proveedor de notificaciones y documentación de DefaultAudioSink.Builder para procesadores PCM.

## Commits de trabajo recientes

- MainActivity: a5e507f, 8053e66, 97708ec, 3e009b9, b62a217, 65b152c, 803983c, 289d46a, 0ec99e5, e3f6e91, 0bc6de3.
- PlaybackService: 054c56e, 0a2ab5c, 04d74ba.
- Web: 122ede8, 4f779c3, b78567c.
- Documentación: actualizar los documentos de auditoría, plan, diseño y arquitectura web.

## Estado real de validación

Todos estos cambios fueron guardados y revisados estáticamente desde GitHub. No se ejecutó Gradle, no se compiló APK, no se ejecutaron pruebas automatizadas, no se probó el Xiaomi Mi 10T Pro, no se comprobó audio, notificación, carátulas ni PWA y no se desplegó la web. La corrección de SomaFM queda pendiente de prueba real en el teléfono.


## Continuación de trabajo — 18-12-2026 (sin compilar)

- Ecualizador Android: se corrigió un error de inicialización en EqualizerActivity. Antes, al abrir la pantalla, el Spinner seleccionaba Plano y podía reemplazar las bandas personalizadas leídas de SharedPreferences. Ahora abre en Personalizado y descarta el primer evento de inicialización. Commit: e4ebc7f.
- Carátulas Android: setArt() ahora captura artworkGeneration y verifica estación/URL antes de pintar una descarga asíncrona. downloadBitmap() desconecta HttpURLConnection en finally y reduce la imagen con inSampleSize=2. Commit: 45a7729.
- PWA: se añadió sw.js con caché versionada del shell, navegación network-first y caché limitada a recursos estáticos del mismo origen. La ruta de fetch excluye expresamente medios, audio, streams y respuestas JSON/API. index.html registra el SW solo bajo HTTPS. Commits: c7f3451 y 7ed4a98.
- No se ejecutó Node, navegador, Gradle ni pruebas en teléfono. El Service Worker está escrito pero no instalado/probado en Chrome. El EQ no está validado audiblemente. No se compiló APK ni se desplegó la web.


## Reproducción y MediaSession — revisión adicional

- Android: las playlists PLS/M3U que no se pueden descargar, que no contienen entradas o cuya playlist anidada falla ahora se rechazan. No se entrega la URL .pls/.m3u al ExoPlayer. El lector HTTP de playlists cierra siempre la conexión. Commit: bd60589 (repository) y 715f037 (MainActivity).
- Android: .m3u8 se conserva como manifiesto HLS y no se aplana a segmentos; Media3 debe recibir la playlist HLS completa. Commit: 445a438.
- Web: misma regla; .m3u8 queda intacto para HLS y PLS/M3U sin resolución no se pasan al motor de audio. Commit: a5acc24.
- MediaSession: se publica título/artista/carátula en metadata del MediaItem actual mediante replaceMediaItem con la misma URL; se conserva el MediaSource según comportamiento documentado de Media3. Commit: bc10fcd.
- Validación: solo revisión estática. No se compiló ni se probó audio, MediaSession o HLS/PLS en dispositivo/navegador.

- Android red: PlaybackService registra un callback de red predeterminada; si vuelve la conectividad y la reproducción seguía solicitada pero el Player quedó en error, reinicia el intento desde la primera variante. No reanuda reproducciones pausadas por el usuario. Se desregistra en onDestroy. Se declaró ACCESS_NETWORK_STATE. Commits 2e6fe28 y 13bb1cf. Falta probar cambios Wi-Fi/datos y reconexión real.

## Historial Android

- Se añadió un historial local de hasta 50 emisoras, guardando nombre, URL, UUID, tags, país, formato, bitrate, HLS, favicon y fecha de escucha. La pantalla principal abre Recientes; tocar una entrada vuelve a la emisora y Borrar limpia el historial. Commits e85e7db, c8838f4 y 9687f69. Pendiente probar navegación, persistencia tras cierre y reproducción desde historial en Android 12.


## Ecualización paramétrica y perfiles OPRA — implementación inicial

- Se creó ParametricEqAudioProcessor, un DSP PCM con filtros peak/dip, low/high shelf, low/high pass, band-pass y band-stop. Usa biquads RBJ; las pendientes LP/HP de OPRA (6–36 dB/oct) se implementan como cascadas Butterworth. El motor soporta PCM lineal de 8/16/24/32 bits y float, con endianess correspondiente.
- PlaybackService inyecta el procesador en DefaultAudioSink mediante DefaultRenderersFactory. El modo paramétrico y el gráfico DynamicsProcessing son exclusivos para evitar doble EQ. El DSP solo trabaja sobre PCM; no procesa passthrough/offload.
- Se añadió ParametricEqActivity para editar hasta 16 filtros, frecuencia, ganancia, Q, pendiente y preamp; el JSON se guarda localmente.
- Se añadió OpraProfilesActivity: descarga manual de database_v1.jsonl desde el espejo OPRA, caché privada, búsqueda por marca/modelo, importación de filtros, autor/detalles y enlace al proyecto. Se incluye carga del logo OPRA. La base no se descarga automáticamente; el botón Actualizar base fuerza una actualización.
- Se añadieron pruebas JUnit para bypass, boost de pico, preamp y pendiente low-pass. No se han ejecutado porque todavía no se compila.
- Commits principales: fe9ff9c, f93670d, 2cdee08, 5f9898a, b4d985a, 69c209c, 5771761, 1531b52.
- Estado: implementación estática guardada. Falta compilar, ejecutar pruebas, verificar URL HTTPS del espejo OPRA, buscar modelos reales, comprobar atribución visible, medir CPU/latencia y probar audio en teléfono. No declarar EQ terminado.

- Temporizador Android: el reproductor ofrece 15/30/45/60/90/120 min y desactivar. PlaybackService guarda la hora límite, restaura el contador si el servicio vuelve a iniciarse y pausa el Player al vencer. La cuenta funciona mientras el servicio permanece activo; no incluye fade-out ni alarma exacta independiente si Android mata el servicio. Commits c74a2fe, 1eef47d, 7d2f229. Pendiente prueba real.

- Canciones guardadas: el corazón del reproductor ya añade/quita canciones detectadas por metadata ICY/API, persistiendo artista, título, emisora y datos para volver a sintonizarla en directo. Se añadió SavedSongsActivity con quitar individual/borrar todo y acceso desde Historial. No descarga ni reproduce la canción como archivo; el botón vuelve a la emisora en directo. Commits 0e32cf2, aca736d, 958468a, 44bff87, 28072c7, 665fbac. Pendiente prueba.

- Ajustes Android: se añadió una pantalla de ajustes de reproducción con la preferencia antes inaccesible «Elegir automáticamente la mejor calidad», guardada en SharedPreferences y aplicada al iniciar/cargar variantes. La selección manual sigue disponible. Commit 2c5d6a5. Pendiente probar alternancia y persistencia.

## Web: módulo de playlists y pruebas

- Se extrajo el parser PLS/M3U a playlist-resolver.js, compartido por la web y Node mediante CommonJS/Browser global. Soporta FileN ordenado, títulos PLS, EXTINF de M3U, rutas relativas y rechazo de protocolos no HTTP/HTTPS o entradas con espacios. index.html carga el módulo antes del reproductor. Commits 4fbd6b6 y efb9643.
- Se añadió package.json con Node test runner y tests/playlist-resolver.test.js. Prueba local ejecutada: 4/4 casos pasaron (PLS orden/títulos, M3U EXTINF/rutas relativas, entradas malformadas y distinción HLS). No se probó aún la página completa en Chrome.

- Web HLS: se corrigió el flag de metadata pendiente para que `.m3u8` no se trate como playlist PLS/M3U. Los manifiestos HLS se mantienen directos y no retrasan el inicio del lector/polling de metadatos. Commits 660899c y 74f2b1a. Pendiente prueba de streaming HLS en navegador.

- CI web: GitHub Actions ejecutó el workflow `OndaRadio web tests` sobre el commit `9793806a` y terminó `success` (run 8). La suite `npm test` completó sin fallos, incluyendo política de contenido y parser PLS/M3U. Es una prueba web/Node; no compila Android ni prueba audio.

- OPRA downloader: el espejo HTTPS es la fuente primaria; si no responde, usa GitHub raw solo como respaldo excepcional. Antes de reemplazar caché valida que la primera línea sea un registro JSONL con `type` y `data`; el cambio de archivo conserva la base anterior si falla la sustitución. Commit `465be8b1`, `a2814e68`. La URL HTTPS debe confirmarse en dispositivo.

- Watchdog Android: si ExoPlayer permanece en BUFFERING con reproducción solicitada durante 30 s, el servicio intenta hasta dos recuperaciones (siguiente variante o misma señal); después detiene el intento e informa. Se cancela al volver a READY/IDLE, al cambiar de emisora o al destruir servicio. Commit 380ddbd. Pendiente ajustar umbral con pruebas de redes lentas y streams HLS.

- Recuperación manual: si una señal queda en error o el watchdog la detiene (Player IDLE/ENDED), el botón Play vuelve a enviar la emisora completa en vez de llamar `play()` sobre una sesión detenida. Commit `89ee516`. Pendiente prueba en teléfono.

- Notificaciones Android 13+: se declaró POST_NOTIFICATIONS y MainActivity solicita permiso al abrirse; si se deniega, informa que los controles de radio pueden no aparecer en la bandeja. En Android 12 no solicita permiso. Commits `0dcd9ff`, `87da97f`. Pendiente probar permisos concedidos/denegados en API 33+.

- Android ContentPolicy: añadí pruebas JUnit para admisión por géneros musicales, rechazo por metadatos religiosos aunque también indiquen música, exclusión de noticias/deportes/talk/podcast, normalización de acentos y límites de palabras. Archivo `ContentPolicyTest.java`. Pendiente ejecutar con Gradle cuando comience la compilación.

- Android RadioBrowserRepository: parser PLS/M3U endurecido. Ordena `FileN`, admite URLs relativas M3U, ignora comentarios/EXTINF, rechaza espacios y esquemas distintos de HTTP(S), y `absolutize` ya no devuelve entradas inválidas como si fueran URLs. Se hicieron package-private dos helpers y se añadieron tres tests JUnit. Commits `ab0e3156`, `49f04162`. Pendiente ejecutar Gradle.

- Hallazgo crítico PLS Android: `getTextFromStream()` concatenaba todas las líneas sin separadores, por lo que `File1=...`, `File2=...` podían quedar unidos y el parser no detectar entradas. Ahora conserva `\n` entre líneas antes del parseo. Commit `8b715ce1`. Pendiente probar con playlists reales SomaFM y otras fuentes.

- CI web repetida: workflow `OndaRadio web tests` terminó `success` en run 46 sobre commit `4b948c63`, después de las correcciones del parser. Los tests JS de política y PLS/M3U pasan en Node 22. Los tests JUnit Android siguen pendientes de Gradle.

- EQ paramétrico visual: se añadió `EqCurveView`, con eje logarítmico 20 Hz–20 kHz, escala aproximada −24 a +12 dB, curva total, marcadores de bandas y actualización al editar tipo/frecuencia/ganancia/Q/pendiente/preamp o activar el modo. El modelo de respuesta precalcula coeficientes para no reconstruir filtros en cada frame. Commits `71e033db`, `a280b3e9`, `94ae7d2c`, `b1017786`, `a6fbdb74`. Pendiente validar visualmente y medir rendimiento.

- Service Worker: se incrementó caché shell a `v2` y se añadieron `content-policy.js` y `playlist-resolver.js` al precache. Esto evita que clientes PWA mantengan el parser antiguo tras una actualización y permite cargar los módulos en la primera visita offline después de instalar el shell. Commit `c3b6aa79`. Pendiente probar instalación/actualización/offline en Chrome Android.

- El precache PWA v2 incluye también los iconos `icon-192.png` y `icon-512.png` declarados en el manifest. Commit `e6206b29`.

- CI web más reciente: run 69 (`OndaRadio web tests`) terminó `success` en commit `23caff66`; el workflow ahora también ejecuta `node --check` para `content-policy.js`, `playlist-resolver.js` y `sw.js` antes de `node --test`. No incluye Gradle ni APK.

- SomaFM: la página oficial de Underground 80s publica como enlaces permanentes `https://somafm.com/u80s.pls` y `https://somafm.com/m3u/u80s.m3u`; recomienda PLS/M3U y advierte que los servidores directos pueden cambiar. Por eso el reproductor conserva la playlist como fuente primaria y no fija hosts `iceN` en el código. Referencia: https://somafm.com/u80s/directstreamlinks.html y https://somafm.com/listen/sonoscustom.html. Pendiente validar reproducción real tras el arreglo de saltos de línea.

## Primera compilación Android completada

- Workflow `Build OndaRadio APK`, run 16, commit `de679e1c`: `:app:testDebugUnitTest` y `:app:assembleDebug` terminaron correctamente; `Upload APK` también terminó correctamente.
- Artifact: `OndaRadio-debug-apk` (ID `17255218497`), ZIP de 6,148,384 bytes; contiene `app-debug.apk` de 6,485,589 bytes. SHA-256 del APK: `0d76640ad13f7fed210a8f637ade49055ed3f5dacab6f043671b105e0b41fe4e`.
- CI web run 82 en el mismo commit también terminó `success`.
- Esto confirma compilación y tests unitarios en GitHub Actions, no funcionamiento en un teléfono. Pendiente instalar en Xiaomi Mi 10T Pro y validar reproducción, SomaFM, notificación, pantalla apagada, Bluetooth/llamadas, temporizador y EQ con audio real.


- **Web OndaRadio, navegación v1**: la página incorpora pestañas Explorar, Favoritos y Recientes. Explorar mantiene búsqueda y filtros; Favoritos consulta el almacenamiento local y Recientes usa el historial de emisoras. El reproductor permanece independiente de estas vistas.
- **PWA shell v4**: Service Worker versionado como `ondaradio-shell-v4`, con módulos de recuperación y Apple touch icon en precache. El build comprueba sintaxis de scripts inline y referencias locales antes de empaquetar.
- **Compilación web CI**: run `50376136325` success en commit `5a7577fa`; 34 tests Node/HTML y empaquetado estático correctos. Artefacto `ondaradio-web-preview-5a7577fa7a318fa0dc42165050917f5ea87605d5` (58,441 bytes; artifact ID `17260964869`). Esto no valida sonido ni interfaz en Chrome Android.


- **Catálogo web**: la construcción de parámetros Radio Browser se separó a `catalog-query.js`, con pruebas de orden, búsqueda, país, género y codificación. La UI conserva el mismo contrato topvote/search. Módulo incluido en el build y en PWA shell v5.


Validación CI del módulo `catalog-query.js`: run `50376483531` success en commit `d7a45b124ef4e52096eb5ed2d7bd581676e89cea`; tests y build web correctos. Artefacto `ondaradio-web-preview-d7a45b124ef4e52096eb5ed2d7bd581676e89cea` (58,862 bytes; ID `17261602496`). No es validación de audio ni prueba en Chrome Android.


## Coordinador incremental de reproducción — 18-12-2026

Se añadió e integró `playback-coordinator.js` entre la política pura `playback-recovery.js` y el coordinador legado de `index.html`. Centraliza la comprobación de intentos obsoletos, el backoff exponencial de reintentos, la decisión de transición y el mensaje final cuando se agotan los modos y no quedan variantes. La UI ahora informa el fallo de la señal en vez de quedar sin una explicación visible.

Se añadieron cuatro pruebas unitarias para callbacks obsoletos, tiempos de reintento, transiciones de recuperación y mensaje final. El módulo está cargado antes del script principal, incluido en el precache y en el build estático. El Service Worker sube a `ondaradio-shell-v6` para evitar mezclar recursos antiguos con el nuevo módulo.

Alcance real: es una extracción incremental del control de decisiones, no una extracción completa de la ejecución Direct/HLS. La creación/destrucción de Audio/HLS, temporizadores de conexión y resolución de PLS/M3U aún siguen en `index.html`. La integración necesita pasar CI y pruebas de reproducción en Chrome Android antes de considerarse validada.


## Motor web Direct + HLS separado — 18-12-2026

Se completó una parte sustancial de la extracción del motor web: `web-playback-engine.js` ahora gestiona tanto el ciclo de vida de audio directo como el de HLS. El adaptador HLS recibe Hls.js, el elemento video y callbacks inyectados; controla MEDIA_ATTACHED/MANIFEST_PARSED/ERROR, recupera errores de medio hasta el límite configurado, clasifica fallos de red/formato, inicia video.play() y destruye listeners, Hls y el recurso de vídeo al liberar.

`index.html` ya no implementa directamente los listeners ni el ciclo interno de Hls.js: delega esa responsabilidad al motor y conserva la política de UI, los tokens de selección, el temporizador de conexión y la transición a otros modos/variantes. Se añadieron pruebas unitarias con Hls.js simulado para attach/loadSource, recuperación de errores, inicio, limpieza, error fatal de red y callbacks obsoletos.

La validación Node/CI es necesaria y no sustituye la prueba real en Chrome Android. Queda por validar en navegador streams Direct MP3/AAC, HLS, PLS/M3U, cambio rápido de emisoras, CORS y autoplay por toque. No se declara aún validación de reproducción real.


## Estado de la web/PWA — revisión funcional 18-12-2026

Rama de trabajo: \`work/ondaradio-audit-2026-12-18\`. Commit validado: \`cd301e1dc69df3908603bb0eb9a37b9a0779816c\`.

### Correcciones realizadas

- Se corrigió el anidamiento incorrecto de las etiquetas de \`playback-recovery.js\` y \`playback-coordinator.js\`. El build ahora comprueba etiquetas script equilibradas, prohíbe contenido dentro de scripts externos, exige todos los módulos y verifica su orden de carga.
- El coordinador evita usar variantes de la emisora anterior cuando se selecciona otra y no avanza a una variante si la señal actual no pertenece a esa lista.
- Las playlists PLS ahora conservan como primera variante la URL real resuelta y los servidores alternativos que trae la propia playlist. El lector ICY y los metadatos siguen el servidor activo tras el cambio. No se generan ni se fijan hosts inventados.
- Los botones de calidad agrupan servidores espejo por formato y bitrate; los espejos continúan disponibles internamente para failover.
- Se añadieron guardas de selección para descartar respuestas tardías de Radio/ICY, búsquedas de canción y carga de carátulas cuando ya cambió la emisora.
- Se validan las URLs de homepage/carátula como HTTP(S), se escapan atributos del catálogo y se limpian saltos de línea/comillas al exportar M3U.
- Service Worker actualizado a \`ondaradio-shell-v7\`. Se verifica que todos los módulos locales se precarguen y que streams de audio y respuestas API no entren en caché.

### Validación CI

GitHub Actions run **225** (\`50385442805\`) terminó \`success\` en el commit anterior a esta actualización documental. Resultado: **53/53 pruebas Node aprobadas**, build estático de 18 archivos correcto y prueba Chromium aprobada. La prueba de navegador comprueba carga de módulos, toque de emisora, llamada al motor de audio simulado, reproductor/mini reproductor, Favoritos y Recientes.

Artefacto web: \`ondaradio-web-preview-cd301e1dc69df3908603bb0eb9a37b9a0779816c\`, 60,792 bytes, artifact ID \`17264958192\`. Enlace: https://api.github.com/repos/Yomboti/OndaRadio/actions/artifacts/17264958192/zip . Expira el 2027-01-01.

### Lo que todavía no se puede dar por terminado

- El audio del test Chromium es simulado. Falta reproducir emisoras reales en Chrome Android y en el Xiaomi Mi 10T Pro: SomaFM PLS, MP3/AAC directos, HLS y M3U, incluidos CORS, autoplay tras tocar una emisora, failover y metadatos ICY.
- Falta validar instalación, actualización y modo offline de la PWA en Chrome Android.
- Falta la revisión visual final en móvil y escritorio y continuar la separación del gran script principal de \`index.html\`; el coordinador Direct/HLS aún tiene orquestación de UI en ese archivo.
- La nueva versión todavía no se ha publicado en GitHub Pages. \`main\` no se modificó y no se compiló APK. La publicación requiere autorización explícita.



## Actualización PWA v8 y validación adicional — 18-12-2026

Commit de código: \`6c806a4c5c6065bbbba2973554e0d442f8ab96e0\`. Service Worker: \`ondaradio-shell-v8\`.

- Se añadió un indicador visible En línea/Sin conexión, mensaje de uso offline y botón manual Reintentar cuando el directorio no está disponible o vuelve la conexión.
- En Ajustes se añadió orientación de instalación para Chrome Android y soporte para \`beforeinstallprompt\`/\`appinstalled\` cuando el navegador ofrece esos eventos.
- La prueba Chromium automatizada ahora simula desconexión y reconexión, verifica el indicador y el reintento manual, y simula el evento de instalación. Esto prueba la lógica de interfaz, no una instalación real ni el funcionamiento offline del Service Worker en un teléfono.
- El resto de la prueba Chromium confirma carga de módulos, toque de emisora, llamada al motor de audio simulado, mini reproductor, Favoritos y Recientes.
- GitHub Actions run **235** (\`50387036403\`) terminó \`success\`: **53/53 pruebas Node**, build estático de 18 archivos y prueba Chromium aprobados.
- Artefacto actual: \`ondaradio-web-preview-6c806a4c5c6065bbbba2973554e0d442f8ab96e0\`, 62,265 bytes, artifact ID \`17266483850\`. Descarga: https://api.github.com/repos/Yomboti/OndaRadio/actions/artifacts/17266483850/zip . Expira el 2027-01-01.

### Prueba real de SomaFM desde CI

La petición de \`https://somafm.com/groovesalad.pls\` desde Chromium sí pasó CORS y se pudieron leer las cuatro entradas FileN oficiales. Sin embargo, la red de GitHub Actions recibió HTTP 403 (HTML, sin datos de audio) desde cada uno de los cuatro hosts oficiales. La prueba live se marca como no concluyente/omitida ante ese bloqueo; no se interpreta como fallo del motor ni como reproducción confirmada. El audio real debe validarse desde la red del teléfono.

### Pendiente para declarar la web completamente funcional

1. Probar en Chrome Android del Xiaomi: tocar una emisora, autoplay, reproducción real MP3/AAC, SomaFM PLS y sus alternativas, HLS/M3U, ICY/metadatos y cambio rápido de emisora.
2. Instalar la PWA realmente, actualizar de v7 a v8, abrirla en modo avión y confirmar que Favoritos/Recientes persisten. No prometer radio sin Internet.
3. Revisar visualmente móvil/escritorio y continuar la extracción del script principal de \`index.html\`.
4. Publicar la versión nueva en GitHub Pages solo con autorización explícita. \`main\` sigue intacta; no se publicó y no se compiló APK.



## Reorganización de entrada web y PWA UI — 18-12-2026

Commit validado: \`73af4bff7f613acec1c21fa45ddc67f22cc5d746\`.

- El HTML ya no contiene el bloque principal de JavaScript: se extrajo a \`app.js\`.
- La conectividad online/offline, reintento manual, instrucciones de instalación y eventos \`beforeinstallprompt\`/\`appinstalled\` se separaron en \`pwa-ui.js\`. \`app.js\` lo inicializa mediante callbacks explícitos.
- El shell carga \`playback-coordinator.js\`, \`pwa-ui.js\` y luego \`app.js\`, en ese orden. Build y pruebas verifican orden y sintaxis.
- Service Worker \`ondaradio-shell-v10\`, con \`pwa-ui.js\` y \`app.js\` en precache.
- Suite CI **run 239** (\`50387757081\`): **55/55 pruebas Node**, build estático y Chromium smoke aprobados. Chromium comprueba toque→inicio del motor simulado, mini reproductor, Favoritos, Recientes, estado offline/online, reintento y el flujo simulado del evento de instalación.
- La prueba real de SomaFM confirma que la PLS oficial permite CORS y entrega cuatro servidores. Los cuatro hosts de audio responden HTTP 403 desde la IP/red de GitHub Actions; por eso se omite la reproducción live en CI. No es una confirmación de que el audio funcione ni de que falle en el teléfono.
- Artefacto web: \`ondaradio-web-preview-73af4bff7f613acec1c21fa45ddc67f22cc5d746\`, 63,301 bytes, artifact ID \`17267685331\`. Descarga: https://api.github.com/repos/Yomboti/OndaRadio/actions/artifacts/17267685331/zip . Expira el 2027-01-01.

### Pendiente real

- \`app.js\` sigue conteniendo la orquestación principal de catálogo, navegación y reproducción; la extracción a módulos debe continuar, sin alterar el comportamiento validado.
- La reproducción de audio real y el failover PLS deben comprobarse en Chrome Android desde la red del usuario. El test Chromium de UI usa Audio simulado.
- Falta instalar de verdad la PWA en el Xiaomi, comprobar actualización de v10 y modo avión/persistencia local.
- Falta revisión visual final en el móvil y escritorio.
- No se publicó GitHub Pages, no se tocó \`main\` y no se compiló APK. Publicar requiere autorización explícita.

## Renovación visual del catálogo web — 19-12-2026

Rama: `feat/web-poweramp-catalog-refresh-20261219`. PR hacia `web-release`: https://github.com/Yomboti/OndaRadio/pull/9 .

- Los filtros del catálogo ahora tienen rótulos persistentes y claros: país, calidad, formato y orden. Se pueden combinar.
- Las tarjetas de emisoras muestran logo/fallback, bandera y país, etiquetas de género, codec y bitrate; se mejora la jerarquía visual y el ajuste en móvil.
- Se excluyen India (`IN`), Corea del Sur (`KR`) y Corea del Norte (`KP`) tanto del catálogo como del selector de países. La comprobación usa país/código, no idioma; no elimina otros países.
- La política musical existente sigue filtrando noticias, deportes, religión y contenido hablado. El motor de reproducción y las URLs de audio no se modificaron.
- Service Worker sube a `ondaradio-shell-v12` para renovar los recursos PWA.

Estado de validación al abrir el PR: cambios guardados en la rama y PR abierto; no se observó aún ninguna ejecución CI asociada al último commit. No declarar publicado ni probado físicamente. Pendiente CI (tests/build/Chromium) y revisión en Chrome Android y escritorio. La reproducción real debe volver a comprobarse en el dispositivo después de publicar, aunque el motor no se haya modificado.


### Rediseño de controles Hi-Fi — 19-12-2026

- Se rediseñó la botonera principal: anterior/siguiente discretos y botón central de reproducción destacado, con volumen y selección de calidad en paneles más refinados.
- Se actualizaron mini reproductor, accesos rápidos, menú de tres puntos, botones de EQ, presets y diales de tono/balance/volumen para un acabado consistente y no similar a un teclado.
- El estado reproducir/pausar se sincroniza con clases visuales y etiquetas accesibles en los dos botones de reproducción.
- Cambios incluidos en el PR #9. Pendiente CI y revisión visual/funcional en navegador real; no afirmar validación física ni publicación.
