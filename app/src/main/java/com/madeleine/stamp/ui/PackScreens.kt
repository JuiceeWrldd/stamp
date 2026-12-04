@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.madeleine.stamp.ui

import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItem
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.filled.EmojiEmotions
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.madeleine.stamp.AppViewModel
import com.madeleine.stamp.BuildConfig
import com.madeleine.stamp.Screen
import com.madeleine.stamp.data.PackStore
import com.madeleine.stamp.data.Prefs
import com.madeleine.stamp.data.Sticker
import com.madeleine.stamp.data.StickerPack

// ===================== Inicio =====================

@Composable
fun HomeScreen(vm: AppViewModel, onNewSticker: () -> Unit) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Stamp") },
                actions = {
                    IconButton(onClick = { vm.go(Screen.Settings) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Ajustes")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewSticker,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Nuevo sticker") },
            )
        },
    ) { pad ->
        if (vm.packs.isEmpty()) {
            Column(
                Modifier.padding(pad).fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Filled.EmojiEmotions, contentDescription = null,
                    modifier = Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "Aún no tienes paquetes.\nToca «Nuevo sticker» para crear el primero.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(vm.packs, key = { it.id }) { p ->
                    Card(
                        onClick = { vm.go(Screen.Pack(p.id)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${p.stickers.size}/${PackStore.MAX_STICKERS} · ${if (p.animated) "Animado" else "Fijo"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (p.stickers.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    p.stickers.take(5).forEach { s ->
                                        AsyncImage(
                                            model = stickerRequest(ctx, PackStore.stickerFile(ctx, p.id, s.fileName), p.imageDataVersion),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ===================== Paquete =====================

@Composable
fun PackScreen(vm: AppViewModel, packId: String, onAddSticker: () -> Unit) {
    val ctx = LocalContext.current
    val pack = vm.pack(packId)
    if (pack == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Sticker?>(null) }
    var viewing by remember { mutableStateOf<Sticker?>(null) }
    var moving by remember { mutableStateOf<Sticker?>(null) }

    // ----- Reordenar arrastrando -----
    // Mantener presionado un sticker y arrastrarlo. El orden se guarda al soltar.
    val gridState = rememberLazyGridState()
    var order by remember(pack.stickers) { mutableStateOf(pack.stickers) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) } // dedo, en coordenadas de la cuadrícula
    var grab by remember { mutableStateOf(Offset.Zero) } // dónde se tomó el sticker, dentro de él
    fun itemAt(p: Offset) = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
        p.x >= it.offset.x && p.x < it.offset.x + it.size.width && p.y >= it.offset.y && p.y < it.offset.y + it.size.height
    }
    fun finishDrag() {
        if (dragKey != null && order.map { it.fileName } != pack.stickers.map { it.fileName }) {
            vm.reorder(pack.id, order.map { it.fileName })
        }
        dragKey = null
    }

    val waLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_CANCELED) {
            res.data?.getStringExtra("validation_error")?.let { vm.toast("WhatsApp no aceptó el paquete: $it") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(pack.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(vm) },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Más") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Cambiar nombre") }, onClick = { menu = false; renaming = true })
                        DropdownMenuItem(text = { Text("Eliminar paquete") }, onClick = { menu = false; confirmDelete = true })
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                    val missing = PackStore.MIN_STICKERS - pack.stickers.size
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (pack.stickers.isNotEmpty()) {
                            // tray.png conserva el nombre al cambiar: la versión del paquete fuerza a recargarlo
                            val trayFile = PackStore.stickerFile(ctx, pack.id, pack.trayFile)
                            AsyncImage(
                                model = remember(pack.imageDataVersion) {
                                    ImageRequest.Builder(ctx)
                                        .data(trayFile)
                                        .memoryCacheKey("${trayFile.path}@${pack.imageDataVersion}")
                                        .build()
                                },
                                contentDescription = "Ícono del paquete",
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(
                            if (missing > 0) "Te faltan $missing para poder agregarlo a WhatsApp (mínimo 3)."
                            else "Toca un sticker para verlo en grande. Mantenlo presionado y arrástralo para cambiar el orden.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(
                            onClick = { vm.targetPackId = pack.id; onAddSticker() },
                            enabled = pack.stickers.size < PackStore.MAX_STICKERS,
                            modifier = Modifier.weight(1f),
                        ) { Text("Añadir sticker") }
                        Button(
                            onClick = { addToWhatsApp(ctx, pack, { waLauncher.launch(it) }, { vm.toast(it) }) },
                            enabled = missing <= 0,
                            modifier = Modifier.weight(1f),
                        ) { Text("A WhatsApp") }
                    }
                }
            }
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = gridState,
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .pointerInput(pack.id) {
                    detectTapGestures(onTap = { p ->
                        itemAt(p)?.let { info -> order.firstOrNull { it.fileName == info.key }?.let { viewing = it } }
                    })
                }
                .pointerInput(pack.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { p ->
                            itemAt(p)?.let { info ->
                                dragKey = info.key as String
                                dragPos = p
                                grab = p - Offset(info.offset.x.toFloat(), info.offset.y.toFloat())
                            }
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            if (dragKey == null) return@detectDragGesturesAfterLongPress
                            dragPos += amount
                            val target = itemAt(dragPos)
                            if (target != null && target.key != dragKey) {
                                val from = order.indexOfFirst { it.fileName == dragKey }
                                val to = order.indexOfFirst { it.fileName == target.key }
                                if (from >= 0 && to >= 0) order = order.toMutableList().apply { add(to, removeAt(from)) }
                            }
                        },
                        onDragEnd = { finishDrag() },
                        onDragCancel = { finishDrag() },
                    )
                },
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(order, key = { it.fileName }) { s ->
                val dragging = s.fileName == dragKey
                Box(
                    Modifier
                        .then(if (dragging) Modifier.zIndex(1f) else Modifier.animateItem())
                        .graphicsLayer {
                            if (dragging) {
                                // Sigue al dedo desde donde está ahora el sticker en la cuadrícula
                                val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == s.fileName }
                                if (info != null) {
                                    translationX = dragPos.x - grab.x - info.offset.x
                                    translationY = dragPos.y - grab.y - info.offset.y
                                }
                                scaleX = 1.08f
                                scaleY = 1.08f
                                shadowElevation = 12f
                            }
                        }
                        .aspectRatio(1f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    AsyncImage(
                        model = stickerRequest(ctx, PackStore.stickerFile(ctx, pack.id, s.fileName), pack.imageDataVersion),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                    )
                    Text(
                        s.emojis.joinToString(""),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }

    viewing?.let { s ->
        val file = PackStore.stickerFile(ctx, pack.id, s.fileName)
        Dialog(onDismissRequest = { viewing = null }) {
            DialogSurface {
                Column(Modifier.padding(20.dp)) {
                    AsyncImage(
                        model = stickerRequest(ctx, file, pack.imageDataVersion),
                        contentDescription = "Sticker en grande",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .checkerboard(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${s.emojis.joinToString(" ")}   ·   ${(file.length() + 1023) / 1024} KB",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { viewing = null; vm.editSticker(pack.id, s.fileName) },
                            modifier = Modifier.weight(1f),
                        ) { Text("Editar") }
                        FilledTonalButton(
                            onClick = { viewing = null; moving = s },
                            modifier = Modifier.weight(1f),
                        ) { Text("Mover a…") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { vm.setPackIcon(pack.id, s.fileName); viewing = null }) { Text("Usar como ícono") }
                        TextButton(onClick = { toDelete = s; viewing = null }) { Text("Borrar") }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { viewing = null }) { Text("Cerrar") }
                    }
                }
            }
        }
    }

    moving?.let { s ->
        // Solo paquetes del mismo tipo (fijo o animado) que tengan espacio
        val targets = vm.packs.filter { it.id != pack.id && it.animated == pack.animated && it.stickers.size < PackStore.MAX_STICKERS }
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text("Mover a…") },
            text = {
                if (targets.isEmpty()) {
                    Text(
                        "No hay otro paquete ${if (pack.animated) "animado" else "fijo"} con espacio. " +
                            "WhatsApp no deja mezclar stickers animados y fijos en un mismo paquete."
                    )
                } else {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        targets.forEach { t ->
                            ListItem(
                                headlineContent = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("${t.stickers.size}/${PackStore.MAX_STICKERS}") },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { moving = null; vm.moveSticker(pack.id, s.fileName, t.id) },
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { moving = null }) { Text("Cancelar") } },
        )
    }

    toDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("¿Borrar este sticker?") },
            confirmButton = {
                TextButton(onClick = { vm.deleteSticker(pack.id, s.fileName); toDelete = null }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }

    if (renaming) {
        var name by remember { mutableStateOf(pack.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Nombre del paquete") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.renamePack(pack.id, name); renaming = false }, enabled = name.isNotBlank()) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancelar") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("¿Eliminar «${pack.name}»?") },
            text = { Text("Se borran todos sus stickers de la app. Si ya estaba en WhatsApp, ahí también desaparecerá.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deletePack(pack.id) }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

/**
 * Imagen de un sticker que se recarga cuando cambia la versión del paquete (un sticker editado
 * conserva su nombre de archivo, así que sin esto se vería la imagen vieja).
 */
@Composable
private fun stickerRequest(ctx: Context, file: java.io.File, version: Int): ImageRequest =
    remember(file.path, version) {
        ImageRequest.Builder(ctx).data(file).memoryCacheKey("${file.path}@$version").build()
    }

private fun isInstalled(ctx: Context, pkg: String): Boolean = try {
    ctx.packageManager.getPackageInfo(pkg, 0)
    true
} catch (e: PackageManager.NameNotFoundException) {
    false
}

private fun addToWhatsApp(ctx: Context, pack: StickerPack, launch: (Intent) -> Unit, toast: (String) -> Unit) {
    val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { isInstalled(ctx, it) }
    if (pkg == null) {
        toast("No encontré WhatsApp instalado en este celular")
        return
    }
    val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
        putExtra("sticker_pack_id", pack.id)
        putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY)
        putExtra("sticker_pack_name", pack.name)
        setPackage(pkg)
    }
    try {
        launch(intent)
    } catch (e: ActivityNotFoundException) {
        toast("Tu versión de WhatsApp no permitió agregar el paquete. Actualízala e inténtalo de nuevo.")
    }
}

// ===================== Ajustes =====================

private const val REPO_URL = "https://github.com/JuiceeWrldd/stamp"

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    var publisher by remember { mutableStateOf(Prefs.publisher(ctx)) }
    var giphy by remember { mutableStateOf(Prefs.giphyKey(ctx)) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Ajustes") }, navigationIcon = { BackButton(vm) }) },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = publisher, onValueChange = { publisher = it },
                label = { Text("Autor de los paquetes") },
                supportingText = { Text("Aparece en WhatsApp debajo del nombre del paquete") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = giphy, onValueChange = { giphy = it },
                label = { Text("Clave de API de Giphy") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Text(
                "Gratis en developers.giphy.com → Create an App → API → copia la «API Key».",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "La clave se guarda solo en este celular.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(
                onClick = {
                    Prefs.save(ctx, publisher, giphy)
                    vm.toast("Guardado")
                    vm.back()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar") }

            Spacer(Modifier.height(16.dp))
            Text("Copia de seguridad", style = MaterialTheme.typography.titleMedium)
            Text(
                "Guarda todos tus paquetes en un archivo .zip (por ejemplo en Google Drive o en Descargas) " +
                    "para recuperarlos si cambias de celular o reinstalas la app.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = { exportLauncher.launch("stamp-respaldo-${java.time.LocalDate.now()}.zip") },
                    enabled = vm.packs.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("Crear copia") }
                FilledTonalButton(
                    onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
                    modifier = Modifier.weight(1f),
                ) { Text("Restaurar") }
            }
            Text(
                "Al restaurar no se borra nada: los paquetes que ya están en la app se dejan como están.",
                style = MaterialTheme.typography.bodySmall,
            )

            Spacer(Modifier.height(16.dp))
            Text("Acerca de", style = MaterialTheme.typography.titleMedium)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Stamp", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Versión ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Hecho por JuiceeWrldd", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(
                        onClick = {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)))
                            } catch (_: ActivityNotFoundException) {
                                vm.toast("No hay un navegador para abrir el enlace")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Ver en GitHub") }
                }
            }
        }
    }
}
