package com.matrixstudio.core

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Everything in the app draws LEDs as 0..255. The Glyph service takes 0..4095 per LED (the SDK's own
 * image converter scales grey 0..255 to 0..4095), so sending 0..255 as-is used only ~1/16 of the
 * LEDs' brightness. This maps 0..255 to the device range with a gamma curve: 255 is full power,
 * and dim greys stay dim (LEDs are linear, eyes are not), so designs keep their look.
 */
object LedLevels {
    const val DEVICE_MAX = 4095
    const val GAMMA = 2.2

    private val FULL = IntArray(256) { v -> if (v == 0) 0 else (DEVICE_MAX * (v / 255.0).pow(GAMMA)).roundToInt().coerceIn(1, DEVICE_MAX) }

    /** Frame (0..255) → device values (0..4095). [full] false = the old behaviour (values sent as-is). */
    fun toDevice(frame: IntArray, full: Boolean = true): IntArray =
        if (!full) frame else IntArray(frame.size) { FULL[frame[it].coerceIn(0, 255)] }

    fun level(v: Int): Int = FULL[v.coerceIn(0, 255)]
}
