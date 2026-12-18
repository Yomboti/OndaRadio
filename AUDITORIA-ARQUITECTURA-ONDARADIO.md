# OndaRadio — auditoría técnica y reorganización

Fecha: 2026-12-18
Rama de trabajo: `work/ondaradio-audit-2026-12-18`
Estado: auditoría inicial; no se ha compilado ni generado ningún APK durante esta revisión.

## 1. Objetivo vigente del producto

Construir OndaRadio como un mismo producto en dos plataformas coordinadas:

- **Web/PWA:** reconstrucción desde cero, con la misma identidad visual y experiencia del reproductor Android.
- **Android nativo:** aplicación de radio musical con motor Media3/ExoPlayer.

La referencia principal de diseño y experiencia de audio es Poweramp. RadioDroid/Radio Browser se toma como referencia para descubrir, clasificar y organizar emisoras. No se copiará código protegido sin respetar su licencia.

### Reglas obligatorias de contenido

1. Mostrar exclusivamente emisoras musicales.
2. Excluir por completo contenido religioso, incluyendo emisoras, géneros, música, programas, podcasts, categorías y recomendaciones religiosas.
3. Excluir noticias, deportes, debates, programas hablados, podcasts y comedia.
4. No basta con confiar en las etiquetas del catálogo: se necesita filtro de exclusión en el servidor y en el cliente, además de revisión de señales dudosas. El filtrado por palabras no puede garantizar por sí solo una clasificación semántica perfecta.

### Regla de compilación

**No ejecutar builds, no generar APK y no publicar APK intermedio hasta que el alcance completo esté definido, el código esté desarrollado e integrado y la auditoría previa esté aprobada.** Una compilación exitosa no demuestra que las funciones trabajen correctamente.

## 2. Inventario real del repositorio (rama main revisada)

Árbol de 35 rutas visibles:

- Web actual en `index.html` (raíz), `manifest.webmanifest` e iconos.
- Android en `onda-radio-android/`.
- Documentación: `FLUJOPLAN-OndaRadio.md`, `GUIA.md`, `DISEÑO-ONDARADIO-POWERAMP-RADIODROID.md`, README.
- Workflow: `.github/workflows/build-apk.yml`.

### Web actual

- `index.html`: aproximadamente 126.5 KB y 1,643 líneas; contiene estructura, estilos y JavaScript en un único archivo.
- Incluye catálogo, filtros, reproducción, selección de calidad, metadatos, carátulas, favoritos, enlaces, EQ visual y PWA manifest.
- El motor web tiene lógica acumulada en pasos sucesivos. Se conserva como referencia funcional y fuente de casos de prueba; no debe tomarse como arquitectura final de la nueva web.
- En el árbol revisado no aparece un archivo de service worker. Por tanto, no se debe prometer todavía funcionamiento offline ni caché PWA completa.
- El ecualizador web ya contiene una cadena Web Audio histórica, pero el flujo vigente documenta que fue desactivada para evitar silenciar streams sin CORS. La nueva web debe conservar reproducción directa como prioridad y tratar DSP web como capacidad opcional, no como garantía.

### Android actual

- Java + AndroidX Media3/ExoPlayer 1.4.1, compile/target SDK 35, min SDK 23.
- `MainActivity.java`: aproximadamente 73 KB; concentra gran parte de la UI y la coordinación.
- `PlaybackService.java`: servicio MediaSession/ExoPlayer y lógica de audio/EQ.
- `RadioBrowserRepository.java`: espejos, catálogo y fuentes alternativas.
- `Station.java`: modelo y filtro inicial de emisoras.
- `IcyReader.java`: lectura de metadatos ICY.
- `EqualizerActivity.java`: pantalla de EQ de 10 bandas.
- No se observó un conjunto de pruebas unitarias/instrumentadas en el árbol inspeccionado.
- El README de Android está desactualizado: todavía describe el EQ como pendiente aunque ya existen clases y código para él. Debe reconciliarse con el estado real y las pruebas pendientes.

### Documentación y rutas inconsistentes

- `FLUJOPLAN-OndaRadio.md` menciona `radio-app/index.html` y `radio-app/GUIA.md`, pero el árbol actual contiene `index.html` y `GUIA.md` en la raíz.
- `GUIA.md` conserva decisiones históricas de la etapa web-first, algunas incompatibles con la decisión nueva de reconstruir la web desde cero y desarrollar ambas plataformas coordinadamente.
- Se necesita una sola fuente de verdad de estado, con fecha, commit, pruebas y pendientes; la guía histórica no debe borrarse.

## 3. Hallazgos que requieren corrección

### Crítico: filtro religioso incompleto

En el código inspeccionado:

- Android `Station.isMusic()` excluye términos como talk/news/sport/podcast/comedy, pero no contiene una lista de exclusión religiosa.
- La función web `isNonMusicStation()` también excluye contenido hablado/no musical, pero no cubre religión.
- Esto contradice el requisito permanente del usuario. Es una corrección prioritaria para ambas plataformas antes de aceptar el catálogo como solo-musical.

La solución deberá centralizar un vocabulario de exclusión multilingüe y normalizado (título, tags, género, descripción, nombre de programa y metadatos disponibles), aplicarlo a Radio Browser, laut.fm y SomaFM, y añadir pruebas de casos positivos/negativos. No debe eliminar música secular solo por coincidencias parciales de palabras ambiguas; las coincidencias dudosas se ponen en cuarentena/revisión.

### Importante: código demasiado concentrado

- Web: HTML/CSS/JS mezclados en un solo archivo.
- Android: MainActivity concentra demasiadas responsabilidades.
- Se recomienda separar por módulos y responsabilidades antes de añadir más características, manteniendo interfaces claras entre catálogo, reproducción, metadatos, DSP, favoritos y UI.

### Importante: build automático

El workflow actual se dispara con pushes a `onda-radio-android/**` y al propio workflow, además de `workflow_dispatch`. En los últimos commits del 18-12-2026 se observan varias ejecuciones APK exitosas muy seguidas. Esto no concuerda con la nueva regla de no compilar durante el desarrollo.

En esta rama de trabajo se limitará el workflow a ejecución manual, como protección contra compilaciones accidentales. No se invocará manualmente hasta la fase final autorizada. Antes de integrar el cambio a main, revisar el workflow y confirmar que no hay otros workflows que generen APK.

### Importante: seguridad y permisos

- El manifiesto usa `android:usesCleartextTraffic="true"`. Revisar si se necesita para emisoras HTTP heredadas; preferir excepciones de dominio o una política de red más restrictiva si la compatibilidad lo permite.
- Permisos de notificaciones, grabación, alarmas y almacenamiento deben pedirse solo cuando la función se active y con el nivel mínimo requerido.
- No guardar tokens/secretos de bots en JavaScript público ni en el repositorio.

## 4. Arquitectura objetivo propuesta

### Capa compartida de producto (contratos, no motor común)

Definir un contrato de datos compartido para:
- Emisora: ID estable, nombre, país, etiquetas, género normalizado, logo, formatos, bitrate, URL de catálogo y estado de validación.
- Variante: URL real resuelta, protocolo, codec, bitrate, origen y resultado de último test.
- Metadatos: título, artista, álbum, carátula, fuente y timestamp.
- Preferencias: favoritos, historial, calidad preferida, perfiles EQ y apariencia.

La web y Android implementan adaptadores de reproducción separados:

- Web: HTMLMediaElement/HLS compatible con el navegador; nunca sacrificar audio funcional por intentar DSP/CORS.
- Android: ExoPlayer/Media3 en servicio nativo.

No usar WebView como motor de la APK.

### Web/PWA nueva

Propuesta de estructura (se crea después de aprobar contratos y diseño):

```
web/
  index.html
  manifest.webmanifest
  sw.js
  src/
    app/
    components/
    screens/
    player/
    catalog/
    filters/
    metadata/
    equalizer/
    storage/
    services/
    styles/
    utils/
  tests/
```

### Android

Propuesta de separación gradual, sin reescritura ciega:

```
onda-radio-android/app/src/main/java/com/ondaradio/app/
  app/
  catalog/
  data/
  domain/
  playback/
  metadata/
  audio/
  equalizer/
  favorites/
  settings/
  ui/
  util/
```

