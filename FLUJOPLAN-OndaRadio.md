# OndaRadio — Flujo de trabajo y plan para otra IA

> Documento de traspaso. Proyecto: **OndaRadio** (radio solo-música).
> Usuario: Yosbanis Baños Carrion (Cuba, America/Havana). Lenguaje: español.
> Repo: https://github.com/Yomboti/OndaRadio · Web: https://yomboti.github.io/OndaRadio/

## 1. Qué es y qué se quiere

App de radio **solo de música**, organizada/filtrable por **país, género/tipo de
música y calidad de señal** (combinando parámetros). Debe:
- Extraer los enlaces de las emisoras.
- Mostrar la **canción en vivo** que suena + su carátula (sin inventarla si la
  emisora no publica título: buscador manual 🔍).
- Permitir descargar/buscar la canción actual (botón Telegram configurable,
  YouTube/YT Music/SoundCloud/Deezer, preview iTunes). Bot funcional completo
  (servidor que devuelva el audio) **pendiente**.
- Reproductor tipo Poweramp: pantalla completa, EQ 10 bandas (en web quedó
  desactivado por CORS; en APK va nativo), visualización, pantalla bloqueada.
- **Web primero (hecho), APK después (en curso).** La APK reutiliza la interfaz
  probada en web pero NO el motor web: en Android va ExoPlayer + lector ICY
  nativo (sin CORS, sin pestañas).

## 2. Estado actual verificado (2026-12-18)

### Web (radio-app/index.html, GitHub Pages)
- Paso 47 publicado (`?v=62`, commit bd06348). Motor clon fiel de la web de
  Radio Browser (Pasos 46–47): directo [CORS, sin CORS] con `new Audio()` por
  intento y crossOrigin antes de src solo en modo CORS; HLS a `<video>`
  dedicado (loadSource en MEDIA_ATTACHED, muted=false); timeout 15 s;
  reintentos de red 2s/4s/8s; **sin paso `external` automático** (secuestraba
  la pestaña: ice4.somafm.com 403) — al agotar modos salta a la siguiente
  variante. Resolvedor de fondo no reinicia si ya suena.
- Cascada solo-música por cantidad: Radio Browser (69.456) → laut.fm (17.162)
  → SomaFM (51). Espejos dinámicos con caché (`or_mpd36`).
- Fila de calidades: **solo números** bajo el volumen (nunca `?`; si no hay
  bitrate muestra formato; el bitrate se deduce de la URL real).
- Arranque preferido 128; `⭐ Siempre la mejor calidad` manda si está activa.
- Carátulas iTunes primero, Deezer respaldo. Gustos: corazón canción en la
  carátula + corazón emisora, sincronizados (localStorage `or_mylikes`).
- **Pendiente confirmación del usuario en teléfono sobre ?v=62.**

### Android (onda-radio-android/, mismo repo)
- Proyecto Java + Media3/ExoPlayer 1.4.1, compileSdk/targetSdk 35, minSdk 23,
  namespace/appId `com.ondaradio.app`.
- Archivos: `MainActivity.java` (lista + player pantalla completa),
  `PlaybackService.java` (MediaSession + ExoPlayer, reintentos 2/4/8s, salto
  de variante, notificación pantalla bloqueada), `RadioBrowserRepository.java`
  (espejos MPDServersRepository, cascada RB→laut.fm→SomaFM, resolvedor de
  playlists .pls/.m3u), `IcyReader.java` (ICY continuo sin CORS),
  `Station.java` (modelo + GetRealLink `/json/url/<uuid>`).
- **Compilación en GitHub Actions**: workflow `.github/workflows/build-apk.yml`
  (checkout, setup-java 17, sdkmanager 35 con PATH al SDK del runner, Gradle
  wrapper 8.7, `:app:assembleDebug`, upload-artifact `OndaRadio-debug-apk`).
- **Run 50310337180 = SUCCESS** (2026-12-18): artefacto `OndaRadio-debug-apk`
  (6.089.464 bytes) en https://github.com/Yomboti/OndaRadio/actions/runs/50310337180
- Errores ya corregidos en camino (no repetir):
  1. `setup-android@v3` → `Failed to find package 'tools'`. Solución: no usar
     esa acción; el runner trae SDK en `/usr/local/lib/android/sdk`.
  2. `sdkmanager: command not found`: el SDK no está en PATH por defecto.
     Solución: exportar `ANDROID_HOME` y añadir cmdline-tools/bin a `$GITHUB_PATH`.
  3. `gradle.properties` con límites tipo `-Xmx256m/SerialGC/workers.max=1`
     (del laboratorio local) → build colgado ~30 min. Limpiar a `-Xmx2048m`.
  4. Java: `(asyncBackground(...));` → “not a statement”. Debe ejecutarse:
     `new Thread(asyncBackground(...)).start();`
  5. `static String bitrateFromUrl(...)` devolviendo `int` → cambiar a `static int`.
  6. Media3 1.4.1 NO tiene `PlaybackException.ERROR_CODE_IO_TIMEOUT` ni
     `ERROR_CODE_IO_FAILED_HTTP_DATA_SOURCE_OPEN`, ni `Player.setMediaMetadata`.
     Usar `ERROR_CODE_IO_BAD_HTTP_STATUS` / `ERROR_CODE_IO_UNSPECIFIED` y
     encontrar el método real de metadata en el Player de 1.4.1 antes de usarlo
     (verificar contra el AAR/jar, no de memoria).

## 3. Reglas duras / lecciones (no romper)

- **Nunca inventar señales SomaFM** (`ice1...-128-mp3` da 404). Reales: playlists
  oficiales `https://api.somafm.com/<canal><calidad>.pls` (File1..N =
  ice2/ice4/ice5/ice6). Una `.pls/.m3u` **nunca** entra al reproductor: se resuelve
  primero (timeout ~4 s en web).
- **Navegación top-level a flujos directos (ice*) da 403**: nunca abrir la señal
  automáticamente; solo por toque manual del usuario (botón Enlaces).
- `baseName()`: borrar bitrates PEGADOS (`128k`, `320K AAC`) conservando números
  de canal (Groove Salad 2 ≠ Groove Salad; Underground 80s entero).
- `streamKey`: conservar bitrate+formato del path o las variantes se pisan
  (`128aac ≠ 128mp3`, `dance.mp3 ≠ dance.ogg`).
- Publicar en GitHub por **Git Objects** (blobs → tree → commit → PATCH ref).
  El PUT contents devuelve 500. Verificar siempre con `?v=N` nuevo releído.
  GitHub Pages tarda ~30–60 s.
- Espejo Zapia Sites NO se actualiza desde el Paso 39 (publisher rechaza
  `<script src>` externo de hls.js): manda GitHub Pages.
