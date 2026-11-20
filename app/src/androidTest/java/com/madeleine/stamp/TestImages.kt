package com.madeleine.stamp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.media.WebpEncoder
import kotlin.random.Random

/** Imágenes sintéticas para las pruebas. */
object TestImages {
    /** Figura sobre fondo transparente, desplazada según [t] (para animaciones). */
    fun shape(t: Int = 0, w: Int = 400, h: Int = 300): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.MAGENTA, Color.CYAN, Shader.TileMode.CLAMP)
        }
        val r = h / 3f
        c.drawCircle(r + (t * 7 % (w - 2 * r).toInt()), h / 2f, r, p)
        return bmp
    }

    /** Ruido aleatorio opaco: el peor caso para el compresor. */
    fun noise(seed: Int, w: Int = 512, h: Int = 512): Bitmap {
        val rnd = Random(seed)
        val px = IntArray(w * h) { 0xFF000000.toInt() or rnd.nextInt(0x1000000) }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Sticker fijo ya codificado, como lo produce la app. */
    fun staticSticker(t: Int = 0): Pair<ByteArray, Bitmap> {
        val r = StickerRenderer.render(shape(t), EditParams(outline = true, text = "Hola $t"))
        return WebpEncoder.encodeStatic(r) to r
    }

    /** Sticker animado ya codificado, como lo produce la app. */
    fun animatedSticker(frames: Int = 12, frameMs: Int = 100): Pair<ByteArray, Bitmap> {
        val src = List(frames) { shape(it) }
        val params = EditParams(outline = true, text = "Animado")
        val bytes = WebpEncoder.encodeAnimated(
            frameCount = frames,
            frameMs = frameMs,
            render = { i, into -> StickerRenderer.render(src[i], params, into) },
            onProgress = {},
        )
        return bytes to StickerRenderer.render(src[0], params)
    }
}
