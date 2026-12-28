---
description: Convención y checklist automático obligatorio para generar y publicar releases en deezer-android
---

# Reglas de Releases

Cada vez que se genere o publique una nueva release (incluso si el usuario no lo menciona explícitamente), se DEBEN ejecutar automáticamente los siguientes pasos:

1. **Incrementar versión automáticamente en `app/build.gradle.kts`:**
   - Incrementar `versionCode` en `+1` (nunca repetir ni reducir el `versionCode`, para que Android permita actualizar sobre la versión instalada).
   - Incrementar `versionName` siguiendo SemVer (por defecto subir el número *patch*, p. ej. `1.0.2` → `1.0.3`, salvo que el usuario indique un salto *minor* o *major*).
   - Actualizar también las referencias de versión correspondientes si aplica (por ejemplo `CHANGELOG.md` y badge/versión en `README.md`).

2. **Firmar siempre con la misma keystore (obligatorio para actualizaciones in-app):**
   - Todos los APKs de release deben firmarse con la **misma keystore** usada en releases anteriores (`DEEZER_RELEASE_STORE_FILE`, `DEEZER_RELEASE_STORE_PASSWORD`, `DEEZER_RELEASE_KEY_ALIAS`, `DEEZER_RELEASE_KEY_PASSWORD`).
   - **Nunca** crear una keystore nueva ni firmar una release con una clave distinta a la anterior, ya que Android rechazaría la actualización sobre la app instalada.
   - Antes de finalizar la release, verificar la firma (`apksigner verify --print-certs`) comparando el SHA-256 del certificado contra el APK de la release anterior en `releases/` (huella de referencia actual: `6ddb99e2a511ff350d9d0592c9308bba8b7c140b798082aa1d19ac2211f079ee`, `C:\Users\cvill\.android\debug.keystore` mientras no se configure una keystore dedicada). Si la keystore no está disponible, avisar y detenerse antes de entregar el APK.

3. **Estructura y empaquetado de APKs:**
   - Todos los APKs generados para una versión deben guardarse dentro de una subcarpeta con el número de versión en `releases/v<version>/` (por ejemplo, `releases/v1.0.2/`, `releases/v1.0.3/`).
   - No dejar APKs sueltos directamente en la raíz de `releases/` ni conservar archivos auxiliares `.idsig`.
   - Al generar releases, compilar, alinear (`zipalign -p 4`) y firmar los APKs para todas las ABIs configuradas (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`, `riscv64`) y el APK `universal`, usando el formato `deezer-tui-android-v<version>-<abi>.apk`.
