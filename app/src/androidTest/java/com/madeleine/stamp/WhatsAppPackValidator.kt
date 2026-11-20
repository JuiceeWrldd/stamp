package com.madeleine.stamp

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Patterns

/**
 * Réplica, para pruebas, de las reglas de StickerPackValidator del ejemplo oficial de WhatsApp
 * (github.com/WhatsApp/stickers/tree/main/Android). Lee todo a través del ContentProvider,
 * igual que hace WhatsApp, así que también prueba el contrato del proveedor.
 */
object WhatsAppPackValidator {
    const val STICKER_FILE_SIZE_LIMIT_KB = 100
    const val ANIMATED_STICKER_FILE_SIZE_LIMIT_KB = 500
    const val EMOJI_MAX_LIMIT = 3
    const val EMOJI_MIN_LIMIT = 1
    const val IMAGE_SIZE = 512
    const val STICKER_SIZE_MIN = 3
    const val STICKER_SIZE_MAX = 30
    const val CHAR_COUNT_MAX = 128
    const val TRAY_IMAGE_FILE_SIZE_MAX_KB = 50
    const val TRAY_IMAGE_DIMENSION_MIN = 24
    const val TRAY_IMAGE_DIMENSION_MAX = 512
    const val ANIMATED_STICKER_FRAME_DURATION_MIN = 8
    const val ANIMATED_STICKER_TOTAL_DURATION_MAX = 10 * 1000
    const val MAX_STATIC_ACCESSIBILITY_TEXT = 125
    const val MAX_ANIMATED_ACCESSIBILITY_TEXT = 255
    private const val KB = 1024

    class InvalidPack(msg: String) : Exception(msg)

    private fun fail(msg: String): Nothing = throw InvalidPack(msg)

    /** Valida el paquete [id] que expone el proveedor con autoridad [authority]. */
    fun validate(resolver: ContentResolver, authority: String, id: String) {
        val base = Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority).build()
        val meta = resolver.query(base.buildUpon().appendPath("metadata").appendPath(id).build(), null, null, null, null)
            ?: fail("metadata nulo")
        val pack = meta.use {
            if (!it.moveToFirst()) fail("no existe el paquete $id")
            fun s(col: String) = it.getString(it.getColumnIndexOrThrow(col)) ?: ""
            mapOf(
                "identifier" to s("sticker_pack_identifier"),
                "name" to s("sticker_pack_name"),
                "publisher" to s("sticker_pack_publisher"),
                "tray" to s("sticker_pack_icon"),
                "android" to s("android_play_store_link"),
                "ios" to s("ios_app_download_link"),
                "email" to s("sticker_pack_publisher_email"),
                "website" to s("sticker_pack_publisher_website"),
                "privacy" to s("sticker_pack_privacy_policy_website"),
                "license" to s("sticker_pack_license_agreement_website"),
                "version" to s("image_data_version"),
                "animated" to it.getInt(it.getColumnIndexOrThrow("animated_sticker_pack")).toString(),
                "avoidCache" to it.getShort(it.getColumnIndexOrThrow("whatsapp_will_not_cache_stickers")).toString(),
            )
        }
        val identifier = pack.getValue("identifier")
        val animated = pack.getValue("animated") == "1"

        if (identifier.isEmpty()) fail("sticker pack identifier is empty")
        if (identifier.length > CHAR_COUNT_MAX) fail("sticker pack identifier cannot exceed $CHAR_COUNT_MAX characters")
        if (!Regex("[\\w-.,'\\s]+").matches(identifier) || identifier.contains("..")) fail("invalid identifier: $identifier")
        if (pack.getValue("publisher").isEmpty()) fail("sticker pack publisher is empty")
        if (pack.getValue("publisher").length > CHAR_COUNT_MAX) fail("publisher too long")
        if (pack.getValue("name").isEmpty()) fail("sticker pack name is empty")
        if (pack.getValue("name").length > CHAR_COUNT_MAX) fail("name too long")
        if (pack.getValue("tray").isEmpty()) fail("sticker pack tray id is empty")
        for (k in listOf("android", "ios", "website", "privacy", "license")) {
            val v = pack.getValue(k)
            if (v.isNotEmpty() && !Patterns.WEB_URL.matcher(v).matches()) fail("$k is not a valid url: $v")
        }
        val email = pack.getValue("email")
        if (email.isNotEmpty() && !Patterns.EMAIL_ADDRESS.matcher(email).matches()) fail("invalid email")
        if (pack.getValue("version").isEmpty()) fail("image_data_version is empty")

