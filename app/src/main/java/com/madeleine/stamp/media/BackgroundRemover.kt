package com.madeleine.stamp.media

import android.graphics.Bitmap
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/** Quita el fondo con ML Kit de Google. Todo ocurre en el celular; la foto no se sube a ningún lado. */
object BackgroundRemover {
    suspend fun remove(bitmap: Bitmap): Bitmap = suspendCancellableCoroutine { cont ->
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        val segmenter = SubjectSegmentation.getClient(options)
        segmenter.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                segmenter.close()
                val fg = result.foregroundBitmap
                if (fg != null) {
                    val argb = if (fg.config == Bitmap.Config.ARGB_8888) fg else (fg.copy(Bitmap.Config.ARGB_8888, false) ?: fg)
                    cont.resume(trimTransparent(argb))
                } else {
                    cont.resumeWithException(IOException("No encontré a nadie ni nada para recortar en la foto"))
                }
            }
            .addOnFailureListener { e ->
                segmenter.close()
                val msg = if (e is MlKitException && e.errorCode == MlKitException.UNAVAILABLE) {
                    "El modelo para quitar fondos se está descargando. Intenta de nuevo en un minuto (con internet)."
                } else {
                    "No se pudo quitar el fondo: ${e.message}"
                }
                cont.resumeWithException(IOException(msg))
            }
    }

    /**
     * Recorta los bordes totalmente transparentes (deja [pad] píxeles de aire) para que,
     * al quitar el fondo, lo recortado ocupe el sticker en vez de quedar pequeño en el centro.
     */
    fun trimTransparent(src: Bitmap, pad: Int = 8): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((px[row + x] ushr 24) > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return src
        val l = max(0, minX - pad)
        val t = max(0, minY - pad)
        val r = min(w - 1, maxX + pad)
        val b = min(h - 1, maxY + pad)
        if (l == 0 && t == 0 && r == w - 1 && b == h - 1) return src
        return Bitmap.createBitmap(src, l, t, r - l + 1, b - t + 1)
    }
}