Mantener Java inicialmente para reducir riesgo; migrar de lenguaje solo si existe una razón técnica y plan aprobado. MainActivity debe quedarse como coordinador de navegación, no contener lógica de catálogo/audio.

## 5. Plan de trabajo sin compilar

1. **Auditoría completa:** leer cada clase, función crítica, configuración y workflow; registrar dependencias y responsabilidades.
2. **Especificación común:** pantallas, flujos, modelos de datos, filtros, reglas de música y exclusión religiosa.
3. **Diseño UX compartido:** tokens visuales, componentes y estados para web y Android; Poweramp como referencia de experiencia, sin copiar recursos protegidos.
4. **Catálogo fiable:** Radio Browser y fuentes complementarias; clasificación musical conservadora, validación de streams, resolución oficial de playlists y filtros combinables.
5. **Motor de reproducción:** estados y contratos coherentes, pero adaptadores separados web/Android; reintentos, variantes, metadatos y recuperación de red.
6. **Funciones Poweramp:** EQ gráfico/paramétrico, AutoEQ con fuente/licencia y mecanismo de actualización, preamp, tono, balance, protección de clipping, visualizador y perfiles por salida donde el hardware lo permita.
7. **Funciones RadioDroid:** países/géneros, favoritos, recientes, temporizador, alarma, grabaciones y copias de seguridad.
8. **Reconstrucción web desde cero** y desarrollo Android coordinado.
9. **Pruebas automatizadas y manuales** por módulo, sin APK; validar JS, contratos, filtros, resolución de playlists y estados con pruebas reproducibles.
10. **Auditoría final** de permisos, seguridad, accesibilidad, rendimiento, compatibilidad y documentación.
11. Solo después, y con autorización, ejecutar la compilación final y probar el APK en Xiaomi Mi 10T Pro/Android 12.

## 6. Criterios de calidad

- Ninguna función se marca como terminada por existir un botón o una clase.
- Cada función debe tener prueba reproducible y resultado registrado.
- Cada emisora mostrada debe superar filtros de contenido; la clasificación dudosa no se presenta como musical verificada.
- Ninguna playlist PLS/M3U se entrega directamente al reproductor sin resolver.
- No inventar URLs/servidores alternativos.
- Reproducción directa tiene prioridad sobre EQ web cuando CORS impida DSP.
- El estado del player debe sobrevivir a cambios de pantalla y bloqueo del teléfono.
- No se afirma prueba de sonido real sin prueba en dispositivo.
- No compilar ni generar APK hasta el hito final autorizado.

## 7. Fuentes técnicas consultadas

- Radio Browser API: https://docs.radio-browser.info/
- Android Media3: https://developer.android.com/media3
- MediaSessionService y reproducción en segundo plano: https://developer.android.com/media/media3/session/background-playback
- Poweramp Music Player: https://play.google.com/store/apps/details?id=com.maxmpz.audioplayer
- Poweramp Equalizer: https://play.google.com/store/apps/details?id=com.maxmpz.equalizer
- AutoEq: https://github.com/jaakkopasanen/AutoEq

## 8. Estado de esta auditoría

- [x] Inventario inicial del árbol y archivos principales.
- [x] Lectura inicial de flujo, guía, diseño, manifest, Gradle y workflow.
- [x] Confirmado que la exclusión religiosa no está implementada en los dos filtros principales.
- [x] Confirmado que el workflow actual se dispara en pushes Android.
- [x] Confirmado que README y flujo tienen datos/rutas históricos que requieren reconciliación.
- [ ] Auditoría línea por línea de todas las clases y de las funciones críticas de la web.
- [ ] Diseñar e implementar filtro de exclusión religiosa con pruebas.
- [ ] Especificación de UX común web/Android.
- [ ] Plan detallado de módulos y migración sin pérdida de funciones.
- [ ] Pruebas automatizadas.
- [ ] Auditoría final y autorización de compilación.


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


## Auditoría de reproducción Android — 18-12-2026 (segunda pasada)

### Hallazgos confirmados en el código

- PlaybackService recibía ACTION_PLAY_STATION desde MainActivity con nombre, URL, UUID y HLS, pero no recibía las etiquetas ni la página oficial de la emisora. El servicio vuelve a aplicar Station.isMusic(), que depende de esos metadatos. Por tanto, una emisora musical podía ser rechazada dentro del servicio aunque la interfaz ya la hubiera admitido.
- Las variantes transmitidas al servicio eran solo URLs y se reconstruían sin etiquetas ni página oficial; la misma validación podía rechazarlas.
- Los reintentos de red demorados consultaban currentStation al ejecutarse, no la estación que había originado el error. Una selección nueva durante la espera podía hacer que un error antiguo reintentara la estación nueva.
- El salto demorado a una variante capturaba la variante, pero no comprobaba que el usuario no hubiera seleccionado otra emisora antes de ejecutarse.
- El contador de reintentos se reiniciaba dentro del listener de estado solo si había callback de interfaz conectado.

### Correcciones aplicadas en la rama de auditoría

- MainActivity ahora pasa también tags y homepage al servicio.
- PlaybackService reconstruye esos metadatos en la estación y en cada variante recibida por intent.
- La lista de variantes se filtra por política musical, URL válida y duplicados antes de aceptarse.
- Cada nueva selección incrementa un identificador de generación e invalida los callbacks demorados anteriores.
- Los reintentos comprueban que siguen perteneciendo a la misma generación y estación/URL que produjo el error.
- El salto a una variante comprueba la generación y que la estación siga siendo la seleccionada antes de iniciar la URL.
- El reinicio del contador de reintentos ya no depende de que la interfaz tenga un callback conectado.

### Validación y límites

- Se revisaron las rutas de llamada MainActivity.playStation → playInternal → sendPlay → PlaybackService.onStartCommand → playStation.
- Se verificó estáticamente que los metadatos se envían y reconstruyen, y que los callbacks demorados están protegidos por generación.
- No se compiló Java, no se ejecutó Gradle, no se reprodujo audio en el Xiaomi y no se ejecutó una prueba automatizada de concurrencia. Estas correcciones son revisión de código pendiente de validación en dispositivo.
- Sigue pendiente revisar recuperación de errores HTTP por clase de estado, timeout/stream congelado, audio focus, reconexión tras pérdida de red, liberación del servicio y la ruta de control desde MediaSession.


## Conexión real de la interfaz con MediaSession — 18-12-2026

Se detectó que MainActivity implementaba un ServiceConnection, pero nunca asignaba una instancia de PlaybackService a su variable service. Por ello, los métodos de UI que dependían de esa variable no tenían un canal funcional para controlar la reproducción, aunque el servicio sí recibía intents de inicio.

Se sustituyó esa conexión incompleta por el mecanismo oficial de Media3: SessionToken + MediaController.Builder(...).buildAsync(). El controlador se conecta asíncronamente a PlaybackService y permite usar la interfaz Player para consultar estado, reproducir y pausar. Se añadió un Player.Listener para reflejar estado y errores en la UI. La conexión se crea en onStart y se libera en onStop; también se protege el callback de conexión frente a cambios de ciclo de vida.

Se eliminó el arranque vacío de startForegroundService desde onCreate: ahora la UI establece la conexión de sesión y el servicio se inicia como foreground al recibir la orden de reproducción, cuando ya puede mostrar la notificación de reproducción.

Validación: revisión estática del código y contraste con la guía/API oficial de Media3. No se compiló ni probó en dispositivo. La actualización de metadatos de canción hacia MediaSession todavía no está resuelta; el título se actualiza en la UI, pero no se ha validado el título dinámico en notificación/pantalla bloqueada.


## Carrera de metadatos ICY y consulta de canción — 18-12-2026

Se detectó que las respuestas de IcyReader y las consultas periódicas de canción podían llegar después de cambiar de emisora y sobrescribir el título/caratula de la nueva estación. El hilo de sondeo también consultaba current de forma dinámica, por lo que no quedaba asociado a la estación para la que había sido iniciado.

Corrección aplicada: cada callback ICY y cada resultado de consulta ahora conserva la estación solicitada; antes de actualizar la UI se comprueba sameStation(current, expectedStation). El sondeo periódico queda asociado a la estación que lo inició y termina cuando deja de ser la estación activa o se interrumpe. Las variables de artista/título/fuente se actualizan dentro del callback UI después de validar identidad.

Validación: revisión estática de los caminos de callbacks. No se ejecutó en teléfono ni se simuló una carrera real.

