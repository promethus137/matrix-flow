package com.matrixstudio.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.matrixstudio.data.IdleMode
import com.matrixstudio.importer.ImportRequest
import com.matrixstudio.toys.BackPlayerService
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    /** File waiting to be imported (+ Import, "Open with", "Share", or caught in the Glyph Museum browser). */
    private var pendingImport by mutableStateOf<ImportRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingImport = importFrom(intent)
        setContent {
            MatrixStudioTheme {
                AppRoot(pendingImport = pendingImport, onImport = { pendingImport = it })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        importFrom(intent)?.let { pendingImport = it }
    }

    private fun importFrom(intent: Intent?): ImportRequest? = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data?.let { ImportRequest.FromUri(it) }
        Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { ImportRequest.FromUri(it) }
        else -> null
    }
}

enum class Tab(val label: String, val icon: List<String>) {
    NOW("Now", DotIcons.NOW),
    LIBRARY("Library", DotIcons.LIBRARY),
    AOD("AOD", DotIcons.AOD),
    CREATE("Create", DotIcons.PENCIL),
    SETTINGS("Settings", DotIcons.SETTINGS),
}

/** Types offered in the + Import picker. Downloaded .json files often come as octet-stream. */
private val IMPORT_TYPES = arrayOf("image/*", "application/json", "application/octet-stream", "text/plain")

@Composable
fun AppRoot(pendingImport: ImportRequest?, onImport: (ImportRequest?) -> Unit) {
    val context = LocalContext.current
    val state = remember { AppState(context) }
    var tab by rememberSaveable { mutableStateOf(Tab.NOW) }
    var museumOpen by rememberSaveable { mutableStateOf(false) }
    var editor by remember { mutableStateOf<EditorRequest?>(null) }
    var textMaker by rememberSaveable { mutableStateOf(false) }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImport(ImportRequest.FromUri(uri))
    }
    val askPhone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        state.onPermissionResult(Manifest.permission.READ_PHONE_STATE, it)
    }
    val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        state.onPermissionResult(Manifest.permission.RECORD_AUDIO, it)
    }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val actions = remember {
        AppActions(
            importFile = { pickFile.launch(IMPORT_TYPES) },
            openMuseum = { museumOpen = true },
            askPhone = { askPhone.launch(Manifest.permission.READ_PHONE_STATE) },
            askAudio = { askAudio.launch(Manifest.permission.RECORD_AUDIO) },
            goTo = { tab = it },
            openEditor = { editor = it },
            openTextMaker = { textMaker = true },
            askNotifications = {
                // Only for the "Playing on the back" notification with its Stop button; asked once.
                if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
    }

    // The app's own matrix connection (live preview, module previews) while it is open.
    DisposableEffect(Unit) {
        state.bridge.connect()
        onDispose {
            // Leave the matrix alone if something is playing on the back (it uses the same app matrix).
            if (BackPlayerService.playing.value == null) state.bridge.closeApp()
            state.bridge.release(turnOff = false)
            state.dispose()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            state.refresh()
            delay(1000)
        }
    }
    MatrixPreviewDriver(state)

    Box(Modifier.fillMaxSize().background(Palette.Black)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                when (tab) {
                    Tab.NOW -> NowScreen(state, actions)
                    Tab.LIBRARY -> LibraryScreen(state, actions)
                    Tab.AOD -> AodScreen(state, actions)
                    Tab.CREATE -> CreateScreen(state, actions)
                    Tab.SETTINGS -> SettingsScreen(state, actions)
                }
            }
            BottomBar(tab) { tab = it }
        }
        editor?.let { req -> EditorScreen(state, req) { editor = null } }
        if (textMaker) TextMakerScreen(state) { textMaker = false }
        if (museumOpen) {
            MuseumScreen(onClose = { museumOpen = false }, onFile = { onImport(it) })
        }
        if (pendingImport != null) {
            ImportScreen(pendingImport) { savedId ->
                onImport(null)
                state.libraryChanged()
                if (savedId != null && !museumOpen) tab = Tab.LIBRARY
            }
        }
    }
}

/** Navigation and system actions the screens can trigger. */
class AppActions(
    val importFile: () -> Unit,
    val openMuseum: () -> Unit,
    val askPhone: () -> Unit,
    val askAudio: () -> Unit,
    val goTo: (Tab) -> Unit,
    val openEditor: (EditorRequest) -> Unit,
    val openTextMaker: () -> Unit,
    val askNotifications: () -> Unit,
)

@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Palette.Black).navigationBarsPadding()) {
        HorizontalDivider(color = Palette.Line)
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Tab.entries.forEach { t ->
                val on = t == selected
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DotSprite(
                        t.icon,
                        dot = 4.dp,
                        color = if (on) Palette.White else Palette.Muted,
                        offColor = null,
                        accent = null,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        t.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (on) Palette.White else Palette.Muted,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (on) SelectedMarker() else Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

/**
 * Pushes the app's own previews to the matrix (Glyph Toys have priority over these).
 * Live = the selected animation; Module = 5 s of one Matrix Flow state.
 */
@Composable
private fun MatrixPreviewDriver(state: AppState) {
    var appMatrixOpen by remember { mutableStateOf(false) }
    val preview = state.matrixPreview
    LaunchedEffect(preview, state.connected, state.activeId, state.libraryVersion) {
        // A preview replaces whatever is playing on the back (both use the app matrix).
        if (preview != null && BackPlayerService.playing.value != null) state.stopBack()
        if (preview == null || !state.connected) {
            if (appMatrixOpen) {
                if (BackPlayerService.playing.value == null) state.bridge.closeApp()
                appMatrixOpen = false
            }
            return@LaunchedEffect
        }
        appMatrixOpen = true
        val shape = state.shape
        when (preview) {
            MatrixPreview.Live -> {
                val anim = state.animation(state.activeId)
                val count = anim.frameCountFor(shape)
                var i = 0
                while (true) {
                    state.bridge.pushApp(anim.frame(i, shape))
                    delay(anim.delayFor(i))
                    i = (i + 1) % count
                }
            }
            is MatrixPreview.Module -> {
                val end = System.currentTimeMillis() + 5000
                var tick = 0
                // A module showing a Library animation previews that animation.
                val look = state.lookFor(preview.module)
                val anim = look ?: state.animation(state.activeId)
                val animated = look != null || (preview.module == AodModule.NORMAL && state.idleMode == IdleMode.ANIMATION)
                while (System.currentTimeMillis() < end) {
                    val frame = if (animated) anim.frame(tick % anim.frameCountFor(shape), shape) else state.demoFrame(preview.module, tick)
                    val b = state.ultimate.brightness / 100f
                    state.bridge.pushApp(IntArray(frame.size) { (frame[it] * b).toInt() })
                    delay(if (animated) anim.delayFor(tick % anim.frameCountFor(shape)) else 80)
                    tick++
                }
                state.matrixPreview = null
            }
        }
    }
}
