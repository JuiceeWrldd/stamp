package com.madeleine.stamp.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.EditorSource
import com.madeleine.stamp.media.MediaLoader
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.media.WebpEncoder
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/** Lo necesario para volver a abrir un sticker en el editor. */
class EditableSticker(
    val source: EditorSource,
    /** La foto con fondo, si en el editor se le había quitado el fondo (para "Restaurar el fondo"). */
    val withBackground: Bitmap?,
    val params: EditParams,
)

/**
 * Imagen original y ajustes de cada sticker, para poder editarlo después de guardado.
 *
 * originals/<paquete>/<sticker>/meta.json   -> ajustes (tamaño, posición, borde, texto…)
 * originals/<paquete>/<sticker>/source.png  -> imagen fija original (o source.webp: cuadros animados)
 * originals/<paquete>/<sticker>/fondo.png   -> la foto con fondo, si se le quitó
 *
 * Está fuera de packs/, así que el StickerContentProvider (lo único que lee WhatsApp) no la expone.
 */
object Originals {
    const val ROOT = "originals"
    val FILES = setOf("meta.json", "source.png", "source.webp", "fondo.png")

    fun root(context: Context) = File(context.filesDir, ROOT)
    fun packDir(context: Context, packId: String) = File(root(context), packId)
    fun dir(context: Context, packId: String, sticker: String) = File(packDir(context, packId), sticker)

    fun exists(context: Context, packId: String, sticker: String) = File(dir(context, packId, sticker), "meta.json").isFile

    fun save(context: Context, packId: String, sticker: String, source: EditorSource, withBackground: Bitmap?, params: EditParams) {
        val tmp = File(packDir(context, packId), "$sticker.tmp").apply { deleteRecursively(); mkdirs() }
        val meta = JSONObject().put("params", paramsToJson(params))
        when (source) {
            is EditorSource.Still -> {
                png(source.bitmap, File(tmp, "source.png"))
                meta.put("type", "still")
            }
            is EditorSource.Animated -> {
                File(tmp, "source.webp").writeBytes(WebpEncoder.encodeFrames(source.frames, source.frameMs))
                meta.put("type", "animated").put("frameMs", source.frameMs).put("frames", source.frames.size)
            }
        }
        if (withBackground != null) png(withBackground, File(tmp, "fondo.png"))
        File(tmp, "meta.json").writeText(meta.toString())
        val target = dir(context, packId, sticker)
        target.deleteRecursively()
        if (!tmp.renameTo(target)) {
            tmp.copyRecursively(target, overwrite = true)
            tmp.deleteRecursively()
        }
    }

    /** El original guardado, o null si el sticker es anterior a esta función. */
    fun load(context: Context, packId: String, sticker: String): EditableSticker? {
        val d = dir(context, packId, sticker)
        val meta = try {
            JSONObject(File(d, "meta.json").readText())
        } catch (e: Exception) {
            return null
        }
        val params = paramsFromJson(meta.optJSONObject("params") ?: JSONObject())
        val source = if (meta.optString("type") == "animated") {
            val frameMs = meta.optInt("frameMs", 100).coerceIn(8, 1000)
            val count = meta.optInt("frames", 0)
            val bytes = File(d, "source.webp").takeIf { it.isFile }?.readBytes() ?: return null
            MediaLoader.fromAnimatedWebp(bytes, fps = (1000 / frameMs).coerceAtLeast(1), maxMs = count * frameMs + frameMs)
        } else {
            EditorSource.Still(decode(File(d, "source.png")) ?: return null)
        }
        return EditableSticker(source, decode(File(d, "fondo.png")), params)
    }

    /**
     * Para stickers guardados antes de que existieran los originales: parte del sticker
     * terminado, con una escala que lo vuelve a dibujar igual.
     */
    fun fromFinished(file: File, animated: Boolean): EditableSticker {
        val params = EditParams(scale = StickerRenderer.FINISHED_SCALE)
        val source = if (animated) {
            val bytes = file.readBytes()
            val ms = frameDurationMs(bytes)
            MediaLoader.fromAnimatedWebp(bytes, fps = (1000f / ms).roundToInt().coerceIn(1, 30), maxMs = 10_000)
        } else {
            EditorSource.Still(decode(file) ?: throw IllegalStateException("No pude abrir el sticker"))
        }
        return EditableSticker(source, null, params)
    }

    fun delete(context: Context, packId: String, sticker: String) {
        dir(context, packId, sticker).deleteRecursively()
    }

    fun deletePack(context: Context, packId: String) {
        packDir(context, packId).deleteRecursively()
    }

    fun move(context: Context, fromPack: String, sticker: String, toPack: String, newName: String) {
        val from = dir(context, fromPack, sticker)
        if (!from.isDirectory) return
        val to = dir(context, toPack, newName).apply { parentFile?.mkdirs(); deleteRecursively() }
        if (!from.renameTo(to)) {
            from.copyRecursively(to, overwrite = true)
            from.deleteRecursively()
        }
    }

    // ---------- utilidades ----------

    private fun png(bmp: Bitmap, file: File) = FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun decode(file: File): Bitmap? = if (!file.isFile) null else try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
            .let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    } catch (e: Exception) {
        null
    }

    /** Duración del primer cuadro (ANMF) de un WebP animado; 100 ms si no se puede leer. */
    private fun frameDurationMs(b: ByteArray): Int {
        var pos = 12
        while (pos + 8 <= b.size) {
            val cc = String(b, pos, 4, Charsets.US_ASCII)
            val n = (b[pos + 4].toInt() and 0xFF) or ((b[pos + 5].toInt() and 0xFF) shl 8) or
                ((b[pos + 6].toInt() and 0xFF) shl 16) or ((b[pos + 7].toInt() and 0xFF) shl 24)
            if (cc == "ANMF" && n >= 16) {
                val o = pos + 8 + 12
                val d = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)
                return if (d < 8) 100 else d
            }
            if (n < 0) break
            pos += 8 + n + (n and 1)
        }
        return 100
    }

    fun paramsToJson(p: EditParams) = JSONObject()
        .put("scale", p.scale.toDouble())
        .put("offsetX", p.offsetX.toDouble())
        .put("offsetY", p.offsetY.toDouble())
        .put("outline", p.outline)
        .put("text", p.text)
        .put("textTop", p.textTop)
        .put("textColor", p.textColor)
        .put("textSize", p.textSize.toDouble())

    fun paramsFromJson(o: JSONObject): EditParams {
        val d = EditParams()
        return EditParams(
            scale = o.optDouble("scale", d.scale.toDouble()).toFloat(),
            offsetX = o.optDouble("offsetX", 0.0).toFloat(),
            offsetY = o.optDouble("offsetY", 0.0).toFloat(),
            outline = o.optBoolean("outline", false),
            text = o.optString("text", ""),
            textTop = o.optBoolean("textTop", false),
            textColor = o.optInt("textColor", d.textColor),
            textSize = o.optDouble("textSize", d.textSize.toDouble()).toFloat(),
        )
    }
}