        // Ícono
        val tray = asset(resolver, base, identifier, pack.getValue("tray"))
        if (tray.size > TRAY_IMAGE_FILE_SIZE_MAX_KB * KB) fail("tray image should be less than $TRAY_IMAGE_FILE_SIZE_MAX_KB KB")
        val trayBmp = BitmapFactory.decodeByteArray(tray, 0, tray.size) ?: fail("tray image cannot be decoded")
        if (trayBmp.width !in TRAY_IMAGE_DIMENSION_MIN..TRAY_IMAGE_DIMENSION_MAX ||
            trayBmp.height !in TRAY_IMAGE_DIMENSION_MIN..TRAY_IMAGE_DIMENSION_MAX
        ) fail("tray image dimensions out of range: ${trayBmp.width}x${trayBmp.height}")

        // Stickers
        val stickers = resolver.query(base.buildUpon().appendPath("stickers").appendPath(identifier).build(), null, null, null, null)
            ?.use { c ->
                val out = mutableListOf<Triple<String, List<String>, String>>()
                while (c.moveToNext()) {
                    val file = c.getString(c.getColumnIndexOrThrow("sticker_file_name"))
                    val emoji = c.getString(c.getColumnIndexOrThrow("sticker_emoji")) ?: ""
                    val a11y = c.getString(c.getColumnIndexOrThrow("sticker_accessibility_text")) ?: ""
                    // Igual que String.split(",") de Java en StickerPackLoader del ejemplo oficial:
                    // conserva los vacíos intermedios y quita solo los del final.
                    val list = if (emoji.isEmpty()) emptyList() else emoji.split(",").dropLastWhile { it.isEmpty() }
                    if (list.any { it.isEmpty() }) fail("empty emoji in '$emoji', $file")
                    out += Triple(file, list, a11y)
                }
                out
            } ?: fail("stickers nulo")
        if (stickers.size < STICKER_SIZE_MIN || stickers.size > STICKER_SIZE_MAX) {
            fail("sticker pack sticker count should be between 3 to 30 inclusive, it currently has ${stickers.size}")
        }
        for ((file, emojis, a11y) in stickers) {
            if (emojis.size > EMOJI_MAX_LIMIT) fail("emoji count exceed limit, $file")
            if (emojis.size < EMOJI_MIN_LIMIT) fail("To provide best user experience, please associate at least 1 emoji to this sticker, $file")
            if (file.isEmpty()) fail("no file path for sticker")
            val maxA11y = if (animated) MAX_ANIMATED_ACCESSIBILITY_TEXT else MAX_STATIC_ACCESSIBILITY_TEXT
            if (a11y.length > maxA11y) fail("accessibility text too long, $file")

            val bytes = asset(resolver, base, identifier, file)
            if (!animated && bytes.size > STICKER_FILE_SIZE_LIMIT_KB * KB) fail("static sticker should be less than 100 KB, $file is ${bytes.size / KB} KB")
            if (animated && bytes.size > ANIMATED_STICKER_FILE_SIZE_LIMIT_KB * KB) fail("animated sticker should be less than 500 KB, $file is ${bytes.size / KB} KB")
            val info = try { WebpInfo(bytes) } catch (e: Exception) { fail("Error parsing webp image, $file: ${e.message}") }
            if (info.width != IMAGE_SIZE || info.height != IMAGE_SIZE) fail("sticker must be 512x512, $file is ${info.width}x${info.height}")
            if (animated) {
                if (info.frameCount <= 1) fail("this pack is marked as animated sticker pack, all stickers should animate, $file is not animated")
                if (info.frameDurations.any { it < ANIMATED_STICKER_FRAME_DURATION_MIN }) fail("frame duration too short, $file")
                if (info.totalDurationMs > ANIMATED_STICKER_TOTAL_DURATION_MAX) fail("total duration ${info.totalDurationMs} ms exceeds 10 s, $file")
            } else if (info.frameCount > 1) {
                fail("this pack is not marked as animated sticker pack, all stickers should be static stickers, $file")
            }
        }
    }

    private fun asset(resolver: ContentResolver, base: Uri, id: String, file: String): ByteArray {
        val uri = base.buildUpon().appendPath("stickers_asset").appendPath(id).appendPath(file).build()
        return resolver.openAssetFileDescriptor(uri, "r")?.use { it.createInputStream().readBytes() }
            ?: fail("cannot open $uri")
    }
}
