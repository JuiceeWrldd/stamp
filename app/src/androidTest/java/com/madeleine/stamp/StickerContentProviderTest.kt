package com.madeleine.stamp

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.madeleine.stamp.data.PackStore
import com.madeleine.stamp.data.StickerPack
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
class StickerContentProviderTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver: ContentResolver = ctx.contentResolver
    private val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY
    private val packs = TestPacks(ctx)
    private lateinit var pack: StickerPack
    private lateinit var stickerBytes: ByteArray

    /** Columnas exactas del ejemplo oficial de WhatsApp (StickerContentProvider.java). */
    private val officialMetadataColumns = listOf(
        "sticker_pack_identifier", "sticker_pack_name", "sticker_pack_publisher", "sticker_pack_icon",
        "android_play_store_link", "ios_app_download_link", "sticker_pack_publisher_email",
        "sticker_pack_publisher_website", "sticker_pack_privacy_policy_website",
        "sticker_pack_license_agreement_website", "image_data_version",
        "whatsapp_will_not_cache_stickers", "animated_sticker_pack",
    )
    private val officialStickerColumns = listOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text")

    private fun uri(vararg path: String): Uri =
        Uri.Builder().scheme("content").authority(authority).apply { path.forEach { appendPath(it) } }.build()

    @Before
    fun setUp() {
        packs.start()
        val created = PackStore.createPack(ctx, "Prueba", "Madeleine", false)
        val (bytes, preview) = TestImages.staticSticker()
        stickerBytes = bytes
        PackStore.addSticker(ctx, created.id, bytes, preview, listOf("😀", "🎉"))
        PackStore.addSticker(ctx, created.id, bytes, preview, listOf("❤️"))
        PackStore.addSticker(ctx, created.id, bytes, preview, listOf("👍🏽", "🇨🇴", "😂"))
        pack = PackStore.get(ctx, created.id)!!
    }

    @After
    fun tearDown() = packs.cleanup()

    @Test
    fun metadata_listsAllPacks_withOfficialColumns() {
        val other = PackStore.createPack(ctx, "Otro", "M", true)
        resolver.query(uri("metadata"), null, null, null, null)!!.use { c ->
            assertEquals(officialMetadataColumns, c.columnNames.toList())
            val ids = mutableListOf<String>()
            while (c.moveToNext()) ids += c.getString(0)
            assertEquals(PackStore.loadAll(ctx).size, c.count)
            assertTrue(ids.containsAll(listOf(pack.id, other.id)))
        }
    }

    @Test
    fun metadataForOnePack_hasExpectedValues() {
        resolver.query(uri("metadata", pack.id), null, null, null, null)!!.use { c ->
            assertEquals(officialMetadataColumns, c.columnNames.toList())
            assertEquals(1, c.count)
            c.moveToFirst()
            fun s(col: String) = c.getString(c.getColumnIndexOrThrow(col))
            assertEquals(pack.id, s("sticker_pack_identifier"))
            assertEquals("Prueba", s("sticker_pack_name"))
            assertEquals("Madeleine", s("sticker_pack_publisher"))
            assertEquals("tray.png", s("sticker_pack_icon"))
            assertEquals(pack.imageDataVersion.toString(), s("image_data_version"))
            assertEquals(0, c.getShort(c.getColumnIndexOrThrow("whatsapp_will_not_cache_stickers")).toInt())
            assertEquals(0, c.getInt(c.getColumnIndexOrThrow("animated_sticker_pack")))
        }
    }

    @Test
    fun metadataForUnknownPack_isEmpty() {
        resolver.query(uri("metadata", "no_existe"), null, null, null, null)!!.use { assertEquals(0, it.count) }
    }

    @Test
    fun stickers_listsFilesAndEmojis() {
        resolver.query(uri("stickers", pack.id), null, null, null, null)!!.use { c ->
            assertEquals(officialStickerColumns, c.columnNames.toList())
            assertEquals(3, c.count)
            val rows = mutableListOf<Pair<String, String>>()
            while (c.moveToNext()) rows += c.getString(0) to c.getString(1)
            assertEquals(pack.stickers.map { it.fileName }, rows.map { it.first })
            assertEquals(listOf("😀,🎉", "❤️", "👍🏽,🇨🇴,😂"), rows.map { it.second })
        }
    }

    @Test
    fun stickersAsset_opensStickerAndTray() {
        val file = pack.stickers[0].fileName
        val bytes = resolver.openAssetFileDescriptor(uri("stickers_asset", pack.id, file), "r")!!
            .use { it.createInputStream().readBytes() }
        assertArrayEquals(stickerBytes, bytes)

        val tray = resolver.openAssetFileDescriptor(uri("stickers_asset", pack.id, "tray.png"), "r")!!
            .use { it.createInputStream().readBytes() }
        assertTrue(tray.isNotEmpty())
    }

    @Test
    fun stickersAsset_missingFile_throws() {
        try {
            resolver.openAssetFileDescriptor(uri("stickers_asset", pack.id, "s_0.webp"), "r")
            fail("debería fallar")
        } catch (e: FileNotFoundException) {
            // esperado
        }
    }

    @Test
    fun stickersAsset_rejectsPathTraversalAndOtherFiles() {
        for (u in listOf(
            uri("stickers_asset", pack.id, "pack.json"),
            uri("stickers_asset", "..", "x.webp"),
            Uri.parse("content://$authority/stickers_asset/${pack.id}/..%2Fpack.json"),
        )) {
            try {
                resolver.openAssetFileDescriptor(u, "r")
                fail("no debería abrir $u")
            } catch (e: FileNotFoundException) {
                // esperado
            }
        }
    }

    @Test
    fun getType_matchesOfficialSample() {
        assertEquals("vnd.android.cursor.dir/vnd.$authority.metadata", resolver.getType(uri("metadata")))
        assertEquals("vnd.android.cursor.item/vnd.$authority.metadata", resolver.getType(uri("metadata", pack.id)))
        assertEquals("vnd.android.cursor.dir/vnd.$authority.stickers", resolver.getType(uri("stickers", pack.id)))
        assertEquals("image/webp", resolver.getType(uri("stickers_asset", pack.id, "a.webp")))
        assertEquals("image/png", resolver.getType(uri("stickers_asset", pack.id, "tray.png")))
    }

    @Test
    fun unknownUri_isRejected() {
        try {
            resolver.query(uri("otra_cosa"), null, null, null, null)
            fail("debería fallar")
        } catch (e: IllegalArgumentException) {
            // esperado
        }
    }

    @Test
    fun providerIsProtectedByWhatsAppPermission() {
        val info = ctx.packageManager.resolveContentProvider(authority, 0)
        assertNotNull(info)
        assertTrue(info!!.exported)
        assertEquals("com.whatsapp.sticker.READ", info.readPermission)
    }
}
