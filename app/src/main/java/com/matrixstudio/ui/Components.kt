package com.matrixstudio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.matrixstudio.core.Glyphs

val CardShape = RoundedCornerShape(22.dp)

/** Text drawn as LED dots in the app's own 3×5 pixel font: the app's signature look. */
@Composable
fun DotText(
    text: String,
    modifier: Modifier = Modifier,
    dot: Dp = 4.dp,
    color: Color = Palette.White,
    offColor: Color = Palette.DotGhost,
    accentFirst: Boolean = false,
) {
    DotSprite(Glyphs.textSprite(text), modifier, dot, color, offColor, if (accentFirst) Palette.Red else null)
}

/** Any sprite (rows of '#' and '.') drawn as dots; [firstColumnsAccent] colours the first character red. */
@Composable
fun DotSprite(
    rows: List<String>,
    modifier: Modifier = Modifier,
    dot: Dp = 4.dp,
    color: Color = Palette.White,
    offColor: Color? = Palette.DotOff,
    accent: Color? = null,
) {
    val cols = rows.maxOfOrNull { it.length } ?: 0
    val accentCols = if (accent != null && rows.isNotEmpty()) firstGap(rows) else 0
    Canvas(modifier.size(dot * cols, dot * rows.size)) {
        val pitch = size.height / rows.size
        val r = pitch * 0.38f
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                val on = c == '#'
                val col = when {
                    on && accent != null && x < accentCols -> accent
                    on -> color
                    else -> offColor
                } ?: return@forEachIndexed
                drawCircle(col, r, Offset(x * pitch + pitch / 2, y * pitch + pitch / 2))
            }
        }
    }
}

/** Width of the first character in a text sprite (first column that is blank in every row). */
private fun firstGap(rows: List<String>): Int {
    val cols = rows.maxOf { it.length }
    for (x in 0 until cols) if (rows.all { x >= it.length || it[x] == '.' }) return x
    return cols
}

/** Big dot-matrix page title with a small caption under it. */
@Composable
fun ScreenTitle(title: String, caption: String? = null) {
    Column(Modifier.padding(top = 12.dp, bottom = 8.dp)) {
        DotText(title, dot = 6.dp, accentFirst = true, offColor = Palette.Black)
        if (caption != null) {
            Spacer(Modifier.height(10.dp))
            Text(caption, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), style = MaterialTheme.typography.titleSmall, color = Palette.Muted, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun AppPanel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(Palette.Surface)
            .border(BorderStroke(1.dp, Palette.Line), CardShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(18.dp),
        content = content,
    )
}

@Composable
fun AppPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, accent: Boolean = false) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        border = BorderStroke(1.dp, if (accent) Palette.Red else Palette.White),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = if (accent) Palette.Red else Palette.White)
    }
}

@Composable
fun <T> AppChips(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit) {
    // Wraps onto more lines, so every option (e.g. "From Library…") stays visible.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onPick(option) },
                label = { Text(label(option), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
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
fun SettingToggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = Palette.Red))
    }
}

/**
 * The app's slider (white on black). Built on SliderState: the plain `Slider(value, …)` overload is
 * deprecated in Material3 1.5. [value] stays the source of truth; drags report through [onChange].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onChange: (Float) -> Unit,
) {
    // SliderState(value, steps, range): positional, as in material3 1.5.0's constructor.
    val sliderState = remember(range) { SliderState(value.coerceIn(range), 0, range) }
    SideEffect { if (sliderState.value != value) sliderState.value = value.coerceIn(range) }
    Slider(
        state = sliderState,
        onValueChange = { v ->
            sliderState.value = v
            onChange(v)
        },
        modifier = modifier,
        colors = SliderDefaults.colors(
            thumbColor = Palette.White,
            activeTrackColor = Palette.White,
            inactiveTrackColor = Palette.Line,
        ),
    )
}

/** Row with a status line and an action button (e.g. a permission). */
@Composable
fun ActionRow(title: String, subtitle: String?, action: String?, onAction: () -> Unit, ok: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(ok)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.Muted)
        }
        if (action != null) {
            Spacer(Modifier.width(8.dp))
            AppPill(action, onAction, accent = !ok)
        }
    }
}

/** White = all good, red = needs your attention. */
@Composable
fun StatusDot(on: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(8.dp)) { drawCircle(if (on) Palette.White else Palette.Red) }
}

/** Small red marker under the selected bottom-bar tab. */
@Composable
fun SelectedMarker(modifier: Modifier = Modifier) {
    Canvas(modifier.size(6.dp)) { drawCircle(Palette.Red) }
}

/** 5×5 dot pictograms for the bottom bar. */
object DotIcons {
    val NOW = listOf(".###.", "#...#", "#.#.#", "#...#", ".###.")
    val LIBRARY = listOf("##.##", "##.##", ".....", "##.##", "##.##")
    val AOD = listOf(".###.", "#.#.#", "#.##.", "#...#", ".###.")
    val SETTINGS = listOf("#.#.#", ".###.", "##.##", ".###.", "#.#.#")
    val PLUS = listOf("..#..", "..#..", "#####", "..#..", "..#..")
    val GLOBE = listOf(".###.", "#.#.#", "#####", "#.#.#", ".###.")
    val PENCIL = listOf("...##", "..###", ".###.", "###..", "##...")
    val TEXT = listOf("#####", "..#..", "..#..", "..#..", "..#..")
}
