package com.matrixstudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumTest {

    private val shape = MatrixShape(13)
    private val rate = 44_100
    private val captureSize = 1024

    /** Visualizer-style FFT bytes with one loud frequency. */
    private fun fftWithTone(hz: Float, magnitude: Int = 100): ByteArray {
        val fft = ByteArray(captureSize)
        val bins = captureSize / 2
        val k = (hz / (rate / 2f / bins)).toInt()
        fft[2 * k] = magnitude.toByte()
        fft[2 * k + 1] = magnitude.toByte()
        return fft
    }

    private fun settle(a: SpectrumAnalyzer, fft: ByteArray): FloatArray {
        var l = FloatArray(0)
        repeat(20) { l = a.update(fft, rate) }
        return l
    }

    @Test
    fun bassToneLightsTheLowBands() {
        val levels = settle(SpectrumAnalyzer(13), fftWithTone(60f))
        assertTrue("low band ${levels[0]}", levels[0] > 0.7f)
        assertTrue("high band ${levels[12]}", levels[12] < 0.1f)
    }

    @Test
    fun trebleToneLightsTheHighBands() {
        val levels = settle(SpectrumAnalyzer(13), fftWithTone(9_000f))
        assertTrue(levels[12] > 0.5f || levels[11] > 0.5f)
        assertTrue(levels[0] < 0.1f)
    }

    @Test
    fun quietSongsStillFillTheDisplay() {
        // Automatic gain: a quiet tone ends up nearly as tall as a loud one.
        val quiet = settle(SpectrumAnalyzer(13), fftWithTone(200f, magnitude = 12)).max()
        val loud = settle(SpectrumAnalyzer(13), fftWithTone(200f, magnitude = 120)).max()
        assertTrue("quiet $quiet loud $loud", quiet > 0.6f && loud > 0.6f)
    }

    @Test
    fun silenceFallsBackDown() {
        val a = SpectrumAnalyzer(13)
        settle(a, fftWithTone(100f))
        val after = settle(a, ByteArray(captureSize))
        assertTrue(after.all { it < 0.05f })
        assertEquals(0f, a.decay().max(), 0.05f)
    }

    @Test
    fun everyStyleStaysInsideTheCircle() {
        val full = FloatArray(13) { 1f }
        for (style in VisualizerStyle.entries) {
            val frame = VisualizerRenderer.render(style, full, shape)
            for (i in frame.indices) if (!shape.mask[i]) assertEquals("$style cell $i", 0, frame[i])
            assertTrue("$style lights something", frame.count { it > 0 } > 30)
        }
    }

    @Test
    fun fullBarsFillEachColumnAndSilentBarsAreDark() {
        val full = VisualizerRenderer.render(VisualizerStyle.BARS, FloatArray(13) { 1f }, shape)
        assertEquals(shape.litIndices.size, full.count { it > 0 })
        val silent = VisualizerRenderer.render(VisualizerStyle.BARS, FloatArray(13), shape)
        assertEquals(0, silent.count { it > 0 })
    }

    @Test
    fun barsGrowFromTheBottom() {
        val half = VisualizerRenderer.render(VisualizerStyle.BARS, FloatArray(13) { 0.5f }, shape)
        // Middle column: bottom LED lit, top LED dark.
        assertTrue(half[12 * 13 + 6] > 0)
        assertEquals(0, half[0 * 13 + 6])
    }
}