- EQ web desactivado (Paso 38): `ensureCtx()` no-op; la curva se guarda y
  sonará en la APK nativa. No volver a crear AudioContext en web.
- El sandbox de Zapia **no puede compilar APK** (límite 2 GB direccionables:
  Gradle ni arranca el daemon). Compilar en GitHub Actions o en la máquina
  del usuario. El workspace tiene límite ~400 MB en disco: el toolchain
  (JDK/SDK/Gradle) va en `/tmp`, nunca en el workspace.
- Credencial GitHub: `github_axisempleos` (Bearer) para api.github.com.
  En scripts, pasarla como argumento de curl (nunca dentro de heredocs).

## 4. Plan de trabajo — próximos pasos

1. **Probar la APK en el teléfono** (instalar el artefacto del run 50310337180):
   Underground 80s (cambiar 128/256), Groove Salad (AAC/MP3/HLS), Paradise,
   lista solo-música, título en vivo + carátula. Reportar fallos con captura.
2. **Pulir API Media3 1.4.1**: título de canción en notificación/MediaSession
   con el método correcto de esa versión (revisar AAR si hace falta).
3. **EQ nativo 10 bandas** en Android (AudioEffect/Equalizer), restaurando la
   curva guardada en web (`or_eq`: 31,62,125,250,500,1K,2K,4K,8K,16K + presets).
4. **Bot de Telegram funcional**: servidor/worker que reciba el título
   (`?start=<título>`) y devuelva el archivo de audio. Hoy el botón solo abre
   el bot y copia el título.
5. **Grabación de señal en vivo** a .mp3 (ya existe lógica web; portar).
6. **Release firmado** (no solo debug) cuando el usuario lo pida.
7. Web: seguir solo si el usuario la pide; `?v=62` pendiente de confirmación.

## 5. Formato de trabajo con el usuario

- Responder en español, breve y directo. Enlaces web completos en bloque de
  código cercado (copiables). Horas siempre en zona de Cuba (America/Havana).
- Una sola pregunta cerrada por mensaje con botones cuando haya 2–3 opciones.
- Verificar contra el servidor real (200 + content-type/CORS) y releer lo
  publicado antes de anunciar cualquier arreglo. Nada de “ya quedó” sin prueba.

## 6. Referencias rápidas

- Guía viva del proyecto: `radio-app/GUIA.md` (Pasos 1–48).
- Memoria persistente: `memory/onda-radio-app.md`, `memory/onda-radio-motor-lecciones.md`.
- Radio Browser: de1.api.radio-browser.info/json (+ /servers espejos dinámicos).
- laut.fm: api.laut.fm/stations · SomaFM: somafm.com/channels.json.
- Dance Wave! da “Connection refused” (límite permanente de su servidor).


## 7. ACTUALIZACIÓN DE CONTINUIDAD — 2026-12-18

La decisión vigente sustituye el enfoque anterior de «web terminada y APK después»:

- Se desarrollan dos productos coordinados: Android nativo y una web/PWA reconstruida desde cero, con la misma identidad, navegación y experiencia de reproductor.
- Poweramp es la referencia principal de diseño/audio; RadioDroid/Radio Browser es la referencia de descubrimiento y organización de emisoras.
- Regla permanente: solo emisoras musicales. Exclusión total de religión en cualquier forma, además de noticias, deportes, debates, podcasts, comedia y programas hablados.
- La web actual se conserva como referencia y banco de pruebas, no como diseño final. No borrar funciones útiles sin inventariarlas y validar reemplazos.
- La compilación está autorizada durante el desarrollo cuando aporte valor; ejecutarla manualmente y respetar los límites de GitHub Actions.

### Auditoría inicial del repositorio (18-12-2026)

- El árbol actual tiene 35 rutas. La web está en index.html en la raíz (no radio-app/index.html); Android está en onda-radio-android/.
- index.html es un archivo monolítico de aproximadamente 126.5 KB/1,643 líneas.
- Android contiene MainActivity.java (~73 KB), PlaybackService.java, RadioBrowserRepository.java, Station.java, IcyReader.java y EqualizerActivity.java.
- El árbol no muestra un conjunto de pruebas automatizadas ni un service worker web; no prometer offline/PWA completa hasta implementarlo y probarlo.
- Hallazgo crítico: Station.isMusic() y el filtro web isNonMusicStation() no cubren todavía exclusión religiosa. Debe corregirse en ambas plataformas con vocabulario normalizado, pruebas y revisión de casos dudosos.
- Hallazgo de documentación: el README Android dice que el EQ está pendiente, aunque ya hay código para EQ de 10 bandas; su funcionamiento real en el teléfono sigue sin validarse.
- Hallazgo de automatización: el workflow anterior se disparaba con cada push Android. En la rama de auditoría se protege para que solo admita ejecución manual con confirmación explícita. No ejecutarlo antes de la autorización final.
- Hay varias ejecuciones APK exitosas el 18-12-2026 (incluyendo 50312934186), anteriores a esta instrucción de no compilar. Son evidencia de compilación, no de funcionamiento completo ni de validación en el Xiaomi.

### Documento técnico nuevo

AUDITORIA-ARQUITECTURA-ONDARADIO.md registra inventario, hallazgos, arquitectura objetivo, plan sin compilación y criterios de calidad. Mantenerlo actualizado junto con este flujo.

### Siguiente orden de trabajo

1. Terminar auditoría línea por línea de web y Android.
2. Definir contratos/modelos de datos y diseño UX común.
3. Corregir filtros solo-musicales y exclusión religiosa en web y Android, con pruebas.
4. Modularizar gradualmente sin perder el motor de radio ni las funciones verificadas.
5. Diseñar y reconstruir la web/PWA desde cero mientras se organiza la app nativa.
6. Implementar y probar cada módulo sin compilar APK.
7. Auditoría final; solo entonces pedir autorización para compilar.

El detalle técnico y los hallazgos están en AUDITORIA-ARQUITECTURA-ONDARADIO.md.

## Continuidad — 18-12-2026: política de contenido aplicada en rama de auditoría

Se implementó una primera barrera de exclusión en la rama `work/ondaradio-audit-2026-12-18`:

- Nuevo `content-policy.js`, compartido por la web, con normalización de acentos y términos de exclusión religiosa y de programación hablada.
- Nuevo `tests/content-policy.test.js` con 13 casos de aceptación/rechazo.
- Nuevo `ContentPolicy.java` para Android; `Station.isMusic()` lo utiliza.
- Web: el filtro se aplica al catálogo normal, fuentes alternativas, filtros locales/favoritos y antes de iniciar reproducción.
- Android: el catálogo Radio Browser y fuentes alternativas pasan por `Station.isMusic()`; favoritos antiguos se vuelven a filtrar; MainActivity y PlaybackService bloquean la reproducción de estaciones que no pasan la política.

