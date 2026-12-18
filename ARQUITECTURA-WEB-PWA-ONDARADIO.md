# OndaRadio — arquitectura de reconstrucción Web/PWA

Fecha: 18 de diciembre de 2026  
Estado: diseño e inventario; no desplegado.

## 1. Auditoría de la web actual

La rama de trabajo contiene una web funcional en un único index.html de aproximadamente 127.5 KB y 1,652 líneas. Se detectaron 132 funciones JavaScript dentro del documento, una hoja de estilos grande inline y dos scripts externos más el script principal. El manifiesto PWA existe, pero no se encontró registro de Service Worker ni archivo de Service Worker. Por tanto, existe manifest e iconos, pero la estrategia offline/PWA todavía no está completa.

Funciones actuales que deben preservarse durante la reconstrucción:
- Directorio Radio Browser, espejos, fallback a laut.fm y SomaFM.
- Filtros de país, género, búsqueda, bitrate, codec y orden.
- Política de admisión musical y exclusión religiosa / hablada.
- Favoritos y listas guardadas.
- Reproductor mini y pantalla completa, controles, volumen y Media Session.
- Resolución de PLS/M3U anidadas, variantes de calidad y recuperación de errores.
- Metadatos ICY, SomaFM, Radio Paradise, laut.fm, Icecast y SHOUTcast.
- Búsqueda de carátulas, preview cuando existe, enlaces de búsqueda externos y flujo de Telegram.
- Temporizador, ecualizador gráfico, visualizador, balance/controles de audio disponibles.
- Exportación M3U, copiar enlaces y grabación cuando el navegador/servidor lo permite.
- Ajustes y persistencia local.

## 2. Estructura objetivo

Mantener GitHub Pages sin un paso de compilación obligatorio y conservar /index.html como punto de entrada. Convertirlo en un shell pequeño que carga módulos ES:

    /
      index.html
      manifest.webmanifest
      sw.js
      content-policy.js
      assets/
        icons/
        fonts/
      web/
        css/
          tokens.css
          layout.css
          components.css
          player.css
          equalizer.css
        js/
          app.js
          core/
            state.js
            events.js
            storage.js
            generations.js
            errors.js
          catalog/
            radio-browser.js
            laut-fm.js
            somafm.js
            catalog-service.js
            station-model.js
            content-policy.js
          playback/
            playback-engine.js
            playlist-resolver.js
            stream-variants.js
            recovery-policy.js
            audio-focus.js
            media-session.js
          metadata/
            icy-reader.js
            now-playing.js
            artwork-service.js
          equalizer/
            equalizer-engine.js
            graphic-eq.js
            parametric-eq.js
            profiles-repository.js
            opra-adapter.js
          features/
            favorites.js
            history.js
            sleep-timer.js
            recorder.js
            m3u-export.js
            telegram.js
          ui/
            explore-view.js
            station-card.js
            mini-player.js
            full-player.js
            equalizer-view.js
            settings-view.js
            dialogs.js
          utils/
            url.js
            format.js
            dom.js
      tests/
        content-policy.test.js
        playlist-resolver.test.js
        stream-variants.test.js
        metadata-races.test.js
        storage.test.js

## 3. Reglas de arquitectura

- El catálogo no reproduce audio directamente; solo entrega estaciones normalizadas.
- El motor de reproducción es la única pieza que controla Audio/HLS y conserva el estado de la señal activa.
- Un solo resolver transforma PLS/M3U/M3U8 en URL de audio y variantes verificadas.
- Los lectores ICY y los sondeos de API deben usar la URL directa real, nunca el archivo de playlist.
- Cada cambio de emisora, calidad y canción usa generaciones monotónicas para descartar respuestas asíncronas obsoletas.
- Media Session recibe título/artista/carátula actuales y los controles Play/Pause/Next/Previous deben reflejar acciones reales.
- El filtro musical se aplica a cada fuente, resultados alternativos, favoritos importados y reproducción directa. El catálogo no puede admitir emisoras que el reproductor rechaza.
- La persistencia se abstrae: IndexedDB para favoritos/historial/listas y caché de catálogo; localStorage solo para preferencias pequeñas.
- El reproductor no debe almacenar streams completos ni cachear audio en el Service Worker.
- La app debe ser usable con red lenta: timeouts, cancelación de peticiones, estados de carga y mensajes concretos.
- No usar innerHTML con nombres/descripciones sin escapar. Los metadatos externos se consideran datos no confiables.
- Mantener la compatibilidad con navegadores Android actuales y degradación explícita cuando HLS, Media Session o grabación no estén disponibles.

## 4. PWA y modo sin conexión

