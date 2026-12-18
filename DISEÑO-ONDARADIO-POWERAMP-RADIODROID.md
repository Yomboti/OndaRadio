# OndaRadio — diseño de producto: radio + reproductor musical avanzado

Fecha de investigación: 18 de diciembre de 2026.

## Objetivo

Convertir OndaRadio en una aplicación Android nativa de radio por Internet con:
- La capacidad de descubrimiento y organización de emisoras de RadioDroid.
- La experiencia de reproducción, DSP, visualización y personalización de un reproductor avanzado como Poweramp.
- Un motor de radio propio y verificable, no una WebView ni una copia de la interfaz de otra aplicación.

La prioridad es **radio musical en directo**. No se debe convertir en una app genérica de podcasts ni abandonar el filtro de emisoras musicales que ya tiene OndaRadio.

## Investigación de referencias

### RadioDroid original
- Proyecto: https://github.com/segler-alex/RadioDroid
- Licencia: GPL-3.0.
- Directorio: Radio Browser.
- Funciones publicadas: añadir/buscar emisoras, temporizador, alarma, grabación y soporte MPD.
- La versión listada en F-Droid es 0.86 (2023). Se usa como referencia funcional, no como base de diseño moderno.

### Radio Arkiv (fork de RadioDroid)
- Proyecto: https://github.com/arkivx0/RadioArkiv
- Licencia: GPL-3.0.
- Aporta referencias útiles: temas, caché local del catálogo, copias de seguridad, historial, metadatos ICY/ID3/Vorbis/HLS, grabación programada y silenciosa, time-shift y controles ampliados en notificación/pantalla bloqueada.
- No se copiará código de ese proyecto sin cumplir las obligaciones GPL correspondientes. Se adoptarán ideas funcionales y se implementará código propio.

### Poweramp
- Referencia: https://powerampapp.com/
- Elementos de experiencia: ecualizador gráfico/paramétrico, preamplificador, presets, graves/agudos, balance, visualizador, carátula, temas, controles por salida y pantalla bloqueada.
- No se prometerá Hi-Res, DVC, 64 bandas ni procesamiento bit-perfect si el motor, el dispositivo y la ruta de audio no lo garantizan.

## Arquitectura técnica decidida

- Aplicación Android nativa Java en `onda-radio-android/`.
- Motor: AndroidX Media3 / ExoPlayer.
- Servicio: `MediaSessionService` mantiene la reproducción fuera de la Activity.
- Fuente de catálogo: Radio Browser con espejos dinámicos y caché local.
- Fuentes complementarias: laut.fm y SomaFM mediante sus APIs/listas oficiales; no inventar endpoints ni servidores de streaming.
- Metadatos: lector ICY propio y lectura de metadatos de formatos cuando Media3 los exponga.
- La interfaz no debe controlar directamente el ciclo de vida del reproductor: se comunica con el servicio/MediaSession.
- El sitio web se mantiene separado. La APK no dependerá de WebView, CORS ni Termux.

## Diseño funcional

### Navegación principal
1. **Explorar**: búsqueda, país, género/etiquetas, idioma, popularidad y calidad.
2. **Favoritos**: emisoras y canciones marcadas.
3. **Recientes**: historial local de emisoras escuchadas.
4. **Grabaciones**: archivos guardados, reproducción y gestión.
5. **Ajustes**: apariencia, audio, datos, notificaciones y copias de seguridad.

### Reproductor compacto
- Visible en la parte inferior mientras se explora.
- Carátula, canción/emisora, estado y Play/Pause.
- Tocar abre el reproductor completo.

### Reproductor completo
- Carátula grande con fondo dinámico.
- Nombre de emisora, título y artista en vivo; nunca inventar metadatos.
- Indicador EN VIVO y fuente del metadato.
- Visualizador de espectro cuando sea técnicamente posible.
- Play/Pause, emisora anterior/siguiente, favoritos.
- Selector de calidad/variante solo cuando las variantes existan y estén verificadas.
- Información real de códec, bitrate y formato cuando se pueda obtener.
- Accesos a Ecualizador, temporizador, grabación y detalles de señal.

