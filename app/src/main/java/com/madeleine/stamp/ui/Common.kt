@file:OptIn(ExperimentalMaterial3Api::class)

package com.madeleine.stamp.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.material3.Surface
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.vector.ImageVector
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.madeleine.stamp.AppViewModel

@Composable
fun StampTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFFB39DFF))
        else -> lightColorScheme(primary = Color(0xFF7C4DFF))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun BackButton(vm: AppViewModel) {
    IconButton(onClick = { vm.back() }) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
    }
}

@Composable
fun BusyDialog(label: String, progress: Float?) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        DialogSurface {
            Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (progress != null) {
                    CircularProgressIndicator(progress = { progress })
                } else {
                    CircularProgressIndicator()
                }
                Spacer(Modifier.height(16.dp))
                Text(label)
                if (progress != null) Text("${(progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun SourceChooser(onDismiss: () -> Unit, onGallery: () -> Unit, onSearch: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo sticker") },
        text = {
            Column {
                ChooserItem(Icons.Filled.PhotoLibrary, "Foto, video o GIF del celular", "Desde tu galería", onGallery)
                ChooserItem(Icons.Filled.Gif, "Buscar un GIF", "En Giphy", onSearch)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Opción de una lista dentro de un diálogo: ícono en un círculo de color y esquinas redondeadas. */
@Composable
private fun ChooserItem(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { onClick() },
    )
}

/** Fondo de diálogo Material 3 (mismo color, elevación y esquinas que AlertDialog). */
@Composable
fun DialogSurface(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        content = content,
    )
}

/** Fondo de cuadritos para que se note la transparencia (más oscuro en modo oscuro). */
fun Modifier.checkerboard(): Modifier = composed {
    val dark = isSystemInDarkTheme()
    val base = if (dark) Color(0xFF2B2930) else Color.White
    val gray = if (dark) Color(0xFF36343B) else Color(0xFFE6E1EC)
    drawBehind { drawChecker(base, gray) }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChecker(base: Color, gray: Color) {
    val s = 12.dp.toPx()
    drawRect(base)
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else s
        while (x < size.width) {
            drawRect(gray, Offset(x, y), Size(s, s))
            x += 2 * s
        }
        y += s
        row++
    }
}
