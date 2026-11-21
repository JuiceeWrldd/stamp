@file:OptIn(ExperimentalMaterial3Api::class)

package com.madeleine.stamp.ui

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.material3.FilledTonalButton
import android.net.Uri
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.LinearProgressIndicator
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import java.nio.ByteBuffer
import com.madeleine.stamp.media.WebpEncoder
import coil.request.ImageRequest
import android.os.SystemClock
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.madeleine.stamp.AppViewModel
import com.madeleine.stamp.Screen
import com.madeleine.stamp.data.PackStore
import com.madeleine.stamp.data.Prefs
import com.madeleine.stamp.media.EditParams
import com.madeleine.stamp.media.EditorSource
import com.madeleine.stamp.media.MediaLoader
import com.madeleine.stamp.media.StickerRenderer
import com.madeleine.stamp.net.GifResult
import com.madeleine.stamp.net.GifSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private val TEXT_COLORS = listOf(
    0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFEB3B.toInt(),
    0xFFFF4081.toInt(), 0xFF40C4FF.toInt(), 0xFF69F0AE.toInt(),
)

// ===================== Editor =====================

@Composable
fun EditorScreen(vm: AppViewModel) {
    val src = vm.source
    if (src == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    // Al editar un sticker guardado, abre con sus ajustes
    var params by remember { mutableStateOf(vm.initialParams) }
    var showSave by remember { mutableStateOf(false) }
    val editing = vm.editing

    // ----- Zoom y posición con los dedos -----
    // Mientras los dedos se mueven solo se transforma la imagen ya dibujada (graphicsLayer, sin
    // volver a dibujar el sticker). Al soltar se aplican los ajustes y se redibuja en segundo plano.
    var gestureZoom by remember { mutableFloatStateOf(1f) }
    var gesturePan by remember { mutableStateOf(Offset.Zero) } // en píxeles de pantalla
    var boxPx by remember { mutableIntStateOf(1) }
    fun withGesture(p: EditParams): EditParams {
        val k = StickerRenderer.SIZE.toFloat() / boxPx
        return p.copy(
            scale = (p.scale * gestureZoom).coerceIn(0.2f, 8f),
            offsetX = p.offsetX + gesturePan.x * k,
            offsetY = p.offsetY + gesturePan.y * k,
        )
    }

    // Guardado rápido: si llegó desde "Compartir", abre directo el diálogo de guardar
    LaunchedEffect(Unit) {
        if (vm.quickSave) {
            vm.quickSave = false
            showSave = true
        }
    }

    // ----- Deshacer -----
    // Cada cambio se guarda en el historial cuando el usuario hace una pausa (así un
    // arrastre o lo que se escribe cuenta como un solo paso). Quitar el fondo cuenta de inmediato.
    val history = remember { mutableStateListOf<Pair<EditParams, EditorSource>>() }
    var committed by remember { mutableStateOf(params to src) }
    LaunchedEffect(params, src) {
        val now = params to src
        if (now == committed) return@LaunchedEffect
        if (src === committed.second) delay(600)
        history += committed
        if (history.size > 50) history.removeAt(0)
        committed = now
    }
    fun undo() {
        val target = if ((params to src) != committed) committed else history.removeAt(history.lastIndex)
        committed = target
        params = target.first
        if (target.second !== src) vm.restoreSource(target.second)
    }
    val canUndo = history.isNotEmpty() || (params to src) != committed

    val frame = when (src) {
        is EditorSource.Still -> src.bitmap
        is EditorSource.Animated -> src.frames[0]
    }
    val preview = rememberStickerPreview(src, params)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Editar sticker") },
                navigationIcon = { BackButton(vm) },
                actions = {
                    IconButton(onClick = { undo() }, enabled = canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Deshacer")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { showSave = true },
                    modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth(),
                ) { Text(if (editing != null) "Guardar cambios" else "Guardar sticker") }
            }
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .checkerboard()
                    .onSizeChanged { boxPx = it.width.coerceAtLeast(1) }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (zoom != 1f || pan != Offset.Zero) {
                                    gestureZoom *= zoom
                                    gesturePan += pan
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            // Al soltar: se aplica al sticker (se redibuja en segundo plano)
                            if (gestureZoom != 1f || gesturePan != Offset.Zero) {
                                params = withGesture(params)
                                gestureZoom = 1f
                                gesturePan = Offset.Zero
                            }
                        }
                    },
            ) {
                preview?.let { r ->
                    Image(
                        r.image,
                        contentDescription = "Vista previa",
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            // De lo que está dibujado (r.params) a lo que se quiere ver (ajustes + gesto)
                            val target = withGesture(params)
                            val drawn = r.params
                            val z = target.scale / drawn.scale
                            val half = StickerRenderer.SIZE / 2f
                            val px = size.width / StickerRenderer.SIZE
                            scaleX = z
                            scaleY = z
                            transformOrigin = TransformOrigin(
                                (half + drawn.offsetX) / StickerRenderer.SIZE,
                                (half + drawn.offsetY) / StickerRenderer.SIZE,
                            )
                            translationX = (target.offsetX - drawn.offsetX) * px
                            translationY = (target.offsetY - drawn.offsetY) * px
                        },
                    )
                }
            }
            Text(
                "Arrastra para mover y pellizca con dos dedos para hacer zoom." +
                    if (src is EditorSource.Animated) "  ·  ${src.frames.size} cuadros, %.1f s".format(src.frames.size * src.frameMs / 1000f) else "",
                style = MaterialTheme.typography.bodySmall,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { params = params.copy(scale = 1f, offsetX = 0f, offsetY = 0f) }) { Text("Ajustar") }
                FilledTonalButton(onClick = {
                    val w = frame.width.toFloat()
                    val h = frame.height.toFloat()
                    params = params.copy(scale = max(w / h, h / w), offsetX = 0f, offsetY = 0f)
                }) { Text("Llenar") }
            }

            if (src is EditorSource.Still) {
                if (vm.canUndoBackground) {
                    OutlinedButton(onClick = { vm.undoBackground() }) { Text("Restaurar el fondo") }
                } else {
                    FilledTonalButton(onClick = { vm.removeBackground() }) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Quitar fondo")
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Borde blanco", Modifier.weight(1f))
                Switch(checked = params.outline, onCheckedChange = { params = params.copy(outline = it) })
            }

            OutlinedTextField(
                value = params.text,
                onValueChange = { params = params.copy(text = it.take(40)) },
                label = { Text("Texto (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (params.text.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !params.textTop, onClick = { params = params.copy(textTop = false) }, label = { Text("Abajo") })
                    FilterChip(selected = params.textTop, onClick = { params = params.copy(textTop = true) }, label = { Text("Arriba") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TEXT_COLORS.forEach { c ->
                        val selected = params.textColor == c
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape,
                                )
                                .clickable { params = params.copy(textColor = c) },
                        )
                    }
                }
                Text("Tamaño del texto", style = MaterialTheme.typography.bodySmall)
                Slider(value = params.textSize, onValueChange = { params = params.copy(textSize = it) }, valueRange = 28f..110f)
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showSave) {
        SaveDialog(
            vm = vm,
            animated = src is EditorSource.Animated,
            params = params,
            livePreview = preview?.image,
            editing = editing,
            onDismiss = { showSave = false },
            onSave = { encoded, packId, newName, emojis ->
                showSave = false
                vm.saveEncoded(encoded, params, packId, newName, emojis)
            },
        )
    }
}

@Composable
private fun SaveDialog(
    vm: AppViewModel,
    animated: Boolean,
    params: EditParams,
    livePreview: ImageBitmap?,
    editing: AppViewModel.EditTarget?,
    onDismiss: () -> Unit,
    onSave: (encoded: AppViewModel.Encoded, packId: String?, newName: String, emojis: String) -> Unit,
) {
    val ctx = LocalContext.current
    // Versión final, comprimida como la recibe WhatsApp
    var encoded by remember { mutableStateOf<AppViewModel.Encoded?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var failed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            encoded = vm.encode(params) { progress = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            failed = "El archivo es muy pesado para procesarlo. Prueba con algo más corto o más pequeño."
        } catch (e: Throwable) {
            failed = e.message ?: "No se pudo crear el sticker"
        }
    }
    val options = vm.packs.filter { it.animated == animated && it.stickers.size < PackStore.MAX_STICKERS }
    // Preselecciona el paquete desde el que se empezó o, si no, el último usado
    val initial = listOfNotNull(vm.targetPackId, Prefs.lastPackId(ctx)).firstOrNull { id -> options.any { it.id == id } }
        ?: options.firstOrNull()?.id
    var selected by remember { mutableStateOf(initial) } // null = paquete nuevo
    var newName by remember { mutableStateOf("") }
    var emojis by remember { mutableStateOf(editing?.emojis?.joinToString("") ?: Prefs.lastEmojis(ctx)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Guardar sticker") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FinalPreview(encoded, livePreview, progress, failed, animated, Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = emojis,
                    onValueChange = { emojis = it },
                    label = { Text("Emojis (de 1 a 3)") },
                    supportingText = { Text("WhatsApp los usa para sugerirte el sticker") },
                    singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                if (editing != null) {
                    val packName = vm.pack(editing.packId)?.name ?: ""
                    Text("Se guarda en el mismo lugar del paquete «$packName».", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        if (animated) "Paquete de stickers animados" else "Paquete de stickers fijos",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    options.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selected = p.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == p.id, onClick = { selected = p.id })
                            Text("${p.name} (${p.stickers.size}/${PackStore.MAX_STICKERS})")
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = null },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == null, onClick = { selected = null })
                        Text("Paquete nuevo")
                    }
                    if (selected == null) {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it.take(60) },
                            label = { Text("Nombre del paquete") },
                            singleLine = true,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "WhatsApp no deja mezclar stickers animados y fijos en un mismo paquete.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { encoded?.let { onSave(it, selected, newName, emojis) } },
                enabled = encoded != null && (editing != null || selected != null || newName.isNotBlank()),
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Un cuadro de la vista previa ya dibujado y los ajustes con los que se dibujó. */
private class Rendered(val image: ImageBitmap, val params: EditParams)

/**
 * Vista previa del editor. Los cuadros se dibujan en segundo plano sobre dos bitmaps que se
 * alternan, así la animación sigue fluida aunque dibujar un cuadro (borde, texto) sea lento.
 */
@Composable
private fun rememberStickerPreview(src: EditorSource, params: EditParams): Rendered? {
    val frames = when (src) {
        is EditorSource.Still -> listOf(src.bitmap)
        is EditorSource.Animated -> src.frames
    }
    val frameMs = (src as? EditorSource.Animated)?.frameMs?.toLong() ?: 0L
    val buffers = remember(src) {
        Array(2) { Bitmap.createBitmap(StickerRenderer.SIZE, StickerRenderer.SIZE, Bitmap.Config.ARGB_8888) }
    }
    val lock = remember(src) { Mutex() }
    var shown by remember(src) { mutableStateOf<Rendered?>(null) }
    var index by remember(src) { mutableIntStateOf(0) }
    var next by remember(src) { mutableIntStateOf(0) } // bitmap libre (el otro está en pantalla)
    LaunchedEffect(src, params) {
        while (true) {
            val start = SystemClock.uptimeMillis()
            val i = index % frames.size
            val target = buffers[next]
            withContext(Dispatchers.Default) { lock.withLock { StickerRenderer.render(frames[i], params, target) } }
            shown = Rendered(target.asImageBitmap(), params)
            next = 1 - next
            if (frames.size == 1) break
            delay(max(0L, frameMs - (SystemClock.uptimeMillis() - start)))
            index = (i + 1) % frames.size
        }
    }
    return shown
}

/** Arriba del diálogo de guardar: el sticker final (animado si lo es) y su peso. */
@Composable
private fun FinalPreview(
    encoded: AppViewModel.Encoded?,
    livePreview: ImageBitmap?,
    progress: Float,
    failed: String?,
    animated: Boolean,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(160.dp).clip(RoundedCornerShape(16.dp)).checkerboard(),
            contentAlignment = Alignment.Center,
        ) {
            if (encoded != null) {
                val request = remember(encoded) {
                    ImageRequest.Builder(ctx).data(ByteBuffer.wrap(encoded.bytes)).build()
                }
                AsyncImage(model = request, contentDescription = "Sticker final", modifier = Modifier.fillMaxSize())
            } else if (livePreview != null) {
                Image(livePreview, contentDescription = "Vista previa", modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            failed != null -> Text(failed, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            encoded == null -> {
                LinearProgressIndicator(
                    progress = { if (animated) progress else 0f },
                    modifier = Modifier.width(160.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text("Preparando la versión final…", style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                val kb = (encoded.bytes.size + 1023) / 1024
                val max = (if (encoded.animated) WebpEncoder.ANIMATED_MAX else WebpEncoder.STATIC_MAX) / 1024
                Text("Así lo verá WhatsApp", style = MaterialTheme.typography.labelLarge)
                Text("$kb KB de $max KB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ===================== Recortar video =====================

@Composable
fun VideoTrimScreen(vm: AppViewModel, uri: Uri, durationMs: Long) {
    val ctx = LocalContext.current
    val totalS = durationMs / 1000f
    var start by remember { mutableFloatStateOf(0f) }
    var length by remember { mutableFloatStateOf(min(5f, totalS)) }
    var fps by remember { mutableIntStateOf(10) }
    var thumb by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(start) {
        delay(200)
        thumb = withContext(Dispatchers.IO) {
            MediaLoader.videoFrame(ctx, uri, (start * 1000).toLong())?.asImageBitmap()
        }
    }

    val startMax = max(0f, totalS - 0.5f)
    val maxLen = min(10f, totalS - start).coerceAtLeast(0.5f)
    val len = length.coerceIn(0.5f, maxLen)

    Scaffold(
        topBar = { TopAppBar(title = { Text("Elegir fragmento") }, navigationIcon = { BackButton(vm) }) },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { vm.extractVideo(uri, (start * 1000).toLong(), (len * 1000).toLong(), fps) },
                    modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth(),
                ) { Text("Continuar") }
            }
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge).checkerboard(),
                contentAlignment = Alignment.Center,
            ) {
                val t = thumb
                if (t != null) Image(t, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else CircularProgressIndicator()
            }
            if (startMax > 0.1f) {
                Text("Empieza en: %.1f s".format(start))
                Slider(value = start.coerceIn(0f, startMax), onValueChange = { start = it }, valueRange = 0f..startMax)
            }
            Text("Duración: %.1f s (máximo 10 s)".format(len))
            if (maxLen > 0.6f) {
                Slider(value = len, onValueChange = { length = it }, valueRange = 0.5f..maxLen)
            }
            Text("Fluidez")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(8, 10, 15).forEach { f ->
                    FilterChip(selected = fps == f, onClick = { fps = f }, label = { Text("$f cuadros/s") })
                }
            }
            Text(
                "WhatsApp acepta máximo 500 KB por sticker animado. Entre más corto el fragmento y menos cuadros por segundo, mejor se verá.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ===================== Buscar GIF =====================

@Composable
fun SearchScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    var transparent by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var trigger by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<GifResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val key = Prefs.giphyKey(ctx)

    LaunchedEffect(transparent, trigger, key) {
        results = emptyList()
        error = null
        if (key.isBlank()) return@LaunchedEffect
        loading = true
        try {
            results = GifSearch.giphy(key, query, transparent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "No se pudo buscar"
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Buscar GIF") }, navigationIcon = { BackButton(vm) }) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Ej: feliz, gato, buenos días") },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focus.clearFocus()
                    trigger++
                }),
            )
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = transparent, onClick = { transparent = !transparent }, label = { Text("Sin fondo") })
            }

            val err = error
            when {
                key.isBlank() -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Para buscar en Giphy necesitas poner tu clave de API (es gratis). Solo se hace una vez.")
                    Button(onClick = { vm.go(Screen.Settings) }) { Text("Ir a ajustes") }
                }
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                err != null -> Text(err, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
                results.isEmpty() -> Text("Sin resultados", Modifier.padding(24.dp))
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(results) { r ->
                        AsyncImage(
                            model = r.previewUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .checkerboard()
                                .clickable { vm.openGif(r) },
                        )
                    }
                }
            }
        }
    }
}
