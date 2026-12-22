---
description: Convención de estructura y empaquetado de releases en deezer-android
---

# Reglas de Releases

- Todos los APKs generados para una versión deben guardarse dentro de una subcarpeta con el número de versión en `releases/v<version>/` (por ejemplo, `releases/v1.0.2/`, `releases/v1.0.3/`).
- No dejar APKs sueltos directamente en la raíz de `releases/` ni conservar archivos auxiliares `.idsig`.
- Al generar releases, compilar, alinear (`zipalign -p 4`) y firmar los APKs para todas las ABIs configuradas (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`, `riscv64`) y el APK `universal`, usando el formato `deezer-tui-android-v<version>-<abi>.apk`.