- Crear sw.js con versionado de caché y precache de shell: HTML, CSS, módulos JS, iconos y fuentes.
- Estrategia cache-first para recursos estáticos versionados; network-first con timeout para manifiesto de datos y endpoints de catálogo; nunca cachear streams de radio.
- La instalación debe funcionar desde HTTPS/GitHub Pages; mostrar un estado claro de actualización y permitir recarga segura cuando cambia el shell.
- Offline: abrir la interfaz, consultar favoritos/historial y perfiles EQ ya descargados. No prometer reproducción de radio sin Internet.
- Añadir un indicador de estado offline/online y reintento manual.
- Revisar manifest, start_url, scope, iconos maskable y colores antes de publicar.

## 5. Contratos de datos

### Station
id, source, name, streamUrl, resolvedUrl, homepage, favicon, tags, country, countryCode, language, codec, bitrate, hls, lastCheck, variants[].

### NowPlaying
stationId, streamUrl, title, artist, album?, artworkUrl?, source, updatedAt.

### StreamVariant
url, codec?, bitrate?, source, verifiedAt?, priority.

Los nombres de propiedades serán únicos en todos los módulos. Se eliminarán campos ambiguos como url, url_resolved y streamUrl coexistiendo sin un contrato.

## 6. Plan de migración sin romper la web

1. Congelar inventario de funciones y comportamiento actual.
2. Extraer pruebas de la política y del resolver de playlists.
3. Crear shell, tokens CSS, módulos core y modelo Station.
4. Migrar catálogo y filtros.
5. Migrar reproductor y resolver con pruebas de carreras.
6. Migrar metadatos, carátulas y Media Session.
7. Migrar EQ, temporizador, grabación, M3U y Telegram.
8. Implementar Service Worker y estrategia PWA.
9. Comparar cada flujo con la web actual y ejecutar pruebas en navegador móvil.
10. Sustituir el index.html monolítico solo después de pasar el checklist; conservar copia de reversión.

No borrar ni reemplazar la web actual antes de completar los pasos de comparación y pruebas.

## 7. Validación de aceptación

- Tocar una emisora inicia reproducción sin un segundo toque en Play.
- Cambiar emisora rápidamente nunca permite que una respuesta vieja cambie audio, canción o carátula.
- PLS/M3U/M3U8 se resuelven; cada variante se identifica y se puede probar de forma aislada.
- El sondeo de metadatos sigue el stream real después de resolver playlist o cambiar calidad.
- Play/Pause funciona en UI, notificación, pantalla bloqueada y teclado multimedia cuando el navegador lo permite.
- Los filtros musicales/religiosos son idénticos en web y Android.
- Favoritos/historial sobreviven a reinicio y quedan disponibles offline.
- El Service Worker actualiza recursos sin dejar módulos mezclados entre versiones.
- Grabación y preview se declaran disponibles solo cuando el navegador y la emisora lo permiten.
- No publicar hasta completar la validación de navegación, reproducción y PWA.

## 8. Hallazgos abiertos del monolito

- Se encontró una función somaIceUrl() de compatibilidad que aún construye un host ice1.somafm.com aunque el propio comentario indica que ya no se usa. No debe utilizarse ni generar servidores; debe eliminarse durante la migración.
- La función de polling web obtiene la URL de metadatos desde current.url_resolved || current.url. En estaciones cuya URL inicial es una playlist, hay que asegurar que el resolver registre la URL directa real para el sondeo y para ICY.
- La web mantiene varias responsabilidades dentro de playStation() y pollSong(); durante la migración se separarán y añadirán tokens de generación.
- El manifest existe, pero la auditoría no encontró Service Worker ni registro navigator.serviceWorker.

## Estado

Este documento define la estructura objetivo. No se han creado todavía módulos web ni Service Worker, y no se ha desplegado nada.


## 9. Implementación inicial del Service Worker (18-12-2026)

Se añadió `sw.js` y registro desde `index.html` bajo HTTPS. El SW usa caché versionada del shell, precachea `./`, `./index.html` y `./manifest.webmanifest`, hace network-first para navegación y cache-first solo para recursos estáticos del mismo origen (`script`, `style`, `image`, `font`). No intercepta solicitudes de audio/media, no cachea streams y no cachea respuestas JSON/API.

Commits: `c7f3451` y `7ed4a98`.

Estado: implementación estática guardada. Aún no se ha probado instalación PWA, primera carga, actualización de versión, modo avión, alcance en GitHub Pages ni reproducción de radio después de activar el SW. Por tanto, no declarar PWA offline terminada. La migración modular del monolito sigue pendiente.

## 10. Primer módulo JS extraído y tests Node