**Validación pendiente:** los casos de prueba están escritos, pero no se ejecutó una suite automatizada ni una compilación (prohibida por la instrucción vigente). La política solo puede detectar lo que los metadatos de la emisora describen; una emisora mal etiquetada requiere una capa posterior de clasificación/revisión. Por tanto, no afirmar todavía que ningún contenido religioso puede filtrarse jamás.


### Política de admisión estricta — actualización 18-12-2026

La primera versión del filtro solo rechazaba palabras de exclusión y podía aceptar una emisora sin género identificable. Se endureció la admisión: ahora exige al menos una etiqueta/palabra musical reconocida y rechaza términos religiosos o hablados. Se amplió el vocabulario con géneros musicales y términos religiosos adicionales; la lista queda centralizada por plataforma y debe mantenerse sincronizada. Se amplió el archivo de casos a 19 ejemplos, incluyendo emisoras sin clasificar, Gospel, Bhajan, música secular y programas hablados.

**Limitación:** la lista blanca reduce falsos positivos de contenido no musical, pero puede ocultar emisoras musicales con etiquetas raras o vacías. La clasificación semántica de señales mal etiquetadas sigue siendo un trabajo posterior. Los 19 casos están definidos, pero no se ha ejecutado Node/JUnit ni se ha compilado Android.


## Continuación de auditoría — 18-12-2026 (revisión de filtros y concurrencia)

### Cambios adicionales en la rama de auditoría

- Se endureció la política de contenido: ahora exige una etiqueta/palabra de género musical reconocida y rechaza términos religiosos y hablados. El filtro web vive en `content-policy.js`; el filtro Android en `ContentPolicy.java`.
- La lista blanca abarca géneros principales, décadas y estilos musicales. La lista de exclusión incluye términos religiosos en español e inglés, denominaciones, prácticas y formatos de programación religiosa.
- Se añadieron 19 casos al archivo `tests/content-policy.test.js`. Se ejecutó una comprobación local de la lógica JavaScript equivalente: **19/19 casos esperados**. El archivo de prueba del repositorio no se ejecutó como suite; la clase Java tampoco se compiló ni se probó. No hubo build Android ni APK.
- Se corrigió el fallback de URL: si Radio Browser devuelve `url_resolved` vacío pero `url` válido, Android y web conservan la emisora.
- Los catálogos alternativos ahora respetan, cuando los metadatos lo permiten, búsqueda y género; también respetan el país. Para laut.fm se exige que su campo de localización contenga el país elegido; si no puede comprobarse, se excluye. SomaFM solo se ofrece cuando el país seleccionado corresponde a EE. UU.
- Se detectó y corrigió una condición de carrera en Android: la resolución asíncrona de una emisora podía terminar después de que el usuario eligiera otra y aplicar la URL antigua a la emisora nueva. Se añadió comparación de identidad estable de estación antes de aplicar resultados, se protegieron también las variantes y la resolución PLS/M3U, y se eliminó un executor de un solo uso que quedaba sin cerrar.

### Limitaciones que permanecen

- Los filtros se basan en metadatos; no pueden detectar con certeza una emisora que miente o no informa su programación. Se necesita una futura capa de clasificación/revisión de señales dudosas.
- La lista blanca puede excluir emisoras musicales reales si usan etiquetas poco comunes o vacías. Ampliarla con fuentes verificadas, no con reglas improvisadas.
- El filtro debe mantenerse sincronizado entre JavaScript y Java. En una etapa posterior conviene definir un catálogo de términos común versionado y generar ambos recursos desde una sola fuente.
- Aún falta ejecutar la suite de pruebas web, añadir pruebas equivalentes Android y revisar los estados de reproducción en dispositivo.

### Estado de la instrucción de compilación

No se ejecutó Gradle, no se generó APK y no se publicó web. El workflow APK en esta rama permanece protegido con activación manual y confirmación explícita. Los builds históricos en `main` son anteriores a esta regla y no forman parte de esta continuación.


## Auditoría de reproducción Android — actualización 18-12-2026

Segunda pasada de PlaybackService y la ruta de reproducción desde MainActivity.

**Problema importante encontrado:** la actividad no enviaba tags ni homepage al servicio, aunque el servicio volvía a ejecutar la política Station.isMusic(). Las variantes también llegaban como URLs desnudas. Esto podía bloquear una estación ya admitida por el catálogo. Se corrigió la transferencia de metadatos.

**Concurrencia:** los reintentos de red podían usar currentStation cuando vencía el temporizador, incluso si el usuario había elegido otra emisora. El salto demorado a una variante tampoco comprobaba una selección nueva. Se añadió un contador de generación de reproducción; cada nueva selección invalida los callbacks antiguos. Los reintentos verifican generación, objeto de estación y URL; el salto verifica generación y estación actual.

**Variantes:** el servicio ahora rechaza variantes sin metadatos musicales, URL vacía o duplicadas. El contador de reintentos se restablece en estado READY incluso si la UI no está conectada.

**Estado de validación:** revisión estática del flujo y de las guardas. No se compiló ni se ejecutó en teléfono. No se ha confirmado que SomaFM ni otras emisoras reproduzcan todavía. Pendiente: clasificar errores HTTP (no repetir 403/404 innecesariamente), timeout de flujo congelado, audio focus, pérdida/recuperación de red, ciclo de vida y controles MediaSession.


### Conexión UI ↔ MediaSession — 18-12-2026

Hallazgo: MainActivity declaraba ServiceConnection pero nunca asignaba el objeto PlaybackService a su variable service. Los botones de pausa/reanudación y algunas notificaciones de estado dependían de esa variable, así que podían quedar inoperantes aunque los intents de inicio sí llegaran al servicio.

Cambio: conexión reemplazada por SessionToken + MediaController de Media3, creada en onStart y liberada en onStop. La interfaz usa el controlador como Player para consultar, pausar y reanudar; un Player.Listener refleja estado y errores. Se protege la conexión asíncrona frente a la destrucción o salida de la Activity. Se retiró el arranque foreground vacío de onCreate.

Pendiente: probar en el teléfono; confirmar pausa/reanudación, estado al volver a primer plano, notificación y controles externos. El título dinámico de canción en MediaSession/notificación no está implementado ni validado todavía. No se compiló ni se generó APK.


### Protección de título en vivo al cambiar de emisora — 18-12-2026

Se corrigió otra carrera: las respuestas tardías de ICY o del sondeo de canción podían pintar el título/caratula de una emisora anterior sobre la nueva. Cada respuesta conserva la estación que la originó y solo actualiza la interfaz si esa estación sigue siendo la activa. El hilo periódico deja de consultar al cambiar de estación.