## 2026-12-18 — Clasificación de errores HTTP en PlaybackService

Se revisó el `Player.Listener.onPlayerError()` y se confirmó que los errores `ERROR_CODE_IO_BAD_HTTP_STATUS` se trataban genéricamente como fallos de red, por lo que respuestas HTTP permanentes podían provocar reintentos inútiles sobre la misma URL.

Cambio aplicado en `PlaybackService.java`:
- Se extrae el código HTTP desde `HttpDataSource.InvalidResponseCodeException` en la cadena de causas de Media3.
- 401, 403, 404, 410, 415, 416 y 451 se consideran rechazos permanentes y saltan directamente a la siguiente variante.
- 408, 425, 429 y 5xx pueden reintentarse con backoff limitado (2/4/8 s).
- Los fallos de conexión y `IO_UNSPECIFIED` sin código HTTP mantienen reintentos limitados.
- Errores de formato/códec y HTTP no clasificados como recuperables pasan a otra variante sin repetir la misma URL.
- Se registra el número de reintento y el código HTTP para facilitar diagnóstico.

Verificación: cambio guardado en la rama `work/ondaradio-audit-2026-12-18` (commit `9298aa7`). No se compiló, no se ejecutaron pruebas Android y no se probó audio real. Pendiente validar contra Media3 1.4.1 mediante build/test cuando el usuario autorice la fase de validación; no afirmar todavía que el comportamiento runtime está confirmado.

Hallazgos aún pendientes en la misma auditoría: ciclo de vida de MediaController, audio focus, detección de flujo congelado, cancelación de tareas de metadatos y sincronización de metadatos de canción con MediaSession.

## 2026-12-18 — Invalidación de tareas asíncronas al cambiar emisora/calidad

En `MainActivity.java` se detectó que `sameStation()` solo identifica la emisora por UUID (o URL cuando no hay UUID). Eso no distingue una selección nueva de calidad dentro de la misma emisora. Por ello, una resolución tardía de `.pls/.m3u`, `GetRealLink`, una búsqueda de variantes o una preferencia automática podía sobrescribir una calidad que el usuario acababa de seleccionar.

Cambio aplicado:
- Se añadió `selectionGeneration`, un token monotónico de selección.
- Cada nueva selección de emisora y cada cambio manual de calidad invalida las tareas anteriores.
- Los resultados tardíos de resolución y de playlist solo se aplican si el token sigue vigente.
- Una búsqueda de variantes antigua puede completar la lista, pero ya no ejecuta selección automática de calidad si el usuario cambió la señal mientras se buscaba.

Verificación: revisión del texto actualizado en GitHub; no se compiló ni se ejecutaron pruebas Android. Falta cubrir la carrera con pruebas automatizadas y validarla en el teléfono.

## 2026-12-18 — Metadatos de canción y MediaSession: hallazgo pendiente

La auditoría de `PlaybackService.notifySong()` confirma que actualmente actualiza `lastMetaTitle` y `lastMetaSubtitle`, pero esos campos no se publican en el `Player` ni en la `MediaSession`. En consecuencia, el título puede actualizarse en la pantalla propia y no reflejarse necesariamente en la notificación/pantalla bloqueada.

La API de Media3 documenta `Player.Listener.onMetadata(Metadata)` y `onMediaMetadataChanged(MediaMetadata)` como eventos de metadatos del reproductor; `MediaSession` se integra con el `Player` asociado. La ruta correcta debe investigarse con la versión fijada 1.4.1 y probarse con una emisora que entregue ICY, además de las fuentes externas que consulta `IcyReader`. No modificar el MediaItem actual sin confirmar que no reinicia la reproducción.

Fuente técnica consultada: AndroidX Media3 `Player.Listener` y `MediaSession` API reference. Estado: pendiente de diseño/implementación; no se afirma que la notificación muestre ahora la canción actual.

## 2026-12-18 — Audio Focus, salida de auriculares y pantalla apagada

Se configuró el `ExoPlayer.Builder` de `PlaybackService` con:
- `AudioAttributes` de uso `USAGE_MEDIA` y contenido `AUDIO_CONTENT_TYPE_MUSIC`.
- `setAudioAttributes(audioAttributes, true)` para que ExoPlayer gestione el audio focus.
- `setHandleAudioBecomingNoisy(true)` para pausar al desconectar/reencaminar auriculares hacia el altavoz.
- `setWakeMode(C.WAKE_MODE_LOCAL)` para mantener el CPU disponible durante reproducción con pantalla apagada, junto al servicio foreground y el permiso `WAKE_LOCK` ya declarado.

La API oficial de ExoPlayer documenta estas opciones en su Builder. El cambio está guardado, pero no compilado ni probado en el Xiaomi; falta verificar ducking/interrupciones, llamadas, Bluetooth y consumo de batería en dispositivo.

## 2026-12-18 — Cancelación de lector ICY y metadatos obsoletos

Se detectaron dos problemas concretos en `IcyReader` y su integración:

1. `stop()` solo interrumpía el hilo. Si estaba bloqueado en `InputStream.read()`, podía seguir vivo hasta el timeout de lectura (15 s), mientras una nueva selección iniciaba otro lector.
2. El lector transformaba automáticamente URL `http://` a `https://`, aunque no todos los servidores de radio ofrecen TLS en el mismo host/puerto.
3. Los callbacks ICY se validaban solo por UUID mediante `sameStation()`. Al cambiar la calidad de una misma emisora, un evento ya encolado podía superar esa validación y mostrar el título de la señal anterior.

Cambios guardados:
- `IcyReader` conserva la `HttpURLConnection` activa y `stop()` la desconecta además de interrumpir el hilo.
- El lector usa la URL exacta del reproductor, sin forzar HTTP a HTTPS.
- Se añadió una guarda para el caso en que `stop()` ocurra durante la apertura de la conexión.
- `MainActivity` usa un contador `icyGeneration` y verifica también la URL exacta antes de aceptar eventos de canción/información de señal.
- `applySong()` vuelve a comprobar UUID y URL dentro del callback de UI, para cubrir el intervalo entre recibir el evento y ejecutar la actualización visual.

Verificación: archivos releídos en GitHub tras las escrituras; no se compiló ni ejecutaron pruebas instrumentadas. Pendiente probar cambios rápidos entre emisoras/calidades, streams HTTP-only, ICY sin metadatos y desconexión de red.

## 2026-12-18 — Arquitectura de metadatos y notificación MediaSession (pendiente de decisión)

`MainActivity.applySong()` actualiza únicamente la interfaz y carátulas; no envía el título a `PlaybackService.notifySong()`. Ese método sí conserva `lastMetaTitle/Subtitle`, pero no actualiza `Player` ni `MediaSession`. Además `startForegroundNotification()` crea manualmente una notificación fija con nombre de emisora, mientras `MediaSessionService` dispone de su propio ciclo de notificación y `MediaNotification.Provider`.

La documentación de Media3 confirma que `Player.getMediaMetadata()` combina metadata del `MediaItem`, formato y metadata temporizada recibida por `onMetadata`; por tanto ICY que el extractor de Media3 reconozca puede reflejarse en la sesión. Para metadatos externos (polling SomaFM/status/API) hace falta un mecanismo de notificación propio o un proveedor personalizado; no usar `Player.setMediaMetadata`, que no está disponible en la versión fijada 1.4.1.

No se ha modificado todavía la notificación: antes hay que diseñar una sola fuente de verdad y evitar que la notificación manual compita con la notificación administrada por `MediaSessionService`. Revisar `MediaNotification.Provider` / `onUpdateNotification` de Media3 1.4.1 y confirmar el ID/acciones/foreground handling antes de tocarlo.


## Auditoría de continuidad — 18-12-2026 (búsquedas, sondeo y carátulas)

Se realizó otra lectura del flujo Android completo, desde la selección de emisora hasta el catálogo, resolución de URL, cambio de calidad, consulta de canción y carga de carátula. Se encontraron varias condiciones de carrera adicionales:

