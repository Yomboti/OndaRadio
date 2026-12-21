# OndaRadio — Flujo de trabajo y plan actualizado para otra IA

> Documento de traspaso vigente. Proyecto: **OndaRadio** (radio solo-música).
> Usuario: Yosbanis Baños Carrion (Cuba, America/Havana). Lenguaje: español, informal.
> Repo: https://github.com/Yomboti/OndaRadio
> Web pública: https://yomboti.github.io/OndaRadio/
> Actualizado: **2026-12-20** (HEAD `1c7c4e5`). Reemplaza la versión del 2026-12-18.

## 1. Qué es y qué se quiere

App de radio **solo de música**, organizada/filtrable por **país, género/tipo de
música y calidad de señal** (combinando parámetros). Debe:
- Extraer/copiar los enlaces de las emisoras (señal, web, logo).
- Mostrar la **canción en vivo** que suena + su carátula (sin inventarla si la
  emisora no publica título: buscador manual 🔍).
- Permitir descargar/buscar la canción actual. Hoy: Telegram configurable,
  YouTube/YT Music/SoundCloud/Deezer, preview iTunes. **Bot funcional completo
  (servidor que devuelva el audio) SIGUE PENDIENTE**: no se ha identificado
  cuenta/bot oficial verificable; no inventar usuario ni servidor.
- Reproductor tipo Poweramp: pantalla completa, EQ 10 bandas, visualización,
  pantalla bloqueada, gustos/favoritos.
- **Orden acordado: web primero (hecha), APK después (en curso avanzado).**
  La APK reutiliza la interfaz probada en web pero NO el motor web: en Android
  va ExoPlayer + lector ICY nativo (sin CORS, sin pestañas).

## 2. Estado verificado hoy (2026-12-20, HEAD `1c7c4e5`)

### 2.1 Web (GitHub Pages)
- Motor clon fiel de la web de Radio Browser (Pasos 46–47): directo
  `[CORS, sin CORS]` con `new Audio()` por intento y crossOrigin antes de src
  solo en modo CORS; HLS a `<video>` dedicado (loadSource en MEDIA_ATTACHED,
  `muted=false`); timeout 15 s; reintentos de red 2s/4s/8s; **sin paso
  `external` automático** (secuestraba la pestaña: ice4.somafm.com 403) — al
  agotar modos salta a la siguiente variante. Resolvedor de fondo no reinicia
  si ya suena. Último estado documentado en guía: Paso 47, `?v=62`, commit bd06348.
- Cascada solo-música por cantidad: Radio Browser (69.456) → laut.fm (17.162)
  → SomaFM (51). Espejos dinámicos con caché (`or_mpd36`).
- Fila de calidades: **solo números** bajo el volumen (nunca `?`; sin bitrate
  muestra formato; bitrate deducido de la URL real). Arranque preferido 128;
  `⭐ Siempre la mejor calidad` manda si está activa.
- Carátulas iTunes primero, Deezer respaldo. Gustos: corazón canción en la
  carátula + corazón emisora en `or_mylikes`.
- EQ web **desactivado** (Paso 38, `ensureCtx()` no-op): la curva se guarda;
  el EQ procesado solo suena en la APK. No volver a crear AudioContext en web.
- Hay además pipeline web aislado en rama `web-release`
  (`.github/workflows/publish-web.yml`: Node 22 + Playwright, `npm test`,
  `build:web` → `dist/`, smoke tests, deploy a Pages). Runs recientes en verde
  (p. ej. 50633082853, 2026-12-20). No confundir con el `index.html` clásico
  de la raíz/rama main.
- **Pendiente histórico: confirmación del usuario en teléfono sobre ?v=62.**
  La prioridad actual del usuario es la APK.

### 2.2 Android (`onda-radio-android/`, rama main)
- Java + Media3/ExoPlayer 1.4.1, compileSdk/targetSdk 35, minSdk 23,
  namespace/appId `com.ondaradio.app`, Java 17.
