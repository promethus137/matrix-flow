package com.matrixstudio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.CallStyle
import com.matrixstudio.core.ChargingMode
import com.matrixstudio.core.ChargingStyle
import com.matrixstudio.core.DndStyle
import com.matrixstudio.core.LowBatteryStyle
import com.matrixstudio.core.NotificationStyle
import com.matrixstudio.core.ClockStyle
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.core.NOTIFICATION_DURATIONS_S
import com.matrixstudio.core.NightMode
import com.matrixstudio.core.LookSlot
import com.matrixstudio.core.LyricLine
import com.matrixstudio.core.LyricsRenderer
import com.matrixstudio.core.SongLyrics
import com.matrixstudio.core.NotificationInfo
import com.matrixstudio.core.SceneRenderer
import com.matrixstudio.core.TimerStyle
import com.matrixstudio.core.VisualizerRenderer
import com.matrixstudio.core.VisualizerStyle
import com.matrixstudio.data.IdleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

/** The scene a module's Library animation belongs to (every module except Normal times, which has its own). */
val AodModule.lookSlot: LookSlot?
    get() = when (this) {
        AodModule.CALL -> LookSlot.CALL
        AodModule.NOTIFICATION -> LookSlot.NOTIFICATION
        AodModule.TIMER -> LookSlot.TIMER
        AodModule.CHARGING -> LookSlot.CHARGING
        AodModule.MUSIC -> LookSlot.MUSIC
        AodModule.LOW_BATTERY -> LookSlot.LOW_BATTERY
        AodModule.DND -> LookSlot.DND
        AodModule.NORMAL -> null
    }

/** The Library animation chosen for this module instead of its built-in look, if any (and still in the Library). */
fun AppState.lookFor(module: AodModule): MatrixAnimation? {
    val id = module.lookSlot?.let { ultimate.customLooks[it] } ?: return null
    return animations().firstOrNull { it.id == id }
}

/** Demo frame for a module: same renderers as the real toy, with made-up data. */
fun AppState.demoFrame(module: AodModule, tick: Int): IntArray {
    val s = ultimate
    val cal = Calendar.getInstance()
    return when (module) {
        AodModule.CALL -> SceneRenderer.call(s.callStyle, true, tick, shape)
        AodModule.NOTIFICATION -> SceneRenderer.notification(
            NotificationInfo("demo", "Messages", null, 0), (tick * 80L) % 6000, shape, s.notificationStyle,
        )
        AodModule.TIMER -> {
            val left = if (timerEnd > System.currentTimeMillis()) timerEnd - System.currentTimeMillis() else 300_000L - (tick * 80L) % 300_000L
            SceneRenderer.timer(left, if (timerEnd > 0) timerTotal else 300_000L, s.timerStyle, shape)
        }
        AodModule.CHARGING -> SceneRenderer.charging((tick / 2) % 101, tick, shape, s.chargingStyle)
        AodModule.MUSIC -> when (visualizerStyle) {
            VisualizerStyle.NOW_PLAYING -> SceneRenderer.scrollText("Song title - Artist", tick, shape)
            VisualizerStyle.COVER -> SceneRenderer.scrollText("Album cover", tick, shape)
            VisualizerStyle.LYRICS -> LyricsRenderer.render(DEMO_LYRICS, (tick * 80L) % 9_000, 9_000, tick, shape, title = "Lyrics")
            else -> VisualizerRenderer.render(visualizerStyle, VisualizerRenderer.demoLevels(shape.size, tick), shape, VisualizerRenderer.demoPeaks(shape.size, tick), tick)
        }
        AodModule.LOW_BATTERY -> SceneRenderer.lowBattery(s.lowBatteryPercent.coerceAtMost(12), tick, shape, s.lowBatteryStyle)
        AodModule.DND -> SceneRenderer.dnd(tick, shape, s.dndStyle, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        AodModule.NORMAL -> if (idleMode == IdleMode.NOTHING) shape.blank() else SceneRenderer.clock(s.clockStyle, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND), shape)
    }
}

/** Made-up lines for the Lyrics preview. */
private val DEMO_LYRICS = SongLyrics(
    listOf(LyricLine(0, "Your lyrics"), LyricLine(3_000, "scroll here"), LyricLine(6_000, "in time")),
)