- `loadStations()` no asociaba cada petición a la búsqueda que la originó. Un resultado lento de un género/texto anterior podía sustituir el catálogo más reciente.
- El cambio de calidad reiniciaba ICY, pero no el sondeo periódico de canción. El sondeo antiguo podía seguir consultando la URL anterior porque su condición de salida solo comparaba UUID.
- Cuando GetRealLink/resolución sustituía la URL provisional por la real, se reiniciaba ICY, pero no el sondeo de canción.
- La descarga de carátula no comprobaba que la emisora y canción siguieran vigentes al terminar; una respuesta lenta podía mostrar una imagen anterior.
- La aplicación de resultados de variantes debía comprobar también la generación de selección para no aceptar una búsqueda iniciada antes de un cambio de emisora/calidad.
- La consulta Icecast/SHOUTcast construía la URL de estado usando `IcyReader.icyHttpsUrl()`, que forzaba HTTPS aunque la señal original fuera HTTP. Ahora conserva protocolo, host y puerto de la URL de reproducción.

### Correcciones guardadas

En `MainActivity.java`:
- Nuevo contador `stationSearchGeneration`; los callbacks de catálogo solo se aplican si corresponden a la última búsqueda.
- El sondeo de canción ahora exige UUID/identidad y URL efectiva exacta para continuar.
- Cambio de calidad y resolución de URL reinician el sondeo para la señal actual.
- Resultados de variantes verifican la generación de selección y la identidad de emisora; se permite conservar las variantes al resolver una URL distinta de la misma emisora.
- Nuevo contador `artworkGeneration`; la descarga de carátula se aplica solo si no ha sido invalidada por otra canción, emisora o calidad.
- El endpoint de estado usa la URL original, sin transformar HTTP a HTTPS.

Commits recientes de esta tanda: `a5e507f`, `8053e66` y `97708ec` (rama de auditoría).

### Verificación

Se releyó el archivo actualizado desde GitHub y se comprobaron las nuevas guardas y llamadas. Esto es verificación estática del contenido, no una prueba de ejecución. No se ejecutó Gradle, no se compiló APK y no se hizo prueba en el Xiaomi.

## Notificación y MediaSession — investigación precisa de Media3 1.4.1

Se consultó el código fuente etiquetado exactamente `androidx/media 1.4.1`, no la API de la versión más reciente:

- `MediaSessionService` incorpora `triggerNotificationUpdate()` y el método protegido `setMediaNotificationProvider(...)`.
- `DefaultMediaNotificationProvider.createNotification()` obtiene título, texto y carátula de `mediaSession.getPlayer().getMediaMetadata()`.
- El proveedor predeterminado usa el ID de notificación `1001`.
- El código de OndaRadio también publica manualmente una notificación con ID `1001` mediante `startForegroundNotification()`. Esto confirma un riesgo de competencia/reemplazo entre dos rutas de notificación, no dos notificaciones independientes garantizadas.
- El servicio conserva `lastMetaTitle` y `lastMetaSubtitle`, pero esos campos no alimentan el proveedor predeterminado. `notifySong()` por sí solo no cambia los metadatos del Player.
- No se debe reemplazar el MediaItem actual solo para actualizar el título sin demostrar que no reinicia la señal en vivo.

Decisión técnica pendiente: unificar la notificación bajo el ciclo de vida de MediaSession y diseñar una estrategia compatible con Media3 1.4.1 para mostrar canción/artista/carátula de fuentes ICY y polling externo sin reiniciar el flujo. No se ha cambiado aún esta ruta.

Fuentes de versión: código fuente de Media3 1.4.1 en `DefaultMediaNotificationProvider.java`, `MediaNotification.java` y `MediaSessionService.java`; API oficial de MediaSessionService y MediaNotification.Provider.


## Continuidad 18-12-2026 — concurrencia de catálogo y metadatos

Revisión estática adicional de MainActivity.java encontró que las respuestas tardías del catálogo podían reemplazar los resultados de una búsqueda posterior; los cambios de calidad no reiniciaban el polling de canción; la resolución de URL no reiniciaba ese polling; las consultas de carátulas podían terminar fuera de orden; y el endpoint de estado forzaba HTTPS aunque la señal fuese HTTP. Se corrigió con contadores de generación para búsquedas y carátulas, reinicio del polling al cambiar de señal/calidad, salida del polling ligada a la URL efectiva exacta y uso del protocolo original para consultar status-json/currentsong. La carga de variantes ahora rechaza resultados de selecciones antiguas sin descartar las variantes de la emisora cuando solo cambia su URL resuelta.

Commits de esta tanda: a5e507f, 8053e66, 97708ec. Verificación: archivo releído desde GitHub y revisión estática de las guardas; no se compiló ni se ejecutó en el Xiaomi.

## Notificación: confirmación contra Media3 1.4.1

Se inspeccionó el código fuente de la etiqueta 1.4.1. MediaSessionService ofrece triggerNotificationUpdate() y setMediaNotificationProvider(); DefaultMediaNotificationProvider toma título, texto y carátula de Player.getMediaMetadata() y usa el ID 1001 por defecto. OndaRadio también publica una notificación manual con ID 1001. notifySong() solo cambia campos internos y no publica metadatos del Player, por lo que la notificación predeterminada no recibe la canción actual desde el polling externo. Esto confirma una competencia potencial por el mismo ID entre notificación manual y la gestionada por MediaSessionService.

Pendiente: retirar la duplicidad mediante una sola ruta MediaSession y diseñar una forma de presentar metadatos ICY/polling sin sustituir el MediaItem activo ni reiniciar el stream. No se ha modificado esta parte todavía.


## SomaFM: causa adicional encontrada en la ruta ICY/polling — 18-12-2026

La inspección del flujo de selección mostró un defecto concreto que podía afectar especialmente a SomaFM:

- MainActivity iniciaba IcyReader y el polling de canción inmediatamente con la URL recibida del catálogo. Para SomaFM esa URL es una playlist .pls, no la señal de audio.
- La resolución de playlist ocurre en un hilo separado y luego sendPlay() recibe la URL directa; antes de esta corrección, no se reiniciaban necesariamente los lectores con esa URL final.
- El polling de SomaFM extraía el primer segmento de ruta completo como ID. En una URL directa como /u80s-128-mp3, intentaba buscar el canal con el ID u80s-128-mp3, cuando el ID real del canal es u80s.

Correcciones guardadas en MainActivity.java:
- Los lectores ICY y el polling ahora se inician desde sendPlay(), después de resolver .pls/.m3u y solo si la URL es una señal directa.
- Si una playlist no pudo resolverse, no se conecta el lector de metadatos a ese archivo de playlist.
- Cuando PlaybackService cambia a otra variante, onMediaItemTransition sincroniza la URL real en la UI y reinicia los lectores de metadatos para esa variante.
- Para SomaFM se elimina el sufijo de bitrate/formato (-32/-64/-128/-256 + mp3/aac) antes de consultar channels.json.

Fuentes oficiales consultadas: la página de enlaces directos de Underground 80s indica que las playlists PLS/M3U son las opciones permanentes recomendadas y enumera los enlaces directos MP3/AAC de cada servidor. La página del canal muestra el tema actual y su descripción musical. Esto respalda conservar la playlist oficial como primera opción y usar los directos solo como alternativas. No demuestra todavía que OndaRadio reproduzca la emisora: eso requiere prueba en el teléfono.

Verificación: revisión estática de los caminos playStation → playInternal → resolver PLS → sendPlay → lectores ICY/polling, además de la sincronización de cambios de variante. No se compiló ni se probó audio real.


## MediaSession: notificación única con metadatos externos — implementación guardada, sin validar

Se implementó una primera arquitectura unificada compatible con la etiqueta exacta Media3 1.4.1:

- PlaybackService instala un `MediaNotification.Provider` propio en `onCreate()`.
- El proveedor genera una notificación MediaStyle con acción Play/Pause, contenido público y el ID 1001 que usa el gestor de Media3.
- Se eliminó la notificación manual `startForegroundNotification()`; el ciclo foreground/background queda en manos de MediaSessionService y su gestor, no de una segunda llamada manual a `startForeground()`.
- Se añadió `ACTION_UPDATE_METADATA` para que MainActivity envíe título, artista/subtítulo y URL de carátula al servicio sin sustituir el MediaItem de radio.
- El servicio mantiene los metadatos externos y descarga la carátula fuera del hilo principal; la generación de la descarga impide que una imagen vieja sustituya la actual.
- La estación y sus variantes transfieren favicon para disponer de imagen inicial; cuando llega una canción, la carátula del tema puede reemplazarla.
- Se añadió una protección de API: NotificationChannel solo se crea en Android 8.0/API 26 o superior.

