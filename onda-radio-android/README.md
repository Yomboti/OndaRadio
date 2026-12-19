# OndaRadio — Aplicación Android nativa

Proyecto Android Java + AndroidX Media3/ExoPlayer, ubicado en onda-radio-android/.

## Objetivo vigente

OndaRadio se desarrollará en dos plataformas coordinadas: aplicación Android nativa y web/PWA reconstruida desde cero con la misma identidad visual y experiencia.
Poweramp es la referencia principal de diseño y audio; RadioDroid/Radio Browser es la referencia para catálogo y descubrimiento.
La aplicación será exclusivamente musical. Se excluye totalmente contenido religioso y también noticias, deportes, debates, podcasts, comedia y programación hablada.

## Componentes existentes

~~~
app/src/main/java/com/ondaradio/app/
  MainActivity.java
  PlaybackService.java
  RadioBrowserRepository.java
  IcyReader.java
  Station.java
  EqualizerActivity.java
~~~

- Media3/ExoPlayer y servicio MediaSession.
- Catálogo Radio Browser con fuentes complementarias.
- Resolución interna de playlists PLS/M3U.
- Lector ICY para metadatos.
- EQ gráfico nativo de 10 bandas implementado en código; falta validar el procesamiento audible en el teléfono.

## Estado y regla de compilación

El repositorio tiene builds de depuración exitosos anteriores, pero eso solo confirma que el código de esos commits compiló. No demuestra que todas las funciones estén completas ni que hayan sido probadas en el dispositivo.

**Política de compilación vigente:** el usuario autorizó compilar durante el desarrollo cuando sea útil, respetando los límites de GitHub Actions. El workflow requiere ejecución manual y confirmación explícita; cada build debe justificarse y evitar ejecuciones repetidas innecesarias.
Una compilación exitosa demuestra que ese commit compila y que las pruebas ejecutadas pasan; no demuestra funcionamiento físico en el Xiaomi ni autoriza publicar o fusionar cambios.

## Documentación

- ../FLUJOPLAN-OndaRadio.md: continuidad general.
- ../DISEÑO-ONDARADIO-POWERAMP-RADIODROID.md: diseño de producto.
- ../AUDITORIA-ARQUITECTURA-ONDARADIO.md: auditoría y reorganización.

No declarar terminado un módulo solo porque existe una clase o una pantalla. Cada función necesita pruebas reproducibles y validación real.

## Auditoría Android en curso (2026-12-18)

- Las respuestas tardías del sondeo de metadatos se invalidan mediante generación + emisora + URL activa; hay pruebas JUnit para el guard.
- El lector ICY ya no abandona la lectura por un intervalo de silencio de 15 segundos; se desconecta explícitamente al cambiar de señal.
- Hallazgo de arquitectura: MainActivity todavía es propietaria del lector ICY y del polling de canciones, mientras PlaybackService ya publica metadata y carátulas en MediaSession/notificación. El servicio debe asumir los lectores para que sigan vivos al destruirse la Activity. La migración requiere invalidación por generación y una única instancia por URL activa; no se debe duplicar el lector actual.
- Se corrigió el workflow final para usar el SDK Android preinstalado del runner y evitar la acción de setup que ya había dado problemas. Sigue siendo manual y exige aprobación final.
- Estas modificaciones no se han compilado ni ejecutado en el dispositivo. La presencia de pruebas no significa que ya hayan pasado.


### Continuidad de metadatos — ICY en PlaybackService
- `PlaybackService` ahora crea y posee el lector ICY asociado a la URL que realmente reproduce, lo detiene al cambiar de estación/variante y al destruirse el servicio.
- Los callbacks se validan mediante generación, identidad de estación y URL activa antes de publicar la canción.
- `MainActivity` dejó de crear su propio `IcyReader`. Consume los cambios de metadata publicados por `MediaController`, evitando dos conexiones ICY simultáneas y manteniendo el lector independiente del ciclo de vida de la pantalla.
- El polling HTTP de API/status continúa temporalmente en `MainActivity`; todavía debe trasladarse al servicio antes de considerar terminada la migración de metadatos.
- No se ha compilado ni ejecutado JUnit después de estos cambios. El audio y el flujo ICY deben probarse en el Xiaomi.


### Sondeo HTTP de metadatos centralizado en PlaybackService

El sondeo de respaldo para SomaFM, Radio Paradise, laut.fm, Icecast y SHOUTcast ahora vive en `StationMetadataPoller`, propiedad de `PlaybackService`. La Activity ya no inicia el hilo HTTP: recibe la metadata publicada por MediaSession. El sondeo se reinicia al cambiar de emisora o variante y se detiene al destruir el servicio. Las respuestas se validan por generación, identidad de emisora y URL efectiva. El sondeo HTTP no sobrescribe un título ICY recibido durante los últimos 45 segundos. Se añadieron pruebas unitarias para la precedencia ICY/HTTP.

**Validación pendiente:** no se ha ejecutado Gradle/JUnit ni compilado el APK después de estos cambios. Tampoco se ha probado físicamente en el Xiaomi. La migración de propiedad está implementada en código, pero todavía necesita compilación y prueba de reproducción en segundo plano.


La UI también conserva la fuente real de cada título (ICY, API o status) en los extras de `MediaMetadata`; así no etiqueta como ICY los resultados del respaldo HTTP. El código antiguo de sondeo HTTP de `MainActivity` se retiró, dejando únicamente puntos de coordinación sin hilos de red.


La rama de auditoría `work/ondaradio-audit-2026-12-18` ejecuta automáticamente el workflow Android en cada push para comprobar JUnit y generar el APK debug. Las ejecuciones manuales siguen disponibles y requieren marcar la aprobación.


### Correcciones de compilación y robustez del servicio

- Se eliminó la última referencia a `metadataPollGeneration` que había quedado en `applySong` después de retirar el sondeo de la Activity.
- Los callbacks de `IcyReader` ahora se publican en el looper principal de `PlaybackService` y se vuelven a validar por generación, estación y URL antes de tocar ExoPlayer/MediaSession.
- Al cambiar a una variante por failover se reinicia también la fuente de metadata para no heredar la fuente de la emisora anterior.
- La primera compilación detectó el símbolo obsoleto y falló; la siguiente no pudo resolver dependencias porque Maven Central devolvió HTTP 429. Se añadió el espejo público GCS de Maven Central antes del repositorio central, conservando Maven Central como respaldo.
- Se serializaron las compilaciones Android de la rama para evitar ejecuciones duplicadas que consuman descargas simultáneas.
- La workflow de web ya no se ejecuta en cada push de la rama Android; sigue comprobando las PR dirigidas a `main`.

**Estado de validación:** el workflow debe completar JUnit y `assembleDebug` en el commit actual. No se declara APK válido hasta que GitHub Actions confirme ambas tareas y suba el artefacto.
