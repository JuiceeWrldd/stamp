package com.madeleine.stamp.data

import android.content.Context
import android.icu.text.BreakIterator

object Prefs {
    private fun p(context: Context) = context.getSharedPreferences("stamp", Context.MODE_PRIVATE)

    fun publisher(context: Context): String = p(context).getString("publisher", "JuiceeWrldd") ?: "JuiceeWrldd"
    fun giphyKey(context: Context): String = p(context).getString("giphy", "") ?: ""

    /** Último paquete y emojis usados al guardar (para el guardado rápido). */
    fun lastPackId(context: Context): String? = p(context).getString("last_pack", null)
    fun lastEmojis(context: Context): String = p(context).getString("last_emojis", "😀") ?: "😀"
    fun rememberSave(context: Context, packId: String, emojis: String) {
        p(context).edit().putString("last_pack", packId).putString("last_emojis", emojis).apply()
    }

    fun save(context: Context, publisher: String, giphy: String) {
        p(context).edit()
            .putString("publisher", publisher.trim())
            .putString("giphy", giphy.trim())
            .remove("tenor") // Tenor ya no acepta clientes nuevos
            .apply()
    }
}

object Emojis {
    /** Separa el texto en emojis (respetando emojis compuestos) y deja máximo 3. */
    fun split(text: String): List<String> {
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val out = mutableListOf<String>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            val g = text.substring(start, end).trim()
            // La coma separa los emojis en el contrato con WhatsApp: no puede ser un emoji.
            if (g.isNotEmpty() && g != ",") out += g
            start = end
            end = it.next()
        }
        return out.take(3).ifEmpty { listOf("😀") }
    }
}
