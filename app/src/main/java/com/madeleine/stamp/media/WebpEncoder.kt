package com.madeleine.stamp.media

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Codifica stickers en WebP cumpliendo los límites de WhatsApp:
 *  - Fijo: 512x512, máximo 100 KB
 *  - Animado: 512x512, máximo 500 KB, máximo 10 s, cada cuadro >= 8 ms
 *
 * Android solo sabe crear WebP fijos, así que el animado se arma a mano:
 * se codifica cada cuadro como WebP y se empaquetan en un contenedor
 * RIFF/WEBP con los bloques VP8X + ANIM + ANMF (formato oficial de WebP animado).
 */
object WebpEncoder {
    const val SIZE = 512
    const val STATIC_MAX = 100 * 1024
    const val ANIMATED_MAX = 500 * 1024
    private const val MAX_DURATION_MS = 10_000

    fun compress(bmp: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
        return out.toByteArray()
    }

    fun encodeStatic(bmp: Bitmap): ByteArray {
        val qualities = intArrayOf(95, 90, 85, 80, 70, 60, 50, 40, 30, 20, 10)
        var last = ByteArray(0)
        for (q in qualities) {
            last = compress(bmp, q)
            if (last.size <= STATIC_MAX) return last
        }
        return last
    }

    /**
     * @param frameCount cuántos cuadros hay
     * @param frameMs duración de cada cuadro original
     * @param render dibuja el cuadro [index] dentro del bitmap 512x512 que se le pasa
     */
    fun encodeAnimated(
        frameCount: Int,
        frameMs: Int,
        render: (index: Int, into: Bitmap) -> Unit,
        onProgress: (Float) -> Unit,
    ): ByteArray {
        val buffer = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val qualities = intArrayOf(75, 62, 50, 38, 28, 20)
        val budget = ANIMATED_MAX - 2048 // margen para las cabeceras
        var step = 1
        while (true) {
            val duration = maxOf(8, frameMs * step)
            val indices = (0 until frameCount step step).toList().take(MAX_DURATION_MS / duration)
            if (indices.size < 2) throw IOException("No logré dejar el sticker por debajo de 500 KB. Prueba con un fragmento más corto.")
            for (q in qualities) {
                val encoded = ArrayList<ByteArray>(indices.size)
                var total = 0
                var fits = true
                for ((n, i) in indices.withIndex()) {
                    render(i, buffer)
                    val bytes = compress(buffer, q)
                    total += bytes.size + 24
                    if (total > budget) {
                        fits = false
                        break
                    }
                    encoded += bytes
                    onProgress((n + 1f) / indices.size)
                }
                if (fits) return mux(encoded, duration)
            }
            step++ // menos cuadros por segundo y volver a intentar
        }
    }

    // ---------- Empaquetado WebP animado ----------

    private class Chunk(val fourcc: String, val data: ByteArray)

    private fun parseChunks(webp: ByteArray): List<Chunk> {
        if (webp.size < 12 || String(webp, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(webp, 8, 4, Charsets.US_ASCII) != "WEBP"
        ) throw IOException("WebP inválido")
        val list = mutableListOf<Chunk>()
        var pos = 12
        while (pos + 8 <= webp.size) {
            val cc = String(webp, pos, 4, Charsets.US_ASCII)
            val size = readLE32(webp, pos + 4)
            val start = pos + 8
            if (size < 0 || start + size > webp.size) break
            list += Chunk(cc, webp.copyOfRange(start, start + size))
            pos = start + size + (size and 1)
        }
        return list
    }

    /**
     * Guarda cuadros de cualquier tamaño (todos iguales) como WebP animado, sin límite de peso.
     * Se usa para conservar el original de un sticker animado y poder volver a editarlo.
     */
    fun encodeFrames(frames: List<Bitmap>, frameMs: Int, quality: Int = 80): ByteArray {
        require(frames.isNotEmpty())
        val w = frames[0].width
        val h = frames[0].height
        return mux(frames.map { compress(it, quality) }, maxOf(8, frameMs), w, h)
    }

    private fun mux(frames: List<ByteArray>, durationMs: Int, width: Int = SIZE, height: Int = SIZE): ByteArray {
        val body = ByteArrayOutputStream()

        val vp8x = ByteArray(10)
        vp8x[0] = 0x12 // alfa + animación
        write24(vp8x, 4, width - 1)
        write24(vp8x, 7, height - 1)
        writeChunk(body, "VP8X", vp8x)

        writeChunk(body, "ANIM", ByteArray(6)) // fondo transparente, repetir infinito

        for (frame in frames) {
            val payload = ByteArrayOutputStream()
            for (c in parseChunks(frame)) {
                if (c.fourcc == "ALPH" || c.fourcc == "VP8 " || c.fourcc == "VP8L") writeChunk(payload, c.fourcc, c.data)
            }
            val header = ByteArray(16)
            // x = 0, y = 0
            write24(header, 6, width - 1)
            write24(header, 9, height - 1)
            write24(header, 12, durationMs)
            header[15] = 0x02 // no mezclar con el cuadro anterior
            writeChunk(body, "ANMF", header + payload.toByteArray())
        }

        val b = body.toByteArray()
        val out = ByteArrayOutputStream(b.size + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeLE32(out, 4 + b.size)
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(b)
        return out.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, fourcc: String, data: ByteArray) {
        out.write(fourcc.toByteArray(Charsets.US_ASCII))
        writeLE32(out, data.size)
        out.write(data)
        if (data.size and 1 == 1) out.write(0)
    }

    private fun writeLE32(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
        out.write((v shr 16) and 0xFF)
        out.write((v shr 24) and 0xFF)
    }

    private fun write24(arr: ByteArray, offset: Int, v: Int) {
        arr[offset] = (v and 0xFF).toByte()
        arr[offset + 1] = ((v shr 8) and 0xFF).toByte()
        arr[offset + 2] = ((v shr 16) and 0xFF).toByte()
    }

    private fun readLE32(arr: ByteArray, offset: Int): Int =
        (arr[offset].toInt() and 0xFF) or
            ((arr[offset + 1].toInt() and 0xFF) shl 8) or
            ((arr[offset + 2].toInt() and 0xFF) shl 16) or
            ((arr[offset + 3].toInt() and 0xFF) shl 24)
}