Revisión estática solamente; falta validación real en el Xiaomi. No se compiló.

## Actualización de continuidad — 2026-12-18

### Recuperación HTTP de señales (cambio de código aún no validado en runtime)

Se corrigió la clasificación en `PlaybackService.onPlayerError()`: ahora se intenta extraer el código HTTP de `HttpDataSource.InvalidResponseCodeException`. Los rechazos permanentes (401/403/404/410/415/416/451) saltan de inmediato a otra variante; 408/425/429/5xx y fallos de red seleccionados mantienen reintentos limitados 2/4/8 s. Los errores no recuperables pasan a la siguiente variante. El cambio está en la rama `work/ondaradio-audit-2026-12-18`, commit `9298aa7`.

No se ha compilado ni probado en el dispositivo. No está confirmado que esto resuelva SomaFM: todavía hay que capturar el código HTTP real y revisar las playlists `.pls` oficiales, sus File entries y las variantes realmente entregadas a Media3.

### Siguiente auditoría

1. Revisar conexión/ciclo de vida de `MediaController` y estados de UI cuando la sesión aún no está conectada.
2. Revisar audio focus, interrupciones y recuperación al cambiar de red.
3. Diseñar detección de flujo congelado sin falsos positivos en emisoras silenciosas o ambientales.
4. Corregir sincronización de título de canción con `MediaSession` y notificación; ahora `notifySong()` actualiza variables internas pero no la metadata pública de la sesión.
5. Revisar cancelación/propiedad de hilos ICY, consulta de canciones y descarga de carátulas.

Regla vigente: no compilar, generar APK ni desplegar hasta que el alcance completo esté definido y el usuario autorice expresamente la fase final.

### Carrera de selección y calidad — cambio de código no validado

Se añadió `selectionGeneration` en `MainActivity.java` para invalidar resultados tardíos de GetRealLink, resolución `.pls/.m3u` y búsqueda automática de variantes cuando el usuario cambia de emisora o de calidad. La búsqueda antigua puede aportar variantes, pero no debe seleccionar otra calidad por encima de la elección manual. Pendiente prueba automatizada y validación real; no compilado.

### Metadatos de canción en notificación/pantalla bloqueada — pendiente

`PlaybackService.notifySong()` solo conserva el título en variables internas; no actualiza explícitamente la metadata del `Player`/`MediaSession`. Investigar el mecanismo compatible con Media3 1.4.1 para publicar metadatos ICY y metadatos externos sin reiniciar el stream. Verificar con `Player.Listener.onMetadata`/`onMediaMetadataChanged` y pruebas reales antes de marcarlo como resuelto.

### Audio Focus y reproducción en segundo plano — código configurado, pendiente de prueba

`PlaybackService` configura audio focus gestionado por ExoPlayer, pausa al desconectar auriculares (`setHandleAudioBecomingNoisy`) y `WAKE_MODE_LOCAL` para pantalla apagada. Aún no está validado en dispositivo: probar música en segundo plano, llamadas, notificaciones de otras apps, Bluetooth, desconexión de auriculares, bloqueo de pantalla y consumo de batería.

### Lector ICY: cancelación y protección contra metadatos antiguos

Se actualizó `IcyReader` para cerrar la conexión HTTP al cancelar, usar la URL original sin forzar HTTP→HTTPS y cubrir cancelaciones durante la apertura. `MainActivity` ahora invalida callbacks ICY antiguos con `icyGeneration` y comprueba URL exacta además de UUID antes de actualizar canción/género/calidad. Esto protege cambios rápidos de señal dentro de la misma emisora. Código guardado; falta validar en Android real y con servidores HTTP-only.

### Notificación / metadatos MediaSession — pendiente de arquitectura

`applySong()` solo actualiza UI; no llama a `PlaybackService.notifySong()`. `notifySong()` solo guarda variables internas y no actualiza la sesión. `startForegroundNotification()` genera una notificación manual fija, mientras `MediaSessionService` administra su propio sistema de notificaciones. Investigar `MediaNotification.Provider` de Media3 1.4.1 y consolidar notificación, metadatos ICY y polling externo en una sola arquitectura. No usar APIs inexistentes como `Player.setMediaMetadata`.


## Trabajo adicional en curso — 18-12-2026

### Correcciones estáticas guardadas en MainActivity

- Las búsquedas del catálogo tienen un token monotónico: una respuesta antigua no reemplaza resultados de filtros más recientes.
- El polling de canción se reinicia al cambiar calidad o al sustituir la URL provisional por la señal real.
- El polling se detiene cuando cambia la URL efectiva, aunque el UUID de la emisora siga siendo el mismo.
- Las respuestas de carátulas verifican generación, emisora y URL antes de actualizar la imagen.
- Las búsquedas de variantes comprueban la generación de selección; se conservan las variantes válidas al resolver otra URL de la misma emisora.
- El polling Icecast/SHOUTcast conserva HTTP/HTTPS original en lugar de forzar HTTPS.

Commits: a5e507f, 8053e66, 97708ec. Estado: guardado y releído desde GitHub; sin compilación ni prueba de dispositivo.

### Notificación/MediaSession

Fuente exacta consultada: Media3 1.4.1. La notificación por defecto usa los metadatos del Player y el ID 1001; la notificación manual actual de OndaRadio también usa 1001. notifySong() no publica los campos internos en Player.getMediaMetadata(). Pendiente diseñar una sola ruta de notificación y metadatos externos, sin reemplazar el MediaItem en reproducción. No modificar esta zona hasta tener diseño que preserve el stream.

### Próximos bloques, en orden

1. Completar ciclo de vida MediaController/servicio y notificación única.
2. Diagnóstico de SomaFM con códigos HTTP reales y parseo/validación de playlists oficiales .pls.
3. Red, audio focus, Bluetooth, pérdida y recuperación de conectividad; estrategia de stream congelado sin falsos positivos.
4. Pruebas automatizadas de política, parsing de playlists, selección concurrente y metadatos; preparar build de validación solo cuando se autorice.
5. Auditoría AutoEQ: fuentes, licencias, formatos, importación/exportación y perfiles de auriculares; no prometer miles de perfiles sin catálogo verificable.
6. Definir módulos Android y contratos compartidos con la web.
7. Reconstrucción de web/PWA; inventariar primero las funciones del monolito, después crear estructura modular y service worker.
8. Auditoría final de permisos, batería, seguridad, privacidad, accesibilidad y compatibilidad.

Regla permanente: no compilar, generar APK ni desplegar web sin autorización expresa.


## Corrección adicional de ruta SomaFM — 18-12-2026