### Audio avanzado
- Ecualizador gráfico de 10 bandas: 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k y 16k Hz.
- Rango inicial propuesto: -12 a +12 dB, con preamplificación y protección contra clipping.
- Presets: Plano, Pop, Rock, Jazz, Clásica, Dance, Vocal, Bass y personalizado.
- Graves/agudos, balance L/R y limitador: fases posteriores, tras validar el motor.
- Guardar preferencias por salida (altavoz, cable, Bluetooth) si el dispositivo permite identificarlas.
- Android 9+ ofrece `DynamicsProcessing` con bandas configurables y asociado a una sesión de audio. Android 8 o inferior requiere fallback compatible o una limitación explícita. No usar sesión global 0 como atajo.
- La UI solo mostrará EQ activo cuando el efecto esté realmente asociado al audio de OndaRadio.

### Radio y catálogo
- Mantener cascada Radio Browser → laut.fm → SomaFM.
- Conservar solo emisoras musicales, filtros y búsqueda.
- Favoritos, historial y listas guardadas disponibles sin conexión.
- Copia/restauración JSON de favoritos y ajustes.
- Resolver .pls/.m3u antes de enviar la URL al reproductor.
- En SomaFM usar las playlists oficiales publicadas en channels.json; cada FileN se trata como variante real. No fabricar nombres ice1/ice2/ice4/ice5.

### Grabación y time-shift
- Grabación directa en archivos con nombres y metadatos claros.
- Grabación programada y silenciosa, con permisos y notificación adecuados.
- Time-shift local opcional con límite configurable y cálculo de espacio.
- Antes de implementar, elegir una estrategia que no cree dos conexiones simultáneas innecesarias ni rompa HLS. Para HLS, la grabación debe conservar segmentos y contenedor correctamente.
- Mostrar estado, duración y tamaño real de la grabación.

### Android
- Reproducción en segundo plano, audio focus, pausa/resume en llamadas y desconexión de auriculares.
- MediaSession, notificación, pantalla bloqueada y controles Bluetooth.
- Widgets, Android Auto y Chromecast quedan para fases posteriores.
- Alarmas exactas: solicitar permiso solo si el usuario activa esa función.
- Notificaciones: gestionar el permiso de Android 13+.

## Plan de implementación por fases

### Fase 0 — auditoría (en curso)
- Revisar la APK actual y el servicio antes de rediseñar.
- Identificar fallos de ciclo de vida, conexión Activity/Service, audio focus, metadatos y reintentos.
- Mantener intacta la web mientras se trabaja en la APK.

### Fase 1 — reproductor base sólido
- Reproductor completo con mini-player y navegación clara.
- MediaSession/MediaController bien conectados.
- Estado de reproducción y metadatos consistentes entre Activity, notificación y pantalla bloqueada.
- Audio focus y recuperación de red.
- Validar en Xiaomi Mi 10T Pro (Android 12).

### Fase 2 — ecualizador
- EQ gráfico de 10 bandas asociado a la sesión de ExoPlayer.
- Presets, control táctil, guardado y restauración.
- Verificar que cambia el sonido real en altavoz, auriculares cableados y Bluetooth.
- No darlo por terminado solo porque la interfaz se mueva.

### Fase 3 — experiencia RadioDroid
- País/idioma/etiquetas, favoritos, recientes, caché y backup.
- Temporizador y alarma.
- Catálogo recuperable cuando Radio Browser no responda.

### Fase 4 — funciones de grabación
- Grabación manual, programada y silenciosa.
- Historial, reproductor de grabaciones y time-shift.
- Validación con streams MP3/AAC y HLS por separado.

### Fase 5 — pulido Poweramp
- Visualizador, temas, animaciones y ajustes por salida.
- Balance, graves/agudos, preamp y limitador.
- Widgets y Android Auto/Chromecast, si se validan.

## Criterios de aceptación

- No se declara una función terminada solo por compilar.
- Cada función debe tener prueba en el teléfono de referencia.
- Para audio: probar al menos una emisora MP3, AAC y HLS; comprobar sonido real, metadatos, reconexión y controles externos.
- Para EQ: comparar activado/desactivado y cada preset con la misma señal; comprobar que no aumenta el clipping.
- Para grabación: reproducir el archivo resultante completo y comprobar duración, audio y ubicación.
- Mantener los logs de diagnóstico y registrar en GUIA.md cada fase.
- Cada APK se entrega desde un workflow de GitHub Actions exitoso; identificar el commit y el artefacto exactos.

## Referencias técnicas

- Media3 reproducción: https://developer.android.com/media/implement/playback-app
- Media3 servicio en segundo plano: https://developer.android.com/media/media3/session/background-playback
- ExoPlayer audio session: https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer
- Android DynamicsProcessing: https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing
- RadioDroid: https://github.com/segler-alex/RadioDroid
- Radio Arkiv: https://github.com/arkivx0/RadioArkiv
- Poweramp: https://powerampapp.com/


