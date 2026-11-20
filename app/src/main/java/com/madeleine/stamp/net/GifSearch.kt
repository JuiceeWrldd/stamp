package com.madeleine.stamp.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class GifResult(val id: String, val previewUrl: String, val fullUrl: String, val source: String)

/** Búsqueda directa en la API oficial de Giphy (sin intermediarios). */
object GifSearch {
    private const val LIMIT = 36

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun JSONObject?.url(name: String): String? =
        this?.optJSONObject(name)?.optString("url")?.takeIf { it.isNotBlank() }

    suspend fun giphy(key: String, query: String, stickers: Boolean): List<GifResult> = withContext(Dispatchers.IO) {
        val type = if (stickers) "stickers" else "gifs"
        val url = if (query.isBlank()) {
            "https://api.giphy.com/v1/$type/trending?api_key=${enc(key)}&limit=$LIMIT&rating=pg-13"
        } else {
            "https://api.giphy.com/v1/$type/search?api_key=${enc(key)}&q=${enc(query)}&limit=$LIMIT&rating=pg-13&lang=es"
        }
        val data = JSONObject(String(httpGet(url), Charsets.UTF_8)).getJSONArray("data")
        (0 until data.length()).mapNotNull { i ->
            val o = data.getJSONObject(i)
            val images = o.optJSONObject("images")
            val preview = images.url("fixed_width_small") ?: images.url("fixed_width")
            val full = images.url("downsized") ?: images.url("original")
            if (preview == null || full == null) null else GifResult(o.optString("id", "$i"), preview, full, "Giphy")
        }
    }

    suspend fun download(url: String): ByteArray = withContext(Dispatchers.IO) { httpGet(url, 25_000_000) }

    private fun httpGet(url: String, maxBytes: Int = 5_000_000): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", "Stamp/1.0 (Android)")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException(
                    when (code) {
                        400, 401, 403 -> "La clave de API no es válida o no está activada (error $code)"
                        429 -> "Demasiadas búsquedas seguidas. Espera un momento."
                        else -> "El servidor respondió con error $code"
                    }
                )
            }
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("El archivo es demasiado grande")
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}
