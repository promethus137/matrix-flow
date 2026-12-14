package com.matrixstudio.core

import kotlin.math.max

/** One-tap looks for the import screen. Advanced options can still be changed afterwards. */
enum class Preset(val label: String, val hint: String) {
    AUTO("Auto", "Picks the best look for this file"),
    LOGO("Logo", "Solid shape, background removed"),
    LINE("Line art", "Thin lines made bold enough to see"),
    PIXEL("Pixel art", "Keeps hard pixel edges"),
    PHOTO("Photo", "Bright parts glow, mid-tones darkened"),
}

/** What we learned about a clip when it was opened. */
data class ClipInfo(
    val width: Int,
    val height: Int,
    val background: MatrixConverter.Background,
    /** Edge is bright: probably a drawing on white. */
    val lightBackground: Boolean,
)

object Presets {

    /** What "Auto" turns into for this clip. */
    fun resolve(preset: Preset, info: ClipInfo): Preset {
        if (preset != Preset.AUTO) return preset
        return when {
            max(info.width, info.height) <= 64 -> Preset.PIXEL
            info.background.isPlain -> Preset.LOGO
            else -> Preset.PHOTO
        }
    }

    /** Options for [preset], keeping the user's speed and framing. */
    fun options(preset: Preset, info: ClipInfo, current: ConvertOptions): ConvertOptions {
        val base = ConvertOptions(
            fit = current.fit,
            speed = current.speed,
            smoothing = current.smoothing,
            zoom = current.zoom,
            panX = current.panX,
            panY = current.panY,
        )
        return when (resolve(preset, info)) {
            Preset.LOGO -> base.copy(
                subject = Subject.SHAPE, sampling = Sampling.AVERAGE, style = Style.SHARP,
                removeBackground = true,
            )
            Preset.LINE -> base.copy(
                subject = Subject.SHAPE, sampling = Sampling.BOLD, style = Style.SHARP,
                removeBackground = true,
            )
            Preset.PIXEL -> base.copy(
                subject = Subject.BRIGHTNESS, sampling = Sampling.NEAREST, style = Style.SMOOTH,
                removeBackground = info.background.isPlain, autoLevels = true, gamma = 1.4f,
            )
            Preset.PHOTO, Preset.AUTO -> base.copy(
                subject = Subject.BRIGHTNESS, sampling = Sampling.AVERAGE, style = Style.SMOOTH,
                autoLevels = true, gamma = 1.8f, contrast = 1.15f, invert = info.lightBackground,
            )
        }
    }
}
