package com.madeleine.stamp

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.madeleine.stamp.WhatsAppPackValidator.InvalidPack
import com.madeleine.stamp.data.PackStore
import com.madeleine.stamp.data.StickerPack
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Paquetes armados como los arma la app, validados con las reglas del validador oficial de WhatsApp.
 * Las pruebas "rechaza_*" confirman que el validador sí detecta paquetes inválidos.
 */
@RunWith(AndroidJUnit4::class)
class PackValidationTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY

    private val packs = TestPacks(ctx)

    @Before
    fun start() = packs.start()

    @After
    fun cleanup() = packs.cleanup()

    private fun validate(p: StickerPack) = WhatsAppPackValidator.validate(ctx.contentResolver, authority, p.id)

    private fun assertRejected(p: StickerPack, contains: String) {
        try {
            validate(p)
            fail("el validador debió rechazar el paquete ($contains)")
        } catch (e: InvalidPack) {
            assertTrue("mensaje inesperado: ${e.message}", e.message!!.contains(contains))
        }
    }

    private fun staticPack(count: Int, emojis: List<String> = listOf("😀")): StickerPack {
        val p = PackStore.createPack(ctx, "Fijos", "Madeleine", false)
        repeat(count) {
            val (b, prev) = TestImages.staticSticker(it)
            PackStore.addSticker(ctx, p.id, b, prev, emojis)
        }
        return PackStore.get(ctx, p.id)!!
    }

    @Test
    fun staticPack_3stickers_isValid() = validate(staticPack(3, listOf("😀", "🎉", "❤️")))

    @Test
    fun staticPack_30stickers_isValid() = validate(staticPack(30))

    @Test
    fun animatedPack_isValid() {
        val p = PackStore.createPack(ctx, "Animados", "Madeleine", true)
        val (b, prev) = TestImages.animatedSticker(frames = 15, frameMs = 100)
        repeat(3) { PackStore.addSticker(ctx, p.id, b, prev, listOf("🎉")) }
        validate(PackStore.get(ctx, p.id)!!)
    }

    @Test
    fun packWithEmojisFromUserText_isValid() {
        val p = PackStore.createPack(ctx, "Emojis", "Madeleine", false)
        val (b, prev) = TestImages.staticSticker()
        for (text in listOf("😀,🎉", "👍🏽👨‍👩‍👧🇨🇴❤️", "")) {
            PackStore.addSticker(ctx, p.id, b, prev, com.madeleine.stamp.data.Emojis.split(text))
        }
        validate(PackStore.get(ctx, p.id)!!)
    }

    @Test
    fun rechaza_menosDe3() = assertRejected(staticPack(2), "sticker count")

    @Test
    fun rechaza_sinEmojis() = assertRejected(staticPack(3, emptyList()), "at least 1 emoji")

    @Test
    fun rechaza_masDe3Emojis() = assertRejected(staticPack(3, listOf("1", "2", "3", "4")), "emoji count")

    @Test
    fun rechaza_animadoEnPaqueteFijo() {
        val p = staticPack(2)
        val (b, prev) = TestImages.animatedSticker(frames = 3)
        PackStore.addSticker(ctx, p.id, b, prev, listOf("😀"))
        assertRejected(p, "static stickers")
    }

    @Test
    fun rechaza_fijoEnPaqueteAnimado() {
        val p = PackStore.createPack(ctx, "Animados", "M", true)
        val (b, prev) = TestImages.staticSticker()
        repeat(3) { PackStore.addSticker(ctx, p.id, b, prev, listOf("😀")) }
        assertRejected(p, "not animated")
    }

    @Test
    fun rechaza_stickerFijoDeMasDe100KB() {
        val p = staticPack(3)
        val big = PackStore.get(ctx, p.id)!!.stickers[0].fileName
        // Ruido a calidad máxima: pesa mucho más de 100 KB
        PackStore.stickerFile(ctx, p.id, big).writeBytes(com.madeleine.stamp.media.WebpEncoder.compress(TestImages.noise(9), 100))
        assertRejected(p, "less than 100 KB")
    }

    @Test
    fun rechaza_stickerQueNoEs512() {
        val p = staticPack(3)
        val f = PackStore.get(ctx, p.id)!!.stickers[0].fileName
        PackStore.stickerFile(ctx, p.id, f).writeBytes(com.madeleine.stamp.media.WebpEncoder.compress(TestImages.shape(), 80))
        assertRejected(p, "512x512")
    }

    @Test
    fun rechaza_iconoGrande() {
        val p = staticPack(3)
        val noise = TestImages.noise(3, 600, 600)
        File(PackStore.packDir(ctx, p.id), "tray.png").outputStream().use {
            noise.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        assertRejected(p, "tray image")
    }
}