Se corrigió el orden de inicio de metadatos: IcyReader y el polling de canción ahora esperan a que .pls/.m3u se resuelva a la señal directa. Si la playlist no se resuelve, no se lee como si fuera audio. Cuando Media3 cambia automáticamente a otra variante, la UI y los lectores se sincronizan con la URL efectiva del Player. En polling SomaFM, el sufijo de bitrate/formato se elimina para recuperar el ID de canal correcto (por ejemplo, u80s-128-mp3 → u80s).

Commits de esta tanda: 3e009b9, b62a217, 65b152c y 803983c. Guardado y releído desde GitHub; revisión estática únicamente. No compilar ni probar en el teléfono sin autorización de validación.

SomaFM publica oficialmente PLS/M3U permanentes y recomienda usarlos antes que los enlaces directos variables. Mantener la playlist oficial como señal principal; las URL ice* deben tratarse como alternativas y comprobarse por HTTP/Media3. La solución no se marca como confirmada hasta que el usuario pruebe Underground 80s en el Xiaomi.


## Notificación y metadatos de canción — implementación preliminar guardada

Se añadió un MediaNotification.Provider propio basado en la API de Media3 1.4.1. La notificación MediaStyle presenta título/subtítulo dinámicos, carátula, acción Play/Pause y el mismo ID 1001 del gestor de Media3. Se eliminó la notificación manual que competía con la del servicio. MainActivity transmite metadata externa mediante ACTION_UPDATE_METADATA; PlaybackService descarga carátula en segundo plano y actualiza la notificación sin reemplazar el MediaItem ni reiniciar la emisora. También se pasa el favicon de la emisora como imagen inicial y se protege la creación de NotificationChannel para API 26+.

Commits de implementación: 054c56e, 289d46a y 0a2ab5c. Estado: guardado/releído y contraste estático con las firmas del código fuente Media3 1.4.1; no compilado ni probado. Pendiente validar notificación y foreground service en Android 12, pantalla bloqueada, Play/Pause, cambios rápidos de canción y carátula, y metadatos externos en Bluetooth/Android Auto.


## Web/PWA: primera corrección antes de modularizar

En index.html se eliminó el constructor obsoleto de hosts SomaFM ice1. El monolito conserva las playlists oficiales de channels.json y no inventa servidores. Se añadió estado de URL de metadatos resuelta/pending, se evita consultar playlists como streams, se normaliza el ID SomaFM y se reinician ICY/polling al cambiar calidad o resolver playlists. Se evita apuntar ICY a una URL alternativa cuando la reproducción ya sigue una señal directa distinta.

Commits: 122ede8, 4f779c3, b78567c. Revisión estática únicamente; no se probó en Chrome ni se desplegó. La reconstrucción modular y el Service Worker siguen pendientes conforme a ARQUITECTURA-WEB-PWA-ONDARADIO.md.

La MediaSession también recibe un SessionActivity PendingIntent explícito a MainActivity para que tocar el contenido de la notificación abra la aplicación. Guardado; falta comprobarlo en Android 12.


## Continuación integral — 18-12-2026

### Cambios de código añadidos a la rama

- EQ Android: corregido el evento inicial del Spinner que podía sobrescribir los ajustes personalizados al abrir la pantalla. La vista inicia en Personalizado. Commit `e4ebc7f`.
- Carátulas Android: las descargas asíncronas verifican la generación de carátula y la estación/URL activa; se cierra la conexión HTTP y se decodifica a menor resolución. Commit `45a7729`.
- Web/PWA: primera versión de Service Worker con shell versionado, navegación network-first y caché limitada a recursos estáticos del mismo origen. Se excluyen streams, audio y API JSON. Registro HTTPS en index.html. Commits `c7f3451` y `7ed4a98`.

### Pendientes que siguen bloqueando el cierre

1. Android: auditar el ciclo de vida del servicio, conexiones MediaController, cancelación de hilos, cambios de red, Bluetooth, llamadas, audio focus y reproducción prolongada.
2. SomaFM: confirmar Underground 80s en dispositivo y registrar el HTTP real, playlist PLS resuelta y variante final; los enlaces probados por el usuario en AIMP/Chrome no equivalen a prueba en OndaRadio.
3. MediaSession: confirmar metadata pública del Player para Bluetooth/Android Auto, notificación, carátula, acciones y apertura de Activity.
4. EQ: verificar el efecto audible de DynamicsProcessing y su audioSessionId; después diseñar/implementar DSP paramétrico biquad para perfiles OPRA/AutoEq con licencias y atribución.
5. Funciones Poweramp/RadioDroid: favoritos/historial sólidos, ajustes, backup/restore, sleep timer, grabación y exportación de listas; separar funciones disponibles de las que no son posibles por navegador/servidor.
6. Android: completar UI/arquitectura modular, permisos, batería, memoria, accesibilidad y compatibilidad.
7. Web: migrar gradualmente el monolito a módulos ES, contratos compartidos, pruebas de resolver/variantes/metadatos/persistencia y luego validar Service Worker.
8. Auditoría de seguridad y calidad, pruebas automatizadas, build debug, instalación en Xiaomi Mi 10T Pro, pruebas de audio y rendimiento, build final y entrega del artefacto.

### Validación

Los commits anteriores se guardaron en la rama y se revisaron estáticamente. No se ejecutó compilación ni suite automatizada; no se ha probado el Xiaomi, Chrome/PWA, audio, MediaSession ni las emisoras tras estos cambios. No se ha desplegado. La autorización del usuario es comenzar la compilación cuando termine todo el alcance; no equivale a declarar terminado el desarrollo ni a compilar ahora.


## Correcciones de resolución de señales y metadata — 18-12-2026

- Se corrigió un fallo de seguridad del flujo de playlists: si PLS/M3U no descarga, está vacío o contiene otra playlist que no se resuelve, se informa el error y no se manda la URL de playlist a ExoPlayer. El lector HTTP desconecta la conexión al terminar. Commits `bd60589`, `715f037`.
- Los manifiestos HLS `.m3u8` se mantienen como HLS; no se aplanan a segmentos en el resolvedor Android. Commit `445a438`.
- La web también conserva `.m3u8` y rechaza PLS/M3U fallidos sin enviarlos a la etiqueta de audio. Commit `a5acc24`.
- MediaSession: el servicio actualiza metadata pública del MediaItem actual mediante `replaceMediaItem` con misma URL y metadatos actualizados, sin volver a cargar deliberadamente el stream. Commit `bc10fcd`. La API de Media3 indica que un reemplazo compatible solo de metadata puede continuar sin interrupción; debe probarse en teléfono.
- Validación de todos los cambios: lectura estática y contraste de firmas API. No build, no tests, no reproducción en el Xiaomi ni prueba web.

### Recuperación de red Android

