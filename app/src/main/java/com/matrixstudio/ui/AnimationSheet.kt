package com.matrixstudio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.EditorDoc
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.data.IdleMode
import com.matrixstudio.toys.BackPlayerService
import kotlinx.coroutines.delay

private fun durationLabel(min: Int) = when (min) {
    0 -> "Until I stop it"
    60 -> "1 hour"
    else -> "$min min"
}

/**
 * Everything you can do with one animation. The two main choices side by side:
 * - PLAY ON THE BACK: right now, any time (screen on, other apps), until stopped or for a while.
 * - ALWAYS-ON: what the back shows while the phone is face down / screen off (Matrix Flow's normal times).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimationSheet(state: AppState, actions: AppActions, anim: MatrixAnimation, onDelete: (MatrixAnimation) -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val playing by BackPlayerService.playing.collectAsState()
    val onBack = playing?.animationId == anim.id
    val onAod = anim.id == state.activeId && state.idleMode == IdleMode.ANIMATION
    val fav = anim.id in state.favorites

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = Palette.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedMatrix(anim, state.shape, Modifier.size(84.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(anim.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            if (onBack) "Playing on the back" else null,
                            if (onAod) "Always-on" else null,
                        ).joinToString(" · ").ifEmpty { if (anim.isImported) "Mine" else "Built-in" },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (onBack || onAod) Palette.Red else Palette.Muted,
                    )
                }
                Text(
                    if (fav) "♥" else "♡", color = if (fav) Palette.Red else Palette.Muted,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.clickable { state.toggleFavorite(anim.id) }.padding(8.dp),
                )
            }

            // ------------------------------------------------ play on the back, now
            Spacer(Modifier.height(20.dp))
            Text("PLAY ON THE BACK NOW", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            Text("Shows right away and keeps playing while you use your phone.", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            Spacer(Modifier.height(8.dp))
            AppChips(BackPlayerService.DURATIONS_MIN, state.backMinutes, ::durationLabel) { state.chooseBackMinutes(it) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onBack) {
                    AppPill("Stop", { state.stopBack() }, accent = true)
                } else {
                    AppPill("▶  Play on the back", {
                        actions.askNotifications()
                        state.playOnBack(anim)
                        onClose()
                    }, accent = true)
                }
            }

            // ------------------------------------------------ always-on
            Spacer(Modifier.height(20.dp))
            Text("ALWAYS-ON", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
            Text("What the back shows when the phone is face down or the screen is off.", style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
            Spacer(Modifier.height(10.dp))
            AppPill(if (onAod) "✓  Always-on animation" else "Set as always-on", { state.playOnAod(anim) })

            // ------------------------------------------------ more
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Palette.Line)
            SheetRow(if (anim.isImported) "Edit" else "Edit a copy") {
                actions.openEditor(
                    EditorRequest(
                        EditorDoc.from(anim, state.shape),
                        if (anim.isImported) anim.id else null,
                        if (anim.isImported) anim.name else "${anim.name} copy",
                    ),
                )
                onClose()
            }
            SheetRow("Share as Glyph JSON") { state.shareAsGlyphJson(anim); onClose() }
            if (anim.isImported) SheetRow("Delete", danger = true) { onDelete(anim); onClose() }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SheetRow(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (danger) Palette.Red else Palette.White,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
    )
}

/** "Playing on the back: <name> · 12:34 left  [Stop]", shown while something plays. Nothing otherwise. */
@Composable
fun BackPlayingBar(state: AppState, modifier: Modifier = Modifier) {
    val playing by BackPlayerService.playing.collectAsState()
    val p = playing ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(p) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val anim = state.animations().firstOrNull { it.id == p.animationId }
    AppPanel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (anim != null) {
                AnimatedMatrix(anim, state.shape, Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("PLAYING ON THE BACK", style = MaterialTheme.typography.labelSmall, color = Palette.Red)
                Text(p.name, style = MaterialTheme.typography.bodyMedium)
                val left = if (p.endsAtMs > 0) ((p.endsAtMs - now) / 1000).coerceAtLeast(0) else -1
                Text(
                    if (left < 0) "Until you stop it" else "%d:%02d left".format(left / 60, left % 60),
                    style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                )
            }
            AppPill("Stop", { state.stopBack() }, accent = true)
        }
    }
}

/**
 * Always-on display on/off. Turns itself off while an animation plays on the back; switching it
 * on stops that and gives the back to the always-on display again.
 */
@Composable
fun AodSwitch(state: AppState) {
    val playing by BackPlayerService.playing.collectAsState()
    val p = playing
    SettingToggle(
        "Always-on display",
        when {
            p != null -> "Off while “${p.name}” plays on the back. Turn on to stop it."
            state.aodOn -> "Shows when the phone is face down or the screen is off"
            else -> "Off: the back stays dark"
        },
        state.aodOn && p == null,
    ) { state.changeAod(it) }
}
