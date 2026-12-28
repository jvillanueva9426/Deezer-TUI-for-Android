# Changelog

## [1.0.3] - 2026-12-28

### Nuevas funciones y mejoras
- **Quitar canciones de playlists**: añadida la opción *"Quitar de esta playlist"* en el menú de opciones (`⋮`) de cada canción dentro de playlists propias o colaborativas, con actualización inmediata de la lista y validación de permisos (`canEdit`).
- **Auto-actualizador integrado (GitHub Releases)**: la app comprueba automáticamente nuevas versiones en GitHub Releases (y manualmente desde **Ajustes → Actualizaciones**), selecciona el APK óptimo para la ABI del dispositivo (con respaldo `universal`), muestra las notas de la versión, descarga con barra de progreso e instala directamente mediante `FileProvider`.

## [1.0.2] - 2026-12-21

### Seguridad (Auditoría OWASP MASVS / MASTG)
- **Cifrado del token ARL en reposo** mediante **Android Keystore (`AES-256-GCM`)** con migración transparente desde versiones anteriores y sin fallback silencioso a texto plano en disco.
- **HTTPS obligatorio**: `cleartextTrafficPermitted="false"`, bloqueo de redirecciones entre protocolos (`https://` → `http://`) y bloqueo de redirecciones automáticas en peticiones autenticadas con cookies.
- **Endurecimiento de WebView y cierre de sesión real**: limpieza de `CookieManager` y `WebStorage` al capturar el ARL y en `logout()`, desactivación de acceso a archivos/contenido local, bloqueo de esquemas no-HTTPS y destrucción del `WebView` al desmontarse.
- **Protección contra Login CSRF en Deep Links (`deezer://autolog/`)**, prevención de **Path Traversal** en descargas offline, ocultamiento de `api_token` en mensajes de error HTTP, marcado sensible (`EXTRA_IS_SENSITIVE`) al copiar credenciales y `FLAG_SECURE` temporal al revelar/editar el ARL.
- **Filtro `MediaSession.Callback.onConnect()`** en `DeezerPlaybackService`, caché de carátulas con `SHA-256`, minificación R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) y soporte de `signingConfig` de producción por variables de entorno.

## [1.0.1] - 2026-12-21

### Estabilidad de reproducción en segundo plano y ahorro de batería
- **Reproducción continua (gapless) sin caída del Foreground Service**: pre-resolución de la siguiente canción ~20 s antes de terminar la actual y encolado directo en ExoPlayer, evitando entrar en `STATE_ENDED` y previniendo `ForegroundServiceStartNotAllowedException` en Android 12–16.
- **Reconexión automática de `MediaController`** y blindaje de `onUpdateNotification` / `onTaskRemoved` en `DeezerPlaybackService`.
- **Soporte de red en suspensión (`C.WAKE_MODE_NETWORK`)** + `WakeLock` temporal durante resolución de URLs + **reintento automático** (hasta 2 intentos retomando posición) ante cortes de red o URLs CDN expiradas.
- **Prevención de crashes por memoria / Binder**: compresión segura de carátulas de notificación (< 128 KB, evita `TransactionTooLargeException`), descargas offline en streaming constante (evita `OutOfMemoryError` con FLAC) y reutilización del `Cipher` Blowfish (`BlockDecryptor`) para reducir CPU y GC.
- **Soporte para Android Doze y Xiaomi (MIUI / HyperOS)**: nueva sección *Segundo plano y batería* en Ajustes con exención de optimización de batería y accesos directos a *Batería MIUI/HyperOS* e *Inicio automático*.

## [1.0.0] - 2026-12-20

### Primera versión estable (Deezer-TUI for Android)
- Port nativo completo de `deezer-tui` para Android 8.0+ (Kotlin + Jetpack Compose + Media3 ExoPlayer).
- Autenticación con token ARL intacto (WebView interno, navegador externo `deezer://autolog/`, pegado directo, importación/exportación de `config.json` y soporte para perfiles Deezer Family).
- Streaming progresivo con descifrado Blowfish CBC stripe al vuelo (MP3 64/128/320 y FLAC HiFi) + modo offline local.
- Reproducción en segundo plano con controles multimedia y carátula en pantalla de bloqueo y barra de notificaciones (`MediaSessionService` + `MediaButtonReceiver`).
- Ecualizador gráfico biquad de 10 bandas arrastrable con el dedo (31 Hz – 16 kHz, preamp, limitador y 9 preajustes).
- Interfaz inspirada en `deezer-tui` adaptada a pantallas táctiles Android con los 11 temas oficiales de Deezer, modo Modern (sidebar responsive) y modo Classic.
- Corregido el cierre inesperado durante la reproducción (`ForegroundServiceDidNotStartInTimeException` y `WAKE_MODE_LOCAL`).
- Eliminadas las barras redundantes de subcategorías en modo Modern cuando se navega desde la barra lateral.
- Sección de Créditos en Ajustes con enlaces a los repositorios de GitHub.
