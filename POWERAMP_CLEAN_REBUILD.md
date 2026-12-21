# OndaRadio — reconstrucción conservadora desde Poweramp original

## Reglas obligatorias de preservación

- La base es exclusivamente `paso77-base.apk` más el split ARM64 original `paso77-split.apk`.
- Mantener el aspecto visual original de Poweramp: reproductor, biblioteca, controles, ecualizador, configuración, visualizador Milk, iconografía y demás pantallas. El icono conserva el concepto gráfico original; cualquier evolución visual será una adaptación de identidad, no un reemplazo genérico.
- Cambiar únicamente la identidad visible que se haya validado como segura (nombre mostrado y, posteriormente, identidad gráfica).
- No hacer sustituciones masivas de cadenas dentro de DEX ni renombrar clases, paquetes Java internos, acciones, permisos, autoridades, servicios, proveedores, actividades o referencias de recursos sin demostrar que son prescindibles.
- Conservar la clase `com.maxmpz.audioplayer.Application`, `PaComponentFactory`, todos los componentes originales y todos los filtros/entradas de launcher.
- No añadir al manifiesto una actividad o proveedor del escáner hasta comprobar que la clase exacta existe, está compilada y no depende de un reproductor paralelo.
- No integrar el DEX antiguo del escáner hasta revisar sus clases y eliminar la ruta de reproducción MediaPlayer propia. La emisora seleccionada debe entregarse al mecanismo URL nativo de Poweramp.
- Los DEX originales, `resources.arsc` y librerías nativas del split deben conservarse byte por byte.
- El paquete Android puede cambiar para aislar la instalación, pero cualquier autoridad o permiso interno que colisione debe analizarse por separado; no se cambia por sustitución automática.

## Estado de la reconstrucción

- Rama aislada: `poweramp-clean`.
- Se detectó que los intentos anteriores fallaban al compilar un qualifier antiguo de recursos: `sw320dp-h659dp-long-highdr-widecg-port-v26`.
- El workflow actualizado elimina ese directorio únicamente del espacio temporal de Apktool para obtener el manifiesto binario. La APK final toma todos los recursos de la APK original.
- Los intentos anteriores retiraban los launchers originales y declaraban clases del escáner no verificadas. Esa estrategia queda descartada.
- El nuevo workflow conserva el manifiesto de componentes original, todos sus filtros launcher (16 categorías detectadas en la base), la clase Application y el ComponentFactory. Solo cambia el paquete Android, versión y etiqueta visible a OndaRadio.
- El módulo radio no se inyecta en esta etapa: su DEX y sus clases deben inspeccionarse antes de integrarlo.
- No existe todavía una APK limpia validada ni se ha confirmado una instalación física de esta reconstrucción.

## Pruebas necesarias antes de darla por terminada

1. Compilación del manifiesto y ensamblado sin modificar DEX, recursos ni bibliotecas originales.
2. Validación de paquete, firma, integridad ZIP y componentes del manifiesto.
3. Instalación y arranque real en Xiaomi Mi 10T Pro (M2007J3SG, Android 12).
4. Comprobar reproducción local, reproducción de URL, ecualizador, configuración, notificaciones, segundo plano, pantalla de bloqueo, visualizador Milk, biblioteca y búsqueda.
5. Integrar el escáner como módulo complementario, entregando URLs al motor Poweramp y sin sustituir su reproducción.
6. Repetir las pruebas funcionales después de integrar el escáner.

No declarar éxito por el mero hecho de que la APK compile, firme o se instale.
