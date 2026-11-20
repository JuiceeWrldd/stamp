package com.madeleine.stamp.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class Sticker(val fileName: String, val emojis: List<String>)

data class StickerPack(
    val id: String,
    val name: String,
    val publisher: String,
    val animated: Boolean,
    val imageDataVersion: Int,
    val trayFile: String,
    val stickers: List<Sticker>,
)

/**
 * Guarda los paquetes en la memoria interna de la app (nadie más puede verlos,
 * solo WhatsApp a través del StickerContentProvider).
 *
 * packs/<id>/pack.json     -> datos del paquete
 * packs/<id>/tray.png      -> ícono 96x96
 * packs/<id>/s_xxx.webp    -> stickers 512x512
 */
object PackStore {
    const val MIN_STICKERS = 3
    const val MAX_STICKERS = 30
    private const val TRAY = "tray.png"
    private val lock = Any()

    private fun root(context: Context): File = File(context.filesDir, "packs").apply { mkdirs() }

    fun packDir(context: Context, id: String): File = File(root(context), id)

    fun stickerFile(context: Context, packId: String, fileName: String): File =
        File(packDir(context, packId), fileName)

    fun loadAll(context: Context): List<StickerPack> = synchronized(lock) {
        root(context).listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { read(File(it, "pack.json")) }
            ?.sortedBy { it.id }
            ?: emptyList()
    }

    fun get(context: Context, id: String): StickerPack? = synchronized(lock) {
        read(File(packDir(context, id), "pack.json"))
    }

    fun createPack(context: Context, name: String, publisher: String, animated: Boolean): StickerPack =
        synchronized(lock) {
            val pack = StickerPack(
                id = uniqueName(root(context), "pack_", ""),
                name = name.trim().take(120),
                publisher = publisher.trim().ifBlank { "Yo" }.take(120),
                animated = animated,
                imageDataVersion = 1,
                trayFile = TRAY,
                stickers = emptyList(),
            )
            write(context, pack)
            pack
        }

    fun addSticker(context: Context, packId: String, webp: ByteArray, preview: Bitmap, emojis: List<String>) =
        synchronized(lock) {
            val pack = read(File(packDir(context, packId), "pack.json"))
                ?: throw IllegalStateException("No encontré el paquete")
            if (pack.stickers.size >= MAX_STICKERS) throw IllegalStateException("El paquete ya tiene 30 stickers")
            val dir = packDir(context, packId).apply { mkdirs() }
            val name = uniqueName(dir, "s_", ".webp")
            File(dir, name).writeBytes(webp)
            val tray = File(dir, TRAY)
            if (!tray.exists() || pack.stickers.isEmpty()) writeTray(preview, tray)
            write(context, pack.copy(stickers = pack.stickers + Sticker(name, emojis), imageDataVersion = pack.imageDataVersion + 1))
        }

    fun deleteSticker(context: Context, packId: String, fileName: String) = synchronized(lock) {
        val pack = read(File(packDir(context, packId), "pack.json")) ?: return@synchronized
        File(packDir(context, packId), fileName).delete()
        write(context, pack.copy(stickers = pack.stickers.filterNot { it.fileName == fileName }, imageDataVersion = pack.imageDataVersion + 1))
    }

    fun renamePack(context: Context, packId: String, name: String) = synchronized(lock) {
        val pack = read(File(packDir(context, packId), "pack.json")) ?: return@synchronized
        write(context, pack.copy(name = name.trim().take(120), imageDataVersion = pack.imageDataVersion + 1))
    }

    fun deletePack(context: Context, packId: String) = synchronized(lock) {
        packDir(context, packId).deleteRecursively()
    }

    /** Usa el sticker [fileName] (su primer cuadro, si es animado) como ícono del paquete. */
    fun setTray(context: Context, packId: String, fileName: String) = synchronized(lock) {
        val pack = read(File(packDir(context, packId), "pack.json"))
            ?: throw IllegalStateException("No encontré el paquete")
        if (pack.stickers.none { it.fileName == fileName }) throw IllegalStateException("Ese sticker no está en el paquete")
        writeTray(firstFrame(stickerFile(context, packId, fileName)), File(packDir(context, packId), TRAY))
        write(context, pack.copy(imageDataVersion = pack.imageDataVersion + 1))
    }

    private fun firstFrame(file: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }

    // ---------- Copia de seguridad ----------

    private val SAFE_ID = Regex("[A-Za-z0-9_]{1,64}")
    private val SAFE_STICKER = Regex("s_[0-9]{1,20}\\.webp")
    private const val MAX_FILE_BYTES = 2_000_000L
    private const val MAX_BACKUP_BYTES = 300_000_000L

