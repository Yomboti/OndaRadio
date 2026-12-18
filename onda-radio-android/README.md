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

**No compilar ni generar APK durante el desarrollo.** La compilación queda reservada para cuando web y Android estén completos, integrados, auditados y el usuario autorice expresamente el hito final.
El workflow está protegido para requerir ejecución manual y confirmación explícita. No ejecutarlo antes de ese momento.

## Documentación

- ../FLUJOPLAN-OndaRadio.md: continuidad general.
- ../DISEÑO-ONDARADIO-POWERAMP-RADIODROID.md: diseño de producto.
- ../AUDITORIA-ARQUITECTURA-ONDARADIO.md: auditoría y reorganización.

No declarar terminado un módulo solo porque existe una clase o una pantalla. Cada función necesita pruebas reproducibles y validación real.
