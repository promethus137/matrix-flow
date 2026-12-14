package com.matrixstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.EditorDoc
import com.matrixstudio.core.MatrixShape
import com.matrixstudio.core.PEN_LEVELS
import com.matrixstudio.core.StoredAnimation
import com.matrixstudio.core.Tool
import com.matrixstudio.core.UndoStack
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.DiagLog
import kotlinx.coroutines.delay
import java.util.UUID

/** What to open in the editor: a document, and the saved animation it came from (to overwrite). */
data class EditorRequest(val doc: EditorDoc, val editingId: String?, val name: String)

/** Pixel editor on the real round grid, with frames, onion skin and a live copy on the matrix. */
@Composable
fun EditorScreen(state: AppState, request: EditorRequest, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var doc by remember { mutableStateOf(request.doc) }
    val undo = remember { UndoStack() }
    var undoCount by remember { mutableIntStateOf(0) } // recomposes the Undo button
    var tool by remember { mutableStateOf(Tool.PEN) }
    var level by remember { mutableIntStateOf(255) }
    var mirror by remember { mutableStateOf(false) }
    var onion by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(false) }
    var playIndex by remember { mutableIntStateOf(0) }
    var saveDialog by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val changed = doc != request.doc

    fun edit(next: EditorDoc) {
        if (next !== doc) {
            undo.push(doc)
            undoCount++
            doc = next
        }
    }

    BackHandler { if (changed) confirmLeave = true else onClose() }

    // Playback.
    LaunchedEffect(playing, doc.frames.size, doc.delayMs) {
        if (!playing) return@LaunchedEffect
        while (true) {
            delay(doc.delayMs.toLong())
            playIndex = (playIndex + 1) % doc.frames.size
        }
    }
    val shown = if (playing) doc.frames[playIndex % doc.frames.size] else doc.frame

    // Live copy on the back while editing.
    LaunchedEffect(live) { if (live) state.matrixPreview = null }
    LaunchedEffect(live, shown, state.connected) {
        if (live && state.connected) state.bridge.pushApp(shown)
    }
    DisposableEffect(live) {
        onDispose { if (live) state.bridge.closeApp() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Black)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppPill("← Back", { if (changed) confirmLeave = true else onClose() })
            Spacer(Modifier.width(14.dp))
            DotText("DRAW", dot = 4.dp, accentFirst = true, offColor = Palette.Black, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            AppPill("Save", { playing = false; saveDialog = true }, accent = true)
        }
        Spacer(Modifier.height(16.dp))

        // ---------------------------------------------------------------- canvas
        val docState = rememberUpdatedState(doc)
        Box(
            Modifier
                .fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(24.dp))
                .border(BorderStroke(1.dp, Palette.Line), RoundedCornerShape(24.dp))
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            EditableMatrix(
                frame = shown,
                onionFrame = if (onion && !playing && doc.current > 0) doc.frames[doc.current - 1] else null,
                shape = doc.shape,
                enabled = !playing,
                onStroke = { undo.push(docState.value); undoCount++ },
                onCell = { x, y ->
                    val d = docState.value
                    doc = when (tool) {
                        Tool.PEN -> d.paint(x, y, level, mirror)
                        Tool.ERASER -> d.paint(x, y, 0, mirror)
                        Tool.FILL -> d.fill(x, y, level)
                    }
                },
                modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Frame ${doc.current + 1} of ${doc.frames.size} · ${doc.delayMs} ms" + if (playing) " · playing" else "",
            style = MaterialTheme.typography.labelSmall,
            color = Palette.Muted,
        )

        // ---------------------------------------------------------------- frames
        SectionHeader("Frames")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(doc.frames) { i, f ->
                Box(
                    Modifier
                        .size(58.dp)
                        .border(BorderStroke(if (i == doc.current) 2.dp else 1.dp, if (i == doc.current) Palette.Red else Palette.Line), RoundedCornerShape(12.dp))
                        .clickable { playing = false; doc = doc.select(i) }
                        .padding(5.dp),
                ) { MatrixDots(f, doc.shape, Modifier.fillMaxSize()) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppPill("Copy", { edit(doc.duplicateFrame()) })
            AppPill("New", { edit(doc.addBlankFrame()) })
            AppPill("◀", { edit(doc.moveFrame(-1)) })
            AppPill("▶", { edit(doc.moveFrame(1)) })
            AppPill("Delete", { edit(doc.deleteFrame()) })
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppPill(if (playing) "■ Stop" else "▶ Play", { playIndex = doc.current; playing = !playing }, accent = playing)
        }
        Text("FRAME TIME  ${doc.delayMs} ms", style = MaterialTheme.typography.labelSmall, color = Palette.Muted, modifier = Modifier.padding(top = 12.dp))
        AppSlider(doc.delayMs.toFloat(), 40f..1000f) { doc = doc.copy(delayMs = it.toInt()) }

        // ---------------------------------------------------------------- tools
        SectionHeader("Tools")
        AppChips(Tool.entries, tool, { it.label }) { tool = it }
        Spacer(Modifier.height(8.dp))
        AppChips(PEN_LEVELS, level, { "${it * 100 / 255}%" }) { level = it }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppChips(listOf("Mirror"), if (mirror) "Mirror" else null, { it }) { mirror = !mirror }
            AppChips(listOf("Onion skin"), if (onion) "Onion skin" else null, { it }) { onion = !onion }
        }

        SectionHeader("Edit")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppPill("Undo", {
                undo.pop()?.let { doc = it; undoCount++ }
            })
            AppPill("Clear", { edit(doc.clear()) })
            AppPill("Invert", { edit(doc.invert()) })
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppPill("↑", { edit(doc.shift(0, -1)) })
            AppPill("↓", { edit(doc.shift(0, 1)) })
            AppPill("←", { edit(doc.shift(-1, 0)) })
            AppPill("→", { edit(doc.shift(1, 0)) })
        }

        SectionHeader("On the back")
        SettingToggle("Live on matrix", "Shows what you're drawing on the back of the phone", live) { live = it }
        Spacer(Modifier.height(32.dp))
        check(undoCount >= 0)
    }

    if (saveDialog) {
        SaveDialog(
            initialName = request.name,
            canReplace = request.editingId != null,
            onDismiss = { saveDialog = false },
        ) { name, replace, putOnAod ->
            val id = if (replace && request.editingId != null) request.editingId else "drw_" + UUID.randomUUID().toString().take(8)
            val anim = StoredAnimation(
                id = id,
                name = name,
                size = doc.size,
                frames = doc.frames.map { f -> ByteArray(f.size) { i -> f[i].toByte() } },
                delays = IntArray(doc.frames.size) { doc.delayMs },
                createdAt = System.currentTimeMillis(),
            )
            saveDialog = false
            state.saveAnimation(anim, putOnAod) { onClose() } // L6: written in the background
        }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave without saving?") },
            text = { Text("Your changes to this drawing will be lost.") },
            confirmButton = { TextButton(onClick = onClose) { Text("Leave", color = Palette.Red) } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing", color = Palette.White) } },
            containerColor = Palette.Surface,
            titleContentColor = Palette.White,
            textContentColor = Palette.Muted,
        )
    }
}