    /** Escribe todos los paquetes en un ZIP (packs/<id>/archivos). Devuelve cuántos paquetes guardó. */
    fun exportZip(context: Context, out: OutputStream): Int = synchronized(lock) {
        val packs = loadAll(context)
        ZipOutputStream(out).use { zip ->
            for (p in packs) {
                val files = listOf("pack.json", p.trayFile) + p.stickers.map { it.fileName }
                for (name in files.distinct()) {
                    val f = File(packDir(context, p.id), name)
                    if (!f.isFile) continue
                    zip.putNextEntry(ZipEntry("packs/${p.id}/$name"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        packs.size
    }

    class ImportResult(val restored: Int, val skipped: Int)

    /**
     * Restaura paquetes desde un ZIP creado por [exportZip]. Los paquetes que ya existen
     * (mismo identificador) no se tocan. Solo acepta los nombres de archivo que usa la app.
     */
    fun importZip(context: Context, input: InputStream): ImportResult = synchronized(lock) {
        val tmp = File(context.cacheDir, "import_" + System.nanoTime()).apply { mkdirs() }
        try {
            var total = 0L
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val parts = e.name.split('/')
                    if (e.isDirectory || parts.size != 3 || parts[0] != "packs") continue
                    val (_, id, name) = parts
                    if (!SAFE_ID.matches(id) || !(name == "pack.json" || name == TRAY || SAFE_STICKER.matches(name))) continue
                    val f = File(File(tmp, id).apply { mkdirs() }, name)
                    f.outputStream().use { o ->
                        val buf = ByteArray(16 * 1024)
                        var size = 0L
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            size += n
                            total += n
                            if (size > MAX_FILE_BYTES || total > MAX_BACKUP_BYTES) throw IOException("La copia de seguridad no es válida")
                            o.write(buf, 0, n)
                        }
                    }
                }
            }
            var restored = 0
            var skipped = 0
            for (dir in tmp.listFiles().orEmpty().sortedBy { it.name }) {
                val pack = read(File(dir, "pack.json"))?.takeIf { it.id == dir.name } ?: continue
                if (packDir(context, pack.id).exists()) {
                    skipped++
                    continue
                }
                val stickers = pack.stickers
                    .filter { SAFE_STICKER.matches(it.fileName) && File(dir, it.fileName).isFile }
                    .take(MAX_STICKERS)
                if (stickers.isEmpty()) continue
                val target = packDir(context, pack.id)
                if (!dir.renameTo(target)) {
                    dir.copyRecursively(target, overwrite = true)
                }
                // Sube la versión para que WhatsApp vuelva a leer las imágenes
                val restoredPack = pack.copy(stickers = stickers, trayFile = TRAY, imageDataVersion = pack.imageDataVersion + 1)
                if (!File(target, TRAY).isFile) writeTray(firstFrame(File(target, stickers[0].fileName)), File(target, TRAY))
                write(context, restoredPack)
                restored++
            }
            ImportResult(restored, skipped)
        } catch (e: ZipException) {
            throw IOException("Ese archivo no es una copia de seguridad de Stamp")
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** prefijo + milisegundos + sufijo, sin repetir un nombre que ya exista en [dir]. */
    private fun uniqueName(dir: File, prefix: String, suffix: String): String {
        var t = System.currentTimeMillis()
        while (File(dir, prefix + t + suffix).exists()) t++
        return prefix + t + suffix
    }

    private fun writeTray(preview: Bitmap, file: File) {
        val small = Bitmap.createScaledBitmap(preview, 96, 96, true)
        FileOutputStream(file).use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun read(file: File): StickerPack? = try {
        if (file.exists()) fromJson(JSONObject(file.readText())) else null
    } catch (e: Exception) {
        null
    }

    private fun write(context: Context, pack: StickerPack) {
        val dir = packDir(context, pack.id).apply { mkdirs() }
        val tmp = File(dir, "pack.json.tmp")
        tmp.writeText(toJson(pack).toString())
        tmp.renameTo(File(dir, "pack.json"))
    }

    private fun toJson(p: StickerPack) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("publisher", p.publisher)
        put("animated", p.animated)
        put("version", p.imageDataVersion)
        put("tray", p.trayFile)
        put("stickers", JSONArray().apply {
            p.stickers.forEach { s ->
                put(JSONObject().apply {
                    put("file", s.fileName)
                    put("emojis", JSONArray(s.emojis))
                })
            }
        })
    }

    private fun fromJson(o: JSONObject): StickerPack {
        val arr = o.optJSONArray("stickers") ?: JSONArray()
        val stickers = (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            val e = s.optJSONArray("emojis") ?: JSONArray()
            Sticker(s.getString("file"), (0 until e.length()).map { e.getString(it) })
        }
        return StickerPack(
            id = o.getString("id"),
            name = o.getString("name"),
            publisher = o.optString("publisher", "Yo"),
            animated = o.optBoolean("animated", false),
            imageDataVersion = o.optInt("version", 1),
            trayFile = o.optString("tray", TRAY),
            stickers = stickers,
        )
    }
}
