package com.madeleine.stamp

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.madeleine.stamp.data.PackStore
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PackStoreTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private val packs = TestPacks(ctx)

    @Before
    fun start() = packs.start()

    @After
    fun cleanup() = packs.cleanup()

    @Test
    fun createPack_isSavedAndReadBack() {
        val p = PackStore.createPack(ctx, "  Gatos  ", "  ", animated = true)
        assertEquals("Gatos", p.name)
        assertEquals("Yo", p.publisher)
        assertTrue(p.animated)
        assertEquals(1, p.imageDataVersion)
        assertTrue(p.id.matches(Regex("pack_\\d+")))

        val read = PackStore.get(ctx, p.id)!!
        assertEquals(p, read)
        assertEquals(listOf(p), packs.created())
    }

    @Test
    fun longNames_areCutTo120() {
        val p = PackStore.createPack(ctx, "a".repeat(300), "b".repeat(300), false)
        assertEquals(120, p.name.length)
        assertEquals(120, p.publisher.length)
    }

    @Test
    fun packsCreatedInTheSameMillisecond_getDifferentIds() {
        val ids = List(5) { PackStore.createPack(ctx, "P$it", "M", false).id }
        assertEquals(5, ids.toSet().size)
        assertEquals(5, packs.created().size)
    }

    @Test
    fun addSticker_writesFiles_tray_emojis_andBumpsVersion() {
        val p = PackStore.createPack(ctx, "Fijos", "M", false)
        val (bytes, preview) = TestImages.staticSticker()
        PackStore.addSticker(ctx, p.id, bytes, preview, listOf("😀", "🎉"))
        PackStore.addSticker(ctx, p.id, bytes, preview, listOf("❤️"))

        val read = PackStore.get(ctx, p.id)!!
        assertEquals(2, read.stickers.size)
        assertEquals(3, read.imageDataVersion)
        assertEquals(listOf("😀", "🎉"), read.stickers[0].emojis)
        assertEquals(listOf("❤️"), read.stickers[1].emojis)
        assertNotEquals("dos stickers seguidos no deben pisarse", read.stickers[0].fileName, read.stickers[1].fileName)
        for (s in read.stickers) {
            assertArrayEquals(bytes, PackStore.stickerFile(ctx, p.id, s.fileName).readBytes())
        }

        val tray = PackStore.stickerFile(ctx, p.id, read.trayFile)
        assertTrue(tray.exists())
        assertTrue("ícono de ${tray.length()} B", tray.length() <= 50 * 1024)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tray.path, opts)
        assertEquals(96, opts.outWidth)
        assertEquals(96, opts.outHeight)
        assertEquals("image/png", opts.outMimeType)
    }

    @Test
    fun addSticker_refusesMoreThan30() {
        val p = PackStore.createPack(ctx, "Lleno", "M", false)
        val (bytes, preview) = TestImages.staticSticker()
        repeat(30) { PackStore.addSticker(ctx, p.id, bytes, preview, listOf("😀")) }
        assertEquals(30, PackStore.get(ctx, p.id)!!.stickers.size)
        try {
            PackStore.addSticker(ctx, p.id, bytes, preview, listOf("😀"))
            fail("no debería aceptar el sticker 31")
        } catch (e: IllegalStateException) {
            // esperado
        }
    }

    @Test
    fun deleteSticker_removesFileAndBumpsVersion() {
        val p = PackStore.createPack(ctx, "Borrar", "M", false)
        val (bytes, preview) = TestImages.staticSticker()
        PackStore.addSticker(ctx, p.id, bytes, preview, listOf("😀"))
        val before = PackStore.get(ctx, p.id)!!
        val file = before.stickers[0].fileName
        PackStore.deleteSticker(ctx, p.id, file)
        val after = PackStore.get(ctx, p.id)!!
        assertTrue(after.stickers.isEmpty())
        assertEquals(before.imageDataVersion + 1, after.imageDataVersion)
        assertFalse(PackStore.stickerFile(ctx, p.id, file).exists())
    }

    @Test
    fun renamePack_bumpsVersion() {
        val p = PackStore.createPack(ctx, "Viejo", "M", false)
        PackStore.renamePack(ctx, p.id, "  Nuevo ")
        val read = PackStore.get(ctx, p.id)!!
        assertEquals("Nuevo", read.name)
        assertEquals(2, read.imageDataVersion)
    }

    @Test
    fun deletePack_removesEverything() {
        val p = PackStore.createPack(ctx, "Chao", "M", false)
        PackStore.deletePack(ctx, p.id)
        assertNull(PackStore.get(ctx, p.id))
        assertFalse(PackStore.packDir(ctx, p.id).exists())
        assertTrue(PackStore.loadAll(ctx).none { it.id == p.id })
    }

    @Test
    fun corruptJson_isIgnored() {
        val good = PackStore.createPack(ctx, "Bueno", "M", false)
        val bad = File(File(ctx.filesDir, "packs"), "pack_roto").apply { mkdirs() }
        File(bad, "pack.json").writeText("{esto no es json")
        val ids = PackStore.loadAll(ctx).map { it.id }
        assertTrue(good.id in ids)
        assertFalse("pack_roto" in ids)
    }
}
