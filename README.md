# OndaRadio 📻

Aplicación web de radio **solo de música**, estilo reproductor avanzado tipo Poweramp.

## Qué hace

- **Miles de emisoras reales** desde la API pública de [Radio Browser](https://www.radio-browser.info/) (`de1.api.radio-browser.info`, con CORS abierto). Solo se muestran señales verificadas (`hidebroken=true`, `lastcheckok=1`).
- **Organización y filtros**: por **país** (con bandera y nº de emisoras), por **género** (pop, salsa, reguetón, bachata, merengue, rock, dance, electrónica, jazz, blues, reggae, hip-hop, clásica, cumbia, tango, flamenco, romántica, años 80/90, chillout, lounge, metal, indie…), por **calidad de señal** (bitrate: excelente 256+, alta 192+, buena 128+, media 64+), por **formato** (MP3/AAC/OGG/HLS) y orden (más votadas, más escuchadas, mayor calidad, A–Z). Buscador de emisoras.
- **Reproductor avanzado** (hoja completa tipo Poweramp): portada grande, play/pausa, anterior/siguiente emisora, volumen, ecualizador animado, favoritos ❤️, apagar a los 15/30/60/90 min y controles de pantalla bloqueada (Media Session).
- **Qué canción suena ahora**: lee los metadatos en vivo cuando la emisora los publica (SomaFM, Radio Paradise, Icecast `status-json.xsl`, SHOUTcast `currentsong`) y busca la **carátula** del tema en iTunes (también trae preview de 30 s). Si la emisora no publica título, puedes escribir la canción en el buscador del reproductor y se busca su carátula.
- **Descargar / conseguir la canción**:
  - Botón **Telegram**: guarda el usuario de tu bot de música; el botón abre `t.me/<tu-bot>?start=<título>`, copia el título al portapapeles y deja todo listo para pegarlo en el bot.
  - Búsquedas directas en YouTube, YouTube Music, SoundCloud y Deezer con el título ya puesto (y preview de iTunes cuando existe).
  - **Grabar señal**: lee el stream en vivo y descarga el audio grabado como `.mp3` (si el servidor de la emisora lo permite).
- **Extraer enlaces de la radio**: copia por separado la señal (`url_resolved`), la URL de la emisora, su página web y su logo; y **exporta la lista filtrada a `.m3u`** para usarla en Poweramp, VLC u otro reproductor.
- **Favoritos** guardados en el dispositivo (localStorage), instalable como PWA.

## Uso

Abre `index.html` en cualquier navegador moderno (necesita internet para las emisoras y las carátulas).

## Publicación

Pensada para publicarse en **GitHub Pages** (carpeta estática, sin build). El espejo publicado vía Zapia Sites está en una red aislada sin red saliente, así que ahí se ve la interfaz pero el audio y las carátulas en vivo cargan en la versión de GitHub Pages.

## Futuro (APK Android)

Para convertirla en APK: cargar esta misma página web en un WebView (o migrar a Flutter/React Native) reutilizando filtros, reproductor y extracción de enlaces; el único paso que requeriría backend propio es la descarga automática vía bot de Telegram (hoy se abre el bot con el título, sin servidor intermedio).

Datos: Radio Browser es una base de datos comunitaria; los metadatos de canción en directo dependen de cada emisora.