Importante: esta implementación usa las firmas de MediaNotification.Provider de Media3 1.4.1, no la interfaz de versiones posteriores. La notificación propia usa los metadatos ICY/polling; todavía falta verificar si la metadata que reciben Android Auto, dispositivos Bluetooth y otros controladores externos refleja también canción/artista, porque esos clientes consultan los metadatos del Player/MediaSession y no necesariamente el texto personalizado del proveedor.

Estado: código guardado y releído; no se compiló, no se ejecutó en Android 12 y no se comprobó notificación, pantalla bloqueada ni foreground handling. No declarar terminado hasta validarlo.


## Web: limpieza y corrección de metadatos para playlists SomaFM

Se retiró la función de compatibilidad somaIceUrl() que todavía fabricaba un host ice1.somafm.com, aunque no se utilizaba. La web ahora conserva las URLs exactas que llegan desde channels.json y no construye hosts SomaFM.

Se corrigió el seguimiento de metadatos en el monolito web:
- La estación guarda una URL específica de metadatos y un estado pending mientras se resuelve una playlist.
- El polling no consulta una URL .pls/.m3u como si fuera la señal de audio.
- Al resolver la playlist se asocia el polling con el stream directo; si el reproductor ya está sonando desde esa playlist, se actualizan los lectores sin reiniciar el audio.
- El lector ICY solo se cambia a la URL resuelta cuando esa URL corresponde al stream realmente elegido; no se conecta a una variante alternativa de un stream directo que ya estaba sonando.
- El ID SomaFM se normaliza para eliminar extensiones PLS/M3U y sufijos de bitrate/formato de los streams directos.
- El cambio de calidad reinicia el lector ICY y resuelve playlists antes de volver a sondear la canción.

Commits de web de esta tanda: 122ede8, 4f779c3 y b78567c. Estado: código guardado y revisado estáticamente. No se ejecutó navegador, no se probó CORS ni reproducción y no se desplegó.


Ajuste adicional del proveedor: la MediaSession ahora define explícitamente un PendingIntent de sesión hacia MainActivity mediante Builder.setSessionActivity(). Sin esto, la notificación personalizada podía no abrir la app al tocar su contenido. El cambio está guardado, pero requiere validación en dispositivo.


## Revisión posterior: EQ inicialización, carreras de carátulas y primera PWA offline

### EQ Android
La pantalla EqualizerActivity leía las bandas personalizadas de SharedPreferences, pero inmediatamente seleccionaba el preset Plano. El callback del Spinner podía sustituir los valores recuperados sin que el usuario eligiera nada. Se corrigió para iniciar en Personalizado y omitir el evento inicial. Commit e4ebc7f.

El servicio usa DynamicsProcessing (Android 9/API 28+) con diez bandas post-EQ vinculadas a la sesión de audio; esto es un EQ gráfico, no un motor paramétrico OPRA. Persistencia de valores está implementada en PlaybackService. Falta validar que el efecto esté realmente insertado en la ruta audible del ExoPlayer, que el ID de sesión sea correcto en todos los codecs/salidas y que no haya clipping. No se marca EQ como terminado.

### Carátulas
setArt() tenía una descarga en segundo plano que podía completar después de cambiar de estación y pintar una carátula antigua. Ahora valida artworkGeneration y URL contra favicon/caratula de la estación actual. downloadBitmap() cierra la conexión HTTP y decodifica con muestreo 2 para reducir presión de memoria. Commit 45a7729. Pendiente prueba con cambios rápidos y URLs lentas.

### Primera capa PWA
Se creó sw.js y se registró desde index.html. La caché tiene versión, precachea shell (./, index.html, manifest), usa network-first para navegación y cache-first solo para recursos estáticos del mismo origen. No intercepta solicitudes de audio/medios, streams ni JSON/API. Commits c7f3451 y 7ed4a98.

Esta es una primera capa de shell offline, no la PWA completa: todavía faltan probar instalación/actualización/offline en Chrome, asegurar compatibilidad de scope en GitHub Pages, migrar módulos y comprobar que los datos locales/favoritos funcionan sin red. No se ha desplegado.


## Revisión adicional de playlists y metadata pública MediaSession

### PLS/M3U y HLS
Se encontró una contradicción importante: aunque el flujo de reproducción decía no enviar PLS/M3U a ExoPlayer, el resolvedor devolvía la propia URL de playlist cuando fallaba la descarga o el parseo. MainActivity podía terminar enviándola al reproductor. Se corrigió: fallos de descarga, lista vacía o playlist anidada sin resolver ahora devuelven null y la UI informa el fallo sin reproducir la playlist. También se cierra HttpURLConnection al leer listas. Commits bd60589 y 715f037.

Se detectó además que el resolvedor Android incluía .m3u8 en el patrón de playlist; eso podía convertir un manifiesto HLS en una URL de segmento. Ahora solo PLS/M3U se aplanan; .m3u8 queda intacto para Media3. Commit 445a438. La web aplica la misma regla y rechaza PLS/M3U sin resolver en vez de intentar reproducirlos. Commit a5acc24.

### Metadata pública de MediaSession
Se corrigió la diferencia entre el texto de la notificación y los metadatos consultados por Bluetooth/controles externos: PlaybackService ahora actualiza title, displayTitle, artist y artworkUri del MediaItem actual con replaceMediaItem en el mismo índice y conservando la URI. Media3 documenta que reemplazar el elemento actual con el mismo URL y solo cambiar metadata puede continuar sin interrumpir el audio y conservar el MediaSource. No se usa setMediaItem ni se solicita prepare() de nuevo. Commit bc10fcd.

Referencia técnica: documentación oficial ExoPlayer/Player de replaceMediaItem y MediaItem/MediaMetadata buildUpon. La documentación indica que el reemplazo compatible del item actual no interrumpe la reproducción cuando solo cambia metadata. Esto sustenta el diseño, pero no sustituye prueba real.

Estado: cambios guardados; no compilados ni ejecutados. Pendiente confirmar en Android 12 que el stream no se reinicia, que la sesión externa recibe la canción/artista y que el artwork llega correctamente.

## Recuperación al volver la conectividad

PlaybackService ahora registra un ConnectivityManager.NetworkCallback (default network en API 24+, NetworkRequest con INTERNET en API 23). Al llegar una red, solo reinicia desde la primera variante cuando existe una estación, playWhenReady sigue activo y el Player mantiene un error. No debe reactivar una reproducción pausada manualmente. El callback se desregistra en onDestroy y el manifiesto declara ACCESS_NETWORK_STATE. Commits 2e6fe28 y 13bb1cf.

Limitaciones: no detecta por sí mismo un stream congelado mientras el Player informa que sigue reproduciendo; no fuerza reintento si la red cambia pero no se dispara onAvailable; no se ha probado con Wi-Fi/datos, pérdida prolongada, VPN ni Android 12. Revisar en dispositivo para evitar reintentos no deseados.

## Historial local Android

Se añadió persistencia de las últimas 50 emisoras en SharedPreferences y una HistoryActivity con reproducción al tocar y opción para borrar. La entrada se registra al seleccionar una emisora admitida, conserva URL/UUID/metadatos necesarios y se deduplica por UUID o URL. La MainActivity recibe una acción interna para reanudar desde Historial. Commits e85e7db, c8838f4 y 9687f69.

Estado: código revisado estáticamente, no compilado ni probado. Falta validar recreación de MainActivity, navegación CLEAR_TOP/SINGLE_TOP, datos antiguos o incompletos y persistencia tras reinicio.


## DSP paramétrico y navegador OPRA: implementación en la rama

Se implementó un procesador de audio `ParametricEqAudioProcessor` basado en `BaseAudioProcessor` de Media3 y se inyectó en el AudioSink personalizado de PlaybackService mediante DefaultRenderersFactory. La configuración se puede actualizar mientras la radio sigue en reproducción; el procesador reconstruye coeficientes cuando cambia el perfil o el formato PCM.

Filtros:
- peak_dip
- low_shelf / high_shelf (Q de OPRA)
- low_pass / high_pass con pendientes OPRA de 6, 12, 18, 24, 30 y 36 dB/oct mediante secciones Butterworth
- band_pass / band_stop

