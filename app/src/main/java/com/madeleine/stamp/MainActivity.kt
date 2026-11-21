package com.madeleine.stamp

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import com.madeleine.stamp.ui.BusyDialog
import com.madeleine.stamp.ui.EditorScreen
import com.madeleine.stamp.ui.StampTheme
import com.madeleine.stamp.ui.HomeScreen
import com.madeleine.stamp.ui.PackScreen
import com.madeleine.stamp.ui.SearchScreen
import com.madeleine.stamp.ui.SettingsScreen
import com.madeleine.stamp.ui.SourceChooser
import com.madeleine.stamp.ui.VideoTrimScreen

class StampApp : android.app.Application(), ImageLoaderFactory {
    // Permite ver GIF y WebP animados en movimiento dentro de la app
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(ImageDecoderDecoder.Factory()) }
            .crossfade(true)
            .build()
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen() // pantalla de presentación con el ícono de Stamp
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm.refresh()
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            StampTheme { App(vm) }
        }
    }

    /**
     * Stamp ya estaba abierta (launchMode="singleTask"): lo compartido llega a esta misma ventana
     * en vez de abrir otra copia de la app.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** Cuando compartes una foto/video/GIF hacia Stamp desde otra app. */
    private fun handleShare(intent: Intent?) {
        when (val shared = ShareIntent.parse(intent)) {
            is Shared.Media -> {
                vm.targetPackId = null
                vm.openUri(shared.uri, quick = true)
            }
            Shared.Link -> vm.linkShared = true
            Shared.None -> {}
        }
    }
}

@Composable
fun App(vm: AppViewModel) {
    var chooser by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.openUri(uri)
    }

    BackHandler(enabled = vm.stack.size > 1) { vm.back() }

    // Cada pantalla de la pila tiene su propio estado: si llega algo nuevo (por ejemplo, otro
    // "Compartir"), el editor empieza limpio y no hereda los ajustes del sticker anterior.
    key(vm.stack.size, vm.screen) {
        when (val s = vm.screen) {
            Screen.Home -> HomeScreen(vm, onNewSticker = {
                vm.targetPackId = null
                chooser = true
            })
            is Screen.Pack -> PackScreen(vm, s.id, onAddSticker = { chooser = true })
            Screen.Search -> SearchScreen(vm)
            is Screen.VideoTrim -> VideoTrimScreen(vm, s.uri, s.durationMs)
            Screen.Editor -> EditorScreen(vm)
            Screen.Settings -> SettingsScreen(vm)
        }
    }

    if (chooser) {
        SourceChooser(
            onDismiss = { chooser = false },
            onGallery = {
                chooser = false
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onSearch = {
                chooser = false
                vm.go(Screen.Search)
            },
        )
    }

    if (vm.linkShared) {
        AlertDialog(
            onDismissRequest = { vm.linkShared = false },
            title = { Text("Llegó un enlace, no el GIF") },
            text = {
                Text(
                    "Descarga el GIF y ábrelo desde la galería.\n\n" +
                        "En el navegador, mantén presionado el GIF y elige «Descargar imagen». " +
                        "Luego, en Stamp, toca «Nuevo sticker» → «Foto, video o GIF del celular»."
                )
            },
            confirmButton = { TextButton(onClick = { vm.linkShared = false }) { Text("Entendido") } },
        )
    }

    vm.busy?.let { BusyDialog(it, vm.progress) }
}
