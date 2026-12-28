# Deezer-TUI for Android

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84.svg?logo=android&logoColor=white)](https://github.com/jvillanueva9426/Deezer-TUI-for-Android)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2%2B-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20(Material%203)-4285F4.svg?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Media3](https://img.shields.io/badge/Audio-Media3%20ExoPlayer%20%2B%20MediaSession-FF6F00.svg)](https://developer.android.com/media/media3)
[![Release](https://img.shields.io/badge/Release-v1.0.3%20Stable-brightgreen.svg)](https://github.com/jvillanueva9426/Deezer-TUI-for-Android/releases)
[![Upstream](https://img.shields.io/badge/Port%20of-Tatayoyoh%2Fdeezer--tui-lightgrey.svg?logo=github)](https://github.com/Tatayoyoh/deezer-tui)

<div align="center">
    <h3>Port nativo para Android de Deezer TUI — escrito en Kotlin + Jetpack Compose + Media3</h3>
    <p><em>La estética oscura, rápida y directa de Deezer TUI, adaptada de forma nativa para pantallas táctiles Android.
</em></p>
</div>

---

> **Acerca de este port:** **Deezer-TUI for Android** es un port nativo de [Tatayoyoh/deezer-tui](https://github.com/Tatayoyoh/deezer-tui) diseñado específicamente para teléfonos y tablets Android (API 26+). Conserva la arquitectura completa del cliente privado de Deezer, el flujo intacto del token ARL, los 11 temas oficiales de Deezer, el ecualizador gráfico de 10 bandas y la estética de bordes finos inspirada en `deezer-tui`, con controles táctiles nativos, reproducción en segundo plano y soporte completo en pantalla de bloqueo.

## Instalación en Android

### Opción 1: Descargar el APK estable (`v1.0.3`) — Recomendado
1. Descarga `deezer-tui-android-v1.0.3-universal.apk` (o el APK específico para tu arquitectura, p. ej. `arm64-v8a`) desde la página de [Releases](https://github.com/jvillanueva9426/Deezer-TUI-for-Android/releases).
2. Abre el archivo `.apk` en tu teléfono Android (habilita *"Instalar aplicaciones desconocidas"* si Android lo solicita).
3. Abre **Deezer TUI** y concede el permiso de **Notificaciones** (en Android 13+) para ver los controles multimedia en la barra de notificaciones y pantalla de bloqueo.

### Opción 2: Instalar por ADB
```powershell
adb install releases\v1.0.3\deezer-tui-android-v1.0.3-universal.apk
```

## Inicio de sesión (Token ARL intacto)

Tienes **3 formas** de conectarte a tu cuenta de Deezer sin modificar ni alterar nunca tu token:

1. **Iniciar sesión en `deezer.com` (WebView integrado)**: inicia sesión normalmente en Deezer dentro de la app; el token ARL se captura automáticamente.
2. **Navegador externo (`deezer://autolog/<ARL>`)**: inicia sesión en tu navegador favorito y vuelve automáticamente a la app mediante deep link nativo.
3. **Token ARL directo o `config.json` de escritorio**: pega tu token ARL (192 caracteres hexadecimales) o importa tu `config.json` de `deezer-tui` de Windows/Linux/macOS.
   - Desde **Ajustes**, puedes ver tu ARL enmascarado/completo, copiarlo intacto, actualizarlo o exportar un `config.json` compatible con la versión de escritorio.
   - Soporte completo para cuentas **Deezer Family** (selector de perfil y cambio de perfil desde Ajustes).

## Características principales

- ✅ **Nativo para Android** (Kotlin + Jetpack Compose + AndroidX Media3 ExoPlayer)
- ✅ **Token ARL** con refresco automático de `api_token` (`VALID_TOKEN_REQUIRED`) y JWT GraphQL expirado
- ✅ **Streaming progresivo con descifrado Blowfish CBC stripe (`BF_CBC_STRIPE`) al vuelo** y extracción dinámica de clave maestra en tiempo de ejecución (nunca hardcodeada)
- ✅ **Calidad de audio seleccionable**: MP3 64 / 128 / 320 kbps y **FLAC HiFi** con búsqueda instantánea alineada a bloques de 2048 bytes
- ✅ **Pantalla de bloqueo y barra de notificaciones**: controles multimedia nativos (`⏮`, `⏯`, `⏭`), carátula del álbum, barra de progreso y soporte para botones Bluetooth / auriculares (`MediaSessionService` + `MediaButtonReceiver`)
- ✅ **Ecualizador gráfico de 10 bandas** (31 Hz – 16 kHz) portado 1:1 de `deezer-core`, arrastrable con el dedo, con preamp, limitador de picos y 9 preajustes oficiales
- ✅ **Estética `deezer-tui` adaptada a Android**:
  - Los **11 temas oficiales de Deezer** (`Dark Purple`, `Crimson`, `Emerald`, `Amber`, `Magenta`, `Halloween`, `Dark Orange`, `Dark Pink`, `Dark Red`, `Dark Yellow`, `Dark Blue`)
  - **Diseño responsive**: menú lateral deslizable en teléfonos en vertical y sidebar fijo automático en tablets o modo horizontal (`>= 680dp`), además del modo **Classic** con pestañas superiores
  - Barra inferior de reproductor estilo `deezer-tui` con barra de progreso rectangular arrastrable, **Mix por canción** y **Deezer Flow**
- ✅ **Biblioteca y exploración completa**: Búsqueda (Todo, Canciones, Artistas, Álbumes, Playlists, Podcasts, Episodios, Perfiles), Favoritos, Historial reciente, Playlists públicas y privadas (crear, renombrar, eliminar, ordenar), Novedades, Moods, Géneros y Radios
- ✅ **Modo Offline**: descarga canciones, álbumes y playlists descifradas localmente para escuchar sin conexión
- ✅ **Interfaz bilingüe**: Español e Inglés

## Compilar desde el código fuente

### Requisitos
- JDK 17+ (o el JBR incluido en Android Studio)
- Android SDK (API 36/37)

### Compilar y ejecutar pruebas
```powershell
git clone https://github.com/jvillanueva9426/Deezer-TUI-for-Android.git
cd Deezer-TUI-for-Android
.\gradlew.bat testDebugUnitTest assembleDebug
```

El APK generado se guarda en `app\build\outputs\apk\debug\app-debug.apk`.

## Créditos

- **Ferdyan** ([github.com/jvillanueva9426](https://github.com/jvillanueva9426)) — Creador del port nativo para Android.
- **Tatayoyoh** ([github.com/Tatayoyoh/deezer-tui](https://github.com/Tatayoyoh/deezer-tui)) — Creador original de `deezer-tui` (licencia WTFPL).