El motor admite PCM lineal 8/16/24/32 bits y float, endianess little/big. Los valores de entrada se limitan a rangos seguros y la salida se limita a [-1,1]; el preamp debe reducirse cuando hay boosts para evitar clipping. El procesamiento de Media3 aplica a PCM, no a passthrough/offload. El modo paramétrico y DynamicsProcessing gráfico se excluyen para evitar procesar dos veces el audio. El EQ gráfico se mantiene en API 28+; el paramétrico no depende de DynamicsProcessing.

UI:
- ParametricEqActivity permite hasta 16 bandas editables, preamp y guardado.
- OpraProfilesActivity descarga manualmente JSONL desde el espejo OPRA, guarda una copia privada, crea índices de marcas/modelos y busca perfiles por texto. Cada perfil conserva autor, detalles, fuente, producto y referencia OPRA. Se muestra el logo/atribución y enlace al proyecto. No se descarga la base al iniciar la app.
- Los datos de OPRA son CC BY-SA 4.0; código OPRA MIT. El navegador muestra autor y enlace al repositorio y mantiene atribución del perfil. Las modificaciones/redistribuciones de datos deben respetar ShareAlike.

Se añadieron tests JUnit de bypass, peak gain, preamp sin bandas y low-pass 24 dB/oct. No ejecutados aún. Pendiente verificar que el espejo HTTPS responde en Android, schema completo de perfiles, filtros reales, CPU/latencia, clipping y respuesta audible. No se ha compilado ni probado en el dispositivo. No declarar DSP listo hasta pruebas.

## Temporizador de sueño Android

Se añadió un temporizador con opciones 15/30/45/60/90/120 minutos y desactivación desde el panel del reproductor. PlaybackService persiste un deadline en SharedPreferences, programa un callback en su Handler, restaura el tiempo restante al crearse y pausa ExoPlayer al vencer. La UI muestra el tiempo seleccionado/restante. Commits c74a2fe, 1eef47d y 7d2f229.

Limitación conocida: el callback depende de que el servicio/proceso permanezca activo; no se implementó AlarmManager/alarma exacta independiente ni fade-out. Pendiente probar con pantalla apagada, servicio foreground, app cerrada y reinicio del servicio.

## Canciones guardadas Android

El corazón del reproductor dejó de ser un toast y ahora alterna guardar/quitar una canción identificada por artista+título. Persiste hasta 200 elementos en SharedPreferences, con nombre de emisora y datos suficientes para volver a sintonizar la señal en directo. SavedSongsActivity muestra la biblioteca, permite quitar individualmente o borrar todo; Historial enlaza a esa pantalla. No se descarga el archivo musical ni se promete reproducción bajo demanda: la acción abre la emisora en directo. Commits 0e32cf2, aca736d, 958468a, 44bff87, 28072c7 y 665fbac.

Pendiente validar persistencia, duplicados, metadatos incompletos y volver a sintonizar tras reinicio.

## Ajustes de calidad Android

La preferencia `or_bestq` se leía y afectaba la selección inicial, pero no existía control de usuario. Se añadió botón Ajustes y diálogo para activar/desactivar selección automática de la variante de mayor calidad, persistiendo el valor. La selección manual sigue disponible. Commit 2c5d6a5. Pendiente validar el comportamiento cuando la lista de variantes llega después de la primera reproducción.

## Modularización web: parser PLS/M3U extraído y probado

Se extrajo el parser puro a `playlist-resolver.js`, con API para parsear PLS/M3U y distinguir HLS `.m3u8`. La web lo carga antes del script principal y delega en él desde `parsePlaylistText`. El parser ordena FileN, conserva TitleN y EXTINF, resuelve rutas relativas, y rechaza entradas vacías, con espacios o protocolos distintos de HTTP/HTTPS. Commits 4fbd6b6 y efb9643.

Se añadió package.json (sin dependencias) y Node test runner. Ejecución local del módulo/parser: 4/4 tests pasaron. Los tests cubren PLS, M3U, entradas inválidas y HLS. No se ejecutó aún la suite completa npm test ni navegador/Chrome; el test local se hizo sobre una copia de trabajo del módulo de la rama.

## HLS y lector de metadatos web

La web marcaba `.m3u8` como playlist pendiente, aunque el resolvedor ya lo conserva intacto para HLS. Eso podía dejar el lector/polling de metadatos esperando una resolución que nunca iba a cambiar la URL. Se corrigió el flag para reservarlo a PLS/M3U; HLS inicia el flujo de metadata sobre la URL del manifiesto. Commits 660899c y 74f2b1a. Falta validación en Chrome con emisoras HLS reales.

## Resultado de CI web

GitHub Actions `OndaRadio web tests` finalizó con `success` para el commit `9793806a` (run 8). El workflow ejecutó `npm test` con Node 22. Esto valida la suite JavaScript de política y playlists en ese commit; no valida el navegador real, el service worker, Android, Gradle ni reproducción de audio. Los cambios posteriores deben volver a pasar el workflow.

- OPRA downloader: el espejo HTTPS es la fuente primaria; si no responde, usa GitHub raw solo como respaldo excepcional. Antes de reemplazar caché valida que la primera línea sea un registro JSONL con `type` y `data`; el cambio de archivo conserva la base anterior si falla la sustitución. Commit `465be8b1`, `a2814e68`. La URL HTTPS debe confirmarse en dispositivo.

## Watchdog de stream congelado Android

Se añadió un watchdog de BUFFERING: si Player permanece en `STATE_BUFFERING` durante 30 s mientras `playWhenReady` sigue activo, intenta hasta dos recuperaciones usando la siguiente variante o reintentando la misma URL. Si continúa sin datos, detiene el Player y avisa. Se cancela en READY/IDLE, selección nueva y errores. Commit 380ddbd.

Limitación: el umbral de 30 s puede ser agresivo en redes lentas o HLS con manifiestos/segmentos tardíos. Debe medirse en Wi-Fi/datos y ajustar; no detecta todos los casos en que el Player dice estar READY pero el audio queda congelado.

- Recuperación manual: si una señal queda en error o el watchdog la detiene (Player IDLE/ENDED), el botón Play vuelve a enviar la emisora completa en vez de llamar `play()` sobre una sesión detenida. Commit `89ee516`. Pendiente prueba en teléfono.

- Notificaciones Android 13+: se declaró POST_NOTIFICATIONS y MainActivity solicita permiso al abrirse; si se deniega, informa que los controles de radio pueden no aparecer en la bandeja. En Android 12 no solicita permiso. Commits `0dcd9ff`, `87da97f`. Pendiente probar permisos concedidos/denegados en API 33+.

- Android ContentPolicy: añadí pruebas JUnit para admisión por géneros musicales, rechazo por metadatos religiosos aunque también indiquen música, exclusión de noticias/deportes/talk/podcast, normalización de acentos y límites de palabras. Archivo `ContentPolicyTest.java`. Pendiente ejecutar con Gradle cuando comience la compilación.

- Android RadioBrowserRepository: parser PLS/M3U endurecido. Ordena `FileN`, admite URLs relativas M3U, ignora comentarios/EXTINF, rechaza espacios y esquemas distintos de HTTP(S), y `absolutize` ya no devuelve entradas inválidas como si fueran URLs. Se hicieron package-private dos helpers y se añadieron tres tests JUnit. Commits `ab0e3156`, `49f04162`. Pendiente ejecutar Gradle.

- Hallazgo crítico PLS Android: `getTextFromStream()` concatenaba todas las líneas sin separadores, por lo que `File1=...`, `File2=...` podían quedar unidos y el parser no detectar entradas. Ahora conserva `\n` entre líneas antes del parseo. Commit `8b715ce1`. Pendiente probar con playlists reales SomaFM y otras fuentes.

- CI web repetida: workflow `OndaRadio web tests` terminó `success` en run 46 sobre commit `4b948c63`, después de las correcciones del parser. Los tests JS de política y PLS/M3U pasan en Node 22. Los tests JUnit Android siguen pendientes de Gradle.

- EQ paramétrico visual: se añadió `EqCurveView`, con eje logarítmico 20 Hz–20 kHz, escala aproximada −24 a +12 dB, curva total, marcadores de bandas y actualización al editar tipo/frecuencia/ganancia/Q/pendiente/preamp o activar el modo. El modelo de respuesta precalcula coeficientes para no reconstruir filtros en cada frame. Commits `71e033db`, `a280b3e9`, `94ae7d2c`, `b1017786`, `a6fbdb74`. Pendiente validar visualmente y medir rendimiento.