Se añadió recuperación cuando vuelve la red predeterminada: si el usuario mantenía la reproducción solicitada y ExoPlayer quedó en error, el servicio reinicia la primera variante. Las reproducciones pausadas manualmente no se reactivan. Se registra y libera el callback según el ciclo de vida del servicio. Commits `2e6fe28`, `13bb1cf`. Pendiente prueba en Android 12 con Wi-Fi, datos móviles y pérdida/restauración de red.

### Historial Android

Se implementó un historial local de 50 emisoras recientes, deduplicado por UUID/URL, con botón en Explorar, pantalla de recientes, reproducción directa al tocar y acción para borrar. Commits `e85e7db`, `c8838f4`, `9687f69`. Pendiente validación en dispositivo.


### DSP paramétrico y OPRA

Se añadió un motor biquad PCM conectado a Media3 DefaultAudioSink, con filtros peak/shelf/pass/band-pass/band-stop y pendientes LP/HP de 6–36 dB/oct. Se creó pantalla de edición hasta 16 bandas, preamp y navegador OPRA con descarga manual/caché local, búsqueda por fabricante/modelo, autor y atribución. El modo gráfico y paramétrico se excluyen. Se añadieron tests JUnit para bypass, pico, preamp y low-pass. Commits `fe9ff9c`, `f93670d`, `2cdee08`, `5f9898a`, `b4d985a`, `69c209c`, `5771761`, `1531b52`.

Pendiente: ejecutar Gradle/tests, verificar espejo HTTPS y parseo de base actual, probar perfiles reales y filtros, medir CPU/latencia/clipping, confirmar sonido real en altavoz/auriculares/Bluetooth. El DSP solo procesa PCM, no passthrough/offload. No está terminado hasta validar en dispositivo.

### Temporizador de sueño Android

Añadido temporizador de 15 a 120 minutos, desactivación, deadline persistido y pausa de ExoPlayer al vencer. La UI muestra el tiempo. No hay fade-out ni garantía de alarma independiente si el proceso muere; debe probarse en Android 12. Commits `c74a2fe`, `1eef47d`, `7d2f229`.

### Canciones guardadas Android

El botón de corazón ahora guarda/quita canciones detectadas, hasta 200, con artista/título y emisora. Se añadió biblioteca con borrar individual/todo y volver a la emisora en directo; no se presenta como descarga o reproducción de archivos. Commits `0e32cf2`, `aca736d`, `958468a`, `44bff87`, `28072c7`, `665fbac`. Pendiente validar.

### Ajustes Android

Se añadió acceso a Ajustes de reproducción y control para elegir automáticamente la mejor calidad; se guarda la preferencia y se conserva la selección manual. Commit `2c5d6a5`. Pendiente probar en teléfono.

### Web: extracción de parser y tests

Se extrajo PLS/M3U a `playlist-resolver.js`, cargado por index.html. El módulo ordena PLS, conserva títulos PLS/EXTINF, resuelve rutas relativas y rechaza entradas malformadas; HLS .m3u8 queda separado. Se añadió package.json y cuatro tests Node. Prueba local del parser: 4/4 aprobados. Commits `4fbd6b6`, `efb9643`, `6f58082`, `e8de6d5`. Falta ejecutar npm test completo y Chrome.

### Web HLS metadata

Se corrigió el estado pendiente de metadata: `.m3u8` ya no se marca como playlist PLS/M3U y no bloquea el inicio del lector/polling. HLS sigue intacto para el motor. Commits `660899c`, `74f2b1a`. Pendiente prueba de HLS real en Chrome.

### CI web

GitHub Actions `OndaRadio web tests` pasó (`success`, run 8, commit `9793806a`) ejecutando `npm test` en Node 22. Es validación JS, no build Android ni test de reproducción.

- OPRA downloader: el espejo HTTPS es la fuente primaria; si no responde, usa GitHub raw solo como respaldo excepcional. Antes de reemplazar caché valida que la primera línea sea un registro JSONL con `type` y `data`; el cambio de archivo conserva la base anterior si falla la sustitución. Commit `465be8b1`, `a2814e68`. La URL HTTPS debe confirmarse en dispositivo.

### Watchdog de buffering Android

Añadido watchdog de 30 s con hasta dos recuperaciones por variante o URL y detención/aviso si no vuelve el audio. Se cancela al volver a READY/IDLE. Commit `380ddbd`. Pendiente probar HLS, redes lentas y pantalla apagada para ajustar timeout.

- Recuperación manual: si una señal queda en error o el watchdog la detiene (Player IDLE/ENDED), el botón Play vuelve a enviar la emisora completa en vez de llamar `play()` sobre una sesión detenida. Commit `89ee516`. Pendiente prueba en teléfono.

- Notificaciones Android 13+: se declaró POST_NOTIFICATIONS y MainActivity solicita permiso al abrirse; si se deniega, informa que los controles de radio pueden no aparecer en la bandeja. En Android 12 no solicita permiso. Commits `0dcd9ff`, `87da97f`. Pendiente probar permisos concedidos/denegados en API 33+.

- Android ContentPolicy: añadí pruebas JUnit para admisión por géneros musicales, rechazo por metadatos religiosos aunque también indiquen música, exclusión de noticias/deportes/talk/podcast, normalización de acentos y límites de palabras. Archivo `ContentPolicyTest.java`. Pendiente ejecutar con Gradle cuando comience la compilación.

- Android RadioBrowserRepository: parser PLS/M3U endurecido. Ordena `FileN`, admite URLs relativas M3U, ignora comentarios/EXTINF, rechaza espacios y esquemas distintos de HTTP(S), y `absolutize` ya no devuelve entradas inválidas como si fueran URLs. Se hicieron package-private dos helpers y se añadieron tres tests JUnit. Commits `ab0e3156`, `49f04162`. Pendiente ejecutar Gradle.

- Hallazgo crítico PLS Android: `getTextFromStream()` concatenaba todas las líneas sin separadores, por lo que `File1=...`, `File2=...` podían quedar unidos y el parser no detectar entradas. Ahora conserva `\n` entre líneas antes del parseo. Commit `8b715ce1`. Pendiente probar con playlists reales SomaFM y otras fuentes.

- EQ paramétrico visual: se añadió `EqCurveView`, con eje logarítmico 20 Hz–20 kHz, escala aproximada −24 a +12 dB, curva total, marcadores de bandas y actualización al editar tipo/frecuencia/ganancia/Q/pendiente/preamp o activar el modo. El modelo de respuesta precalcula coeficientes para no reconstruir filtros en cada frame. Commits `71e033db`, `a280b3e9`, `94ae7d2c`, `b1017786`, `a6fbdb74`. Pendiente validar visualmente y medir rendimiento.

