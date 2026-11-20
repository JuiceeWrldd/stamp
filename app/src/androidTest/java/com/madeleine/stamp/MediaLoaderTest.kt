package com.madeleine.stamp

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.madeleine.stamp.media.BackgroundRemover
import com.madeleine.stamp.media.EditorSource
import com.madeleine.stamp.media.MediaLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/**
 * GIF de prueba en androidTest/assets (generados con androidTest/generar_medios_de_prueba.py):
 *  - stamp_pelota_transparente.gif: 24 cuadros de 60 ms, fondo transparente, "restaurar al fondo".
 *  - stamp_parcial.gif: un fondo y 15 cuadros que solo pintan un rectángulo (cuadros parciales).
 *  - stamp_local_entrelazado.gif: 8 cuadros con retardo 0, paletas locales y entrelazado.
 *  - stamp_un_cuadro.gif: un solo cuadro.
 * video_corto.mp4: 3 s grabados con screenrecord en el emulador.
 */
@RunWith(AndroidJUnit4::class)
class MediaLoaderTest {
    private val testCtx = InstrumentationRegistry.getInstrumentation().context
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun asset(name: String) = testCtx.assets.open(name).use { it.readBytes() }

    private fun animated(name: String): EditorSource.Animated {
        val src = MediaLoader.fromGif(asset(name))
        assertTrue("$name debería ser animado y fue $src", src is EditorSource.Animated)
        return src as EditorSource.Animated
    }

    @Test
    fun gif_withZeroDelay_isAnimated() {
        // Con android.graphics.Movie este GIF se abría como imagen fija
        val a = animated("stamp_local_entrelazado.gif")
        assertEquals(100, a.frameMs)
        assertEquals("8 cuadros × 100 ms (retardo 0 se toma como 100 ms)", 8, a.frames.size)
        assertNotEquals(a.frames[0].getPixel(10, 10), a.frames[1].getPixel(10, 10))
    }

    @Test
    fun gif_partialFrames_accumulate() {
        val a = animated("stamp_parcial.gif")
        assertEquals(16, a.frames.size)
        val purple = Color.rgb(124, 77, 255)
        val pink = Color.rgb(255, 64, 129)
        assertEquals("el primer cuadro es el fondo", purple, a.frames[0].getPixel(5, 5))
        assertEquals("el rectángulo del cuadro 1 sigue en el último", pink, a.frames.last().getPixel(5, 5))
        assertEquals("el fondo sigue donde no se pintó", Color.rgb(105, 240, 174), a.frames.last().getPixel(235, 5))
    }

    @Test
    fun gif_transparentBackground_staysTransparent() {
        val a = animated("stamp_pelota_transparente.gif")
        assertEquals("24 × 60 ms = 1,44 s a 10 cuadros/s", 14, a.frames.size)
        for (f in a.frames) {
            assertEquals(Bitmap.Config.ARGB_8888, f.config)
            assertEquals(0, Color.alpha(f.getPixel(0, 0)))
            assertEquals(0, Color.alpha(f.getPixel(239, 239)))
        }
        // la pelota se mueve: el centro de masa cambia entre cuadros
        assertNotEquals(firstOpaqueX(a.frames[0]), firstOpaqueX(a.frames[3]))
    }

    @Test
    fun gif_singleFrame_isStill() {
        val src = MediaLoader.fromGif(asset("stamp_un_cuadro.gif"))
        assertTrue(src is EditorSource.Still)
        assertEquals(240, (src as EditorSource.Still).bitmap.width)
    }

    @Test
    fun gif_notAGif_fails() {
        try {
            MediaLoader.fromGif(ByteArray(100) { it.toByte() })
            fail("debería fallar")
        } catch (e: IOException) {
            // esperado
        }
    }

    @Test
    fun video_fragment_givesFramesAtRequestedRate() {
        val file = File(ctx.cacheDir, "video_corto.mp4").apply { writeBytes(asset("video_corto.mp4")) }
        try {
            val t0 = System.currentTimeMillis()
            var progress = 0f
            val a = MediaLoader.fromVideo(ctx, Uri.fromFile(file), 500, 2000, 10) { progress = it }
            val ms = System.currentTimeMillis() - t0
            assertEquals(100, a.frameMs)
            assertEquals(20, a.frames.size)
            assertEquals(1f, progress, 0.001f)
            for (f in a.frames) assertTrue(maxOf(f.width, f.height) <= 512)
            assertTrue("tardó $ms ms", ms < 20_000)
        } finally {
            file.delete()
        }
    }

    @Test
    fun trimTransparent_cropsToContentWithMargin() {
        val bmp = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        for (y in 50 until 100) for (x in 100 until 150) bmp.setPixel(x, y, Color.RED)
        val t = BackgroundRemover.trimTransparent(bmp)
        assertEquals(50 + 16, t.width)
        assertEquals(50 + 16, t.height)
        assertEquals(Color.RED, t.getPixel(8, 8))
    }

    @Test
    fun trimTransparent_leavesEmptyOrFullImagesAlone() {
        val empty = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
        assertTrue(BackgroundRemover.trimTransparent(empty) === empty)
        val full = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        assertTrue(BackgroundRemover.trimTransparent(full) === full)
    }

    private fun firstOpaqueX(b: Bitmap): Int {
        for (x in 0 until b.width) if (Color.alpha(b.getPixel(x, b.height / 2)) > 0) return x
        return -1
    }
}
