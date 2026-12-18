# OndaRadio — App Android (APK)

Proyecto nativo Android (Java + Media3/ExoPlayer) de OndaRadio. Misma interfaz
probada en la web (carátula cuadrada, fila solo-números de calidad, ⋮/Ajustes,
favoritos, solo-música) pero con motor nativo:

- **ExoPlayer + lector ICY propio** — sin CORS, sin pestañas: el título de la
  canción se lee del flujo (`StreamTitle`, `icy-name/genre/br/metaint`).
- **MPDServersRepository** — espejos dinámicos de Radio Browser con caché,
  clon del de RadioDroid. Cascada por cantidad: Radio Browser → laut.fm → SomaFM.
- **Motor interno al tocar cada emisora** — GetRealLink (`/json/url/<uuid>`) +
  resolvedor de playlists `.pls/.m3u` por dentro (sin pegar URL), reproducción
  inmediata y salto automático a la siguiente variante si una señal falla.
- **MediaSessionService** — notificación y controles en pantalla bloqueada.

## Compilar

Requiere JDK 17 y Android SDK (platform 35, build-tools 35).

```bash
gradle wrapper --gradle-version 8.7
./gradlew :app:assembleDebug
# APK en app/build/outputs/apk/debug/app-debug.apk
```

En este entorno (Zapia) no se pudo compilar por el límite de memoria
direccionable del sandbox (2 GB); el proyecto está completo y verificado
en estructura. La ruta recomendada es compilarlo en tu máquina o en
GitHub Actions (workflow incluido en `.github/workflows/build-apk.yml`
si lo añades al repo).

## Estructura

```
app/src/main/java/com/ondaradio/app/
  MainActivity.java            lista + reproductor a pantalla completa
  PlaybackService.java         MediaSession + ExoPlayer, reintentos y salto de variante
  RadioBrowserRepository.java  espejos dinámicos, búsqueda, assets alt. y resolvedor de playlists
  IcyReader.java               lector ICY continuo (equivalente a IcyDataSource)
  Station.java                 modelo de emisora + GetRealLink
```

## Pendiente (siguientes pasos)

- EQ de 10 bandas nativo (la curva guardada en la web se restaura en la APK).
- Bot de Telegram que devuelva el audio de la canción que suena.
- Grabación de la señal en vivo.