- Archivos (11): `MainActivity` (lista + player pantalla completa, controles
  Canvas `RoundControlView`, volumen `VolumeSliderView`), `PlaybackService`
  (MediaSession + ExoPlayer, reintentos 2/4/8s, salto de variante),
  `RadioBrowserRepository` (espejos MPDServersRepository, cascada
  RB→laut.fm→SomaFM, resolvedor .pls/.m3u, getText cancelable),
  `IcyReader` (ICY continuo sin CORS), `Station` (modelo + GetRealLink),
  `EqualizerActivity` (EQ táctil 10 bandas — ya implementado),
  `CrashDiagnostics` + `OndaRadioApplication` + `SettingsActivity`
  (log persistente acotado con filtrado de URLs/secretos, FileProvider,
  pantalla «Diagnóstico y registros», botón Ajustes en pantalla principal),
  tests JUnit (`CrashDiagnosticsTest`).
- Tarea Gradle obligatoria `verifyDiagnosticsIntegration` en `preBuild`:
  si falta cualquier pieza de diagnóstico, el build falla a propósito.
- Firma release: `signingConfigs.release` lee `KEYSTORE_FILE`/
  `KEYSTORE_PASSWORD`/`KEY_ALIAS`/`KEY_PASSWORD` del entorno CI (Paso 59:
  clave estable para actualizar sin desinstalar). Sin secretos en el repo.
- **CI `.github/workflows/build-apk.yml` (versión en main):** setup-java 17 →
  sdkmanager 35 → **`:app:testDebugUnitTest`** → **`:app:assembleRelease`**
  (firma con secrets `ANDROID_KEYSTORE_*`) → artifact `OndaRadio-release-apk`.
  (La versión vieja solo-debug quedó atrás; no volver a ella.)
- Evidencia: run **50632217818 SUCCESS** (2026-12-20) con artefactos
  `OndaRadio-debug-apk` (6.192.651 B) y `OndaRadio-release-apk` (4.957.899 B).
  Después: 50633082946 falló en *Build release* (tests en verde) y el run
  **50633475437 quedó en curso** sobre HEAD `1c7c4e5` — verificar su cierre
  antes de dar por bueno el último binario.

### 2.3 Errores ya corregidos (no repetir)
1. `setup-android@v3` → “Failed to find package 'tools'”. No usar esa acción.
2. `sdkmanager: command not found`: SDK fuera del PATH. Exportar
   `ANDROID_HOME=/usr/local/lib/android/sdk` y añadir cmdline-tools a PATH.
3. `gradle.properties` con límites de laboratorio local (`-Xmx256m`/SerialGC/
   workers=1) → build colgado ~30 min. Limpiar a `-Xmx2048m`.
4. Java: `(asyncBackground(...));` = “not a statement” → ejecutar el hilo.
5. `static String bitrateFromUrl(...)` devolviendo int → `static int`.
6. Media3 1.4.1 **no** tiene `ERROR_CODE_IO_TIMEOUT` ni
   `ERROR_CODE_IO_FAILED_HTTP_DATA_SOURCE_OPEN` ni `Player.setMediaMetadata`.
   Usar códigos reales de 1.4.1 y verificar API contra el AAR, no de memoria.
7. Build release puede fallar por secretos/firma aunque pasen los tests:
   distinguir fallo de compilación de fallo de firma en el log.

## 3. Reglas duras / lecciones (no romper)

- **Nunca inventar señales SomaFM** (`ice1...-128-mp3` = 404). Reales:
  `https://api.somafm.com/<canal><calidad>.pls` (File1..N = ice2/4/5/6).
  Una `.pls/.m3u` **nunca** entra al reproductor: se resuelve primero.
- **Nunca abrir un flujo automáticamente** (top-level a ice* = 403 y secuestra
  la pestaña). Solo por toque manual del usuario (botón Enlaces).
- `baseName()`: borrar bitrates PEGADOS (`128k`) conservando números de canal
  (Groove Salad 2 ≠ Groove Salad; Underground 80s entero).
