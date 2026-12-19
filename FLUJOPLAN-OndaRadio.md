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


---

## 7. Auditoría y recuperación Android — 2026-12-18 (rama de trabajo)

Rama: `fix/android-diagnostics-settings-20261218`. Esta implementación está aislada de `main`; todavía no está fusionada ni confirmada físicamente.

### Diagnóstico persistente

- Recuperada la implementación histórica de `CrashDiagnostics` desde el diff del commit `ca4aa637b3779fc31f5b87d462a9670ac2c87d95`, que eliminó el sistema.
- Restauradas clases `CrashDiagnostics.java` y `OndaRadioApplication.java`.
- Inicialización temprana del registro desde `Application` y captura de excepciones no controladas, preservando el handler anterior de Android.
- Log privado persistente en `filesDir/diagnostics`, rotación acotada a tres archivos de 256 KiB, sincronización del archivo y lectura de los últimos registros.
- Registro de hora, hilo, heap Java, heap nativo, memoria libre del sistema, estado de poca memoria, modelo y versión Android.
- En Android 11+ consulta del historial de salidas de proceso (`ApplicationExitInfo`) para recuperar cierres previos cuando el sistema lo permita.
- Filtrado de URLs completas y patrones habituales de credenciales/tokens antes de escribir el registro.
- Exportación del log mediante `FileProvider`, URI temporal de lectura y selector nativo de compartir.
- Nueva pantalla `Diagnóstico y registros` accesible desde el botón `Ajustes` en la pantalla principal. La implementación está en el código común de la app y no usa exclusiones Debug/Release.
- Pruebas unitarias JUnit para filtrado de URL, credenciales y valores nulos.

### Instrumentación añadida

- Ciclo de vida de Activity, Application y PlaybackService.
- Estado del reproductor, errores y excepciones, selección de emisora, intentos de flujo, fallback de variantes y metadatos aceptados.
- Inicio, respuesta, detención y error del lector ICY.
- Cambios de memoria y expulsión de caché de carátulas.

### Memoria y cancelación

- Caché de carátulas reemplazada por `LruCache` de 16 MiB, vaciado ante presión de memoria.
- Descargas de carátulas limitadas a 4 MiB, decodificación reducida a un máximo de 512 px y desconexión HTTP en `finally`.
- El código actual no contiene una clase `StationMetadataPoller`; el polling real está en `MainActivity.songPollThread`. Se añadió un overload cancelable a `RadioBrowserRepository.getText` y la detención de la tarea invalida/interrumpe el hilo y cancela la llamada OkHttp activa.

### CI

- Workflow Android actualizado para ejecutar `:app:testDebugUnitTest`, compilar Debug y Release y subir artefactos separados.
- La compilación y los tests de esta rama todavía deben ejecutarse y revisarse. Hasta obtener el resultado de Actions no se considera compilado ni probado.

### Pendiente de validación

1. Confirmar que Actions compila y ejecuta los tests sin errores.
2. Verificar que la APK Release contiene la pantalla y el proveedor FileProvider.
3. Instalar en Xiaomi Mi 10T Pro y abrir Ajustes → Diagnóstico y registros.
4. Compartir un archivo real y comprobar recepción/lectura desde otra aplicación.
5. Reproducir al menos 15 minutos, cambiar de emisora y comprobar que se cancelan las llamadas anteriores.
6. Si vuelve a cerrarse, compartir el log y correlacionar el evento con `ApplicationExitInfo`.
7. No fusionar ni publicar Release sin autorización expresa del usuario.

### Servicios externos no recuperados

No se ha identificado una cuenta oficial verificable de YouTube ni el nombre/usuario/servidor/código del bot de Telegram. No inventar esos datos; quedan como información necesaria del usuario para integrar esos servicios de forma real.
