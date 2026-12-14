package com.matrixstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.ClipInfo
import com.matrixstudio.core.ConvertOptions
import com.matrixstudio.core.FitMode
import com.matrixstudio.core.MatrixConverter
import com.matrixstudio.core.Preset
import com.matrixstudio.core.Presets
import com.matrixstudio.core.Sampling
import com.matrixstudio.core.StoredAnimation
import com.matrixstudio.core.Style
import com.matrixstudio.core.Subject
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.DiagLog
import com.matrixstudio.glyph.DeviceProfile
import com.matrixstudio.importer.ClipRenderer
import com.matrixstudio.importer.ConvertedClip
import com.matrixstudio.importer.ImportException
import com.matrixstudio.importer.ImportRequest
import com.matrixstudio.importer.SourceClip
import com.matrixstudio.importer.SourceDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Import flow: decode the file, pick a look (presets), frame it (pinch / drag), save.
 * [onDone] gets the saved animation id (or null if cancelled).
 */
@Composable
fun ImportScreen(request: ImportRequest, onDone: (savedId: String?) -> Unit) {
    val context = LocalContext.current
    val shape = DeviceProfile.shape
    val scope = rememberCoroutineScope()

    var clip by remember { mutableStateOf<SourceClip?>(null) }
    var info by remember { mutableStateOf<ClipInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var preset by remember { mutableStateOf(Preset.AUTO) }
    var opts by remember { mutableStateOf(ConvertOptions()) }
    var name by remember { mutableStateOf("") }
    var converted by remember { mutableStateOf<ConvertedClip?>(null) }
    var advanced by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var previewWidthPx by remember { mutableIntStateOf(1) }

    BackHandler { onDone(null) }

    // 1. Decode and analyse the file once, then apply the Auto preset.
    LaunchedEffect(request) {
        try {
            val c = SourceDecoder.decode(context, request)
            if (c.led != null) {
                // Already LED data: imported exactly, no looks or framing.
                info = ClipInfo(c.width, c.height, MatrixConverter.Background(null, 1f, transparent = true), false)
                opts = ConvertOptions()
                DiagLog.add(context, "[Import] read ${c.kind} '${c.name}', ${c.frameCount} frames (exact LED data)")
            } else {
                val i = withContext(Dispatchers.Default) { ClipRenderer.analyze(c) }
                opts = Presets.options(Preset.AUTO, i, ConvertOptions())
                info = i
                DiagLog.add(
                    context,
                    "[Import] read ${c.kind} '${c.name}' ${c.width}×${c.height}, ${c.frames.size} frames · " +
                        "background ${if (i.background.transparent) "transparent" else if (i.background.isPlain) "plain" else "busy"} · " +
                        "auto → ${Presets.resolve(Preset.AUTO, i).label}",
                )
            }
            name = c.name
            clip = c
        } catch (e: ImportException) {
            error = e.message
        } catch (t: Throwable) {
            error = "Couldn't import this file (${t.javaClass.simpleName})."
            DiagLog.add(context, "[Import] failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    // 2. Re-convert whenever an option changes (debounced so sliders and gestures stay smooth).
    LaunchedEffect(clip, opts) {
        val c = clip ?: return@LaunchedEffect
        val i = info ?: return@LaunchedEffect
        delay(90)
        converted = withContext(Dispatchers.Default) {
            val led = c.led
            if (led != null) ClipRenderer.renderLed(led, opts, shape) else ClipRenderer.render(c, i, opts, shape)
        }
    }

    fun save(playOnAod: Boolean) {
        val result = converted ?: return
        saving = true
        scope.launch {
            val id = "imp_" + UUID.randomUUID().toString().take(8)
            val anim = StoredAnimation(
                id = id,
                name = name.trim().ifBlank { "Imported" }.take(40),
                size = shape.size,
                frames = result.frames.map { f -> ByteArray(f.size) { i -> f[i].toByte() } },
                delays = result.delaysMs,
                createdAt = System.currentTimeMillis(),
            )
            withContext(Dispatchers.IO) { AnimationStore.save(context, anim) }
            if (playOnAod) AppPrefs.playOnAod(context, id)
            DiagLog.add(context, "[Import] saved '${anim.name}' · ${anim.frames.size} frames · look ${preset.label}${if (playOnAod) " · on AOD" else ""}")
            onDone(id)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Black)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        ScreenTitle("IMPORT")
        Spacer(Modifier.height(8.dp))

        val c = clip
        val i = info
        when {
            error != null -> {
                Text(error!!, style = MaterialTheme.typography.bodyMedium, color = Palette.Red)
                Spacer(Modifier.height(20.dp))
                OutlinedButton(onClick = { onDone(null) }, border = BorderStroke(1.dp, Palette.White)) {
                    Text("Back", color = Palette.White)
                }
            }

            c == null || i == null -> Text("Reading file…", style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)

            else -> {
                // ---------------------------------------------------------- preview + framing
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Palette.Surface, RoundedCornerShape(24.dp))
                        .border(BorderStroke(1.dp, Palette.Line), RoundedCornerShape(24.dp))
                        .onSizeChanged { previewWidthPx = max(1, it.width) }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                if (c.led != null) return@detectTransformGestures // LED data: nothing to frame
                                val o = opts
                                val zoom = (o.zoom * zoomChange).coerceIn(1f, 6f)
                                // How far the picture can move, as a share of the preview width.
                                val aspect = i.width.toFloat() / i.height
                                val spareX = (max(aspect, 1f) * zoom - 1f) / 2f
                                val spareY = (max(1f / aspect, 1f) * zoom - 1f) / 2f
                                val dx = pan.x / previewWidthPx
                                val dy = pan.y / previewWidthPx
                                opts = o.copy(
                                    fit = if (zoomChange != 1f) FitMode.FILL else o.fit,
                                    zoom = zoom,
                                    panX = if (spareX > 0.01f) (o.panX - dx / spareX).coerceIn(-1f, 1f) else 0f,
                                    panY = if (spareY > 0.01f) (o.panY - dy / spareY).coerceIn(-1f, 1f) else 0f,
                                )
                            }
                        }
                        .padding(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val conv = converted
                    if (conv != null) {
                        FramesPlayer(conv.frames, conv.delaysMs, shape, Modifier.widthIn(max = 280.dp).fillMaxWidth())
                    } else {
                        MatrixDots(shape.blank(), shape, Modifier.widthIn(max = 280.dp).fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val conv = converted
                    Text(
                        (if (c.led != null) "${c.kind} · " else "${c.kind} · ${c.width}×${c.height} · ") +
                            (if (conv != null) "${conv.frames.size} frames · ${"%.1f".format(conv.totalMs / 1000f)} s" else "converting…"),
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.Muted,
                        modifier = Modifier.weight(1f),
                    )
                    if (opts.zoom != 1f || opts.panX != 0f || opts.panY != 0f) {
                        TextButton(onClick = { opts = opts.copy(zoom = 1f, panX = 0f, panY = 0f) }) {
                            Text("RESET FRAME", style = MaterialTheme.typography.labelSmall, color = Palette.White)
                        }
                    }
                }
                if (c.led == null) {
                    Text("Pinch to zoom · drag to move", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                } else {
                    val wrongSize = c.led.size != shape.size
                    Text(
                        if (wrongSize) "LED data for a ${c.led.size}×${c.led.size} matrix: scaled to ${shape.size}×${shape.size}."
                        else "Exact LED data: imported as it is, no picture conversion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.Muted,
                    )
                }
                c.note?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Red)
                }

                if (c.led == null) {
                    // ------------------------------------------------------ look presets
                    OptionLabel("LOOK")
                    ChipRow(Preset.entries, preset, { p ->
                        if (p == Preset.AUTO) "Auto (${Presets.resolve(Preset.AUTO, i).label})" else p.label
                    }) {
                        preset = it
                        opts = Presets.options(it, i, opts)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(preset.hint, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                } else {
                    OptionLabel("BRIGHTNESS  ${if (opts.brightness >= 0) "+" else ""}${opts.brightness}%")
                    AppSlider(opts.brightness.toFloat(), -80f..100f) { opts = opts.copy(brightness = it.roundToInt()) }
                }

                if (c.frameCount > 1) {
                    OptionLabel("SPEED  ${"%.2f".format(opts.speed)}×")
                    AppSlider(opts.speed, 0.25f..3f) { opts = opts.copy(speed = it) }

                    OptionLabel("SMOOTH MOTION")
                    ChipRow(listOf(1, 2, 4), opts.smoothing, { if (it == 1) "Off" else "$it×" }) {
                        opts = opts.copy(smoothing = it)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Fades between frames so movement looks fluid on the LEDs",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.Muted,
                    )
                }

                OptionLabel("NAME")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Palette.White,
                        unfocusedBorderColor = Palette.Line,
                        cursorColor = Palette.Red,
                    ),
                )

                // ---------------------------------------------------------- advanced
                if (c.led == null) {
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { advanced = !advanced }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("ADVANCED", style = MaterialTheme.typography.titleSmall, color = Palette.Muted, modifier = Modifier.weight(1f))
                    Text(if (advanced) "−" else "+", style = MaterialTheme.typography.titleSmall, color = Palette.White)
                }
                if (advanced) {
                    OptionLabel("FIT")
                    ChipRow(FitMode.entries, opts.fit, { it.label }) { opts = opts.copy(fit = it) }

                    OptionLabel("LIGHTS UP")
                    ChipRow(Subject.entries, opts.subject, { it.label }) { opts = opts.copy(subject = it) }

                    OptionLabel("EDGES")
                    ChipRow(Style.entries, opts.style, { it.label }) { opts = opts.copy(style = it) }

                    OptionLabel("DETAIL")
                    ChipRow(Sampling.entries, opts.sampling, { it.label }) { opts = opts.copy(sampling = it) }

                    ToggleRow(
                        "Remove background",
                        if (i.background.color != null) "Turns the plain background colour off" else "Background is already transparent",
                        opts.removeBackground,
                    ) { opts = opts.copy(removeBackground = it) }

                    OptionLabel("BRIGHTNESS  ${opts.brightness}")
                    AppSlider(opts.brightness.toFloat(), -100f..100f) { opts = opts.copy(brightness = it.roundToInt()) }

                    if (opts.subject == Subject.BRIGHTNESS) {
                        OptionLabel("CONTRAST  ${"%.1f".format(opts.contrast)}×")
                        AppSlider(opts.contrast, 0.5f..2.5f) { opts = opts.copy(contrast = it) }

                        OptionLabel("MID-TONES  ${"%.1f".format(opts.gamma)}")
                        AppSlider(opts.gamma, 0.6f..3f) { opts = opts.copy(gamma = it) }

                        ToggleRow("Auto levels", "Stretch darkest → off, brightest → full", opts.autoLevels) {
                            opts = opts.copy(autoLevels = it)
                        }
                        ToggleRow("Invert", "For dark drawings on a light background", opts.invert) {
                            opts = opts.copy(invert = it)
                        }
                    }
                }
                } // end: picture-only options

                // ---------------------------------------------------------- save
                Spacer(Modifier.height(28.dp))
                Button(
                    onClick = { save(playOnAod = true) },
                    enabled = converted != null && !saving,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Red, contentColor = Palette.White),
                ) { Text("Save & play on AOD") }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onDone(null) },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, Palette.Line),
                    ) { Text("Cancel", color = Palette.Muted) }
                    OutlinedButton(
                        onClick = { save(playOnAod = false) },
                        enabled = converted != null && !saving,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, Palette.White),
                    ) { Text("Save", color = Palette.White) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun OptionLabel(text: String) {
    Spacer(Modifier.height(18.dp))
    Text(text, style = MaterialTheme.typography.titleSmall, color = Palette.Muted)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onPick(option) },
                label = { Text(label(option), style = MaterialTheme.typography.labelSmall) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Palette.White,
                    selectedLabelColor = Palette.Black,
                    labelColor = Palette.White,
                ),
            )
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Red),
        )
    }
}