- `streamKey`: conservar bitrate+formato (`128aac ≠ 128mp3`, `dance.mp3 ≠ dance.ogg`).
- Publicar por **Git Objects** (blobs → tree → commit → PATCH ref); el PUT
  contents devuelve 500. Verificar siempre el contenido vivo tras publicar.
- Espejo Zapia Sites no se actualiza con scripts externos (hls.js): manda
  GitHub Pages / rama web-release según el flujo vigente.
- El sandbox de Zapia **no compila APK** (2 GB direccionables; Gradle no
  arranca) y el workspace tiene ~400 MB de disco: toolchain solo en `/tmp`.
  Compilar en GitHub Actions o en la máquina del usuario.
- Diagnóstico: nunca escribir URLs completas ni secretos en el log
  (filtrado ya implementado en `CrashDiagnostics`); no inventar datos de
  YouTube/Telegram que no estén verificados.
- Credencial GitHub `github_axisempleos` (Bearer) solo como argumento de
  curl, nunca dentro de heredocs ni en archivos del repo.

## 4. Plan de trabajo — próximos pasos (en este orden)

1. **Cerrar/verificar el run en curso (50633475437)** y, si sale verde,
   descargar `OndaRadio-release-apk` como binario a probar. Si falló en
   release, leer el log distinguiendo tests/compilación/firma.
2. **Probar la APK en el Xiaomi Mi 10T Pro** (usuario): Underground 80s
   (128/256), Groove Salad (AAC/MP3/HLS), Paradise; título ICY + carátula;
   EQ 10 bandas; abrir Ajustes → Diagnóstico y compartir un log real.
   Sesión de ≥15 min con cambios de emisora: confirmar que se cancelan
   llamadas ICY/polling anteriores (sin fugas).
3. **Si la app se cierra sola**: pedir el log compartido y correlacionarlo
   con `ApplicationExitInfo` antes de tocar código a ciegas.
4. **Título en notificación/MediaSession**: usar la API real de Media3 1.4.1
   (verificar en el AAR) para que la canción actual salga en pantalla
   bloqueada; hoy el título va en el MediaItem al reproducir.
5. **Bot de Telegram funcional**: mini-servidor/worker que reciba
   `?start=<título>` y devuelva el audio. Requiere que el usuario aporte/
   confirme bot y dónde vive el servicio. La app busca y enlaza; no
   distribuir audio con derechos sin decisión expresa del usuario.
6. **Grabación de señal en vivo** a .mp3 en la APK (portar lógica web).
7. **Release**: mantener clave estable (Paso 59); versionCode/versionName
   por entrega; no fusionar/publicar sin autorización expresa del usuario.
8. **Web**: solo si el usuario la pide; queda pendiente su confirmación
   sobre ?v=62 y no debe bloquear la APK.

## 5. Formato de trabajo con el usuario

- Español, breve y directo, tono informal. Enlaces completos en bloque de
  código cercado (copiables). Horas siempre en America/Havana.
- Una sola pregunta cerrada por mensaje; botones si hay 2–3 opciones naturales.
- Verificar contra servidor real / log de CI y releer lo publicado antes de
  anunciar un arreglo. Nada de “ya quedó” sin evidencia (run/artefacto/log).
- No pedir contraseñas ni secretos por chat; la clave de firma vive en
  GitHub Secrets y el token de GitHub en la credencial registrada.

## 6. Referencias rápidas

- Guía viva: `radio-app/GUIA.md` (Pasos 1–48 documentados).
- Memorias: `memory/onda-radio-app.md`, `memory/onda-radio-motor-lecciones.md`.
- Radio Browser: `https://de1.api.radio-browser.info/json` (+ `/servers`).
- laut.fm: `https://api.laut.fm/stations` · SomaFM: `https://somafm.com/channels.json`.
- Dance Wave!: “Connection refused” (límite permanente de su servidor).
- Último APK bueno conocido: run 50632217818 (`OndaRadio-release-apk`, 4.957.899 B).
