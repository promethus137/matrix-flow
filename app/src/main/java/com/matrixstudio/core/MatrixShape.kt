package com.matrixstudio.core

import kotlin.math.hypot

/**
 * Size-agnostic description of the Glyph Matrix.
 * Phone (4a) Pro = 13x13, Phone (3) = 25x25. Never hard-code the size elsewhere.
 *
 * The round mask is an approximation: Phase 0's "Pixel walk" test checks it against the real LEDs.
 */
class MatrixShape(val size: Int) {
    val count: Int = size * size
    private val center = (size - 1) / 2f
    private val radius = size / 2f

    /** true = this cell is a real LED. */
    val mask: BooleanArray = BooleanArray(count) { i ->
        val x = i % size
        val y = i / size
        hypot(x - center, y - center) <= radius
    }

    /** Indices of real LEDs, in reading order. */
    val litIndices: IntArray = (0 until count).filter { mask[it] }.toIntArray()

    fun index(x: Int, y: Int): Int = y * size + x
    fun inBounds(x: Int, y: Int): Boolean = x in 0 until size && y in 0 until size

    fun blank(): IntArray = IntArray(count)
}

/** Small drawing helper on top of a brightness buffer (0..255 per LED). */
class Pixels(val shape: MatrixShape, val data: IntArray = shape.blank()) {
    val size get() = shape.size

    fun set(x: Int, y: Int, v: Int = 255) {
        if (shape.inBounds(x, y)) data[shape.index(x, y)] = v.coerceIn(0, 255)
    }

    fun max(x: Int, y: Int, v: Int) {
        if (shape.inBounds(x, y)) {
            val i = shape.index(x, y)
            data[i] = maxOf(data[i], v.coerceIn(0, 255))
        }
    }

    /** Draw a bitmap given as rows of chars ('#' = on, anything else = off), top-left at (x, y). */
    fun sprite(rows: List<String>, x: Int, y: Int, v: Int = 255) {
        rows.forEachIndexed { dy, row ->
            row.forEachIndexed { dx, c -> if (c == '#') set(x + dx, y + dy, v) }
        }
    }

    /** Draw a sprite centred in the matrix. */
    fun spriteCentered(rows: List<String>, v: Int = 255, dy: Int = 0) {
        val w = rows.maxOf { it.length }
        val h = rows.size
        sprite(rows, (size - w) / 2, (size - h) / 2 + dy, v)
    }

    /** Zero any value outside the round mask, so previews match the real hardware. */
    fun applyMask(): IntArray {
        for (i in data.indices) if (!shape.mask[i]) data[i] = 0
        return data
    }
}