## Ecualización de auriculares: investigación AutoEq / OPRA

Se evaluó el proyecto AutoEq y la base OPRA como fuente para perfiles de auriculares. AutoEq genera configuraciones de EQ a partir de mediciones de respuesta en frecuencia y publica resultados para distintos tipos de ecualizadores. OPRA consolida datos de fabricantes, productos y curvas EQ en una base consumible por software.

Medición del snapshot consultado de OPRA (database_v1.jsonl): aproximadamente 12.6 MB, 19,538 registros en total, 714 fabricantes, 6,230 productos y 12,594 perfiles EQ. El recuento de perfiles es real del archivo consultado, no una estimación de perfiles únicos por modelo.

El esquema de EQ de OPRA actualmente define parametric_eq, ganancia general gain_db y bandas ordenadas por prioridad. Los tipos incluyen peak_dip, high_shelf, low_shelf, low_pass, high_pass, band_pass y band_stop, con frecuencia, Q o pendiente según el tipo. Por tanto, no se puede importar fielmente toda la base al EQ gráfico fijo de diez bandas existente.

### Licencia y atribución

- El código del proyecto AutoEq declara licencia MIT, pero no asumir que todas las mediciones de terceros están cubiertas automáticamente por esa licencia.
- OPRA declara el código bajo MIT y los datos de fabricante/producto/EQ bajo Creative Commons Attribution-ShareAlike 4.0 (CC BY-SA 4.0).
- Para presentar un navegador de datos OPRA se exige incluir el logo OPRA, una breve descripción y enlace al repositorio. Cada preset debe acreditar al autor del perfil y enlazar OPRA. Las redistribuciones/adaptaciones de datos deben respetar ShareAlike.
- La documentación de consumo pide no descargar repetidamente el JSONL desde GitHub. Para uso personal/no comercial indica su espejo; para productos comerciales recomienda mantener un espejo/cache propio.

### Decisión técnica

Usar OPRA como primera fuente de perfiles por su formato consumible y licencia de datos explícita, sujeto a cumplir atribución y ShareAlike. El archivo JSONL consultado pesa aproximadamente 12.6 MB; hay que diseñar descarga incremental/cache local, versión y checksum, búsqueda por fabricante/modelo y soporte offline. No incluir el dataset entero en el APK ni descargarlo automáticamente hasta evaluar tamaño comprimido, política de actualización y licencia final del producto.

Para aplicar perfiles paramétricos de forma fiel se necesita un motor DSP paramétrico propio con filtros biquad y un AudioProcessor de Media3 que procese PCM. La API DefaultAudioSink.Builder.setAudioProcessors() admite procesadores PCM; no procesa audio passthrough/offload. La arquitectura deberá desactivar/evitar rutas que eludan el DSP cuando el usuario active EQ y validar MP3/AAC/HLS, carga CPU, latencia, clipping y cambios de perfil sin cortar la radio. DynamicsProcessing puede mantenerse como modo gráfico de diez bandas; no debe presentarse como equivalente exacto a los presets paramétricos OPRA.

No se han descargado ni incorporado perfiles a OndaRadio, no se ha implementado DSP paramétrico y no se ha validado audio.

## Web/PWA

La reconstrucción web se especifica por separado en ARQUITECTURA-WEB-PWA-ONDARADIO.md. La web actual sigue siendo un monolito de index.html; se debe migrar por módulos, conservar GitHub Pages estático y añadir Service Worker con caché del shell, sin cachear streams de radio. No reemplazar la web actual hasta completar comparación y pruebas.


## Actualización de estado del DSP paramétrico — 18-12-2026

La decisión de implementar DSP paramétrico ya pasó de diseño a código en la rama de trabajo. Se añadió ParametricEqAudioProcessor con biquads, filtros OPRA y procesamiento PCM inyectado en Media3 DefaultAudioSink; ParametricEqActivity permite editar filtros y OpraProfilesActivity busca/importa perfiles desde la base JSONL con caché local y atribución CC BY-SA 4.0.

El modo paramétrico se excluye del EQ gráfico DynamicsProcessing para evitar doble procesamiento. El procesamiento de AudioSink es PCM-only; no cubre passthrough/offload. Se añadieron pruebas JUnit pero no se ejecutaron. Esta implementación no está validada ni compilada: faltan build, tests, reproducción real MP3/AAC/HLS, medición de carga y clipping, comprobación de espejo HTTPS y validación en teléfono. No declarar el EQ terminado.