Se creó `playlist-resolver.js` como módulo puro reutilizable en navegador y CommonJS. `index.html` lo carga antes del script principal y delega el parseo PLS/M3U en él. El parser conserva títulos PLS/EXTINF, ordena FileN, resuelve URLs relativas y rechaza entradas malformadas/protocolos no HTTP(S). Los manifiestos HLS se identifican aparte y no se aplanan.

Se añadió `package.json` con `node --test tests/*.test.js` y `tests/playlist-resolver.test.js`. Prueba local del parser: 4/4 casos aprobados. Pendiente ejecutar toda la suite del repositorio y probar la web/PWA en navegador.

- Service Worker: se incrementó caché shell a `v2` y se añadieron `content-policy.js` y `playlist-resolver.js` al precache. Esto evita que clientes PWA mantengan el parser antiguo tras una actualización y permite cargar los módulos en la primera visita offline después de instalar el shell. Commit `c3b6aa79`. Pendiente probar instalación/actualización/offline en Chrome Android.

## Estado de implementación actualizado (18-12-2026)

El primer módulo de dominio ya está creado e integrado: `station-model.js`. La carga web, la selección de favoritos y el inicio de reproducción usan su normalizador y la admisión musical central. El Service Worker precachea este módulo. Se añadieron pruebas específicas y comprobación de sintaxis en CI. Esto actualiza el inventario anterior que indicaba que aún no existían módulos JS extraídos: además de `content-policy.js` y `playlist-resolver.js`, ahora existe `station-model.js`.

Siguiente extracción recomendada: separar el acceso al catálogo y sus fuentes (`Radio Browser`, `laut.fm`, `SomaFM`) en un servicio independiente, conservando la API de UI actual hasta completar pruebas de equivalencia. Después migrar el estado/persistencia y finalmente el motor de reproducción. No reemplazar el shell ni retirar el monolito hasta validar cada flujo.

## Servicio de catálogo desacoplado — 18-12-2026

Se añadió `catalog-service.js` y se integró en `index.html`. La función `loadCatalog()` recibe las funciones de consulta primaria y fallback por inyección, aplica reintentos configurables, normaliza con `station-model.js` y filtra mediante la política musical central. Devuelve fuente y emisoras para que la UI solo presente resultados. La carga de Radio Browser, los reintentos y el cambio a fuentes alternativas dejaron de estar escritos directamente dentro de la función de interfaz `load()`.

Se añadieron cinco pruebas Node: respuesta primaria, reintento, fallback después de fallo, rechazo de emisoras no musicales/no verificadas y conservación del comportamiento cuando la respuesta primaria es una lista vacía. Se añadió comprobación `node --check catalog-service.js` a `npm test`, y el Service Worker precachea el módulo.

Commits: `e8a4d855` (servicio), `45cda9fb` (tests), `607f4343` (integración), `3391e119` (precache), `532b3c40` (configuración CI). GitHub Actions run 100 para el commit `532b3c40` quedó en estado `queued` al actualizar este documento; esperar resultado antes de marcarlo aprobado.

Pendiente: probar endpoints reales Radio Browser/laut.fm/SomaFM en navegador, comprobar compatibilidad CORS/audio en Chrome Android, completar la extracción de la máquina de modos/HLS y validar restauración de estado. Los adaptadores alternativos, el almacenamiento JSON y el repositorio de favoritos/historial/estado ya están extraídos e integrados.

### Resultado posterior de CI

La ejecución GitHub Actions **run 100** para el commit `532b3c40` terminó `success`. El job `node-tests` y su paso `Run web and policy tests` terminaron correctamente. Esto valida los chequeos de sintaxis configurados y los tests Node, incluidos los cinco casos de `catalog-service.test.js` y los cuatro de `station-model.test.js`. No valida todavía el navegador, las APIs externas ni la reproducción real.


## Módulos web extraídos — 2026-12-18

La web ahora delega tres responsabilidades a módulos independientes:
- `station-adapters.js`: conversión de fuentes alternativas laut.fm y SomaFM a estaciones normalizadas, manteniendo la URL oficial de playlist de SomaFM y el comportamiento previo de búsqueda.
- `state-store.js`: almacenamiento JSON seguro sobre el almacenamiento local del navegador.
- `web-playback-engine.js`: ciclo de vida del audio directo y sus callbacks; el coordinador de modos/HLS sigue en `index.html` y se extraerá cuando las pruebas de regresión lo permitan.

Los tres archivos están integrados en la página, incluidos en el precache del Service Worker y en los chequeos de sintaxis. Se añadieron pruebas unitarias específicas. La compatibilidad con servicios externos y el sonido real requieren pruebas de navegador/dispositivo y no quedan certificados por Node.


## Adaptadores de proveedores

