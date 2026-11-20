package com.madeleine.stamp

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.EditorSource
import com.madeleine.stamp.media.MediaLoader
import com.madeleine.stamp.media.MediaLoader.Kind
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.media.WebpEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * GIF que llegan en otros formatos (WebP animado o MP4, como los de Tenor) y "Compartir".
 */
@RunWith(AndroidJUnit4::class)
class AnimatedFormatsTest {
    private val testCtx = InstrumentationRegistry.getInstrumentation().context
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun asset(name: String) = testCtx.assets.open(name).use { it.readBytes() }
    private fun head(b: ByteArray) = b.copyOf(minOf(32, b.size))

    // ---------- WebP animado armado como lo hacen otros programas ----------

    private class Frame(val bmp: Bitmap, val x: Int, val y: Int, val ms: Int, val blend: Boolean, val dispose: Boolean, val lossy: Boolean)

    /** Subbloques (ALPH/VP8/VP8L, con cabecera) de un WebP fijo codificado por Android. */
    private fun subchunks(webp: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 12
        while (pos + 8 <= webp.size) {
            val cc = String(webp, pos, 4, Charsets.US_ASCII)
            val n = (webp[pos + 4].toInt() and 0xFF) or ((webp[pos + 5].toInt() and 0xFF) shl 8) or
                ((webp[pos + 6].toInt() and 0xFF) shl 16) or ((webp[pos + 7].toInt() and 0xFF) shl 24)
            val total = 8 + n + (n and 1)
            if (cc == "ALPH" || cc == "VP8 " || cc == "VP8L") out.write(webp, pos, total)
            pos += total
        }
        return out.toByteArray()
    }

    private fun le24(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte())
    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    private fun chunk(cc: String, data: ByteArray) =
        cc.toByteArray(Charsets.US_ASCII) + le32(data.size) + data + (if (data.size % 2 == 1) byteArrayOf(0) else byteArrayOf())

    private fun animatedWebp(w: Int, h: Int, frames: List<Frame>): ByteArray {
        var body = chunk("VP8X", byteArrayOf(0x12, 0, 0, 0) + le24(w - 1) + le24(h - 1))
        body += chunk("ANIM", ByteArray(6))
        for (f in frames) {
            val enc = ByteArrayOutputStream().also {
                f.bmp.compress(if (f.lossy) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it)
            }.toByteArray()
            val flags = (if (f.blend) 0 else 2) or (if (f.dispose) 1 else 0)
            val hdr = le24(f.x / 2) + le24(f.y / 2) + le24(f.bmp.width - 1) + le24(f.bmp.height - 1) + le24(f.ms) + byteArrayOf(flags.toByte())
            body += chunk("ANMF", hdr + subchunks(enc))
        }
        return "RIFF".toByteArray(Charsets.US_ASCII) + le32(4 + body.size) + "WEBP".toByteArray(Charsets.US_ASCII) + body
    }

    private fun solid(w: Int, h: Int, c: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }

    /** 200×200: fondo rojo; luego un cuadro azul con borde transparente que se borra; luego verde semitransparente sin mezclar. */
    private fun partialWebp(durations: IntArray = intArrayOf(100, 100, 100)): ByteArray {
        val blue = solid(50, 50, Color.TRANSPARENT).apply {
            for (y in 5 until 45) for (x in 5 until 45) setPixel(x, y, Color.BLUE)
        }
        return animatedWebp(
            200, 200,
            listOf(
                Frame(solid(200, 200, Color.RED), 0, 0, durations[0], blend = true, dispose = false, lossy = false),
                Frame(blue, 100, 100, durations[1], blend = true, dispose = true, lossy = true), // ALPH + VP8
                Frame(solid(20, 20, Color.argb(128, 0, 255, 0)), 10, 10, durations[2], blend = false, dispose = false, lossy = false),
            ),
        )
    }

    private fun near(expected: Int, actual: Int, tol: Int = 24) =
        abs(Color.alpha(expected) - Color.alpha(actual)) <= tol && abs(Color.red(expected) - Color.red(actual)) <= tol &&
            abs(Color.green(expected) - Color.green(actual)) <= tol && abs(Color.blue(expected) - Color.blue(actual)) <= tol

    private fun assertNear(msg: String, expected: Int, actual: Int) =
        assertTrue("$msg: esperaba #${Integer.toHexString(expected)} y fue #${Integer.toHexString(actual)}", near(expected, actual))