- Service Worker: se incrementó caché shell a `v2` y se añadieron `content-policy.js` y `playlist-resolver.js` al precache. Esto evita que clientes PWA mantengan el parser antiguo tras una actualización y permite cargar los módulos en la primera visita offline después de instalar el shell. Commit `c3b6aa79`. Pendiente probar instalación/actualización/offline en Chrome Android.

- CI web más reciente: run 69 (`OndaRadio web tests`) terminó `success` en commit `23caff66`; el workflow ahora también ejecuta `node --check` para `content-policy.js`, `playlist-resolver.js` y `sw.js` antes de `node --test`. No incluye Gradle ni APK.

- SomaFM: la página oficial de Underground 80s publica como enlaces permanentes `https://somafm.com/u80s.pls` y `https://somafm.com/m3u/u80s.m3u`; recomienda PLS/M3U y advierte que los servidores directos pueden cambiar. Por eso el reproductor conserva la playlist como fuente primaria y no fija hosts `iceN` en el código. Referencia: https://somafm.com/u80s/directstreamlinks.html y https://somafm.com/listen/sonoscustom.html. Pendiente validar reproducción real tras el arreglo de saltos de línea.

## Primera compilación Android completada

- Workflow `Build OndaRadio APK`, run 16, commit `de679e1c`: `:app:testDebugUnitTest` y `:app:assembleDebug` terminaron correctamente; `Upload APK` también terminó correctamente.
- Artifact: `OndaRadio-debug-apk` (ID `17255218497`), ZIP de 6,148,384 bytes; contiene `app-debug.apk` de 6,485,589 bytes. SHA-256 del APK: `0d76640ad13f7fed210a8f637ade49055ed3f5dacab6f043671b105e0b41fe4e`.
- CI web run 82 en el mismo commit también terminó `success`.
- Esto confirma compilación y tests unitarios en GitHub Actions, no funcionamiento en un teléfono. Pendiente instalar en Xiaomi Mi 10T Pro y validar reproducción, SomaFM, notificación, pantalla apagada, Bluetooth/llamadas, temporizador y EQ con audio real.

## Avance de reconstrucción web — modelo canónico de emisoras (18-12-2026)

Se creó `station-model.js` como primera pieza del dominio de catálogo. Normaliza emisoras de Radio Browser, laut.fm, SomaFM y favoritos a un contrato común sin eliminar los campos originales que el reproductor todavía utiliza: `stationuuid`, `name`, `url`, `url_resolved`, `streamUrl`, `homepage`, `favicon`, `tags`, `country`, `countrycode`, `language`, `codec`, `bitrate`, `hls` y `source`.

La función `isPlayableStation()` exige una URL HTTP(S) y aplica `OndaContentPolicy.isAllowedMusicStation()`. El monolito web ya carga el módulo y lo usa en el límite de catálogo, en favoritos y antes de reproducir; por tanto, no es solo un módulo aislado. `sw.js` incluye el nuevo archivo en el precache del shell. Se añadieron cuatro tests Node para normalización, identificación de SomaFM, admisión/rechazo y registros inválidos. `package.json` ejecuta `node --check station-model.js` y la suite `node --test`.

Commits de esta etapa: `a1ec937a` (módulo), `ccd31998` (tests), `f7f2933e` (integración web), `837743da` (precache PWA) y `a219e16a` (CI syntax check). El workflow web para `a219e16a` fue observado en estado `queued`; todavía no declarar los tests aprobados hasta obtener su conclusión final.

Limitación: este paso normaliza el modelo y centraliza la admisión, pero aún no separa el catálogo completo ni el motor de reproducción del `index.html`. No se ha probado en navegador ni en GitHub Pages.

## Servicio de catálogo desacoplado — 18-12-2026

Se añadió `catalog-service.js` y se integró en `index.html`. La función `loadCatalog()` recibe las funciones de consulta primaria y fallback por inyección, aplica reintentos configurables, normaliza con `station-model.js` y filtra mediante la política musical central. Devuelve fuente y emisoras para que la UI solo presente resultados. La carga de Radio Browser, los reintentos y el cambio a fuentes alternativas dejaron de estar escritos directamente dentro de la función de interfaz `load()`.

Se añadieron cinco pruebas Node: respuesta primaria, reintento, fallback después de fallo, rechazo de emisoras no musicales/no verificadas y conservación del comportamiento cuando la respuesta primaria es una lista vacía. Se añadió comprobación `node --check catalog-service.js` a `npm test`, y el Service Worker precachea el módulo.

Commits: `e8a4d855` (servicio), `45cda9fb` (tests), `607f4343` (integración), `3391e119` (precache), `532b3c40` (configuración CI). GitHub Actions run 100 para el commit `532b3c40` quedó en estado `queued` al actualizar este documento; esperar resultado antes de marcarlo aprobado.

Pendiente: probar endpoints reales Radio Browser/laut.fm/SomaFM en navegador, comprobar compatibilidad CORS/audio en Chrome Android, completar la extracción de la máquina de modos/HLS y validar restauración de estado. Los adaptadores alternativos, el almacenamiento JSON y el repositorio de favoritos/historial/estado ya están extraídos e integrados.

### Resultado posterior de CI

La ejecución GitHub Actions **run 100** para el commit `532b3c40` terminó `success`. El job `node-tests` y su paso `Run web and policy tests` terminaron correctamente. Esto valida los chequeos de sintaxis configurados y los tests Node, incluidos los cinco casos de `catalog-service.test.js` y los cuatro de `station-model.test.js`. No valida todavía el navegador, las APIs externas ni la reproducción real.


## Auditoría de continuidad — 2026-12-18 (rama de trabajo)

### Android: observaciones verificadas en código
- `MainActivity` crea y libera un `MediaController` siguiendo `onStart/onStop`; escucha cambios de estado y transiciones de MediaItem.
- Al cambiar de URL activa por variante, la UI actualiza la emisora y reinicia los lectores ICY/polling con protección por generación.
- `PlaybackService` conserva la MediaSession/ExoPlayer, activa reproducción automática con `setPlayWhenReady(true)` y publica metadata reemplazando el MediaItem actual.
- Se mantiene la corrección previa que evita sobrescribir el título ICY en `STATE_READY`.
- Riesgo pendiente de prueba: resolución en segundo plano y arranque inicial pueden solaparse mientras el MediaController aún no informa `isPlaying()`. No se cambia el flujo Android hasta poder probar el caso en dispositivo y confirmar la semántica de buffering/MediaItem.

### Modularización web completada en esta etapa
- `station-adapters.js`: adapta laut.fm y SomaFM a un modelo común; preserva las URLs oficiales PLS de SomaFM y aplica búsqueda y política musical, sin inventar filtros de país/género que los proveedores no soportan.
- `state-store.js`: extrae la persistencia JSON de localStorage con manejo seguro de errores.
- `web-playback-engine.js`: encapsula creación, configuración, eventos, arranque y liberación de intentos de audio directo.
- `index.html` consume los tres módulos; `sw.js` precachea los archivos y usa shell v3.
- Tests nuevos: adaptadores, almacenamiento y motor directo. La CI debe confirmar su resultado antes de considerar este bloque validado.

### Límites de validación
Los tests automatizados no demuestran CORS real, respuesta de APIs externas, reproducción audible, recuperación HLS ni comportamiento en Android físico. Esas comprobaciones siguen pendientes.

## Continuidad técnica — cuatro tareas adicionales (18-12-2026)

### 1. Carrera de selección en la reproducción web corregida
Se detectó que playStation() iniciaba en paralelo la resolución GetRealLink/PLS-M3U y la reproducción inmediata. Si el usuario seleccionaba otra emisora mientras la primera resolución seguía pendiente, el resultado antiguo todavía podía modificar la lista de variantes o intentar cambiar la señal. Se añadió stationSelectionGeneration: cada selección válida recibe una generación y los resultados asíncronos antiguos se descartan después de las esperas de red y antes de aplicar cambios. Commit 07d5e751.

