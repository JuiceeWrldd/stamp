package com.madeleine.stamp

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.media.WebpEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.nio.ByteBuffer

@RunWith(AndroidJUnit4::class)
class WebpEncoderTest {

    private fun decodeDrawable(bytes: ByteArray) =
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))

    private fun assertAnimatedValid(bytes: ByteArray) {
        assertTrue("pesa ${bytes.size} B (> 500 KB)", bytes.size <= WebpEncoder.ANIMATED_MAX)
        val info = WebpInfo(bytes)
        assertTrue("el tamaño RIFF no coincide con el archivo", info.riffSizeMatches)
        assertEquals(512, info.width)
        assertEquals(512, info.height)
        assertTrue("debe tener más de un cuadro", info.frameCount > 1)
        assertTrue("cuadro < 8 ms: ${info.frameDurations}", info.frameDurations.all { it >= 8 })
        assertTrue("dura ${info.totalDurationMs} ms (> 10 s)", info.totalDurationMs <= 10_000)
        assertEquals("debe repetirse sin fin", 0, info.loopCount)

        val d = decodeDrawable(bytes)
        assertTrue("Android no lo reconoce como animado: ${d.javaClass}", d is AnimatedImageDrawable)
        d as AnimatedImageDrawable
        assertEquals(512, d.intrinsicWidth)
        assertEquals(512, d.intrinsicHeight)
        assertEquals(AnimatedImageDrawable.REPEAT_INFINITE, d.repeatCount)
    }

    @Test
    fun staticSticker_is512_under100KB_andNotAnimated() {
        val (bytes, _) = TestImages.staticSticker()
        assertTrue("pesa ${bytes.size} B", bytes.size <= WebpEncoder.STATIC_MAX)
        val info = WebpInfo(bytes)
        assertEquals(512, info.width)
        assertEquals(512, info.height)
        assertEquals(1, info.frameCount)
        val d = decodeDrawable(bytes)
        assertTrue(d !is AnimatedImageDrawable)
        assertEquals(512, d.intrinsicWidth)
    }

    @Test
    fun staticSticker_worstCaseNoise_staysUnder100KB() {
        val bytes = WebpEncoder.encodeStatic(TestImages.noise(1))
        assertTrue("pesa ${bytes.size} B", bytes.size <= WebpEncoder.STATIC_MAX)
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
        assertEquals(512, bmp.width)
        assertEquals(512, bmp.height)
    }

    @Test
    fun animatedSticker_shortClip_isValid() {
        val (bytes, _) = TestImages.animatedSticker(frames = 20, frameMs = 100)
        assertAnimatedValid(bytes)
        assertEquals(20, WebpInfo(bytes).frameCount)
    }

    @Test
    fun animatedSticker_keepsTransparency() {
        val (bytes, _) = TestImages.animatedSticker(frames = 4, frameMs = 100)
        val d = decodeDrawable(bytes) as AnimatedImageDrawable
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 512, 512)
        d.draw(Canvas(out))
        assertEquals("la esquina debe ser transparente", 0, Color.alpha(out.getPixel(2, 2)))
        assertTrue("el centro debe verse", Color.alpha(out.getPixel(256, 256)) > 200)
    }

    @Test
    fun animatedSticker_longerThan10s_isCutTo10s() {
        // 15 s a 30 cuadros por segundo
        val src = List(8) { TestImages.shape(it) }
        val params = EditParams()
        val bytes = WebpEncoder.encodeAnimated(450, 33, { i, into -> StickerRenderer.render(src[i % 8], params, into) }, {})
        assertAnimatedValid(bytes)
    }

    @Test
    fun animatedSticker_veryFastFrames_respect8msMinimum() {
        val src = List(4) { TestImages.shape(it) }
        val bytes = WebpEncoder.encodeAnimated(20, 2, { i, into -> StickerRenderer.render(src[i % 4], EditParams(), into) }, {})
        assertAnimatedValid(bytes)
    }

    @Test
    fun animatedSticker_heavyNoise_neverExceeds500KB() {
        val frames = List(6) { TestImages.noise(it) }
        try {
            val bytes = WebpEncoder.encodeAnimated(60, 100, { i, into ->
                Canvas(into).drawBitmap(frames[i % frames.size], 0f, 0f, null)
            }, {})
            assertAnimatedValid(bytes)
        } catch (e: IOException) {
            // Aceptable: avisa a la usuaria en lugar de crear un sticker inválido
            assertTrue(e.message!!.contains("500 KB"))
        }
    }

    @Test
    fun animatedSticker_progressReachesOne() {
        val src = List(5) { TestImages.shape(it) }
        var last = 0f
        WebpEncoder.encodeAnimated(5, 100, { i, into -> StickerRenderer.render(src[i], EditParams(), into) }, { last = it })
        assertEquals(1f, last, 0.0001f)
    }

    @Test
    fun animatedSticker_singleFrame_isRejected() {
        try {
            WebpEncoder.encodeAnimated(1, 100, { _, into -> into.eraseColor(Color.RED) }, {})
            fail("con un solo cuadro no debería crear un sticker animado")
        } catch (e: IOException) {
            // esperado
        }
    }
}
