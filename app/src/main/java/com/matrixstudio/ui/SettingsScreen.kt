package com.matrixstudio.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.matrixstudio.data.DiagLog
import com.matrixstudio.glyph.DeviceProfile

/** SETTINGS: toy setup, permissions, matrix status, diagnostics, about. */
@Composable
fun SettingsScreen(state: AppState, actions: AppActions) {
    var showLog by rememberSaveable { mutableStateOf(false) }

    LazyColumn(contentPadding = PaddingValues(20.dp)) {
        item { ScreenTitle("SETTINGS") }

        item { SectionHeader("Glyph Toys") }
        item {
            AppPanel {
                ActionRow(
                    when (state.boundToy) {
                        ToyIds.ULTIMATE -> "Matrix Flow is your always-on toy"
                        ToyIds.ANIMATIONS -> "Animations is your always-on toy"
                        else -> "No Matrix Flow toy selected"
                    },
                    "Settings › Glyph Interface › Flip to Glyph › Always-on Glyph Toy",
                    "Open",
                    { state.openGlyphToys() },
                    ok = state.boundToy != null,
                )
            }
        }

        item { SectionHeader("Permissions") }
        item {
            AppPanel {
                ActionRow(
                    "Phone", "Shows the call icon in Matrix Flow",
                    if (state.phoneGranted) null else "Allow", actions.askPhone, ok = state.phoneGranted,
                )
                ActionRow(
                    "Audio", "Music visualizer. Reads what's playing; nothing is recorded.",
                    if (state.audioGranted) null else "Allow", actions.askAudio, ok = state.audioGranted,
                )
            }
        }

        item { SectionHeader("Matrix") }
        item {
            AppPanel {
                ActionRow(
                    "${DeviceProfile.deviceName} · ${state.shape.size}×${state.shape.size} · ${state.shape.litIndices.size} LEDs",
                    if (state.connected) "Connected" else "Not connected",
                    null, {}, ok = state.connected,
                )
                val context = LocalContext.current
                var full by remember { mutableStateOf(com.matrixstudio.data.AppPrefs.fullLedRange(context)) }
                SettingToggle(
                    "Full LED brightness",
                    "Uses the LEDs' whole brightness range. Off = the older, much dimmer output.",
                    full,
                ) {
                    full = it
                    com.matrixstudio.data.AppPrefs.setFullLedRange(context, it)
                    com.matrixstudio.glyph.MatrixHandOff.released() // toys redraw with the new range now
                }
            }
        }

        item {
            SectionHeader("Diagnostics") {
                TextButton(onClick = { showLog = !showLog }) {
                    Text(if (showLog) "HIDE" else "SHOW", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                }
                if (showLog) TextButton(onClick = { state.clearLog() }) {
                    Text("CLEAR", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                }
            }
        }
        item {
            val context = LocalContext.current
            var recording by remember { mutableStateOf(DiagLog.isEnabled(context)) }
            AppPanel {
                SettingToggle(
                    "Record diagnostics",
                    "Keeps a short log of what the toys do and shows the hardware test patterns in Library. Errors are always kept. Notification content is never logged.",
                    recording,
                ) {
                    recording = it
                    DiagLog.setEnabled(context, it)
                    state.libraryChanged() // show / hide the test patterns (L4)
                }
            }
        }
        if (showLog) {
            item {
                AppPanel {
                    if (state.logLines.isEmpty()) {
                        Text("Nothing logged yet.", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                    }
                    state.logLines.take(60).forEach {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                    }
                }
            }
        }

        item { SectionHeader("About") }
        item {
            AppPanel {
                val context = LocalContext.current
                val version = remember {
                    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
                }
                Text("Matrix Flow $version", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Uses Nothing's Glyph Matrix SDK. Designs from Glyph Museum belong to their creators.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
            }
        }
    }
}