### 2. Descubrimiento de variantes protegido
La búsqueda de variantes Radio Browser/Icecast también escribía en el estado global siblingList cuando terminaba, sin comprobar si seguía siendo la emisora seleccionada. loadVariants(st, selection) ahora acepta el token de selección y comprueba su vigencia después de cada operación asíncrona y antes de publicar el resultado. Las llamadas manuales existentes siguen funcionando sin token. Commit 5a77aedc.

Alcance: evita que respuestas tardías de una emisora A contaminen el estado de la emisora B. No cambia señales, orden de modos, tiempos de reintento ni reglas de calidad. Falta una prueba automatizada específica de cambio rápido entre emisoras y validación manual en Chrome Android.

### 3. Contrato de persistencia revisado
Se revisaron los diez puntos de uso directo de store.get/set en index.html: preferencias de calidad, bot, favoritos, ecualizador, visualización y gustos. state-store.js conserva exactamente los métodos get, set y remove, por lo que las llamadas antiguas siguen siendo compatibles; favoritos/historial/snapshot usan además station-state.js. No se encontró una llamada a un método eliminado ni se cambió el formato de las claves existentes. Pendiente probar datos reales de localStorage en navegador y migraciones de versiones antiguas.

### 4. Revisión Android y separación de fuentes
Se releyeron los puntos críticos de PlaybackService y MainActivity: conexión/liberación de MediaController, transición de MediaItem, playUrl(), notifySong() y reemplazo de metadata. Se mantiene la decisión de no tocar el código Android hasta confirmar en dispositivo la semántica de replaceMediaItem() durante una emisión y comprobar que no provoca transiciones o reinicios de los lectores ICY. La separación de fuentes sigue incompleta: laut.fm/SomaFM están en station-adapters.js, mientras Radio Browser todavía se consulta desde el servicio de catálogo y funciones de index.html. El próximo paso arquitectónico es extraer el adaptador Radio Browser sin alterar consulta, filtros, espejos ni orden actual.

### Validación de esta etapa
Los commits de corrección están en la rama de trabajo; no se ha compilado APK, no se ha publicado Pages y main permanece intacta. La suite CI debe ejecutarse sobre el nuevo HEAD. Node no sustituye la prueba de cambio rápido, CORS, HLS, audio real o validación Android física.

## Adaptador Radio Browser extraído — 18-12-2026

Se creó radio-browser-adapter.js para encapsular el proveedor principal: descubrimiento de espejos, sondeo de disponibilidad, persistencia de espejos vivos/muertos, petición JSON con reintentos y caché de resolución /url/{stationuuid}. El módulo recibe fetch y storage por inyección, por lo que se puede probar sin navegador ni red real.

index.html ahora consume el adaptador para las peticiones de catálogo, países, búsqueda de calidades y resolución de URL real. Se retiraron del monolito las variables y funciones de gestión de espejos (bases, mpdAlive36/mpdDead36, mpdProbe36, refreshMirrors36 y caché de GetRealLink). Se conserva la cascada de espejos conocidos y los tiempos/reintentos anteriores. El Service Worker precachea el nuevo módulo.

Se añadieron cuatro tests para restauración de espejos, refresco y persistencia, petición al siguiente espejo tras un fallo y caché de GetRealLink. package.json incluye el chequeo de sintaxis del adaptador. Commits de esta extracción: e1fb28ff (módulo), 9a55544e (tests), ee1fdd91 (integración web), a204884b (precache), 9e81e7ea (CI syntax check).

Pendiente: esperar CI del HEAD actualizado y validar en navegador con Radio Browser real. La extracción no demuestra disponibilidad real de cada espejo, CORS ni calidad de las respuestas; tampoco extrae todavía la composición de consultas de catálogo, que permanece en index.html/catalog-service.js.
## Endurecimiento adicional de cambios de emisora — 18-12-2026

Al revisar la ruta completa de reproducción apareció una segunda carrera que no cubría el guard de playStation(): playWithModes39() podía seguir resolviendo una playlist PLS/M3U después de que el usuario ya hubiera cambiado de emisora. Ahora recibe el token de selección, crea uno nuevo para llamadas independientes y descarta tanto resultados como errores tardíos si la selección ya cambió. playStation() y switchQuality() propagan sus tokens. Commit c0b72415 y 74174d9f.

También se protegió el botón de recarga de variantes para que una búsqueda iniciada desde una emisora anterior no vuelva a publicar resultados ni modifique la UI después de cambiar a otra. Commit c574431d.

Se detectó y corrigió un carácter de control (backspace) accidental dentro de una expresión regular de detección de bitrate de URLs alternas; se reemplazó por el límite de palabra regular \b. Commit 6ea4b0f3.

Validación: CI web run 50372371663 terminó success para 74174d9f; run 50372416283 está en cola para c574431d. La corrección posterior 6ea4b0f3 todavía requiere CI. No se ha hecho prueba real de cambio rápido/playlist en Chrome.

## Actualización de revisión web — 18-12-2026

- Nuevo módulo `playback-recovery.js`: clasificación de errores, modos de reproducción Direct/HLS y decisión de recuperación extraídos del monolito.
- Nuevas pruebas `tests/playback-recovery.test.js`: errores de Media/Play, modos directos, HLS + alternativa HTTPS y límites/orden de recuperación.
- `index.html` delega las reglas puras al módulo; el ciclo de vida de audio/HLS y el resolver PLS/M3U continúan dentro del script principal.
- `package.json` valida la sintaxis del nuevo módulo y `sw.js` lo precachea.

Estado: extracción parcial revisada por código; pendiente resultado CI del último commit y pruebas reales en navegador. La interfaz Poweramp/RadioDroid todavía no se ha reconstruido y la web no está lista para compilar/publicar como versión final.


## Revisión de interfaz y compilación web — 18-12-2026

- Se añadió navegación web Explorar/Favoritos/Recientes y se conectó con catálogo, favoritos persistentes e historial local.
- Se mantuvo el reproductor compacto y completo separado de las secciones de catálogo.
- Se corrigió el bloque de recarga de calidades, que tenía una llave de cierre ausente en el script inline.
- El empaquetador `build:web` valida sintaxis de scripts inline y recursos locales antes de copiar a `dist/`.
- Pruebas añadidas en `tests/web-shell.test.js`; resultado CI pendiente sobre el HEAD de esta actualización.
- No se publicó GitHub Pages y no se modificó `main`.

Pendiente: verificar CI final, completar extracción del coordinador HLS/Direct, mejorar pantallas y detalles visuales, probar catálogo/streams reales y service worker en Chrome Android.


## Validación de navegación y paquete web — 18-12-2026

- Navegación añadida: Explorar/Favoritos/Recientes; favoritos e historial usan persistencia local existente.
- Se corrigió una llave de cierre ausente en el manejador de recarga de calidades. El chequeo nuevo de scripts inline la detectó; ambos scripts inline pasan ahora el parser.
- Build estático comprueba scripts inline y recursos locales antes de generar `dist/`.
- Service Worker actualizado a `ondaradio-shell-v4`, con icono Apple precargado.
- CI run `50376136325`: success; tests y build success. Artefacto `ondaradio-web-preview-5a7577fa7a318fa0dc42165050917f5ea87605d5`, 58,441 bytes, artifact ID `17260964869`.
- Rama de trabajo sigue separada de `main`; comparación actual: ahead 354, behind 0. No se publicó Pages.

Pendiente: pruebas visuales/funcionales en Chrome Android, audio real MP3/AAC/HLS, actualización/offline del Service Worker y terminar extracción del coordinador HLS/Direct.


## Extracción de consultas de catálogo — 18-12-2026

- Nuevo `catalog-query.js` con construcción pura de consultas Radio Browser.
- Integrado en `index.html`; se conserva el contrato de parámetros y modo topvote/search anterior.
- Tests `tests/catalog-query.test.js` para orden, país, género, búsqueda y codificación.
- Añadido al chequeo de sintaxis, al paquete estático y al precache PWA; caché actualizado a v5.
- Pendiente CI del HEAD y prueba de consulta real en Chrome Android.


Validación CI del módulo `catalog-query.js`: run `50376483531` success en commit `d7a45b124ef4e52096eb5ed2d7bd581676e89cea`; tests y build web correctos. Artefacto `ondaradio-web-preview-d7a45b124ef4e52096eb5ed2d7bd581676e89cea` (58,862 bytes; ID `17261602496`). No es validación de audio ni prueba en Chrome Android.