/** AOD: Matrix Flow as a stack of modules, highest priority first, plus brightness and night. */
@Composable
fun AodScreen(state: AppState, actions: AppActions) {
    // Audit M7: no screen-wide ticker here. Each preview animates itself (ModulePreview),
    // so only the little matrices redraw, not the whole list.
    var pickApps by remember { mutableStateOf(false) }
    var lookFor by remember { mutableStateOf<AodModule?>(null) }
    val s = state.ultimate
    val active = state.boundToy == ToyIds.ULTIMATE

    LazyColumn(contentPadding = PaddingValues(20.dp)) {
        item {
            ScreenTitle(
                "MATRIX FLOW",
                "One always-on toy that switches by itself. Higher modules win: a call beats a notification, a notification beats music, and so on.",
            )
        }
        item {
            AppPanel {
                AodSwitch(state)
                ActionRow(
                    if (active) "Active on your phone" else "Not your always-on toy yet",
                    if (active) "Flip the phone face down to see it" else "Choose “Matrix Flow” as the Always-on Glyph Toy",
                    if (active) null else "Set up",
                    { state.openGlyphToys() },
                    ok = active,
                )
            }
        }

        // ---------------------------------------------------------------- overall
        item { SectionHeader("Overall") }
        item {
            AppPanel {
                Text("BRIGHTNESS  ${s.brightness}%", style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
                AppSlider(s.brightness.toFloat(), 10f..100f) { v -> state.updateUltimate { it.copy(brightness = v.toInt()) } }
                SettingToggle("Night schedule", "Turn the matrix off or dim it at night", s.nightOn) { on ->
                    state.updateUltimate { it.copy(nightOn = on) }
                }
                if (s.nightOn) {
                    TimeStepper("From", s.nightStart) { m -> state.updateUltimate { it.copy(nightStart = m) } }
                    TimeStepper("Until", s.nightEnd) { m -> state.updateUltimate { it.copy(nightEnd = m) } }
                    Spacer(Modifier.height(6.dp))
                    AppChips(NightMode.entries, s.nightMode, { it.label }) { m -> state.updateUltimate { it.copy(nightMode = m) } }
                    SettingToggle("Calls still show at night", null, s.nightAllowCalls) { on ->
                        state.updateUltimate { it.copy(nightAllowCalls = on) }
                    }
                }
            }
        }

        item { SectionHeader("Modules · highest priority first") }

        // 1 ---------------------------------------------------------------- calls
        item {
            ModuleCard(1, "Calls", "While it rings: your choice of look. Once you answer: how long the call has lasted.", s.callsOn,
                { on -> state.updateUltimate { it.copy(callsOn = on) } }, { t -> state.demoFrame(AodModule.CALL, t) }, state.lookFor(AodModule.CALL), state, AodModule.CALL) {
                LookChooser(state, AodModule.CALL, CallStyle.entries, s.callStyle, { it.label }, { st -> state.updateUltimate { it.copy(callStyle = st) } }) { lookFor = it }
                ActionRow(
                    if (state.phoneGranted) "Call detection on" else "Needs phone access", null,
                    if (state.phoneGranted) null else "Allow", actions.askPhone, ok = state.phoneGranted,
                )
            }
        }

        // 2 ---------------------------------------------------------------- notifications
        item {
            ModuleCard(2, "Notifications", "The app's icon when a notification arrives. Message text is never read.", s.notificationsOn,
                { on -> state.updateUltimate { it.copy(notificationsOn = on) } }, { t -> state.demoFrame(AodModule.NOTIFICATION, t) }, state.lookFor(AodModule.NOTIFICATION), state, AodModule.NOTIFICATION) {
                LookChooser(state, AodModule.NOTIFICATION, NotificationStyle.entries, s.notificationStyle, { it.label }, { st -> state.updateUltimate { it.copy(notificationStyle = st) } }) { lookFor = it }
                ActionRow(
                    if (state.notificationAccess) "Notification access on" else "Needs notification access",
                    if (state.notificationAccess) null else "Android › Notification access › Matrix Flow",
                    if (state.notificationAccess) null else "Open", { state.openNotificationAccess() }, ok = state.notificationAccess,
                )
                Label("SHOW FOR")
                AppChips(NOTIFICATION_DURATIONS_S, s.notificationSeconds, { if (it == 0) "Until dismissed" else "$it s" }) { sec ->
                    state.updateUltimate { it.copy(notificationSeconds = sec) }
                }
                Label("APPS")
                AppChips(listOf(false, true), s.notificationApps.isNotEmpty(), {
                    if (!it) "All apps" else "Chosen apps (${s.notificationApps.size})"
                }) { chosen ->
                    if (chosen) pickApps = true else state.updateUltimate { it.copy(notificationApps = emptySet()) }
                }
                if (s.notificationApps.isNotEmpty()) {
                    Text("Change…", style = MaterialTheme.typography.bodySmall, color = Palette.White,
                        modifier = Modifier.clickable { pickApps = true }.padding(vertical = 8.dp))
                }
            }
        }

        // 3 ---------------------------------------------------------------- timer
        item {
            val system = s.timerStyle == TimerStyle.SYSTEM && state.lookFor(AodModule.TIMER) == null
            ModuleCard(3, "Timer",
                if (system) "Nothing's own Glyph Timer draws its animation; Matrix Flow steps aside while it runs."
                else "A countdown on the back, then a flash when it's done.",
                s.timerOn, { on -> state.updateUltimate { it.copy(timerOn = on) } },
                if (system) null else ({ t -> state.demoFrame(AodModule.TIMER, t) }), state.lookFor(AodModule.TIMER), state, AodModule.TIMER) {
                LookChooser(state, AodModule.TIMER, TimerStyle.entries, s.timerStyle, { it.label }, { st -> state.updateUltimate { it.copy(timerStyle = st) } }) { lookFor = it }
                Spacer(Modifier.height(4.dp))
                if (system) SystemTimerControls(state) else TimerControls(state)
            }
        }

        // 4 ---------------------------------------------------------------- charging
        item {
            ModuleCard(4, "Charging", "Shows your battery level while charging.", s.chargingOn,
                { on -> state.updateUltimate { it.copy(chargingOn = on) } }, { t -> state.demoFrame(AodModule.CHARGING, t) }, state.lookFor(AodModule.CHARGING), state, AodModule.CHARGING) {
                LookChooser(state, AodModule.CHARGING, ChargingStyle.entries, s.chargingStyle, { it.label }, { st -> state.updateUltimate { it.copy(chargingStyle = st) } }) { lookFor = it }
                Label("WHEN")
                AppChips(ChargingMode.entries, s.chargingMode, { it.label }) { m -> state.updateUltimate { it.copy(chargingMode = m) } }
            }
        }

        // 5 ---------------------------------------------------------------- music
        item {
            val custom = state.lookFor(AodModule.MUSIC)
            ModuleCard(5, "Music", "Follows whatever your phone is playing.", s.musicOn,
                { on -> state.updateUltimate { it.copy(musicOn = on) } }, { t -> state.demoFrame(AodModule.MUSIC, t) }, custom, state, AodModule.MUSIC) {
                LookChooser(state, AodModule.MUSIC, VisualizerStyle.entries, state.visualizerStyle, { it.label }, { state.setStyle(it) }) { lookFor = it }
                SettingToggle(
                    "Only music apps",
                    "Spotify, YouTube Music, JioSaavn… Sound from videos (Instagram, YouTube, browsers) doesn't count. Needs notification access.",
                    s.musicAppsOnly,
                ) { on -> state.updateUltimate { it.copy(musicAppsOnly = on) } }
                Spacer(Modifier.height(4.dp))
                if (custom != null) {
                    // A Library animation needs no permission.
                } else if (state.visualizerStyle.usesAudio) {
                    ActionRow(
                        if (state.audioGranted) "Audio access on" else "Needs audio access",
                        if (state.audioGranted) null else "Reads what's playing; Android calls it the microphone permission. Nothing is recorded.",
                        if (state.audioGranted) null else "Allow", actions.askAudio, ok = state.audioGranted,
                    )
                } else {
                    if (state.visualizerStyle.isLyrics) {
                        Text(
                            "Lyrics come from lrclib.net, a free lyrics database: only the song's title, artist, album and length are sent. " +
                                "Each song is looked up once and kept on the phone. Songs without synced lyrics show their title instead.",
                            style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                        )
                    }
                    ActionRow(
                        if (state.notificationAccess) "Track info available" else "Needs notification access",
                        if (state.notificationAccess) null else "Song title and album art come from the music app's notification",
                        if (state.notificationAccess) null else "Open", { state.openNotificationAccess() }, ok = state.notificationAccess,
                    )
                }
            }
        }

        // 6 ---------------------------------------------------------------- low battery
        item {
            ModuleCard(6, "Low battery", "A blinking warning when you're running low.", s.lowBatteryOn,
                { on -> state.updateUltimate { it.copy(lowBatteryOn = on) } }, { t -> state.demoFrame(AodModule.LOW_BATTERY, t) }, state.lookFor(AodModule.LOW_BATTERY), state, AodModule.LOW_BATTERY) {
                LookChooser(state, AodModule.LOW_BATTERY, LowBatteryStyle.entries, s.lowBatteryStyle, { it.label }, { st -> state.updateUltimate { it.copy(lowBatteryStyle = st) } }) { lookFor = it }
                Label("BELOW")
                AppChips(listOf(10, 15, 20, 30), s.lowBatteryPercent, { "$it%" }) { p -> state.updateUltimate { it.copy(lowBatteryPercent = p) } }
            }
        }

        // 7 ---------------------------------------------------------------- DND
        item {
            ModuleCard(7, "Do Not Disturb", "What the back shows while Do Not Disturb is on.", s.dndOn,
                { on -> state.updateUltimate { it.copy(dndOn = on) } }, { t -> state.demoFrame(AodModule.DND, t) }, state.lookFor(AodModule.DND), state, AodModule.DND) {
                LookChooser(state, AodModule.DND, DndStyle.entries, s.dndStyle, { it.label }, { st -> state.updateUltimate { it.copy(dndStyle = st) } }) { lookFor = it }
            }
        }

        // 8 ---------------------------------------------------------------- normal times
        item {
            val anim = state.activeAnimation
            ModuleCard(8, "Normal times", "What shows when nothing else is happening.", null, null,
                if (state.idleMode != IdleMode.ANIMATION) ({ t -> state.demoFrame(AodModule.NORMAL, t) }) else null,
                if (state.idleMode == IdleMode.ANIMATION) anim else null, state, AodModule.NORMAL) {
                AppChips(IdleMode.entries, state.idleMode, { if (it == IdleMode.ANIMATION) anim.name else it.label }) { state.setIdle(it) }
                if (state.idleMode == IdleMode.CLOCK) {
                    Label("CLOCK")
                    AppChips(ClockStyle.entries, s.clockStyle, { it.label }) { c -> state.updateUltimate { it.copy(clockStyle = c) } }
                } else {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (state.idleMode == IdleMode.NOTHING) "The back stays dark until a call, notification, timer, charging or music comes in."
                        else "Tap any animation in Library to show it here.",
                        style = MaterialTheme.typography.bodySmall, color = Palette.Muted,
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (pickApps) AppPickerDialog(state) { pickApps = false }
    lookFor?.let { m -> LookPickerDialog(state, m) { lookFor = null } }
}

/**
 * LOOK: the module's built-in styles, plus "From Library…" to play any animation in the Library
 * (for example one imported from Glyph Museum) for this module instead.
 */
@Composable
private fun <T> LookChooser(
    state: AppState,
    module: AodModule,
    styles: List<T>,
    current: T,
    label: (T) -> String,
    onStyle: (T) -> Unit,
    onPickLibrary: (AodModule) -> Unit,
) {
    val slot = module.lookSlot ?: return
    val custom = state.lookFor(module)
    val library = styles.size
    Label("LOOK")
    AppChips((0..styles.size).toList(), if (custom != null) library else styles.indexOf(current), { i ->
        if (i == library) custom?.name ?: "From Library…" else label(styles[i])
    }) { i ->
        if (i == library) {
            onPickLibrary(module)
        } else {
            if (custom != null) state.updateUltimate { it.copy(customLooks = it.customLooks - slot) }
            onStyle(styles[i])
        }
    }
    if (custom != null) {
        Text("Change animation…", style = MaterialTheme.typography.bodySmall, color = Palette.White,
            modifier = Modifier.clickable { onPickLibrary(module) }.padding(vertical = 8.dp))
    }
}

/** Nothing's own timer: open its dialog; it draws on the matrix by itself. */
@Composable
private fun SystemTimerControls(state: AppState) {
    var missing by remember { mutableStateOf(false) }
    ActionRow(
        if (missing) "Glyph Timer not found on this phone" else "Set the time in Nothing's Glyph Timer",
        if (missing) "Pick another timer look above" else "Tap Start, or flip the phone to start",
        "Open", { missing = !state.openSystemTimer() }, ok = !missing,
    )
}

/** Pick a Library animation to play for a module. */
@Composable
private fun LookPickerDialog(state: AppState, module: AodModule, onClose: () -> Unit) {
    val slot = module.lookSlot ?: return
    val list = state.animations()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${slot.label}: play an animation") },
        text = {
            if (list.isEmpty()) {
                Text("Your Library is empty. Import an animation first.", color = Palette.Muted)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.id }) { anim ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    state.updateUltimate { it.copy(customLooks = it.customLooks + (slot to anim.id)) }
                                    onClose()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MatrixDots(anim.frame(0, state.shape), state.shape, Modifier.width(40.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(anim.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Cancel", color = Palette.White) } },
        containerColor = Palette.Surface,
    )
}

@Composable
private fun Label(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(text, style = MaterialTheme.typography.labelSmall, color = Palette.Muted)
    Spacer(Modifier.height(6.dp))
}

/** A module's demo matrix, animating on its own ticker (only this small view redraws). */
@Composable
private fun ModulePreview(frame: (Int) -> IntArray, state: AppState, modifier: Modifier = Modifier) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(80)
            tick++
        }
    }
    MatrixDots(frame(tick), state.shape, modifier)
}

/** Running timer: time left + Stop (updates once a second). Otherwise: start presets. */
@Composable
private fun TimerControls(state: AppState) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.timerEnd) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    if (state.timerEnd > now) {
        val left = (state.timerEnd - now).coerceAtLeast(0) / 1000
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("%d:%02d left".format(left / 60, left % 60), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            AppPill("Stop", { state.stopTimer() }, accent = true)
        }
    } else {
        Label("START")
        AppChips(listOf(1, 3, 5, 10, 15, 25, 60), null, { "$it min" }) { state.startTimer(it) }
    }
}

/** "From 23:00  − +" (30-minute steps). */
@Composable
private fun TimeStepper(label: String, minutes: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
        Text("%02d:%02d".format(minutes / 60, minutes % 60), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        AppPill("−", { onChange((minutes - 30 + 1440) % 1440) })
        Spacer(Modifier.width(8.dp))
        AppPill("+", { onChange((minutes + 30) % 1440) })
    }
}

@Composable
private fun ModuleCard(
    number: Int,
    title: String,
    description: String,
    enabled: Boolean?,
    onEnabled: ((Boolean) -> Unit)?,
    frame: ((Int) -> IntArray)?,
    animation: MatrixAnimation?,
    state: AppState,
    module: AodModule,
    settings: @Composable () -> Unit,
) {
    val on = enabled != false
    Spacer(Modifier.height(12.dp))
    AppPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DotText(number.toString(), dot = 3.dp, color = Palette.Red, offColor = Palette.Surface)
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (enabled != null && onEnabled != null) {
                Switch(checked = enabled, onCheckedChange = onEnabled, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Red))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.alpha(if (on) 1f else 0.35f)) {
            Column(Modifier.width(88.dp)) {
                if (animation != null) AnimatedMatrix(animation, state.shape, Modifier.fillMaxWidth())
                else if (frame != null) ModulePreview(frame, state, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
                Spacer(Modifier.height(8.dp))
                val previewing = (state.matrixPreview as? MatrixPreview.Module)?.module == module
                AppPill(if (previewing) "Showing…" else "Preview on matrix", { state.matrixPreview = MatrixPreview.Module(module) })
            }
        }
        if (on) {
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { settings() }
        }
    }
}

/** Pick which apps may light up the matrix. */
@Composable
private fun AppPickerDialog(state: AppState, onClose: () -> Unit) {
    var apps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var chosen by remember { mutableStateOf(state.ultimate.notificationApps) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { state.launcherApps() } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Apps that light up the matrix") },
        text = {
            val list = apps
            if (list == null) {
                Text("Loading apps…", color = Palette.Muted)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.first }) { (pkg, label) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { chosen = if (pkg in chosen) chosen - pkg else chosen + pkg },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = pkg in chosen,
                                onCheckedChange = { chosen = if (it) chosen + pkg else chosen - pkg },
                                colors = CheckboxDefaults.colors(checkedColor = Palette.Red, uncheckedColor = Palette.Muted),
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                state.updateUltimate { it.copy(notificationApps = chosen) }
                onClose()
            }) { Text("Save", color = Palette.Red) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = Palette.White) } },
        containerColor = Palette.Surface,
        titleContentColor = Palette.White,
        textContentColor = Palette.White,
    )
}