La capa web dispone ahora de `radio-browser-adapter.js` para espejos, consultas JSON y resolución de enlaces reales de Radio Browser; `station-adapters.js` para laut.fm/SomaFM; `station-model.js` para normalización y política; y `catalog-service.js` para reintentos/fallback y presentación de resultados a la UI. La integración del adaptador Radio Browser está en la rama de trabajo y requiere validación en navegador con endpoints reales. La consulta de parámetros de búsqueda y filtros aún pertenece a `index.html` y debe extraerse después sin cambiar el comportamiento actual.


## Módulo de política de recuperación de reproducción — 18-12-2026

Se extrajeron a `playback-recovery.js` las reglas puras de clasificación de errores Media/Play, detección de fallos de red, generación de modos Direct/HLS y decisión de recuperación (reintentar, probar siguiente modo o pasar a la siguiente variante). El coordinador del HTML ahora delega esas decisiones al módulo; conserva la ejecución real de Audio/HLS, los temporizadores, el estado de la emisora y la resolución PLS/M3U. Se añadieron pruebas en `tests/playback-recovery.test.js` y el módulo quedó incluido en el chequeo de sintaxis y en el precache del Service Worker.

Esto es una extracción incremental, no una reescritura completa del coordinador. No modifica la prioridad de reproducción ni valida streams reales. Pendiente: comprobar el resultado CI del último commit, extraer el resto de la orquestación con pruebas de regresión, reconstruir la UI, validar Chrome Android y comprobar actualización PWA.


## Navegación web: Explorar, Favoritos y Recientes — 18-12-2026

Se incorporó una navegación principal de tres secciones en la web/PWA. Explorar conserva búsqueda, géneros, país, calidad y formato; Favoritos reutiliza el repositorio persistente de emisoras; Recientes presenta el historial local registrado por `station-state.js`. El reproductor mini y la hoja de reproducción permanecen fuera de la navegación de catálogo para que cambiar de sección no detenga el audio. Se añadieron estados vacíos específicos para Favoritos y Recientes. La selección de sección actualiza título, estado accesible de los botones y visibilidad de filtros.

El build web ahora analiza sintácticamente los scripts inline con `vm.Script`, comprueba referencias locales de recursos y copia el shell estático a `dist/`. Se añadieron pruebas de navegación, sintaxis inline y precache. Se detectó y corrigió además una llave de cierre ausente en el manejador de recarga de calidades; la comprobación sintáctica que faltaba en el pipeline permitió descubrirlo. Esto no sustituye la validación de interacción, reproducción, CORS ni PWA en Chrome Android.


### Navegación y PWA shell v4 — validación CI

La navegación Explorar/Favoritos/Recientes ya está integrada. El build ahora analiza los dos scripts inline del HTML con `vm.Script` y comprueba las referencias locales antes de copiar los recursos. En esa comprobación se descubrió una llave ausente en el bloque de recarga de calidades; se corrigió y ambos scripts inline pasan el análisis sintáctico.

El Service Worker pasó a `ondaradio-shell-v4` y precachea `apple-touch-icon.png`, declarado también en el HTML. GitHub Actions run `50376136325` terminó `success` para el commit `5a7577fa`; pruebas y build estático pasaron y se generó el artefacto `ondaradio-web-preview-5a7577fa7a318fa0dc42165050917f5ea87605d5` (58,441 bytes, artifact ID `17260964869`). La suite valida código y empaquetado, no el funcionamiento visual ni streams reales en navegador.


## Consulta de catálogo separada — 18-12-2026

Se extrajo la construcción de parámetros de Radio Browser a `catalog-query.js`. El módulo mantiene el mismo contrato anterior: topvote por defecto, orden elegido, reverse salvo orden alfabético, y cambio a búsqueda al introducir texto/país/género. El pseudo-filtro local `fav` nunca se envía como etiqueta al directorio. `index.html` delega ahora `currentParams()` a este módulo.

Se añadieron pruebas para parámetros por defecto, combinación de búsqueda/país/género, orden alfabético y codificación segura. El módulo se valida en CI, se incluye en el empaquetado estático y en el precache del Service Worker. El shell pasa a `ondaradio-shell-v5` por este nuevo recurso. Pendiente validar consultas reales en Chrome Android.


### CI del módulo de consultas

GitHub Actions run `50376483531` terminó `success` en commit `d7a45b124ef4e52096eb5ed2d7bd581676e89cea`. Pasaron `npm test` y `npm run build:web`; el artefacto `ondaradio-web-preview-d7a45b124ef4e52096eb5ed2d7bd581676e89cea` se subió correctamente (58,862 bytes; artifact ID `17261602496`). La rama está 368 commits por delante de `main` y 0 por detrás; no se ha integrado ni publicado.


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

