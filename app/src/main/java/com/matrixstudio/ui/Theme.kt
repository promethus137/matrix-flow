package com.matrixstudio.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Palette {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF0E0E0E)
    val Line = Color(0xFF222222)
    val DotOff = Color(0xFF1C1C1C)
    /** Unlit dots behind dot-matrix titles: just visible, never competing with the letters. */
    val DotGhost = Color(0xFF121212)
    val White = Color(0xFFF2F2F2)
    val Muted = Color(0xFF8A8A8A)
    val Red = Color(0xFFD71921)
}

private val Mono = FontFamily.Monospace

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = 2.sp),
    titleSmall = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 1.5.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Mono, fontSize = 10.sp, letterSpacing = 1.sp),
)

@Composable
fun MatrixStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Palette.Black,
            surface = Palette.Surface,
            primary = Palette.White,
            onPrimary = Palette.Black,
            secondary = Palette.Red,
            onBackground = Palette.White,
            onSurface = Palette.White,
            outline = Palette.Line,
        ),
        typography = AppTypography,
    ) {
        // Default text colour for everything not given one explicitly (white on black).
        CompositionLocalProvider(LocalContentColor provides Palette.White, content = content)
    }
}
