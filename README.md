# Stamp

**Creador de stickers para WhatsApp en Android.** Convierte fotos, GIF y videos en stickers fijos o animados y los agrega a WhatsApp con un toque. Todo se procesa en el celular: sin servidores, sin cuentas y sin subir tus imágenes a ningún sitio.

<p align="center">
  <img src="docs/capturas/01_inicio.png" width="200" alt="Inicio">
  <img src="docs/capturas/05_editor_gif.png" width="200" alt="Editor">
  <img src="docs/capturas/06_guardar.png" width="200" alt="Vista previa final">
  <img src="docs/capturas/08_paquete_oscuro.png" width="200" alt="Paquete en modo oscuro">
</p>

## Funciones
- **Stickers fijos y animados:** desde fotos, GIF, WebP animado o video (eliges el fragmento y la fluidez).
- **Editor:** zoom y posición con los dedos, quitar el fondo con IA en el dispositivo (ML Kit), borde blanco, texto y deshacer.
- **Vista previa final:** muestra el sticker ya comprimido, tal como lo recibe WhatsApp, con su peso en KB.
- **Búsqueda de GIF** en Giphy y **«Compartir → Stamp»** desde cualquier app, con guardado rápido.
- **Paquetes:** editar un sticker ya guardado, moverlo entre paquetes, reordenar arrastrando, elegir el ícono y copia de seguridad en .zip.
- **Material 3** con modo claro y oscuro.

## Aspectos técnicos
- **Kotlin + Jetpack Compose**, una sola Activity con navegación propia y `ViewModel`.
- **WebP animado armado a mano:** Android solo sabe crear WebP fijos, así que cada cuadro se codifica por separado y se empaqueta en un contenedor RIFF (`VP8X` + `ANIM` + `ANMF`). La calidad y la fluidez se ajustan solas hasta cumplir los límites de WhatsApp (512×512, ≤ 100 KB fijos, ≤ 500 KB y ≤ 10 s animados).
- **Integración con WhatsApp** mediante un `ContentProvider` que sigue el contrato oficial y solo WhatsApp puede leer.
- **Seguridad:** sin permisos de almacenamiento (usa el selector de fotos del sistema); la restauración de copias valida nombres y tamaños para evitar *path traversal*.
- **Rendimiento:** el zoom transforma la vista ya dibujada y el sticker completo se recalcula al soltar; los videos se leen por tandas.
- **Pruebas:** 88 pruebas instrumentadas (codificación WebP, reglas de WhatsApp, `ContentProvider`, copias de seguridad, formatos de GIF y video), ejecutadas también sobre la versión optimizada con R8.
- **APK final de ~5 MB** gracias a R8 y la eliminación de recursos sin usar.

## Cómo compilar
Requisitos: Android SDK (compileSdk 35) y JDK 17 o 21 (Gradle 8.11.1 no funciona con Java 25). Requiere Android 11 (API 30) o superior.

```bash
./gradlew assembleRelease             # APK optimizado: app/build/outputs/apk/release/app-release.apk
./gradlew assembleDebug               # APK de depuración
./gradlew connectedDebugAndroidTest   # pruebas (emulador o celular conectado)
./gradlew lintDebug
```

En Windows usa `gradlew.bat`. Para buscar GIF necesitas una clave gratuita de [Giphy](https://developers.giphy.com), que se pega en ⚙ Ajustes dentro de la app.

## Hecho por

**JuiceeWrldd** · [github.com/JuiceeWrldd](https://github.com/JuiceeWrldd)

Diseñado y desarrollado con la ayuda de [Claude](https://claude.ai) como asistente de programación.

## Licencia

[MIT](LICENSE): puedes usar, copiar y modificar el código libremente, siempre que conserves el aviso de autoría.
