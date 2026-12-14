package com.matrixstudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 1.1: the fixes for "muddy / blurry" imports. */
class ConversionQualityTest {

    private val n = 13
    private val k = 8
    private val s = n * k
    private val shape = MatrixShape(n)

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val red = 0xFFE01010.toInt()
    private val blue = 0xFF2040C0.toInt()

    /** Red disc (the "logo") on a white background. */
    private fun logoOnWhite(): IntArray = IntArray(s * s) { i ->
        val x = i % s - s / 2f
        val y = i / s - s / 2f
        if (x * x + y * y < (s * 0.3f) * (s * 0.3f)) red else white
    }

    @Test
    fun detectsAPlainWhiteBackground() {
        val bg = MatrixConverter.detectBackground(logoOnWhite(), s)
        assertTrue(bg.isPlain)
        assertNotNull(bg.color)
        assertTrue(MatrixConverter.colorDistance(bg.color!!, white) < 20)
    }

    @Test
    fun logoPresetLightsTheLogoAndTurnsTheBackgroundOff() {
        val px = logoOnWhite()
        val bg = MatrixConverter.detectBackground(px, s)
        val info = ClipInfo(500, 500, bg, lightBackground = true)
        val opts = Presets.options(Preset.AUTO, info, ConvertOptions())
        assertEquals(Subject.SHAPE, opts.subject)
        val out = MatrixConverter.convert(px, s, n, opts, shape.mask, bg.color)
        assertEquals("logo centre is fully on", 255, out[shape.index(6, 6)])
        assertEquals("background is off", 0, out[shape.index(1, 6)])
        assertTrue("only on/off, no muddy greys", out.all { it == 0 || it == 255 })
    }

    @Test
    fun withoutBackgroundRemovalTheWhiteBackgroundWouldGlow() {
        // The Phase 1 behaviour the user saw: background lit, logo dimmer than it.
        val out = MatrixConverter.convert(logoOnWhite(), s, n, ConvertOptions(), shape.mask)
        assertTrue(out[shape.index(1, 6)] > out[shape.index(6, 6)])
    }

    @Test
    fun boldSamplingKeepsAOnePixelLine() {
        // 1-px vertical blue line on white: average sampling nearly loses it, bold keeps it.
        val px = IntArray(s * s) { i -> if (i % s == s / 2) blue else white }
        val avg = MatrixConverter.convert(
            px, s, n,
            ConvertOptions(subject = Subject.SHAPE, style = Style.SHARP, removeBackground = true),
            shape.mask, background = white,
        )
        val bold = MatrixConverter.convert(
            px, s, n,
            ConvertOptions(subject = Subject.SHAPE, style = Style.SHARP, removeBackground = true, sampling = Sampling.BOLD),
            shape.mask, background = white,
        )
        assertEquals(0, avg[shape.index(6, 6)])
        assertEquals(255, bold[shape.index(6, 6)])
    }

    @Test
    fun autoLevelsStretchesADimPictureToFullRange() {
        // Two dull greys (70 and 110) become off and full.
        val dark = 0xFF464646.toInt()
        val light = 0xFF6E6E6E.toInt()
        val px = IntArray(s * s) { i -> if (i % s < s / 2) dark else light }
        val cells = MatrixConverter.measure(px, s, n, Sampling.AVERAGE)
        val levels = MatrixConverter.levelsOf(listOf(cells))
        assertNotNull(levels)
        val out = MatrixConverter.finish(cells, n, ConvertOptions(autoLevels = true), levels, shape.mask)
        assertTrue(out[shape.index(2, 6)] < 20)
        assertTrue(out[shape.index(10, 6)] > 235)
    }

    @Test
    fun autoLevelsLeavesAFlatPictureAlone() {
        val px = IntArray(s * s) { 0xFF808080.toInt() }
        assertNull(MatrixConverter.levelsOf(listOf(MatrixConverter.measure(px, s, n, Sampling.AVERAGE))))
    }

    @Test
    fun gammaDarkensMidTones() {
        val grey = IntArray(s * s) { 0xFF808080.toInt() }
        val linear = MatrixConverter.convert(grey, s, n, ConvertOptions(), shape.mask)[shape.index(6, 6)]
        val gamma = MatrixConverter.convert(grey, s, n, ConvertOptions(gamma = 1.8f), shape.mask)[shape.index(6, 6)]
        assertTrue(gamma < linear - 40)
    }

    @Test
    fun busyBackgroundIsNotPlainSoAutoPicksPhoto() {
        // Stripes of many colours on the edge.
        val px = IntArray(s * s) { i -> if ((i % s / 4 + i / s / 4) % 3 == 0) red else if (i % 2 == 0) blue else black }
        val bg = MatrixConverter.detectBackground(px, s)
        assertFalse(bg.isPlain)
        assertEquals(Preset.PHOTO, Presets.resolve(Preset.AUTO, ClipInfo(800, 600, bg, false)))
    }

    @Test
    fun smallFilesAreTreatedAsPixelArt() {
        val bg = MatrixConverter.Background(null, 1f, transparent = true)
        assertEquals(Preset.PIXEL, Presets.resolve(Preset.AUTO, ClipInfo(32, 32, bg, false)))
    }

    @Test
    fun transparentBackgroundCountsAsPlain() {
        val px = IntArray(s * s) { i -> if (i % s in s / 3 until 2 * s / 3 && i / s in s / 3 until 2 * s / 3) red else 0 }
        val bg = MatrixConverter.detectBackground(px, s)
        assertTrue(bg.transparent)
        assertTrue(bg.isPlain)
    }
}
