package com.matrixstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.EditorDoc
import com.matrixstudio.core.StoredAnimation
import com.matrixstudio.core.TextAnimation
import com.matrixstudio.core.TextMode
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.DiagLog
import java.util.UUID

/** CREATE: start a drawing, make scrolling text, or pick up one of your animations again. */
@Composable
fun CreateScreen(state: AppState, actions: AppActions) {
    val mine = state.animations().filter { it.isImported }
    LazyColumn(contentPadding = PaddingValues(20.dp)) {
        item { ScreenTitle("CREATE", "Draw glyph art on the real 13×13 grid, or turn words into a scrolling animation") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile("Draw", "Pixel editor with frames", DotIcons.PENCIL, Modifier.weight(1f)) {
                    actions.openEditor(EditorRequest(EditorDoc.blank(state.shape.size), null, "Drawing"))
                }
                ActionTile("Text", "Scrolling words", DotIcons.TEXT, Modifier.weight(1f), actions.openTextMaker)
            }
        }
        if (mine.isNotEmpty()) {
            item { SectionHeader("Keep editing") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(mine, key = { it.id }) { anim ->
                        Column(
                            Modifier
                                .width(96.dp)
                                .clip(CardShape)
                                .background(Palette.Surface)
                                .clickable { actions.openEditor(EditorRequest(EditorDoc.from(anim, state.shape), anim.id, anim.name)) }
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AnimatedMatrix(anim, state.shape, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            Text(anim.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item {
            SectionHeader("Tips")
            AppPanel {
                Tip("Copy a frame, change it a little, repeat: that's an animation.")
                Tip("Onion skin outlines the previous frame in red so movements line up.")
                Tip("Mirror draws both halves at once, handy for faces and symbols.")
                Tip("Turn on Live on matrix to see your drawing on the back while you draw.")
                Tip("Long-press anything in Library to edit it or share it as Glyph JSON.")
            }
        }
    }
}

@Composable
private fun Tip(text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text("·", color = Palette.Red, modifier = Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
    }
}

/** Type words: scrolling, still, or one word at a time. */
@Composable
fun TextMakerScreen(state: AppState, onClose: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("HELLO") }
    var stepMs by remember { mutableIntStateOf(110) }
    var brightness by remember { mutableIntStateOf(255) }
    var mode by remember { mutableStateOf(TextMode.SCROLL) }
    var holdMs by remember { mutableIntStateOf(900) }
    val built = remember(text, brightness, mode, stepMs, holdMs) { TextAnimation.build(text, mode, state.shape, brightness, stepMs, holdMs) }
    val frames = built.first
    val delays = built.second

    BackHandler { onClose() }

    fun save(putOnAod: Boolean) {
        val id = "txt_" + UUID.randomUUID().toString().take(8)
        val name = text.trim().ifBlank { "Text" }.take(40)
        val anim = StoredAnimation(id, name, state.shape.size, frames.map { f -> ByteArray(f.size) { i -> f[i].toByte() } }, delays, System.currentTimeMillis())
        state.saveAnimation(anim, putOnAod) { onClose() } // L6: written in the background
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
            AppPill("← Back", onClose)
            Spacer(Modifier.width(14.dp))
            DotText("TEXT", dot = 4.dp, accentFirst = true, offColor = Palette.Black)
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(24.dp))
                .border(BorderStroke(1.dp, Palette.Line), RoundedCornerShape(24.dp))
                .padding(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            FramesPlayer(frames, delays, state.shape, Modifier.widthIn(max = 280.dp).fillMaxWidth())
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(60) },
            label = { Text("Text") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Palette.White, unfocusedBorderColor = Palette.Line, cursorColor = Palette.Red),
        )
        Text(
            "Letters A–Z, numbers and . - ! ? : (lowercase is shown as capitals)",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.Muted,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text("SHOW", style = MaterialTheme.typography.labelSmall, color = Palette.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
        AppChips(TextMode.entries, mode, { it.label }) { mode = it }
        Text(
            when (mode) {
                TextMode.SCROLL -> "The text slides across the matrix."
                TextMode.STILL -> "Stays still in the middle. Longer text wraps onto two rows, then shows page by page."
                TextMode.WORDS -> "One word at a time in the middle. Long words scroll through."
            },
            style = MaterialTheme.typography.bodySmall, color = Palette.Muted, modifier = Modifier.padding(top = 6.dp),
        )
        if (mode != TextMode.STILL) {
            Text("SCROLL SPEED  ${stepMs} ms per step", style = MaterialTheme.typography.labelSmall, color = Palette.Muted, modifier = Modifier.padding(top = 16.dp))
            AppSlider((300 - stepMs).toFloat(), 0f..260f) { stepMs = 300 - it.toInt() }
        }
        if (mode != TextMode.SCROLL) {
            Text(
                (if (mode == TextMode.WORDS) "EACH WORD" else "EACH PAGE") + "  %.1f s".format(holdMs / 1000f),
                style = MaterialTheme.typography.labelSmall, color = Palette.Muted, modifier = Modifier.padding(top = 16.dp),
            )
            AppSlider(holdMs.toFloat(), 300f..3000f) { holdMs = (it / 100).toInt() * 100 }
        }
        Text("BRIGHTNESS  ${brightness * 100 / 255}%", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
        AppSlider(brightness.toFloat(), 40f..255f) { brightness = it.toInt() }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { save(true) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Red, contentColor = Palette.White),
        ) { Text("Save & put on AOD") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { save(false) }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, Palette.White)) {
            Text("Save", color = Palette.White)
        }
    }
}
