package com.madeleine.stamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.madeleine.stamp.data.Originals
import com.madeleine.stamp.data.PackStore
import com.madeleine.stamp.data.StickerPack
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.EditorSource
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.media.WebpEncoder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.abs

/** Editar stickers guardados (originales), moverlos entre paquetes y reordenarlos. */
@RunWith(AndroidJUnit4::class)
class EditMoveReorderTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val packs = TestPacks(ctx)
    private val params = EditParams(scale = 1.3f, offsetX = 20f, offsetY = -15f, outline = true, text = "Hola", textTop = true, textColor = Color.YELLOW, textSize = 72f)

    @Before
    fun start() = packs.start()

    @After
    fun cleanup() {
        // Los originales de los paquetes de prueba también se borran
        packs.created().forEach { Originals.deletePack(ctx, it.id) }
        packs.cleanup()
    }

    private fun staticPack(name: String, n: Int): StickerPack {
        val p = PackStore.createPack(ctx, name, "M", false)
        repeat(n) {
            val (b, prev) = TestImages.staticSticker(it * 5)
            PackStore.addSticker(ctx, p.id, b, prev, listOf("😀"))
        }
        return PackStore.get(ctx, p.id)!!
    }

    private fun animatedPack(name: String, n: Int): StickerPack {
        val p = PackStore.createPack(ctx, name, "M", true)
        val (b, prev) = TestImages.animatedSticker(frames = 4)
        repeat(n) { PackStore.addSticker(ctx, p.id, b, prev, listOf("🎉")) }
        return PackStore.get(ctx, p.id)!!
    }

    private fun decode(file: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }

    private fun close(a: Int, b: Int, tol: Int = 40) =
        abs(Color.red(a) - Color.red(b)) <= tol && abs(Color.green(a) - Color.green(b)) <= tol &&
            abs(Color.blue(a) - Color.blue(b)) <= tol && abs(Color.alpha(a) - Color.alpha(b)) <= tol

    // ---------- 3. Originales y edición ----------

    @Test
    fun original_still_isSavedAndLoaded_withParamsAndBackground() {
        val p = staticPack("Fijos", 1)
        val file = p.stickers[0].fileName
        val photo = TestImages.shape(1, 640, 480)
        val withBg = TestImages.noise(3, 640, 480)
        Originals.save(ctx, p.id, file, EditorSource.Still(photo), withBg, params)

        val back = Originals.load(ctx, p.id, file)!!
        assertEquals(params, back.params)
        val bmp = (back.source as EditorSource.Still).bitmap
        assertEquals(640, bmp.width)
        assertEquals(480, bmp.height)
        assertEquals("el original se guarda sin pérdida", photo.getPixel(100, 150), bmp.getPixel(100, 150))
        assertNotNull("la foto con fondo se conserva para «Restaurar el fondo»", back.withBackground)
    }

    @Test
    fun original_animated_keepsFramesAndTiming() {
        val p = animatedPack("Animados", 1)
        val file = p.stickers[0].fileName
        val frames = List(12) { TestImages.shape(it, 400, 300) }
        Originals.save(ctx, p.id, file, EditorSource.Animated(frames, 66), null, params)

        val back = Originals.load(ctx, p.id, file)!!
        val a = back.source as EditorSource.Animated
        assertEquals(12, a.frames.size)
        assertEquals(66, a.frameMs)
        assertEquals(400, a.frames[0].width)
        assertEquals(300, a.frames[0].height)
        assertNull(back.withBackground)
    }

    @Test
    fun originals_areNotExposedToWhatsApp() {
        val p = staticPack("Fijos", 1)
        val file = p.stickers[0].fileName
        Originals.save(ctx, p.id, file, EditorSource.Still(TestImages.shape()), null, params)
        val od = Originals.dir(ctx, p.id, file)
        assertFalse("los originales no están dentro de packs/", od.canonicalPath.startsWith(PackStore.packDir(ctx, p.id).canonicalPath))
        for (path in listOf("meta.json", "source.png")) {
            try {
                ctx.contentResolver.openAssetFileDescriptor(
                    Uri.parse("content://${BuildConfig.CONTENT_PROVIDER_AUTHORITY}/stickers_asset/${p.id}/$path"), "r",
                )
                fail("no debería abrir $path")
            } catch (e: FileNotFoundException) {
                // esperado
            }
        }
    }

    @Test
    fun oldSticker_withoutOriginal_isEditedFromFinishedSticker_andLooksTheSame() {
        val p = staticPack("Fijos", 1)
        val f = PackStore.stickerFile(ctx, p.id, p.stickers[0].fileName)
        assertNull(Originals.load(ctx, p.id, f.name))
        val e = Originals.fromFinished(f, animated = false)
        assertEquals(StickerRenderer.FINISHED_SCALE, e.params.scale, 0.0001f)
        val before = decode(f).copy(Bitmap.Config.ARGB_8888, false)
        val again = StickerRenderer.render((e.source as EditorSource.Still).bitmap, e.params)
        for ((x, y) in listOf(256 to 256, 200 to 300, 330 to 220, 5 to 5, 506 to 506)) {
            assertTrue("pixel ($x,$y) cambió", close(before.getPixel(x, y), again.getPixel(x, y)))
        }
    }

    @Test
    fun oldAnimatedSticker_isEditedFromFinishedSticker() {
        val p = animatedPack("Animados", 1)
        val e = Originals.fromFinished(PackStore.stickerFile(ctx, p.id, p.stickers[0].fileName), animated = true)
        val a = e.source as EditorSource.Animated
        assertEquals(4, a.frames.size)
        assertEquals(100, a.frameMs)
        assertEquals(512, a.frames[0].width)
    }

    @Test
    fun replaceSticker_keepsPlaceAndName_andBumpsVersion() {
        val p = staticPack("Fijos", 3)
        val middle = p.stickers[1].fileName
        val newBytes = WebpEncoder.encodeStatic(StickerRenderer.render(TestImages.shape(30), params))
        PackStore.replaceSticker(ctx, p.id, middle, newBytes, listOf("❤️", "🔥"))
        val after = PackStore.get(ctx, p.id)!!
        assertEquals(p.stickers.map { it.fileName }, after.stickers.map { it.fileName })
        assertEquals(listOf("❤️", "🔥"), after.stickers[1].emojis)
        assertEquals(p.imageDataVersion + 1, after.imageDataVersion)
        assertArrayEquals(newBytes, PackStore.stickerFile(ctx, p.id, middle).readBytes())
        try {
            PackStore.replaceSticker(ctx, p.id, "s_0.webp", newBytes, listOf("😀"))
            fail("debería fallar con un sticker que no existe")
        } catch (e: IllegalStateException) {
            // esperado
        }
    }

    @Test
    fun deletingStickerOrPack_deletesItsOriginals() {
        val p = staticPack("Fijos", 2)
        p.stickers.forEach { Originals.save(ctx, p.id, it.fileName, EditorSource.Still(TestImages.shape()), null, params) }
        PackStore.deleteSticker(ctx, p.id, p.stickers[0].fileName)
        assertFalse(Originals.exists(ctx, p.id, p.stickers[0].fileName))
        assertTrue(Originals.exists(ctx, p.id, p.stickers[1].fileName))
        PackStore.deletePack(ctx, p.id)
        assertFalse(Originals.packDir(ctx, p.id).exists())
    }

    @Test
    fun backup_includesAndRestoresOriginals() {
        val p = staticPack("Con originales", 3)
        val file = p.stickers[2].fileName
        Originals.save(ctx, p.id, file, EditorSource.Still(TestImages.shape(7)), null, params)
        val zip = ByteArrayOutputStream().also { PackStore.exportZip(ctx, it) }.toByteArray()
        PackStore.deletePack(ctx, p.id)
        assertFalse(Originals.exists(ctx, p.id, file))

        val r = PackStore.importZip(ctx, ByteArrayInputStream(zip))
        assertTrue(r.restored >= 1)
        val back = Originals.load(ctx, p.id, file)
        assertNotNull("el original volvió con la copia", back)
        assertEquals(params, back!!.params)
    }

    // ---------- 4. Mover ----------

    @Test
    fun move_betweenPacks_movesFileAndOriginal_andBumpsBothVersions() {
        val a = staticPack("Origen", 3)
        val b = staticPack("Destino", 3)
        val file = a.stickers[0].fileName
        val bytes = PackStore.stickerFile(ctx, a.id, file).readBytes()
        Originals.save(ctx, a.id, file, EditorSource.Still(TestImages.shape()), null, params)

        val left = PackStore.moveSticker(ctx, a.id, file, b.id)

        assertEquals(2, left)
        val a2 = PackStore.get(ctx, a.id)!!
        val b2 = PackStore.get(ctx, b.id)!!
        assertEquals(a.imageDataVersion + 1, a2.imageDataVersion)
        assertEquals(b.imageDataVersion + 1, b2.imageDataVersion)
        assertTrue(a2.stickers.none { it.fileName == file })
        assertEquals(4, b2.stickers.size)
        val moved = b2.stickers.last()
        assertEquals(listOf("😀"), moved.emojis)
        assertArrayEquals(bytes, PackStore.stickerFile(ctx, b.id, moved.fileName).readBytes())
        assertFalse(PackStore.stickerFile(ctx, a.id, file).exists())
        assertTrue("el original se mudó con el sticker", Originals.exists(ctx, b.id, moved.fileName))
        assertFalse(Originals.exists(ctx, a.id, file))
        WhatsAppPackValidator.validate(ctx.contentResolver, BuildConfig.CONTENT_PROVIDER_AUTHORITY, b.id)
    }

    @Test
    fun move_onlyToSameTypeWithRoom() {
        val fijo = staticPack("Fijo", 3)
        val animado = animatedPack("Animado", 3)
        val lleno = staticPack("Lleno", 30)
        val file = fijo.stickers[0].fileName
        for ((to, motivo) in listOf(animado.id to "mezclar", lleno.id to "30", fijo.id to "ya está")) {
            try {
                PackStore.moveSticker(ctx, fijo.id, file, to)
                fail("no debería mover a $to")
            } catch (e: IllegalStateException) {
                assertTrue("mensaje: ${e.message}", e.message!!.contains(motivo))
            }
        }
        assertEquals(fijo, PackStore.get(ctx, fijo.id))
    }

    @Test
    fun move_toEmptyPack_setsItsIcon() {
        val a = staticPack("Origen", 3)
        val vacio = PackStore.createPack(ctx, "Vacío", "M", false)
        PackStore.moveSticker(ctx, a.id, a.stickers[1].fileName, vacio.id)
        assertTrue(File(PackStore.packDir(ctx, vacio.id), "tray.png").isFile)
    }

    // ---------- 5. Reordenar ----------

    @Test
    fun reorder_savesOrder_andBumpsVersion() {
        val p = staticPack("Orden", 4)
        val names = p.stickers.map { it.fileName }
        val newOrder = listOf(names[3], names[0], names[2], names[1])
        PackStore.reorder(ctx, p.id, newOrder)
        val after = PackStore.get(ctx, p.id)!!
        assertEquals(newOrder, after.stickers.map { it.fileName })
        assertEquals(p.imageDataVersion + 1, after.imageDataVersion)

        // El proveedor entrega el nuevo orden a WhatsApp
        ctx.contentResolver.query(
            Uri.parse("content://${BuildConfig.CONTENT_PROVIDER_AUTHORITY}/stickers/${p.id}"), null, null, null, null,
        )!!.use { c ->
            val got = mutableListOf<String>()
            while (c.moveToNext()) got += c.getString(0)
            assertEquals(newOrder, got)
        }
    }

    @Test
    fun reorder_sameOrder_doesNotBumpVersion() {
        val p = staticPack("Orden", 3)
        PackStore.reorder(ctx, p.id, p.stickers.map { it.fileName })
        assertEquals(p.imageDataVersion, PackStore.get(ctx, p.id)!!.imageDataVersion)
    }

    @Test
    fun reorder_rejectsListThatDoesNotMatch() {
        val p = staticPack("Orden", 3)
        val names = p.stickers.map { it.fileName }
        for (bad in listOf(names.dropLast(1), names + "s_1.webp", listOf(names[0], names[0], names[1]))) {
            try {
                PackStore.reorder(ctx, p.id, bad)
                fail("debería rechazar $bad")
            } catch (e: IllegalStateException) {
                // esperado
            }
        }
        assertEquals(p, PackStore.get(ctx, p.id))
    }
}
