package com.madeleine.stamp

import android.content.Intent
import android.net.Uri
import android.os.Build

/** Lo que llegó con "Compartir → Stamp". */
sealed interface Shared {
    /** Un archivo (foto, GIF, WebP, video): se abre en Stamp. */
    data class Media(val uri: Uri) : Shared

    /** Un enlace o texto (por ejemplo, desde el navegador): no trae la imagen. */
    data object Link : Shared

    /** No es un "Compartir". */
    data object None : Shared
}

object ShareIntent {
    fun parse(intent: Intent?): Shared {
        if (intent?.action != Intent.ACTION_SEND) return Shared.None
        val stream: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        if (stream != null) {
            val scheme = stream.scheme?.lowercase()
            return if (scheme == "http" || scheme == "https") Shared.Link else Shared.Media(stream)
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        return if (!text.isNullOrBlank()) Shared.Link else Shared.None
    }
}
