# OndaRadio — interfaz musical inspirada en Poweramp

Estado: diseño y auditoría inicial. No representa funciones ya implementadas ni pruebas físicas.

## Decisión confirmada
OndaRadio tendrá una experiencia visual propia inspirada en la organización y controles de un reproductor avanzado como Poweramp. No se copiarán recursos propietarios, código cerrado ni elementos de marca de Poweramp.

La biblioteca principal tendrá dos contenidos integrados:
- **Música:** canciones locales, álbumes, artistas, carpetas y listas.
- **Emisoras:** catálogo de radio, búsqueda, filtros, favoritas y recientes.

Ambos contenidos usarán el mismo reproductor y la misma pantalla de reproducción. Al seleccionar una canción local o una emisora, cambiará el contenido mostrado, no la aplicación ni el servicio de reproducción.

## Base técnica auditada
- Aplicación Android nativa Java en `onda-radio-android/`.
- Media3 / ExoPlayer 1.4.1 en `PlaybackService`.
- `MediaSessionService` para reproducción en segundo plano y controles del sistema.
- `MainActivity` contiene actualmente el catálogo de emisoras y la interfaz del reproductor.
- Existe ecualización de 10 bandas y un procesador paramétrico; su comportamiento real debe seguir validándose.
- La base actual está centrada en radio. La biblioteca de archivos musicales locales y la cola mixta todavía requieren implementación.

## Estructura de interfaz objetivo
1. **Reproducción:** carátula, título/artista o emisora, progreso o indicador EN VIVO, transporte, favoritos y accesos al EQ/visualizador.
2. **Ecualizador y visualizador:** pantallas propias conectadas al audio real de OndaRadio.
3. **Biblioteca:** selector Música / Emisoras dentro de una misma sección; búsqueda contextual; álbumes, artistas, carpetas, listas y catálogo de emisoras.
4. **Cola e historial:** una cola capaz de distinguir canciones locales y streams; historial común con tipo de elemento.
5. **Ajustes:** audio, apariencia, biblioteca, emisoras y comportamiento de reproducción.

## Reglas de arquitectura
- Un único `PlaybackService` y una única `MediaSession` para música local y radio.
- Mantener la reproducción de radio, el lector ICY, la resolución de variantes, favoritos y recuperación de red ya existentes.
- Añadir reproducción de archivos locales mediante Media3 sin crear un segundo reproductor paralelo.
- La interfaz nunca debe crear ni destruir directamente el motor de audio.
- Mantener compatibilidad con Android 12 y el Xiaomi Mi 10T Pro de referencia.
- No introducir WebView, Termux, root ni dependencias de otra app.
- No mostrar como activo un EQ o visualizador que no esté conectado realmente al audio.
- No retirar funciones existentes sin una prueba de regresión equivalente.

## Fases de trabajo
### Fase 0 — auditoría (en curso)
- Identificar puntos de entrada, navegación, modelo Station, cola, MediaSession y persistencia.
- Registrar qué funciones actuales deben preservarse.
- Determinar los permisos y APIs adecuados para explorar audio local en Android 12+.

### Fase 1 — biblioteca unificada
- Crear modelo de elemento reproducible (archivo local o emisora).
- Añadir índice de música local con MediaStore y permisos modernos.
- Integrar las emisoras existentes en el mismo espacio Biblioteca.
- Implementar navegación Música / Emisoras sin duplicar el reproductor.

### Fase 2 — cola y reproducción unificadas
- Extender el servicio para MediaItem locales y streams.
- Mantener metadatos, carátulas, historial y controles de sistema.
- Probar transición canción ↔ emisora y restauración de estado.

### Fase 3 — interfaz inspirada en Poweramp
- Reorganizar la pantalla de reproducción y biblioteca.
- Añadir temas, transiciones, visualizador y controles consistentes.
- Usar recursos gráficos originales de OndaRadio.

### Fase 4 — audio avanzado y validación
- Validar EQ con archivos locales y streams.
- Validar notificación, pantalla bloqueada, audio focus, auriculares y Bluetooth.
- Medir rendimiento y memoria en el Xiaomi de referencia.

## Criterios de aceptación
- Cada fase debe compilar y pasar pruebas automatizadas antes de entregar APK.
- No afirmar que una función está terminada por la mera existencia de su pantalla.
- Toda función de audio debe probarse con sonido real.
- No publicar en la rama estable ni modificar la PWA durante esta fase.
- Registrar commits, workflows, APK y resultados de prueba por separado.
