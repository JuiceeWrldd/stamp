# Stamp: guía para Claude Code

App Android para crear stickers de WhatsApp, hecha por JuiceeWrldd. Proyecto personal de portafolio; no se publica en Play Store.
Responde siempre en español. Trabaja en esta carpeta.

## Objetivo de esta etapa
El código se escribió sin poder compilarlo. Tu trabajo es dejarlo **compilando, probado y pulido** antes de instalarlo en el celular, para que esa instalación sea la definitiva.

## Stack
- Kotlin 2.0.21, AGP 8.7.3, Gradle 8.11.1 (wrapper incluido), Jetpack Compose (BOM 2024.12.01), Material 3.
- minSdk 30, targetSdk/compileSdk 35. Una sola Activity con navegación propia por pila (`AppViewModel.stack`).
- Tema XML `Theme.Material3.DayNight.NoActionBar` (claro/oscuro) y pantalla de presentación con `core-splashscreen` (`Theme.Stamp.Starting` → `installSplashScreen()`). En Compose: Material 3 con color dinámico; diálogos con `DialogSurface`, botones secundarios tonales y fondo de cuadritos que se adapta al modo oscuro.
- Librerías: Coil 2 (vista previa de GIF/WebP animados), Glide `gifdecoder` (leer GIF cuadro por cuadro) y ML Kit Subject Segmentation (quitar fondo en el dispositivo).
- No hay backend. La única llamada de red es a la API oficial de Giphy, con una clave que la usuaria guarda en Ajustes. Tenor se quitó (ya no acepta clientes nuevos de API); los GIF de tenor.com llegan por «Compartir → Stamp» o desde la galería.

## Mapa del código (app/src/main/java/com/madeleine/stamp)
- `MainActivity.kt`: Activity con `launchMode="singleTask"` (una sola ventana: lo compartido llega por `onNewIntent`), `StampApp` (ImageLoader de Coil), composable `App` (cada pantalla de la pila con su propio estado vía `key(stack.size, screen)`) y recepción de "Compartir" (si llega un enlace, muestra «Descarga el GIF y ábrelo desde la galería»).
- `ShareIntent.kt`: interpreta el intent de "Compartir" (archivo, enlace o nada). El manifiesto acepta `image/*`, `video/*` y `text/plain`.
- `AppViewModel.kt`: navegación, estado del editor, carga de medios y guardado en dos pasos: `encode` (comprime como lo recibe WhatsApp, para la vista previa final con su peso) y `saveEncoded` (guarda ese mismo archivo, sin volver a comprimir).
- `ui/EditorScreens.kt`: la vista previa se dibuja en segundo plano sobre dos bitmaps alternos (`rememberStickerPreview`, que devuelve también los ajustes con que se dibujó). Al pellizcar/arrastrar solo se transforma con `graphicsLayer` (de lo dibujado a ajustes+gesto); al soltar se aplican los ajustes y se redibuja. El diálogo de guardar muestra el sticker final animado y "X KB de 500 KB"; al editar uno guardado, se guarda en su mismo lugar.
- `ui/PackScreens.kt`: vista en grande (Editar, Mover a…, Usar como ícono, Borrar). Mantener presionado y arrastrar reordena (gestos sobre la `LazyVerticalGrid`); las imágenes se recargan según `image_data_version` porque un sticker editado conserva su nombre.
- `data/PackStore.kt`: paquetes en `filesDir/packs/<id>/` (pack.json, tray.png y s_*.webp), ícono elegible (`setTray`), `replaceSticker` (editar en su lugar), `moveSticker` (mismo tipo, con espacio; sube la versión de los dos paquetes), `reorder` y copia de seguridad en ZIP (`exportZip`/`importZip`, con los originales).
- `data/Originals.kt`: original y ajustes de cada sticker en `filesDir/originals/<paquete>/<sticker>/` (meta.json + source.png o source.webp animado + fondo.png). Fuera de `packs/`, así que el proveedor no lo expone. Los stickers viejos se editan desde el sticker terminado (`fromFinished`, con `StickerRenderer.FINISHED_SCALE`).
- `data/Prefs.kt`: ajustes (claves de API, autor), último paquete y emojis usados (guardado rápido) y separación de emojis.
- `provider/StickerContentProvider.kt`: contrato de WhatsApp (metadata, stickers, stickers_asset). **Los nombres de columnas y URIs deben coincidir exactamente** con el ejemplo oficial: https://github.com/WhatsApp/stickers/tree/main/Android
- `media/WebpEncoder.kt`: WebP fijo (≤100 KB) y WebP animado armado a mano (VP8X + ANIM + ANMF a partir de cuadros WebP de Android, ≤500 KB, ≤10 s).
- `media/StickerRenderer.kt`: compone cada cuadro a 512×512 (zoom/posición, borde blanco, texto).
- `media/MediaLoader.kt`: decide el formato por los primeros bytes (`kindOf`: GIF, WebP animado, video o imagen), sin fiarse del tipo MIME ni de la extensión. Fotos (ImageDecoder), GIF (Glide `StandardGifDecoder`), WebP animado (lee VP8X/ANMF y compone cada cuadro con posición, mezcla y borrado) y video (`getFramesAtIndex` por tandas; si falla, `getScaledFrameAtTime`). GIF y WebP pasan por el mismo remuestreo a cuadros parejos.
- `media/BackgroundRemover.kt`: ML Kit + recorte de bordes transparentes.
- `net/GifSearch.kt`: Giphy con HttpURLConnection.
- `ui/`: pantallas de Compose (Inicio, Paquete, Ajustes, Editor, Recortar video, Buscar GIF). Ajustes termina con «Acerca de» (versión desde `BuildConfig.VERSION_NAME` y enlace al repositorio).