    @Test
    fun testFile_isARealAnimatedWebp() {
        val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(partialWebp())))
        assertTrue("Android debe reconocer el archivo de prueba como animado", d is AnimatedImageDrawable)
    }

    @Test
    fun animatedWebp_partialFrames_blendAndDispose() {
        val src = MediaLoader.fromAnimatedBytes(partialWebp())
        assertTrue("debe abrirse como animado y fue $src", src is EditorSource.Animated)
        val f = (src as EditorSource.Animated).frames
        assertEquals(100, src.frameMs)
        assertEquals(3, f.size)

        assertNear("cuadro 1, todo rojo", Color.RED, f[0].getPixel(150, 150))
        assertNear("cuadro 2, azul encima", Color.BLUE, f[1].getPixel(120, 120))
        assertNear("cuadro 2, borde transparente deja ver el rojo", Color.RED, f[1].getPixel(101, 101))
        assertNear("cuadro 2, el resto sigue rojo", Color.RED, f[1].getPixel(50, 50))
        assertEquals("cuadro 3, el azul se borró (queda transparente)", 0, Color.alpha(f[2].getPixel(120, 120)))
        assertNear("cuadro 3, verde reemplaza sin mezclar", Color.argb(128, 0, 255, 0), f[2].getPixel(15, 15))
        assertNear("cuadro 3, fuera del verde sigue rojo", Color.RED, f[2].getPixel(50, 50))
    }

    @Test
    fun animatedWebp_zeroDurations_playAt100ms() {
        val f = (MediaLoader.fromAnimatedBytes(partialWebp(intArrayOf(0, 0, 0))) as EditorSource.Animated).frames
        assertEquals(3, f.size)
    }

    @Test
    fun animatedWebp_fromStampEncoder_roundTrips() {
        val src = List(6) { TestImages.shape(it) }
        val bytes = WebpEncoder.encodeAnimated(12, 100, { i, into -> StickerRenderer.render(src[i % 6], EditParams(), into) }, {})
        assertEquals(Kind.ANIMATED_WEBP, MediaLoader.kindOf(head(bytes), "image/webp"))
        val a = MediaLoader.fromAnimatedBytes(bytes) as EditorSource.Animated
        assertEquals(12, a.frames.size)
        assertEquals(512, a.frames[0].width)
        assertEquals("fondo transparente", 0, Color.alpha(a.frames[0].getPixel(2, 2)))
    }

    @Test
    fun animatedWebp_fromGalleryUri_isDetectedEvenIfTypeSaysGif() {
        val file = File(ctx.cacheDir, "tenor.gif").apply { writeBytes(partialWebp()) } // extensión engañosa
        try {
            assertEquals(Kind.ANIMATED_WEBP, MediaLoader.kindOf(ctx, Uri.fromFile(file)))
        } finally {
            file.delete()
        }
    }

    @Test
    fun staticWebp_isStillImage() {
        val lossy = ByteArrayOutputStream().also { TestImages.shape().compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) }.toByteArray()
        val lossless = ByteArrayOutputStream().also { solid(10, 10, Color.RED).compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it) }.toByteArray()
        assertEquals(Kind.IMAGE, MediaLoader.kindOf(head(lossy), "image/webp"))
        assertEquals(Kind.IMAGE, MediaLoader.kindOf(head(lossless), "image/webp"))
    }

    // ---------- MP4 ----------

    @Test
    fun mp4_isVideo_evenIfSharedAsGif() {
        val mp4 = asset("video_corto.mp4")
        assertEquals(Kind.VIDEO, MediaLoader.kindOf(head(mp4), "image/gif"))
        assertEquals(Kind.VIDEO, MediaLoader.kindOf(head(mp4), null))
        val file = File(ctx.cacheDir, "tenor.gif").apply { writeBytes(mp4) }
        try {
            assertEquals(Kind.VIDEO, MediaLoader.kindOf(ctx, Uri.fromFile(file)))
            val a = MediaLoader.fromVideo(ctx, Uri.fromFile(file), 0, 1000, 10) {}
            assertEquals(10, a.frames.size)
        } finally {
            file.delete()
        }
    }

    // ---------- Otros formatos ----------

    @Test
    fun kindOf_otherFormats() {
        assertEquals(Kind.GIF, MediaLoader.kindOf(head(asset("stamp_parcial.gif")), "image/webp"))
        val png = ByteArrayOutputStream().also { solid(4, 4, Color.RED).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val jpg = ByteArrayOutputStream().also { solid(4, 4, Color.RED).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        assertEquals(Kind.IMAGE, MediaLoader.kindOf(head(png), "image/png"))
        assertEquals(Kind.IMAGE, MediaLoader.kindOf(head(jpg), "image/gif"))
        val heic = byteArrayOf(0, 0, 0, 24) + "ftypheic".toByteArray() + ByteArray(20)
        assertEquals("una foto HEIC no es un video", Kind.IMAGE, MediaLoader.kindOf(heic, "image/heic"))
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(28)
        assertEquals(Kind.VIDEO, MediaLoader.kindOf(webm, null))
        assertEquals(Kind.VIDEO, MediaLoader.kindOf(ByteArray(32), "video/mp4"))
        assertEquals(Kind.GIF, MediaLoader.kindOf(ByteArray(32), "image/gif"))
        assertEquals(Kind.IMAGE, MediaLoader.kindOf(ByteArray(3), null))
    }

    @Test
    fun gif_stillWorksThroughTheSameEntryPoint() {
        val a = MediaLoader.fromAnimatedBytes(asset("stamp_pelota_transparente.gif"))
        assertTrue(a is EditorSource.Animated)
    }

    // ---------- Compartir ----------

    private fun send(type: String) = Intent(Intent.ACTION_SEND).setType(type)

    @Test
    fun share_fileIsMedia() {
        val uri = Uri.parse("content://algo/archivo.webp")
        assertEquals(Shared.Media(uri), ShareIntent.parse(send("image/webp").putExtra(Intent.EXTRA_STREAM, uri)))
    }

    @Test
    fun share_fileOnlyInClipData_isMedia() {
        val uri = Uri.parse("content://algo/video.mp4")
        val i = send("video/mp4").apply { clipData = ClipData.newRawUri("", uri) }
        assertEquals(Shared.Media(uri), ShareIntent.parse(i))
    }

    @Test
    fun share_linkFromBrowser_isLink() {
        assertEquals(Shared.Link, ShareIntent.parse(send("text/plain").putExtra(Intent.EXTRA_TEXT, "https://tenor.com/view/gato-12345")))
        assertEquals(
            Shared.Link,
            ShareIntent.parse(send("image/gif").putExtra(Intent.EXTRA_STREAM, Uri.parse("https://media.tenor.com/x.gif"))),
        )
    }

    @Test
    fun share_nothingUseful_isNone() {
        assertEquals(Shared.None, ShareIntent.parse(null))
        assertEquals(Shared.None, ShareIntent.parse(Intent(Intent.ACTION_MAIN)))
        assertEquals(Shared.None, ShareIntent.parse(send("text/plain")))
    }
}
