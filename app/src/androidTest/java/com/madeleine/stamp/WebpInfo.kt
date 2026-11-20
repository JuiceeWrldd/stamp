package com.madeleine.stamp

/**
 * Lector mínimo del contenedor RIFF/WEBP, independiente de WebpEncoder,
 * para comprobar en las pruebas lo mismo que WhatsApp mira con Fresco:
 * tamaño del lienzo, número de cuadros y duración de cada uno.
 */
class WebpInfo(bytes: ByteArray) {
    val chunks: List<Pair<String, ByteArray>>
    val riffSizeMatches: Boolean
    val width: Int
    val height: Int
    val frameDurations: List<Int>
    val loopCount: Int?
    val frameCount: Int get() = if (frameDurations.isEmpty()) 1 else frameDurations.size
    val totalDurationMs: Int get() = frameDurations.sum()

    init {
        require(bytes.size >= 12 && ascii(bytes, 0) == "RIFF" && ascii(bytes, 8) == "WEBP") { "No es WebP" }
        riffSizeMatches = le32(bytes, 4) == bytes.size - 8
        val list = mutableListOf<Pair<String, ByteArray>>()
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val cc = ascii(bytes, pos)
            val size = le32(bytes, pos + 4)
            require(size >= 0 && pos + 8 + size <= bytes.size) { "Bloque $cc truncado" }
            list += cc to bytes.copyOfRange(pos + 8, pos + 8 + size)
            pos += 8 + size + (size and 1)
        }
        require(pos == bytes.size) { "Sobran bytes al final del archivo" }
        chunks = list

        val vp8x = list.firstOrNull { it.first == "VP8X" }?.second
        if (vp8x != null) {
            width = le24(vp8x, 4) + 1
            height = le24(vp8x, 7) + 1
        } else {
            val vp8 = list.first { it.first == "VP8 " || it.first == "VP8L" }
            if (vp8.first == "VP8 ") {
                width = (le16(vp8.second, 6)) and 0x3FFF
                height = (le16(vp8.second, 8)) and 0x3FFF
            } else {
                val b = le32(vp8.second, 1)
                width = (b and 0x3FFF) + 1
                height = ((b shr 14) and 0x3FFF) + 1
            }
        }
        frameDurations = list.filter { it.first == "ANMF" }.map { le24(it.second, 12) }
        loopCount = list.firstOrNull { it.first == "ANIM" }?.second?.let { le16(it, 4) }
    }

    companion object {
        private fun ascii(b: ByteArray, o: Int) = String(b, o, 4, Charsets.US_ASCII)
        private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        private fun le24(b: ByteArray, o: Int) = le16(b, o) or ((b[o + 2].toInt() and 0xFF) shl 16)
        private fun le32(b: ByteArray, o: Int) = le24(b, o) or ((b[o + 3].toInt() and 0xFF) shl 24)
    }
}
