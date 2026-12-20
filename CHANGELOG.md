# Changelog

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
