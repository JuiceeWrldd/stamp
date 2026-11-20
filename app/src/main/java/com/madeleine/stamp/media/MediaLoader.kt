package com.madeleine.stamp.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.bumptech.glide.gifdecoder.GifDecoder
import com.bumptech.glide.gifdecoder.GifHeaderParser
import com.bumptech.glide.gifdecoder.StandardGifDecoder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Lo que se está editando: una imagen fija o una lista de cuadros. */
sealed interface EditorSource {
    data class Still(val bitmap: Bitmap) : EditorSource
    data class Animated(val frames: List<Bitmap>, val frameMs: Int) : EditorSource
}

object MediaLoader {
    private const val MAX_STILL = 1024
    private const val MAX_FRAME = 512

    fun readBytes(context: Context, uri: Uri, maxBytes: Int = 40_000_000): ByteArray {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No pude abrir el archivo")
        input.use {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("El archivo es demasiado pesado")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    /** Foto (JPG, PNG, WebP, HEIC…). Respeta la rotación de la cámara. */
    fun loadStill(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val biggest = max(w, h)
            if (biggest > MAX_STILL) {
                val s = MAX_STILL.toFloat() / biggest
                decoder.setTargetSize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
            }
        }
        return toArgb(bmp)
    }

    /** Entrega bitmaps nuevos al decodificador de GIF (no se recicla nada: cada cuadro se copia). */
    private object GifBitmaps : GifDecoder.BitmapProvider {
        override fun obtain(width: Int, height: Int, config: Bitmap.Config): Bitmap = Bitmap.createBitmap(width, height, config)
        override fun release(bitmap: Bitmap) {}
        override fun obtainByteArray(size: Int) = ByteArray(size)
        override fun release(bytes: ByteArray) {}
        override fun obtainIntArray(size: Int) = IntArray(size)
        override fun release(array: IntArray) {}
    }

    /**
     * GIF (de la galería o de Giphy) -> cuadros a [fps] cuadros por segundo.
     * Respeta la duración real de cada cuadro, la transparencia y los cuadros parciales.
     */
    fun fromGif(bytes: ByteArray, fps: Int = 10, maxMs: Int = 8000): EditorSource {
        val header = GifHeaderParser().setData(bytes).parseHeader()
        if (header.status == GifDecoder.STATUS_FORMAT_ERROR || header.status == GifDecoder.STATUS_OPEN_ERROR ||
            header.numFrames <= 0 || header.width <= 0 || header.height <= 0
        ) {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("No pude leer ese GIF")
            return EditorSource.Still(toArgb(bmp))
        }
        // Los GIF enormes se leen reducidos para no llenar la memoria
        var sample = 1
        while (max(header.width, header.height) / sample > 2 * MAX_FRAME) sample *= 2
        val decoder = StandardGifDecoder(GifBitmaps, header, ByteBuffer.wrap(bytes), sample)
        decoder.setDefaultBitmapConfig(Bitmap.Config.ARGB_8888)

        fun nextScaled(): Bitmap? {
            decoder.advance()
            val f = decoder.nextFrame ?: return null
            return fit(f, MAX_FRAME)
        }

        val n = decoder.frameCount
        if (n == 1) {
            val f = nextScaled() ?: throw IOException("No pude leer ese GIF")
            return EditorSource.Still(f)
        }
        val delays = IntArray(n) { decoder.getDelay(it).coerceAtLeast(20) }
        return resample(delays, fps, maxMs, ::nextScaled) { decoder.resetFrameIndex() }
    }

    /**
     * Pasa una animación de cuadros con duraciones distintas ([delays]) a cuadros parejos de
     * 1000/[fps] ms. [next] entrega el siguiente cuadro ya compuesto; [reset] vuelve al primero.
     */
    private fun resample(
        delays: IntArray,
        fps: Int,
        maxMs: Int,
        next: () -> Bitmap?,
        reset: () -> Unit,
    ): EditorSource.Animated {
        val n = delays.size
        val total = delays.sum()
        val frameMs = 1000 / fps
        val count = max(2, min(total, maxMs) / frameMs)
        val frames = ArrayList<Bitmap>(count)
        var current: Bitmap? = null
        var index = -1
        var start = 0
        var end = 0
        for (i in 0 until count) {
            val t = (i * frameMs) % total
            if (t < start) { // la animación es más corta que el fragmento: vuelve a empezar
                reset()
                index = -1
                start = 0
                end = 0
            }
            while ((index < 0 || t >= end) && index < n - 1) {
                current = next() ?: break
                index++
                start = end
                end += delays[index]
            }
            frames += current ?: throw IOException("No pude leer la animación")
        }
        return EditorSource.Animated(frames, frameMs)
    }

    // ---------- Detectar el formato real ----------

    /** Qué es de verdad un archivo, sin fiarse de su extensión ni del tipo que declara quien lo comparte. */
    enum class Kind { GIF, ANIMATED_WEBP, VIDEO, IMAGE }

    private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1", "avif", "avis")

    /** Decide por los primeros bytes ([head], idealmente 32) y usa [mime] solo si no los reconoce. */
    fun kindOf(head: ByteArray, mime: String?): Kind {
        fun ascii(o: Int, n: Int) = if (head.size >= o + n) String(head, o, n, Charsets.US_ASCII) else ""
        return when {
            ascii(0, 4) == "GIF8" -> Kind.GIF
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP" ->
                if (ascii(12, 4) == "VP8X" && head.size > 20 && (head[20].toInt() and 0x02) != 0) Kind.ANIMATED_WEBP else Kind.IMAGE
            ascii(4, 4) == "ftyp" -> if (ascii(8, 4) in HEIF_BRANDS) Kind.IMAGE else Kind.VIDEO // MP4, MOV, 3GP
            head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
                head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() -> Kind.VIDEO // WebM / MKV
            head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> Kind.IMAGE // JPEG
            ascii(1, 3) == "PNG" && head[0] == 0x89.toByte() -> Kind.IMAGE
            mime?.startsWith("video/") == true -> Kind.VIDEO
            mime == "image/gif" -> Kind.GIF
            else -> Kind.IMAGE
        }
    }

    fun kindOf(context: Context, uri: Uri): Kind {
        val head = context.contentResolver.openInputStream(uri)?.use { input ->
            val b = ByteArray(32)
            var n = 0
            while (n < b.size) {
                val r = input.read(b, n, b.size - n)
                if (r < 0) break
                n += r
            }
            b.copyOf(n)
        } ?: throw IOException("No pude abrir el archivo")
        return kindOf(head, context.contentResolver.getType(uri))
    }

    /** GIF o WebP animado (descargado de Giphy, compartido desde otra app o de la galería). */
    fun fromAnimatedBytes(bytes: ByteArray, fps: Int = 10, maxMs: Int = 8000): EditorSource =
        if (kindOf(bytes.copyOf(minOf(32, bytes.size)), null) == Kind.ANIMATED_WEBP) fromAnimatedWebp(bytes, fps, maxMs)
        else fromGif(bytes, fps, maxMs)

    // ---------- WebP animado ----------

    private class WebpFrame(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val durationMs: Int,
        val blend: Boolean,
        val dispose: Boolean,
        val data: ByteArray, // subbloques ALPH / VP8 / VP8L
    )

    /**
     * WebP animado -> cuadros a [fps] cuadros por segundo. Android no trae un decodificador
     * cuadro por cuadro, así que se lee el contenedor (VP8X + ANIM + ANMF), se decodifica cada
     * cuadro como un WebP fijo y se compone respetando posición, mezcla y borrado.
     */
    fun fromAnimatedWebp(bytes: ByteArray, fps: Int = 10, maxMs: Int = 8000): EditorSource {
        val chunks = riffChunks(bytes, 12)
        val vp8x = chunks.firstOrNull { it.first == "VP8X" }?.second ?: throw IOException("Ese WebP no es animado")
        if (vp8x.size < 10) throw IOException("WebP dañado")
        val cw = le24(vp8x, 4) + 1
        val ch = le24(vp8x, 7) + 1
        val frames = chunks.filter { it.first == "ANMF" }.map { (_, d) ->
            if (d.size < 16) throw IOException("WebP dañado")
            val dur = le24(d, 12)
            WebpFrame(
                x = le24(d, 0) * 2,
                y = le24(d, 3) * 2,
                w = le24(d, 6) + 1,
                h = le24(d, 9) + 1,
                // Igual que los navegadores: 10 ms o menos se muestra a 100 ms
                durationMs = if (dur <= 10) 100 else dur,
                blend = (d[15].toInt() and 0x02) == 0,
                dispose = (d[15].toInt() and 0x01) != 0,
                data = d.copyOfRange(16, d.size),
            )
        }
        if (frames.isEmpty()) throw IOException("Ese WebP no es animado")

        // Lienzo reducido si la animación es enorme, para no llenar la memoria
        val scale = min(1f, 2f * MAX_FRAME / max(cw, ch))
        val canvasBmp = Bitmap.createBitmap(
            max(1, (cw * scale).roundToInt()), max(1, (ch * scale).roundToInt()), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(canvasBmp)
        val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        val over = Paint(Paint.FILTER_BITMAP_FLAG)
        val replace = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        var index = -1
        var toClear: RectF? = null

        fun rectOf(f: WebpFrame) = RectF(f.x * scale, f.y * scale, (f.x + f.w) * scale, (f.y + f.h) * scale)

        fun next(): Bitmap? {
            if (index + 1 >= frames.size) return null
            index++
            toClear?.let { canvas.drawRect(it, clear) }
            val f = frames[index]
            val bmp = decodeWebpFrame(f) ?: return null
            canvas.drawBitmap(bmp, null, rectOf(f), if (f.blend) over else replace)
            toClear = if (f.dispose) rectOf(f) else null
            return fit(canvasBmp, MAX_FRAME)
        }

        fun reset() {
            canvasBmp.eraseColor(0)
            index = -1
            toClear = null
        }

        if (frames.size == 1) return EditorSource.Still(next() ?: throw IOException("No pude leer ese WebP"))
        return resample(IntArray(frames.size) { frames[it].durationMs }, fps, maxMs, ::next, ::reset)
    }

    /** Arma un WebP fijo con los subbloques de un cuadro y lo decodifica. */
    private fun decodeWebpFrame(f: WebpFrame): Bitmap? {
        val hasAlpha = riffChunks(f.data, 0).any { it.first == "ALPH" }
        val body = ByteArrayOutputStream()
        if (hasAlpha) {
            val vp8x = ByteArray(10)
            vp8x[0] = 0x10 // tiene alfa
            put24(vp8x, 4, f.w - 1)
            put24(vp8x, 7, f.h - 1)
            body.write("VP8X".toByteArray(Charsets.US_ASCII))
            body.write(le32(vp8x.size))
            body.write(vp8x)
        }
        body.write(f.data)
        val b = body.toByteArray()
        val webp = ByteArrayOutputStream(b.size + 12)
        webp.write("RIFF".toByteArray(Charsets.US_ASCII))
        webp.write(le32(4 + b.size))
        webp.write("WEBP".toByteArray(Charsets.US_ASCII))
        webp.write(b)
        val out = webp.toByteArray()
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return BitmapFactory.decodeByteArray(out, 0, out.size, opts)
    }

    /** Bloques RIFF (fourcc, datos) a partir de [start] (12 para un archivo WebP completo, 0 para subbloques). */
    private fun riffChunks(b: ByteArray, start: Int): List<Pair<String, ByteArray>> {
        if (start == 12 && (b.size < 12 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WEBP")) {
            throw IOException("No es un archivo WebP")
        }
        val out = mutableListOf<Pair<String, ByteArray>>()
        var pos = start
        while (pos + 8 <= b.size) {
            val cc = String(b, pos, 4, Charsets.US_ASCII)
            val n = le24(b, pos + 4) or ((b[pos + 7].toInt() and 0xFF) shl 24)
            if (n < 0 || pos + 8 + n > b.size) break
            out += cc to b.copyOfRange(pos + 8, pos + 8 + n)
            pos += 8 + n + (n and 1)
        }
        return out
    }

    private fun le24(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)

    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun put24(b: ByteArray, o: Int, v: Int) {
        b[o] = v.toByte()
        b[o + 1] = (v shr 8).toByte()
        b[o + 2] = (v shr 16).toByte()
    }

    fun videoDurationMs(context: Context, uri: Uri): Long {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            return r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            r.release()
        }
    }

    fun videoFrame(context: Context, uri: Uri, timeMs: Long): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            return r.getScaledFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, MAX_FRAME, MAX_FRAME)
        } catch (e: Exception) {
            return null
        } finally {
            r.release()
        }
    }

    /** Fragmento de un video -> cuadros. */
    fun fromVideo(
        context: Context,
        uri: Uri,
        startMs: Long,
        lengthMs: Long,
        fps: Int,
        onProgress: (Float) -> Unit,
    ): EditorSource.Animated {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val frameMs = 1000 / fps
            val count = max(2, (lengthMs / frameMs).toInt())
            val times = List(count) { startMs + it.toLong() * frameMs }
            val frames = try {
                framesByIndex(r, times, onProgress)
            } catch (e: Exception) {
                null
            } ?: framesByTime(r, times, onProgress)
            if (frames.size < 2) throw IOException("No pude leer los cuadros de ese video")
            return EditorSource.Animated(frames, frameMs)
        } finally {
            r.release()
        }
    }

    /**
     * Rápido: decodifica tandas de cuadros seguidos con getFramesAtIndex (un solo salto por tanda)
     * en vez de buscar cada cuadro por separado desde el cuadro clave anterior.
     * Devuelve null si el video no informa cuántos cuadros tiene.
     */
    private fun framesByIndex(r: MediaMetadataRetriever, times: List<Long>, onProgress: (Float) -> Unit): List<Bitmap>? {
        val total = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: return null
        val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
        val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
        if (total < 2 || duration <= 0 || w <= 0 || h <= 0) return null
        // Cuántos cuadros a resolución completa caben a la vez en ~48 MB
        val batch = (48_000_000L / (w.toLong() * h * 4)).toInt().coerceIn(1, 30)
        val indices = times.map { ((it * total) / duration).toInt().coerceIn(0, total - 1) }
        val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.ARGB_8888 }
        val out = ArrayList<Bitmap>(times.size)
        var i = 0
        while (i < indices.size) {
            val first = indices[i]
            var last = i
            while (last + 1 < indices.size && indices[last + 1] - first < batch) last++
            val got = r.getFramesAtIndex(first, indices[last] - first + 1, params)
            if (got.isEmpty()) return null
            for (j in i..last) out += fit(got[(indices[j] - first).coerceAtMost(got.size - 1)], MAX_FRAME)
            got.forEach { it.recycle() }
            i = last + 1
            onProgress(i.toFloat() / indices.size)
        }
        return out
    }

    /** Lento pero universal: busca cada cuadro por su tiempo. */
    private fun framesByTime(r: MediaMetadataRetriever, times: List<Long>, onProgress: (Float) -> Unit): List<Bitmap> {
        val out = ArrayList<Bitmap>(times.size)
        for ((i, t) in times.withIndex()) {
            val f = r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, MAX_FRAME, MAX_FRAME)
            if (f != null) out += toArgb(f)
            onProgress((i + 1f) / times.size)
        }
        return out
    }

    /** Copia ARGB_8888 de [b] cuyo lado mayor no pasa de [maxSide] (siempre un bitmap nuevo). */
    private fun fit(b: Bitmap, maxSide: Int): Bitmap {
        val s = min(1f, maxSide.toFloat() / max(b.width, b.height))
        val out = Bitmap.createBitmap(max(1, (b.width * s).roundToInt()), max(1, (b.height * s).roundToInt()), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(out.width.toFloat() / b.width, out.height.toFloat() / b.height)
        c.drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun toArgb(b: Bitmap): Bitmap =
        if (b.config == Bitmap.Config.ARGB_8888) b else (b.copy(Bitmap.Config.ARGB_8888, false) ?: b)
}
