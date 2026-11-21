# Stamp

App Android personal para crear stickers de WhatsApp desde el celular. No usa servidores propios: todo se procesa en el teléfono.

## Funciones
- Stickers fijos desde fotos y animados desde GIF, WebP animado o video (con recorte del fragmento).
- Quitar el fondo con ML Kit (en el dispositivo), borde blanco, texto, zoom y posición, y deshacer.
- Vista previa animada y vista previa final ya comprimida, con su peso en KB, antes de guardar.
- Búsqueda de GIF en Giphy (con tu propia clave de API).
- «Compartir → Stamp» desde otras apps, con guardado rápido.
- Paquetes de 3 a 30 stickers: editar un sticker ya guardado, moverlo a otro paquete, reordenar arrastrando, ícono elegible y copia de seguridad en .zip.
- Cumple las reglas de WhatsApp: 512×512 WebP, fijos ≤ 100 KB, animados ≤ 500 KB y ≤ 10 s.
- Material 3 con modo claro y oscuro.

## Cómo compilar
Requisitos: Android SDK (compileSdk 35) y JDK 17 o 21. Gradle 8.11.1 no funciona con Java 25.

```bash
./gradlew assembleDebug          # APK de depuración
./gradlew assembleRelease        # APK optimizado: app/build/outputs/apk/release/app-release.apk
./gradlew connectedDebugAndroidTest   # pruebas (emulador o celular conectado)
./gradlew lintDebug
```

En Windows usa `gradlew.bat`. El APK de `assembleRelease` se firma con la llave de depuración local
(`~/.android/debug.keystore`), así que las actualizaciones deben compilarse en el mismo equipo.

Requiere Android 11 (API 30) o superior.