- Service Worker: se incrementó caché shell a `v2` y se añadieron `content-policy.js` y `playlist-resolver.js` al precache. Esto evita que clientes PWA mantengan el parser antiguo tras una actualización y permite cargar los módulos en la primera visita offline después de instalar el shell. Commit `c3b6aa79`. Pendiente probar instalación/actualización/offline en Chrome Android.

- CI web más reciente: run 69 (`OndaRadio web tests`) terminó `success` en commit `23caff66`; el workflow ahora también ejecuta `node --check` para `content-policy.js`, `playlist-resolver.js` y `sw.js` antes de `node --test`. No incluye Gradle ni APK.

- SomaFM: la página oficial de Underground 80s publica como enlaces permanentes `https://somafm.com/u80s.pls` y `https://somafm.com/m3u/u80s.m3u`; recomienda PLS/M3U y advierte que los servidores directos pueden cambiar. Por eso el reproductor conserva la playlist como fuente primaria y no fija hosts `iceN` en el código. Referencia: https://somafm.com/u80s/directstreamlinks.html y https://somafm.com/listen/sonoscustom.html. Pendiente validar reproducción real tras el arreglo de saltos de línea.

## Primera compilación Android completada

- Workflow `Build OndaRadio APK`, run 16, commit `de679e1c`: `:app:testDebugUnitTest` y `:app:assembleDebug` terminaron correctamente; `Upload APK` también terminó correctamente.
- Artifact: `OndaRadio-debug-apk` (ID `17255218497`), ZIP de 6,148,384 bytes; contiene `app-debug.apk` de 6,485,589 bytes. SHA-256 del APK: `0d76640ad13f7fed210a8f637ade49055ed3f5dacab6f043671b105e0b41fe4e`.
- CI web run 82 en el mismo commit también terminó `success`.
- Esto confirma compilación y tests unitarios en GitHub Actions, no funcionamiento en un teléfono. Pendiente instalar en Xiaomi Mi 10T Pro y validar reproducción, SomaFM, notificación, pantalla apagada, Bluetooth/llamadas, temporizador y EQ con audio real.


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



## Continuidad Android — 2026-12-18 (siguiente bloque de auditoría)

Rama: `work/ondaradio-audit-2026-12-18`.

Cambios realizados sin compilar ni generar APK:

- `MainActivity`: el sondeo HTTP de canciones ahora usa una generación independiente. Al cambiar emisora, variante o lector, se invalida la respuesta de la consulta anterior incluso si el usuario vuelve a seleccionar la misma URL. Se valida la generación después de cada petición de red y justo antes de actualizar la interfaz.
- Nuevo `MetadataRequestGuard` con pruebas unitarias para generación obsoleta, emisora distinta, URL/variante distinta y URL vacía.
- `IcyReader`: el timeout de lectura pasa a infinito para no abandonar metadatos cuando el flujo tiene silencios superiores a 15 segundos. La conexión activa sigue siendo desconectable desde `stop()` al cambiar de emisora o destruir la actividad.
- No se ha ejecutado Gradle, JUnit ni build Android; los tests están añadidos, no ejecutados. La compilación continúa bloqueada hasta la autorización final.

Siguientes tareas Android:
1. Revisar la interacción real MediaSession/MediaController y notificación en Android 12/13+.
2. Auditar los cambios de variante, buffering y recuperación de red para evitar reinicios de emisoras nuevas por callbacks viejos.
3. Validar la cadena de audio EQ gráfico/paramétrico, persistencia y exclusión mutua.
4. Completar pruebas unitarias de playlist, política musical y DSP; después revisar grabación y permisos.
5. Preparar matriz de pruebas en Xiaomi Mi 10T Pro sin afirmar validación física hasta instalar y probar la APK autorizada.

- Revisión adicional del flujo final `.github/workflows/build-apk.yml`: se eliminó `android-actions/setup-android@v3`, que contradice el diagnóstico histórico de fallo de esa acción. Ahora usa el SDK preinstalado del runner, configura `ANDROID_HOME/ANDROID_SDK_ROOT` y solo instala componentes faltantes si encuentra `sdkmanager`. El workflow sigue siendo manual y exige `final_approval=true`; no se ha ejecutado.
- Los campos `current` y `metadataPollGeneration` son ahora `volatile` para que el hilo de sondeo vea los cambios de selección hechos en el hilo principal.


## Continuidad Android — autorización de compilación y ciclo de vida de metadatos (18-12-2026)

### Política actualizada
El usuario autorizó expresamente compilar durante el desarrollo, sin esperar al cierre de todo el alcance, respetando los límites de GitHub Actions. Esta autorización sustituye las instrucciones anteriores de no compilar hasta el hito final. La ejecución debe seguir siendo manual, con aprobación explícita, y no implica permiso automático para fusionar o publicar.

### Auditoría del ciclo de vida (rama work/ondaradio-audit-2026-12-18, commit a081cf08a6db135f113ab1a3d11b743c10dbb84f)
- Confirmado en el código: PlaybackService posee ExoPlayer, MediaSession, metadata del MediaItem, carátula de notificación y descarga de artwork.
- Confirmado en el código: MainActivity inicia IcyReader y el hilo song-poll. En onDestroy() llama stopIcy() y stopSongPoll().
- Riesgo de diseño: si Android destruye MainActivity mientras PlaybackService sigue reproduciendo, se cancelan los lectores de metadata. El servicio puede seguir con audio, pero ya no recibir títulos ICY ni polling.
- El servicio ya tiene notifySong(), updateMediaMetadata() y updateNotificationArtwork(); por tanto, es el destino natural para centralizar los lectores.
- La migración debe cubrir ICY y polling, no solo ICY. Debe usar la URL real de reproducción (incluidas variantes después de failover), un token de generación, cierre de conexiones al cambiar estación y un solo lector por flujo.
- MainActivity debe convertirse en consumidora de metadata del MediaController, sin iniciar conexiones duplicadas ni ser dueña de hilos que afectan a la reproducción en segundo plano.
- No se ha modificado todavía el motor de audio ni migrado los lectores. Se evita un cambio parcial que deje duplicados o callbacks referenciando una Activity destruida.

### Siguiente bloque de implementación
1. Diseñar un componente de metadata independiente del ciclo de vida de Activity, ejecutado y poseído por PlaybackService.
2. Migrar ICY con validación de generación y URL activa; notificar canción y datos de flujo al servicio.
3. Migrar polling API/status al mismo propietario, preservando SomaFM, Radio Paradise, laut.fm, Icecast y SHOUTcast.
4. Publicar metadata/carátulas desde MediaSession y reconstruir la interfaz al reconectar MediaController.
5. Añadir pruebas de generación, cambio rápido de emisora, failover y destrucción/recreación de Activity.
6. Ejecutar build y JUnit en GitHub Actions cuando el cambio sea coherente; luego probar en el Xiaomi.

