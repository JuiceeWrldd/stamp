package com.madeleine.stamp

import com.madeleine.stamp.data.Originals
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.madeleine.stamp.data.Emojis
import com.madeleine.stamp.data.PackStore
import com.madeleine.stamp.data.Prefs
import com.madeleine.stamp.data.StickerPack
import com.madeleine.stamp.media.BackgroundRemover
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.EditorSource
import com.madeleine.stamp.media.MediaLoader
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.media.WebpEncoder
import com.madeleine.stamp.net.GifResult
import com.madeleine.stamp.net.GifSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data class Pack(val id: String) : Screen
    data object Search : Screen
    data class VideoTrim(val uri: Uri, val durationMs: Long) : Screen
    data object Editor : Screen
    data object Settings : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication()

    // ---------- Navegación ----------
    var stack by mutableStateOf<List<Screen>>(listOf(Screen.Home))
        private set
    val screen: Screen get() = stack.last()
    fun go(s: Screen) { stack = stack + s }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) }

    // ---------- Paquetes ----------
    var packs by mutableStateOf<List<StickerPack>>(emptyList())
        private set
    fun refresh() { packs = PackStore.loadAll(ctx) }
    fun pack(id: String): StickerPack? = packs.firstOrNull { it.id == id }

    /** Paquete desde el que se empezó a crear (para preseleccionarlo al guardar). */
    var targetPackId: String? = null

    /** Sticker ya guardado que se está editando (null = sticker nuevo). */
    data class EditTarget(val packId: String, val fileName: String, val emojis: List<String>)

    var editing by mutableStateOf<EditTarget?>(null)
        private set

    /** Ajustes con los que abre el editor (los del sticker guardado, al editarlo). */
    var initialParams = EditParams()
        private set

    /** Llegó algo con "Compartir": el editor abre directo el diálogo de guardar. */
    var quickSave by mutableStateOf(false)

    /** Llegó un enlace con "Compartir" (no la imagen): se muestra cómo descargarla. */
    var linkShared by mutableStateOf(false)

    // ---------- Editor ----------
    var source by mutableStateOf<EditorSource?>(null)
        private set
    private var originalStill: Bitmap? = null
    var canUndoBackground by mutableStateOf(false)
        private set

    // ---------- Estado de carga ----------
    var busy by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set

    fun toast(msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    private fun postProgress(p: Float) {
        viewModelScope.launch { progress = p }
    }

    private fun runBusy(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        viewModelScope.launch {
            busy = label
            progress = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                toast("El archivo es muy pesado para procesarlo. Prueba con algo más corto o más pequeño.")
            } catch (e: Throwable) {
                toast(e.message ?: "Ocurrió un error")
            } finally {
                busy = null
                progress = null
            }
        }
    }

    private fun replaceSource(s: EditorSource?) {
        source = s
        originalStill = null
        canUndoBackground = false
        editing = null
        initialParams = EditParams()
    }

    /** Abre en el editor un sticker ya guardado, con sus ajustes (o desde el sticker terminado). */
    fun editSticker(packId: String, fileName: String) = runBusy("Abriendo…") {
        val pack = PackStore.get(ctx, packId) ?: error("No encontré el paquete")
        val sticker = pack.stickers.firstOrNull { it.fileName == fileName } ?: error("Ese sticker ya no está en el paquete")
        val editable = withContext(Dispatchers.Default) {
            Originals.load(ctx, packId, fileName)
                ?: Originals.fromFinished(PackStore.stickerFile(ctx, packId, fileName), pack.animated)
        }
        if ((editable.source is EditorSource.Animated) != pack.animated) error("No pude abrir el original de ese sticker")
        replaceSource(editable.source)
        editable.withBackground?.let {
            originalStill = it
            canUndoBackground = true
        }
        initialParams = editable.params
        editing = EditTarget(packId, fileName, sticker.emojis)
        quickSave = false
        go(Screen.Editor)
    }

    fun moveSticker(fromId: String, fileName: String, toId: String) {
        try {
            val from = pack(fromId)
            val to = pack(toId)
            val left = PackStore.moveSticker(ctx, fromId, fileName, toId)
            refresh()
            toast(
                if (left < PackStore.MIN_STICKERS) {
                    "Movido. A «${from?.name}» le quedan $left (WhatsApp pide mínimo 3)."
                } else {
                    "Movido a «${to?.name}»"
                }
            )
        } catch (e: Exception) {
            toast(e.message ?: "No se pudo mover el sticker")
        }
    }

    fun reorder(packId: String, order: List<String>) {
        try {
            PackStore.reorder(ctx, packId, order)
        } catch (e: Exception) {
            toast(e.message ?: "No se pudo cambiar el orden")
        }
        refresh()
    }

    /** @param quick true cuando llega desde "Compartir": se abre directo el guardado rápido. */
    fun openUri(uri: Uri, quick: Boolean = false) = runBusy("Abriendo…") {
        quickSave = quick
        // Lo compartido reemplaza lo que hubiera abierto: se empieza desde el inicio
        if (quick) stack = listOf(Screen.Home)
        // Se decide por el contenido real: desde Tenor o el navegador llegan "GIF" que en
        // realidad son WebP animados o videos MP4, a veces con un tipo que no corresponde.
        when (withContext(Dispatchers.IO) { MediaLoader.kindOf(ctx, uri) }) {
            MediaLoader.Kind.VIDEO -> {
                val d = withContext(Dispatchers.IO) { MediaLoader.videoDurationMs(ctx, uri) }
                if (d <= 0) error("No pude leer ese video")
                go(Screen.VideoTrim(uri, d))
            }
            MediaLoader.Kind.GIF, MediaLoader.Kind.ANIMATED_WEBP -> {
                val bytes = withContext(Dispatchers.IO) { MediaLoader.readBytes(ctx, uri) }
                replaceSource(withContext(Dispatchers.Default) { MediaLoader.fromAnimatedBytes(bytes) })
                go(Screen.Editor)
            }
            MediaLoader.Kind.IMAGE -> {
                val bmp = withContext(Dispatchers.IO) { MediaLoader.loadStill(ctx, uri) }
                replaceSource(EditorSource.Still(bmp))
                go(Screen.Editor)
            }
        }
    }

    fun openGif(result: GifResult) = runBusy("Descargando GIF…") {
        quickSave = false
        val bytes = GifSearch.download(result.fullUrl)
        replaceSource(withContext(Dispatchers.Default) { MediaLoader.fromAnimatedBytes(bytes) })
        go(Screen.Editor)
    }

    fun extractVideo(uri: Uri, startMs: Long, lengthMs: Long, fps: Int) = runBusy("Leyendo el video…") {
        val src = withContext(Dispatchers.Default) {
            MediaLoader.fromVideo(ctx, uri, startMs, lengthMs, fps) { postProgress(it) }
        }
        replaceSource(src)
        stack = stack.dropLast(1) + Screen.Editor
    }

    fun removeBackground() {
        val s = source as? EditorSource.Still ?: return
        runBusy("Quitando el fondo…") {
            val fg = BackgroundRemover.remove(s.bitmap)
            originalStill = s.bitmap
            source = EditorSource.Still(fg)
            canUndoBackground = true
        }
    }

    /** Vuelve a una versión anterior de la imagen (para "Deshacer" en el editor). */
    fun restoreSource(s: EditorSource) {
        source = s
        if ((s as? EditorSource.Still)?.bitmap === originalStill) {
            originalStill = null
            canUndoBackground = false
        }
    }

    fun undoBackground() {
        originalStill?.let { source = EditorSource.Still(it) }
        originalStill = null
        canUndoBackground = false
    }

    /** El sticker ya comprimido tal como lo recibe WhatsApp. */
    class Encoded(val bytes: ByteArray, val preview: Bitmap, val animated: Boolean)

    /**
     * Comprime lo que se está editando con los ajustes [params], sin guardar nada.
     * Se usa para la vista previa final del diálogo de guardar; luego se guarda ese mismo archivo.
     */
    suspend fun encode(params: EditParams, onProgress: (Float) -> Unit): Encoded {
        val src = source ?: error("No hay nada que guardar")
        return withContext(Dispatchers.Default) {
            val job = coroutineContext[Job]
            when (src) {
                is EditorSource.Still -> {
                    val r = StickerRenderer.render(src.bitmap, params)
                    Encoded(WebpEncoder.encodeStatic(r), r, animated = false)
                }
                is EditorSource.Animated -> {
                    val preview = StickerRenderer.render(src.frames[0], params)
                    val bytes = WebpEncoder.encodeAnimated(
                        frameCount = src.frames.size,
                        frameMs = src.frameMs,
                        render = { i, into -> StickerRenderer.render(src.frames[i], params, into) },
                        onProgress = {
                            // Si se cierra el diálogo, deja de comprimir
                            if (job?.isActive == false) throw CancellationException()
                            onProgress(it)
                        },
                    )
                    Encoded(bytes, preview, animated = true)
                }
            }
        }
    }

    /** Guarda en un paquete el sticker ya comprimido por [encode]. */
    /**
     * Guarda el sticker ya comprimido: en un paquete (nuevo sticker) o en su mismo lugar (si se
     * estaba editando uno guardado). También guarda el original y los [params] para editarlo después.
     */
    fun saveEncoded(encoded: Encoded, params: EditParams, packId: String?, newPackName: String, emojiText: String) =
        runBusy("Guardando…") {
            val emojis = Emojis.split(emojiText)
            quickSave = false
            val src = source
            val withBackground = if (canUndoBackground) originalStill else null
            val target = editing
            val pid = withContext(Dispatchers.IO) {
                val id: String
                val fileName: String
                if (target != null) {
                    id = target.packId
                    fileName = target.fileName
                    PackStore.replaceSticker(ctx, id, fileName, encoded.bytes, emojis)
                } else {
                    id = packId ?: PackStore.createPack(
                        ctx, newPackName.ifBlank { "Mis stickers" }, Prefs.publisher(ctx), encoded.animated
                    ).id
                    fileName = PackStore.addSticker(ctx, id, encoded.bytes, encoded.preview, emojis)
                }
                Prefs.rememberSave(ctx, id, emojis.joinToString(""))
                // El original es un extra: si no se puede guardar, el sticker igual queda guardado
                if (src != null) {
                    try {
                        Originals.save(ctx, id, fileName, src, withBackground, params)
                    } catch (e: Throwable) {
                        Originals.delete(ctx, id, fileName)
                    }
                }
                id
            }
            refresh()
            replaceSource(null)
            stack = listOf(Screen.Home, Screen.Pack(pid))
            toast(
                if (target != null) "Sticker actualizado (${(encoded.bytes.size + 1023) / 1024} KB)"
                else "Sticker guardado (${(encoded.bytes.size + 1023) / 1024} KB)"
            )
        }

    fun deleteSticker(packId: String, fileName: String) {
        PackStore.deleteSticker(ctx, packId, fileName)
        refresh()
    }

    fun renamePack(packId: String, name: String) {
        if (name.isBlank()) return
        PackStore.renamePack(ctx, packId, name)
        refresh()
    }

    fun setPackIcon(packId: String, fileName: String) = runBusy("Cambiando el ícono…") {
        withContext(Dispatchers.IO) { PackStore.setTray(ctx, packId, fileName) }
        refresh()
        toast("Ícono del paquete actualizado")
    }

    fun exportBackup(uri: Uri) = runBusy("Guardando la copia…") {
        val n = withContext(Dispatchers.IO) {
            val out = ctx.contentResolver.openOutputStream(uri) ?: error("No pude crear el archivo")
            PackStore.exportZip(ctx, out)
        }
        toast(if (n == 1) "Copia guardada con 1 paquete" else "Copia guardada con $n paquetes")
    }

    fun importBackup(uri: Uri) = runBusy("Restaurando la copia…") {
        val r = withContext(Dispatchers.IO) {
            val input = ctx.contentResolver.openInputStream(uri) ?: error("No pude abrir el archivo")
            input.use { PackStore.importZip(ctx, it) }
        }
        refresh()
        toast(
            buildString {
                append(if (r.restored == 1) "Se restauró 1 paquete" else "Se restauraron ${r.restored} paquetes")
                if (r.skipped > 0) append(" (${r.skipped} ya estaban en la app y no se tocaron)")
            }
        )
    }

    fun deletePack(packId: String) {
        PackStore.deletePack(ctx, packId)
        refresh()
        stack = listOf(Screen.Home)
    }
}
