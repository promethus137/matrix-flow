package com.matrixstudio.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatrixConverterTest {

    private val n = 13
    private val k = 4
    private val s = n * k
    private val shape = MatrixShape(n)

    private fun solid(argb: Int) = IntArray(s * s) { argb }

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val clear = 0x00FFFFFF

    @Test
    fun whiteLightsEveryRealLedAndNothingOutsideTheCircle() {
        val out = MatrixConverter.convert(solid(white), s, n, ConvertOptions(), shape.mask)
        for (i in out.indices) assertEquals(if (shape.mask[i]) 255 else 0, out[i])
    }

    @Test
    fun transparentPixelsStayOffEvenWhenInverted() {
        val out = MatrixConverter.convert(solid(clear), s, n, ConvertOptions(invert = true), shape.mask)
        assertTrue(out.all { it == 0 })
    }

    @Test
    fun invertTurnsBlackIntoFullBrightness() {
        val out = MatrixConverter.convert(solid(black), s, n, ConvertOptions(invert = true), shape.mask)
        assertEquals(255, out[shape.index(6, 6)])
    }

    @Test
    fun sharpStyleIsOnOrOff() {
        val grey = 0xFF909090.toInt()
        val out = MatrixConverter.convert(solid(grey), s, n, ConvertOptions(style = Style.SHARP), shape.mask)
        assertTrue(out.all { it == 0 || it == 255 })
        assertEquals(255, out[shape.index(6, 6)])
    }

    @Test
    fun ditherKeepsRoughlyTheAverageBrightness() {
        val grey = 0xFF808080.toInt()
        val out = MatrixConverter.convert(solid(grey), s, n, ConvertOptions(style = Style.DITHER), shape.mask)
        val lit = shape.litIndices.count { out[it] == 255 }
        val ratio = lit.toFloat() / shape.litIndices.size
        assertTrue("ratio was $ratio", ratio in 0.35f..0.65f)
    }

    @Test
    fun leftHalfWhiteLightsOnlyTheLeftSide() {
        val px = IntArray(s * s) { i -> if (i % s < s / 2) white else black }
        val out = MatrixConverter.convert(px, s, n, ConvertOptions(), shape.mask)
        assertEquals(255, out[shape.index(2, 6)])
        assertEquals(0, out[shape.index(10, 6)])
    }

    @Test
    fun timingUsesGifDefaultsSpeedAndLimits() {
        val t = MatrixConverter.timing(listOf(0, 100, 20, 50_000), speed = 2f)
        assertArrayEquals(intArrayOf(50, 50, MatrixConverter.MIN_DELAY_MS, MatrixConverter.MAX_DELAY_MS), t)
    }

    @Test
    fun dedupeMergesRepeatedFramesAndAddsTheirTime() {
        val a = IntArray(4) { 1 }
        val b = IntArray(4) { 2 }
        val (frames, delays) = MatrixConverter.dedupe(listOf(a, a.copyOf(), b, a), intArrayOf(100, 100, 50, 70))
        assertEquals(3, frames.size)
        assertArrayEquals(intArrayOf(200, 50, 70), delays)
    }

    @Test
    fun edgeBrightnessSpotsWhiteBackgrounds() {
        assertTrue(MatrixConverter.edgeBrightness(solid(white), s) > 170f)
        assertFalse(MatrixConverter.edgeBrightness(solid(black), s) > 170f)
    }

    @Test
    fun storedAnimationResamplesToOtherMatrixSizes() {
        val big = 25
        val frame = ByteArray(big * big) { 255.toByte() }
        val anim = StoredAnimation("x", "x", big, listOf(frame), intArrayOf(100), 0)
        val out = anim.frame(0, shape)
        assertEquals(255, out[shape.index(6, 6)])
        assertEquals(0, out[0]) // corner is outside the round mask
    }
}