### Validación real
La aplicación Android fue reportada por el usuario como funcionando bien hasta el momento, sin los fallos de reproducción observados en la web. Es una observación favorable del usuario, no una certificación de todos los casos ni de estos cambios de auditoría. No atribuir al dispositivo pruebas que no se hayan realizado.


## Android — metadata ICY centralizada en el servicio (18-12-2026)

- `PlaybackService` ahora posee el `IcyReader` de la URL efectiva; lo detiene al cambiar estación/variante y al destruirse el servicio. Los callbacks se validan por generación, identidad de estación y URL.
- `MainActivity` ya no crea lectores ICY. Recibe el título desde `MediaController.onMediaMetadataChanged`, evitando duplicar conexiones y manteniendo ICY independiente del ciclo de vida de la pantalla.
- Commits: `816ff4f`, `a051b51`, `88cf4b8`.
- El polling HTTP API/status continúa en `MainActivity` y sigue pendiente de migración. No se ha compilado, ejecutado JUnit ni probado en el Xiaomi tras estos cambios.
- Siguiente: extraer el polling a un monitor sin referencias a Activity, validar failover/cambio rápido/cancelación y después compilar en GitHub Actions.


## Android — sondeo HTTP de metadatos trasladado al servicio (18-12-2026)

- Añadida `StationMetadataPoller.java`: mantiene compatibilidad con API de SomaFM, Radio Paradise y laut.fm, además de `status-json.xsl` de Icecast y `currentsong?sid=1` de SHOUTcast.
- `PlaybackService` inicia/detiene el sondeo al cambiar emisora o URL efectiva, junto al lector ICY. Las respuestas se validan con generación, instancia de Station y URL.
- `MainActivity` deja de crear el hilo de sondeo; refleja metadata publicada por MediaSession.
- HTTP es fallback: si llegó metadata ICY en los últimos 45 segundos, se descarta el resultado HTTP. La regla está aislada en `MetadataRequestGuard.shouldAcceptHttpFallback` y tiene pruebas JUnit.
- Commits de este bloque: `fba5ccd` (poller), `4a91c68` (integración servicio), `d6cb43f` (Activity), `3836c97`/`b09c57a` (guard), `2753ec1` (tests).
- **Estado:** cambios de código realizados; compilación, JUnit, APK e instalación/prueba física aún no ejecutadas. No se afirma que compile hasta comprobarlo.


### Ajustes finales del bloque de metadatos

- Se eliminó el código HTTP de sondeo que había quedado sin uso en `MainActivity`; la Activity ya no contiene el bucle de consulta ni sus parsers.
- La fuente del título se conserva en `MediaMetadata.extras` y la UI diferencia ICY/API/status.
- Al saltar a otra variante se reinicia la ventana de frescura ICY, para que un título de la señal anterior no bloquee el respaldo HTTP de la nueva.
- Confirmación de API: Media3 expone `MediaMetadata.Builder.setExtras(Bundle)` y `MediaMetadata.extras`; documentación oficial consultada. Aún falta compilar contra la dependencia fijada 1.4.1 y ejecutar JUnit.


### Correcciones y ajuste de CI — 19-12-2026

- La primera compilación reveló una referencia obsoleta a `metadataPollGeneration` en `MainActivity.applySong`; eliminada junto con los overloads exclusivos del sondeo antiguo.
- Se revisó el código original previo a la migración para conservar el comportamiento de consulta de SomaFM, Radio Paradise, laut.fm, Icecast y SHOUTcast.
- Se detectó que `IcyReader` invocaba `notifySong` desde su hilo de red. Los callbacks ICY y de bitrate se trasladaron al looper del servicio y se revalidan al ejecutarse.
- Al cambiar de variante se restablece la fuente de metadata a ICY antes de empezar el siguiente flujo.
- Una compilación posterior alcanzó la fase de resolución de dependencias, pero Maven Central respondió HTTP 429. Se añadió el espejo GCS de Maven Central delante de `mavenCentral()` en plugin y dependency repositories, manteniendo Google Maven y Maven Central.
- Se agregó concurrencia de CI para mantener una única compilación APK activa y se retiró el push de la rama Android del workflow web, separando ambas comprobaciones.
- Commits recientes: `305736b` (referencia obsoleta), `3ca5191` (callbacks ICY en hilo correcto), `ccdbaa3` (mirror Maven), `5b7d732` (serialización de build), `133a9be` (separación web/Android).
- **Pendiente:** resultado verde de JUnit + APK en el HEAD actual `133a9be`, artefacto verificable e instalación/prueba física en Xiaomi.

---

## Continuación de auditoría Android y diagnóstico persistente (18-12-2026)

Rama de trabajo: `work/ondaradio-audit-2026-12-18`

### Diagnóstico persistente incorporado

Archivos:
- `CrashDiagnostics.java`
- `OndaRadioApplication.java`

La aplicación registra inicio del proceso, ciclo de vida de Activity y Service, estado de ExoPlayer, cambios de emisora, errores, decisiones y demoras de reintento, cambios de red, fuente de metadatos, generaciones, heartbeat del servicio y presión de memoria.

También consulta `ApplicationExitInfo` en Android 11 o superior para recuperar el motivo registrado por el sistema de la terminación anterior. Los registros rotan en tres archivos acotados, incluyen memoria Java/nativa y protegen URLs y credenciales. El reproductor incorpora el botón **Compartir diagnóstico**.

### Protección de memoria de carátulas

En `MainActivity.java`:
- `artCache` cambió de un `HashMap` sin límite a `LruCache` de 16 MB.
- Las imágenes se limitan a 4 MB descargados y aproximadamente 512 px por lado.
- La caché se vacía ante avisos de presión de memoria.
- Las conexiones HTTP de imágenes se desconectan en `finally`.

### Estado de pruebas

La implementación inicial del diagnóstico pasó la compilación y las pruebas unitarias en el run `50429049392` (commit `f253e077`). Ese run precede a la protección final de memoria de carátulas.

La compilación correspondiente al estado posterior de auditoría está pendiente en GitHub Actions. No hay todavía confirmación de instalación ni de prueba física en el Xiaomi Mi 10T Pro.

### Causa del cierre inesperado

**Sigue sin estar determinada.** El registro nuevo debe instalarse y probarse reproduciendo música en primer plano durante al menos 10 minutos. Si se produce otro cierre, abrir OndaRadio y compartir el diagnóstico antes de limpiar datos o desinstalar la aplicación.

Pendiente adicional: `StationMetadataPoller.stop()` interrumpe el hilo, pero todavía no desconecta directamente una conexión HTTP activa; sus timeouts actuales limitan la espera. Revisar la cancelación explícita en una corrección separada.

No se ha cambiado el motor ExoPlayer ni se ha fusionado o publicado esta rama.

