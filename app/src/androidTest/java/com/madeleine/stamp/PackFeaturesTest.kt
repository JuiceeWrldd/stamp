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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Ícono elegible y copia de seguridad. */
@RunWith(AndroidJUnit4::class)
class PackFeaturesTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val packs = TestPacks(ctx)

    @Before
    fun start() = packs.start()

    @After
    fun cleanup() = packs.cleanup()

    private fun tray(id: String) = File(PackStore.packDir(ctx, id), "tray.png")

    // ---------- Ícono ----------

    @Test
    fun setTray_usesChosenSticker_andBumpsVersion() {
        val p = PackStore.createPack(ctx, "Ícono", "M", false)
        val (a, prevA) = TestImages.staticSticker(0)
        val (b, prevB) = TestImages.staticSticker(20)
        PackStore.addSticker(ctx, p.id, a, prevA, listOf("😀"))
        PackStore.addSticker(ctx, p.id, b, prevB, listOf("🎉"))
        val before = PackStore.get(ctx, p.id)!!
        val oldTray = tray(p.id).readBytes()

        PackStore.setTray(ctx, p.id, before.stickers[1].fileName)

        val after = PackStore.get(ctx, p.id)!!
        assertEquals(before.imageDataVersion + 1, after.imageDataVersion)
        val newTray = tray(p.id).readBytes()
        assertFalse("el ícono debió cambiar", oldTray.contentEquals(newTray))
        val bmp = BitmapFactory.decodeByteArray(newTray, 0, newTray.size)
        assertEquals(96, bmp.width)
        assertEquals(96, bmp.height)
        assertTrue(newTray.size <= 50 * 1024)
    }

    @Test
    fun setTray_worksWithAnimatedSticker() {
        val p = PackStore.createPack(ctx, "Animado", "M", true)
        val (b, prev) = TestImages.animatedSticker(frames = 4)
        PackStore.addSticker(ctx, p.id, b, prev, listOf("😀"))
        PackStore.setTray(ctx, p.id, PackStore.get(ctx, p.id)!!.stickers[0].fileName)
        assertEquals(96, BitmapFactory.decodeFile(tray(p.id).path).width)
    }

    @Test
    fun setTray_rejectsFileOutsidePack() {
        val p = PackStore.createPack(ctx, "X", "M", false)
        try {
            PackStore.setTray(ctx, p.id, "../pack.json")
            fail("debería fallar")
        } catch (e: IllegalStateException) {
            // esperado
        }
    }

    // ---------- Copia de seguridad ----------

    @Test
    fun backup_roundTrip_restoresDeletedPacks() {
        val p1 = PackStore.createPack(ctx, "Fijos", "M", false)
        val p2 = PackStore.createPack(ctx, "Animados", "M", true)
        val (s, prev) = TestImages.staticSticker()
        val (an, prevAn) = TestImages.animatedSticker(frames = 4)
        repeat(3) { PackStore.addSticker(ctx, p1.id, s, prev, listOf("😀", "🎉")) }
        PackStore.addSticker(ctx, p2.id, an, prevAn, listOf("❤️"))
        val originals = listOf(PackStore.get(ctx, p1.id)!!, PackStore.get(ctx, p2.id)!!)
        val others = PackStore.loadAll(ctx).size - 2

        val zip = ByteArrayOutputStream()
        val exported = PackStore.exportZip(ctx, zip)
        assertEquals(others + 2, exported)

        originals.forEach { PackStore.deletePack(ctx, it.id) }
        val r = PackStore.importZip(ctx, ByteArrayInputStream(zip.toByteArray()))
        assertEquals(2, r.restored)
        assertEquals("los paquetes que ya estaban no se tocan", others, r.skipped)

        for (o in originals) {
            val back = PackStore.get(ctx, o.id)!!
            assertEquals(o.name, back.name)
            assertEquals(o.animated, back.animated)
            assertEquals(o.stickers, back.stickers)
            assertEquals("sube la versión para que WhatsApp relea", o.imageDataVersion + 1, back.imageDataVersion)
            assertTrue(tray(o.id).isFile)
        }
        val first = originals[0].stickers[0].fileName
        assertArrayEquals(s, PackStore.stickerFile(ctx, p1.id, first).readBytes())

        // Restaurar otra vez no duplica nada
        val again = PackStore.importZip(ctx, ByteArrayInputStream(zip.toByteArray()))
        assertEquals(0, again.restored)
        assertEquals(others + 2, again.skipped)
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry()
            }
        }
    }.toByteArray()

    @Test
    fun backup_withPathTraversal_isRejectedWithoutWritingAnything() {
        val bytes = zipOf(
            "packs/pack_1/s_1.webp" to byteArrayOf(1),
            "../../evil.webp" to byteArrayOf(1),
            "packs/../../shared_prefs/stamp.xml" to byteArrayOf(1),
        )
        try {
            val r = PackStore.importZip(ctx, ByteArrayInputStream(bytes))
            assertEquals(0, r.restored) // en Android antiguos: se ignoran las entradas peligrosas
        } catch (e: java.io.IOException) {
            // Android 14+ rechaza el ZIP completo: también está bien
        }
        assertTrue(packs.created().isEmpty())
        assertFalse(File(ctx.filesDir.parentFile, "evil.webp").exists())
        assertTrue("no deben quedar temporales", ctx.cacheDir.listFiles().orEmpty().none { it.name.startsWith("import_") })
    }

    @Test
    fun backup_ignoresForeignFilesAndBrokenPacks() {
        val r = PackStore.importZip(
            ctx,
            ByteArrayInputStream(
                zipOf(
                    "packs/pack_2/script.sh" to byteArrayOf(1),
                    "packs/pack_3/pack.json" to "{no es json".toByteArray(),
                    "packs/pack 4/pack.json" to "{}".toByteArray(),
                    "otra_cosa.txt" to byteArrayOf(1),
                )
            ),
        )
        assertEquals(0, r.restored)
        assertTrue(packs.created().isEmpty())
    }

    @Test
    fun backup_notAZip_restoresNothing() {
        val r = PackStore.importZip(ctx, ByteArrayInputStream("hola".toByteArray()))
        assertEquals(0, r.restored)
    }
}
