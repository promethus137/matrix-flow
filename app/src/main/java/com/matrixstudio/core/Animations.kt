package com.matrixstudio.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Anything that can be played on the matrix: built-in generated animations
 * and imported ones ([StoredAnimation]).
 */
interface MatrixAnimation {
    val id: String
    val name: String
    val frameCount: Int
    val frameDelayMs: Long
    fun frame(index: Int, shape: MatrixShape): IntArray

    /** Frames in one loop on this matrix (some animations depend on the LED count). */
    fun frameCountFor(shape: MatrixShape): Int = frameCount

    /** How long frame [index] stays on screen. Imported GIFs have per-frame timing. */
    fun delayFor(index: Int): Long = frameDelayMs

    /** true for animations the user imported (they can be deleted). */
    val isImported: Boolean get() = false
}

/** An imported animation: frames already converted to matrix brightness (0..255). */
class StoredAnimation(
    override val id: String,
    override val name: String,
    /** Matrix size the frames were made for (13 on Phone (4a) Pro). */
    val size: Int,
    /** size*size bytes per frame, brightness 0..255. */
    val frames: List<ByteArray>,
    /** Per-frame duration in ms (same length as [frames]). */
    val delays: IntArray,
    val createdAt: Long,
) : MatrixAnimation {
    override val frameCount get() = frames.size
    override val frameDelayMs get() = delays.firstOrNull()?.toLong() ?: 100L
    override val isImported get() = true

    override fun delayFor(index: Int): Long = delays[index % delays.size].toLong()

    override fun frame(index: Int, shape: MatrixShape): IntArray {
        val src = frames[index % frames.size]
        val out = shape.blank()
        val n = shape.size
        for (y in 0 until n) for (x in 0 until n) {
            // Same size: copy. Other size (e.g. a 25x25 file on 13x13): nearest neighbour.
            val sx = if (size == n) x else x * size / n
            val sy = if (size == n) y else y * size / n
            out[y * n + x] = src[sy * size + sx].toInt() and 0xFF
        }
        for (i in out.indices) if (!shape.mask[i]) out[i] = 0
        return out
    }
}

private class Generated(
    override val id: String,
    override val name: String,
    override val frameCount: Int,
    override val frameDelayMs: Long,
    private val draw: (Pixels, Int) -> Unit,
) : MatrixAnimation {
    override fun frame(index: Int, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        draw(p, index % frameCount)
        return p.applyMask()
    }
}

object AnimationLibrary {

    /** Static: arrow pointing up + dot on the left. Tells us how the matrix is oriented. */
    val ORIENTATION: MatrixAnimation = Generated("orientation", "Orientation test", 1, 1000) { p, _ ->
        val c = p.size / 2
        p.sprite(listOf("..#..", ".###.", "#####", "..#..", "..#..", "..#.."), c - 2, 1)
        p.set(0, c)
        p.set(1, c)
    }

    /** Lights every LED one after another: checks the round mask and counts LEDs. */
    val PIXEL_WALK: MatrixAnimation = object : MatrixAnimation {
        override val id = "pixel_walk"
        override val name = "Pixel walk"
        override val frameCount = 137 // approximate; the real value comes from frameCountFor()
        override val frameDelayMs = 60L
        override fun frameCountFor(shape: MatrixShape) = shape.litIndices.size
        override fun frame(index: Int, shape: MatrixShape): IntArray {
            val out = shape.blank()
            val lit = shape.litIndices
            out[lit[index % lit.size]] = 255
            return out
        }
    }

    val RING_PULSE: MatrixAnimation = Generated("ring_pulse", "Ring pulse", 24, 60) { p, f ->
        val c = (p.size - 1) / 2f
        val r = f / 24f * (p.size / 2f + 2)
        for (y in 0 until p.size) for (x in 0 until p.size) {
            val d = abs(hypot(x - c, y - c) - r)
            if (d < 1.5f) p.set(x, y, (255 * (1 - d / 1.5f)).toInt())
        }
    }

    val RADAR: MatrixAnimation = Generated("radar", "Radar sweep", 36, 50) { p, f ->
        val c = (p.size - 1) / 2f
        val sweep = f / 36.0 * 2 * PI
        for (y in 0 until p.size) for (x in 0 until p.size) {
            val a = (atan2((y - c).toDouble(), (x - c).toDouble()) + 2 * PI) % (2 * PI)
            val behind = (sweep - a + 4 * PI) % (2 * PI)
            if (behind < 1.6) p.set(x, y, (255 * (1 - behind / 1.6)).toInt())
        }
    }

    val RAIN: MatrixAnimation = Generated("rain", "Rain", 32, 70) { p, f ->
        for (col in 0 until p.size) {
            val speed = 1 + (col * 7) % 3
            val offset = (col * 37) % 32
            val head = ((f * speed + offset) % 32) - 8
            for (t in 0 until 4) p.max(col, head - t, 255 - t * 70)
        }
    }

    /** Built-ins shown in the Library. */
    val showcase: List<MatrixAnimation> = listOf(RING_PULSE, RADAR, RAIN)

    /** Hardware test patterns from Phase 0: listed only while diagnostics are on (audit L4). */
    val diagnostics: List<MatrixAnimation> = listOf(PIXEL_WALK, ORIENTATION)

    /** Everything that can be played (an active test pattern keeps playing even when hidden). */
    val all: List<MatrixAnimation> = showcase + diagnostics

    fun byId(id: String?): MatrixAnimation = all.firstOrNull { it.id == id } ?: RING_PULSE
}
