package com.matrixstudio.core

import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws spectrum levels on the round matrix (redesigned):
 * - Bars: VU-style columns fitted to the circle, bright caps, falling peak dots.
 * - Mirror: bars growing up and down from the middle, bright tips.
 * - Ring: a bass-driven core with 12 spikes around it (mirrored left/right), peak dots on the spikes.
 */
object VisualizerRenderer {

    fun render(style: VisualizerStyle, levels: FloatArray, shape: MatrixShape, peaks: FloatArray? = null, tick: Int = 0): IntArray = when (style) {
        VisualizerStyle.MIRROR -> mirror(levels, shape)
        VisualizerStyle.WAVE -> wave(levels, shape, tick)
        VisualizerStyle.RING -> spikes(levels, peaks, shape)
        // Track-info styles are drawn elsewhere; bars are their fallback without track info.
        VisualizerStyle.BARS, VisualizerStyle.NOW_PLAYING, VisualizerStyle.COVER, VisualizerStyle.LYRICS -> bars(levels, peaks, shape)
    }

    private fun column(shape: MatrixShape, x: Int): IntRange? {
        val n = shape.size
        val rows = (0 until n).filter { shape.mask[it * n + x] }
        return if (rows.isEmpty()) null else rows.first()..rows.last()
    }

    private fun bars(levels: FloatArray, peaks: FloatArray?, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val n = shape.size
        for (x in 0 until n) {
            val rows = column(shape, x) ?: continue
            val len = rows.last - rows.first + 1
            val band = bandFor(x, n, levels.size)
            val h = (levels[band] * len).roundToInt().coerceIn(0, len)
            for (i in 0 until h) {
                val y = rows.last - i
                val top = i == h - 1
                p.set(x, y, if (top) 255 else 110 + 90 * i / len.coerceAtLeast(1))
            }
            if (peaks != null) {
                val ph = (peaks[band] * len).roundToInt().coerceIn(0, len)
                if (ph > h) p.max(x, rows.last - (ph - 1), 170)
            }
        }
        return p.applyMask()
    }

    private fun mirror(levels: FloatArray, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val n = shape.size
        for (x in 0 until n) {
            val rows = column(shape, x) ?: continue
            val mid = (rows.first + rows.last) / 2f
            val half = (rows.last - rows.first + 1) / 2f
            val reach = levels[bandFor(x, n, levels.size)] * half
            for (y in rows) {
                val d = kotlin.math.abs(y - mid)
                when {
                    d <= reach - 1f -> p.set(x, y, (200 - 80 * d / half).roundToInt().coerceIn(90, 220))
                    d <= reach -> p.set(x, y, 255) // bright tips
                }
            }
            if (reach < 0.5f) p.set(x, mid.roundToInt(), 60) // calm centre line when quiet
        }
        return p.applyMask()
    }

    private fun spikes(levels: FloatArray, peaks: FloatArray?, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val bands = levels.size
        val bass = levels.take(maxOf(1, bands / 4)).average().toFloat()
        for (k in 0 until 12) {
            val side = if (k <= 6) k else 12 - k // mirror left/right; bass at the top
            val band = (side * (bands - 1) / 6).coerceIn(0, bands - 1)
            val turn = k / 12f
            val len = 2.3f + levels[band] * 3.8f
            p.ray(turn, 2.2f, len, 1.15f, 255)
            if (peaks != null) {
                val pk = 2.3f + peaks[band] * 3.8f
                if (pk > len + 0.6f) p.dotAt(turn, pk, 0.45f, 150)
            }
        }
        p.disc(p.center, p.center, 0.9f + bass * 1.4f, 255)
        return p.applyMask()
    }

    /** Two travelling waves (bright and faint) whose height follows the overall level, bass makes them thicker. */
    private fun wave(levels: FloatArray, shape: MatrixShape, tick: Int): IntArray {
        val p = Pixels(shape)
        val loud = levels.average().toFloat().coerceIn(0f, 1f)
        val bass = levels.take(maxOf(1, levels.size / 4)).average().toFloat().coerceIn(0f, 1f)
        val c = p.center
        for ((phase, v, width) in listOf(Triple(0f, 255, 0.9f + bass * 0.6f), Triple(2.1f, 90, 0.8f))) {
            var px = 0f
            var py = c
            for (i in 0..24) {
                val x = i * 0.5f
                val env = sin(Math.PI.toFloat() * x / 12f)
                val y = c + (0.4f + loud * 4.6f) * env * sin(x * 0.85f + tick * 0.45f + phase)
                if (i > 0) p.line(px, py, x, y, width, v)
                px = x
                py = y
            }
        }
        return p.applyMask()
    }

    /** Column → band, spreading the bands evenly across the columns. */
    private fun bandFor(x: Int, columns: Int, bands: Int) = (x * bands / columns).coerceIn(0, bands - 1)

    /** Gently moving fake levels for previews (no real audio). */
    fun demoLevels(bands: Int, tick: Int): FloatArray = FloatArray(bands) { b ->
        val base = 0.75f - b * 0.4f / bands
        val wobble = 0.5f + 0.5f * sin(tick * 0.23f + b * 0.9f) * sin(tick * 0.07f + b * 0.4f)
        (base * (0.35f + 0.65f * wobble)).coerceIn(0f, 1f)
    }

    /** Peaks for previews: a little above the demo levels. */
    fun demoPeaks(bands: Int, tick: Int): FloatArray {
        val now = demoLevels(bands, tick)
        val before = demoLevels(bands, tick - 4)
        return FloatArray(bands) { maxOf(now[it], before[it] - 0.1f).coerceIn(0f, 1f) }
    }
}