## Reglas de WhatsApp (no romper)
- Sticker 512×512 WebP. Fijo ≤ 100 KB; animado ≤ 500 KB, duración total ≤ 10 s, cada cuadro ≥ 8 ms.
- Ícono del paquete: PNG 96×96, ≤ 50 KB.
- Paquete: 3 a 30 stickers, todos fijos o todos animados. De 1 a 3 emojis por sticker.
- Si cambia el contenido de un paquete, sube `image_data_version` (PackStore ya lo hace).

## Cómo compilar y probar
- Windows: `java` no está en el PATH. **No uses** el JDK de Android Studio (`...\Android Studio\jbr` es Java 25 y Gradle 8.11.1 no lo soporta).
  Usa el JDK 21 que está en `%USERPROFILE%\.jdks\jbr-21.0.11`:
  `$env:JAVA_HOME="$env:USERPROFILE\.jdks\jbr-21.0.11"` (PowerShell) o `export JAVA_HOME="$HOME/.jdks/jbr-21.0.11"` (Git Bash).
- Si `clean` falla por archivos bloqueados en `app/build`, corre antes `gradlew --stop`.
- Las pruebas están en `app/src/androidTest` (necesitan emulador o celular: AVD `Medium_Phone_API_37.0`). Medios de prueba en `androidTest/assets` (generados con `androidTest/generar_medios_de_prueba.py`).
- Las pruebas **no deben borrar paquetes existentes**: usa `TestPacks` (borra solo lo que la prueba creó). `gradle.properties` tiene `android.injected.androidTest.leaveApksInstalledAfterRun=true` para que correr pruebas no desinstale la app (eso borraría los paquetes).
- `local.properties` con `sdk.dir` lo crea Android Studio al abrir el proyecto la primera vez.
- Compilar: `gradlew assembleDebug` (Windows) / `./gradlew assembleDebug`.
- **Instalable para el celular: `gradlew assembleRelease`** → `app/build/outputs/apk/release/app-release.apk` (copiado como `Stamp.apk` en la raíz). Usa R8 (minify + shrinkResources, ~5 MB en vez de ~62 MB). Se firma con la llave de depuración `%USERPROFILE%\.android\debug.keystore` (app personal): las actualizaciones deben firmarse con esa misma llave, o habrá que desinstalar y se pierden los paquetes (usa antes la copia de seguridad). Sube `versionCode` en cada instalable nuevo.
- R8: `app/proguard-rules.pro` conserva todo `com.madeleine.stamp.**` (el proveedor de WhatsApp y los datos dependen de esos nombres). Para correr las pruebas contra la versión optimizada: `gradlew -Pstamp.testBuildType=release connectedReleaseAndroidTest` (agrega `proguard-release-tests.pro`, que solo se usa en ese caso).
- Lint: `gradlew lintDebug`.
- Tests unitarios: `gradlew testDebugUnitTest`. Tests en emulador o celular: `gradlew connectedDebugAndroidTest`.

## Plan de trabajo sugerido
1. Hacer que `assembleDebug` compile sin errores. Corregir lo mínimo necesario, sin cambiar el comportamiento.
2. Agregar pruebas:
   - Unitarias/instrumentadas para `WebpEncoder`: el WebP animado debe decodificarse con `ImageDecoder` como `AnimatedImageDrawable`, ser de 512×512, pesar ≤ 500 KB y durar ≤ 10 s. El fijo debe pesar ≤ 100 KB.
   - Validación del paquete según las reglas del validador oficial (`StickerPackValidator` del repo de WhatsApp): tamaños, pesos, cantidad, emojis e ícono.
   - `StickerContentProvider`: consultar `metadata`, `metadata/<id>`, `stickers/<id>` y abrir `stickers_asset/<id>/<archivo>`.
   - `Emojis.split` y lectura/escritura de `PackStore`.
3. Correr lint y arreglar advertencias relevantes.
4. Probar la app en un emulador (galería, editor, guardado, paquetes). WhatsApp no se puede probar en el emulador; esa prueba final es en un celular real.
5. Mejoras opcionales, **solo si ella las aprueba**: deshacer/rehacer en el editor, recortar a mano el fondo, más fuentes de texto, ícono de paquete elegible.

## Puntos a revisar con atención
- GIF: ya se usa Glide `gifdecoder` (con `Movie`, los GIF con retardo 0 se abrían como imagen fija).
- Uso de memoria con videos largos (los cuadros se guardan en RAM; está activado `largeHeap`).
- Extracción de video: ahora usa `getFramesAtIndex` por tandas (5 s de video: de 43 s a ~16 s en el emulador). Falta medirlo en el celular, sobre todo con videos 4K o rotados.
- El selector de fotos de Android etiqueta por su cuenta: llama «GIF» a un WebP animado y «Foto» a un MP4 con extensión .gif. Stamp no depende de esas etiquetas.
- WhatsApp no se puede probar en el emulador: la prueba final de agregar paquetes es en el celular.
- Capturas para comparar la interfaz: `capturas/antes|despues/claro|oscuro/` (no se suben a git).

## Repositorio
- GitHub (privado): https://github.com/JuiceeWrldd/stamp, rama `main`.
- `.gitignore` excluye `*.apk`, `*.aab`, `*.keystore`, `*.jks`, `capturas/`, `local.properties` y carpetas de compilación. Nunca subas llaves ni claves de API (la de Giphy vive solo en el celular).