/** The round grid you draw on. Tap or drag; every touched LED gets painted. */
@Composable
private fun EditableMatrix(
    frame: IntArray,
    onionFrame: IntArray?,
    shape: MatrixShape,
    enabled: Boolean,
    onStroke: () -> Unit,
    onCell: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val n = shape.size
    val cellFn = rememberUpdatedState(onCell)
    val strokeFn = rememberUpdatedState(onStroke)
    fun cellAt(o: Offset, w: Float): Pair<Int, Int> {
        val c = w / n
        return (o.x / c).toInt().coerceIn(0, n - 1) to (o.y / c).toInt().coerceIn(0, n - 1)
    }
    Canvas(
        modifier
            .aspectRatio(1f)
            .then(
                if (!enabled) Modifier else Modifier
                    .pointerInput(n) {
                        detectTapGestures { o ->
                            strokeFn.value()
                            val (x, y) = cellAt(o, size.width.toFloat())
                            cellFn.value(x, y)
                        }
                    }
                    .pointerInput(n) {
                        var last: Pair<Int, Int>? = null
                        detectDragGestures(
                            onDragStart = { o ->
                                strokeFn.value()
                                val cell = cellAt(o, size.width.toFloat())
                                last = cell
                                cellFn.value(cell.first, cell.second)
                            },
                            onDrag = { change, _ ->
                                val cell = cellAt(change.position, size.width.toFloat())
                                if (cell != last) {
                                    last = cell
                                    cellFn.value(cell.first, cell.second)
                                }
                            },
                        )
                    },
            ),
    ) {
        val cell = size.minDimension / n
        val r = cell * 0.40f
        for (i in 0 until shape.count) {
            if (!shape.mask[i]) continue
            val center = Offset((i % n) * cell + cell / 2, (i / n) * cell + cell / 2)
            val level = frame[i].coerceIn(0, 255) / 255f
            drawCircle(lerp(Palette.DotOff, Palette.White, level), r, center)
            if (onionFrame != null && onionFrame[i] > 0 && frame[i] == 0) {
                drawCircle(Palette.Red.copy(alpha = 0.55f), r * 0.9f, center, style = Stroke(width = cell * 0.08f))
            }
        }
    }
}

@Composable
private fun SaveDialog(
    initialName: String,
    canReplace: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, replace: Boolean, putOnAod: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var replace by remember { mutableStateOf(canReplace) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save drawing") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    label = { Text("Name") },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.White, unfocusedBorderColor = Palette.Line, cursorColor = Palette.Red),
                )
                if (canReplace) SettingToggle("Replace the original", "Off = save as a new copy", replace) { replace = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim().ifBlank { "Drawing" }, replace, true) }) { Text("Save & put on AOD", color = Palette.Red) }
        },
        dismissButton = {
            TextButton(onClick = { onSave(name.trim().ifBlank { "Drawing" }, replace, false) }) { Text("Save", color = Palette.White) }
        },
        containerColor = Palette.Surface,
        titleContentColor = Palette.White,
        textContentColor = Palette.White,
    )
}
