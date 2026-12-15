package com.matrixstudio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.core.SceneRenderer
import com.matrixstudio.data.IdleMode
import com.matrixstudio.toys.BackPlayerService
import kotlinx.coroutines.delay

/** NOW: what the back of the phone is showing, and the quickest ways to change it. */
@Composable
fun NowScreen(state: AppState, actions: AppActions) {
    val animations = state.animations()
    val favorites = animations.filter { it.id in state.favorites }
    val recent = animations.filter { it.isImported }.take(8)
    val active = state.activeAnimation
    val ultimate = state.boundToy == ToyIds.ULTIMATE
    val toySelected = state.boundToy != null
    var sheetFor by remember { mutableStateOf<MatrixAnimation?>(null) }
    var confirmDelete by remember { mutableStateOf<MatrixAnimation?>(null) }
    val playing by BackPlayerService.playing.collectAsState()

    LazyColumn(contentPadding = PaddingValues(20.dp)) {
        item { ScreenTitle("NOW", "What the back of your phone is showing") }

        // ---------------------------------------------------------------- on the back right now (any time)
        item { SectionHeader("On the back now") }
        item {
            if (playing != null) {
                BackPlayingBar(state)
            } else {
                AppPanel {
                    Text("Nothing playing", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Play any animation on the back right now. It keeps going while you use your phone, until you stop it.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppPill("▶  Play “${active.name}”", { actions.askNotifications(); state.playOnBack(active) }, accent = true)
                        AppPill("Choose…", { actions.goTo(Tab.LIBRARY) })
                    }
                }
            }
        }

        item { SectionHeader("Always-on") }

        // ---------------------------------------------------------------- hero: live copy of the back
        item {
            AppPanel {
                AodSwitch(state)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(236.dp).clip(CircleShape).background(Palette.Black).padding(18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (ultimate && state.idleMode == IdleMode.CLOCK) {
                            ClockPreview(state)
                        } else if (ultimate && state.idleMode == IdleMode.NOTHING) {
                            MatrixDots(state.shape.blank(), state.shape, Modifier.fillMaxWidth())
                        } else {
                            AnimatedMatrix(active, state.shape, Modifier.fillMaxWidth())
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    when {
                        ultimate && state.idleMode == IdleMode.CLOCK -> "Clock"
                        ultimate && state.idleMode == IdleMode.NOTHING -> "Dark"
                        else -> active.name
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    when (state.boundToy) {
                        ToyIds.ULTIMATE -> "Matrix Flow · calls and music take over automatically"
                        ToyIds.ANIMATIONS -> "Animations toy"
                        else -> "No Matrix Flow toy is selected yet"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
                if (ultimate) {
                    Spacer(Modifier.height(14.dp))
                    Text("NORMAL TIMES SHOW", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                    Spacer(Modifier.height(6.dp))
                    AppChips(IdleMode.entries, state.idleMode, { if (it == IdleMode.ANIMATION) active.name else it.label }) {
                        state.setIdle(it)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppPill(if (toySelected) "Change toy" else "Choose a toy", { state.openGlyphToys() }, accent = !toySelected)
                    AppPill("Library", { actions.goTo(Tab.LIBRARY) })
                }
            }
        }

        // ---------------------------------------------------------------- setup checklist (only what's missing)
        val missing = listOfNotNull(
            if (!toySelected) "toy" else null,
            if (!state.phoneGranted) "phone" else null,
            if (!state.audioGranted) "audio" else null,
        )
        if (missing.isNotEmpty()) {
            item { SectionHeader("Finish setup") }
            item {
                AppPanel {
                    if ("toy" in missing) ActionRow(
                        "Pick a Matrix Flow toy", "Settings › Glyph Interface › Flip to Glyph › Always-on Glyph Toy",
                        "Open", { state.openGlyphToys() },
                    )
                    if ("phone" in missing) ActionRow("Call icon", "Lets Matrix Flow notice calls", "Allow", actions.askPhone)
                    if ("audio" in missing) ActionRow("Music visualizer", "Reads what's playing; nothing is recorded", "Allow", actions.askAudio)
                }
            }
        }

        // ---------------------------------------------------------------- favorites & recent
        item { SectionHeader("Favorites") }
        item {
            if (favorites.isEmpty()) {
                Text("Tap ♡ on any animation in Library to pin it here.", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            } else {
                QuickRow(favorites, state) { sheetFor = it }
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeader("Recently added") }
            item { QuickRow(recent, state) { sheetFor = it } }
        }
        item {
            SectionHeader("Get more")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile("Glyph Museum", "Browse & import", DotIcons.GLOBE, Modifier.weight(1f), actions.openMuseum)
                ActionTile("Import", "GIF · image · JSON", DotIcons.PLUS, Modifier.weight(1f), actions.importFile)
            }
        }
    }

    sheetFor?.let { anim -> AnimationSheet(state, actions, anim, onDelete = { confirmDelete = it }) { sheetFor = null } }
    confirmDelete?.let { anim ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete “${anim.name}”?") },
            text = { Text("It will be removed from this phone. This can't be undone.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { state.delete(anim); confirmDelete = null }) { Text("Delete", color = Palette.Red) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDelete = null }) { Text("Cancel", color = Palette.White) } },
            containerColor = Palette.Surface,
            titleContentColor = Palette.White,
            textContentColor = Palette.Muted,
        )
    }
}

/** Horizontal strip of small animated tiles; tap = play on the back / set as always-on. */
@Composable
private fun QuickRow(items: List<MatrixAnimation>, state: AppState, onOpen: (MatrixAnimation) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items, key = { it.id }) { anim ->
            Column(
                Modifier
                    .width(96.dp)
                    .clip(CardShape)
                    .background(Palette.Surface)
                    .clickable { onOpen(anim) }
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AnimatedMatrix(anim, state.shape, Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    anim.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (anim.id == state.activeId) Palette.Red else Palette.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Square tile with a dot icon, used for "Import" and "Glyph Museum". */
@Composable
fun ActionTile(title: String, subtitle: String, icon: List<String>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    AppPanel(modifier, onClick = onClick) {
        DotSprite(icon, dot = 5.dp, color = Palette.White, offColor = null)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
    }
}

/** The Matrix Flow clock, ticking once a second. */
@Composable
fun ClockPreview(state: AppState, modifier: Modifier = Modifier) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    val frame = remember(tick, state.ultimate.clockStyle) {
        val now = java.util.Calendar.getInstance()
        SceneRenderer.clock(state.ultimate.clockStyle, now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), now.get(java.util.Calendar.SECOND), state.shape)
    }
    MatrixDots(frame, state.shape, modifier.fillMaxWidth())
}
