package com.madeleine.stamp.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Ajustes que hace el usuario en el editor. Los desplazamientos están en píxeles del sticker (0-512). */
data class EditParams(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val outline: Boolean = false,
    val text: String = "",
    val textTop: Boolean = false,
    val textColor: Int = Color.WHITE,
    val textSize: Float = 64f,
)

object StickerRenderer {
    const val SIZE = 512
    private const val MARGIN = 16f // margen recomendado por WhatsApp

    /**
     * Escala con la que un sticker ya terminado (512×512) se vuelve a dibujar idéntico:
     * compensa el margen que se le resta al ajustar la imagen.
     */
    const val FINISHED_SCALE = SIZE / (SIZE - 2 * MARGIN)

    private val alphaCache = WeakHashMap<Bitmap, Bitmap>()

    private fun alphaOf(src: Bitmap): Bitmap = synchronized(alphaCache) {
        alphaCache.getOrPut(src) { src.extractAlpha() }
    }

    /** Dibuja [src] con los ajustes [p] en un lienzo transparente de 512x512. */
    fun render(src: Bitmap, p: EditParams, into: Bitmap? = null): Bitmap {
        val out = into ?: Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(out)

        val inner = SIZE - 2 * MARGIN
        val fit = min(inner / src.width, inner / src.height)
        val s = fit * p.scale
        val matrix = Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            postScale(s, s)
            postTranslate(SIZE / 2f + p.offsetX, SIZE / 2f + p.offsetY)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        if (p.outline) {
            val alpha = alphaOf(src)
            val outlinePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val r = 8f
            val steps = 16
            for (i in 0 until steps) {
                val a = 2.0 * PI * i / steps
                canvas.save()
                canvas.translate((cos(a) * r).toFloat(), (sin(a) * r).toFloat())
                canvas.drawBitmap(alpha, matrix, outlinePaint)
                canvas.restore()
            }
        }

        canvas.drawBitmap(src, matrix, paint)

        if (p.text.isNotBlank()) drawText(canvas, p)
        return out
    }

    private fun drawText(canvas: Canvas, p: EditParams) {
        val text = p.text.trim()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = p.textSize
            color = p.textColor
        }
        val maxWidth = SIZE - 2 * MARGIN - 12
        while (fill.measureText(text) > maxWidth && fill.textSize > 18f) fill.textSize -= 2f

        val fm = fill.fontMetrics
        val y = if (p.textTop) MARGIN - fm.ascent + 4 else SIZE - MARGIN - fm.descent - 4

        val stroke = Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = fill.textSize / 6f
            strokeJoin = Paint.Join.ROUND
            color = if (p.textColor == Color.BLACK) Color.WHITE else Color.BLACK
        }
        canvas.drawText(text, SIZE / 2f, y, stroke)
        canvas.drawText(text, SIZE / 2f, y, fill)
    }
}
