package com.matrixstudio.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Smooth (anti-aliased) drawing for a tiny LED grid. Each LED gets a partial brightness from how
 * much of the shape's edge passes through it, so curves, rings and hands look smooth on 13×13.
 * Everything uses max-blending: shapes add light, never remove it (use [Pixels.cut] to remove).
 *
 * Coordinates are LED centres: (0,0) is the top-left LED, the matrix centre is ((n-1)/2, (n-1)/2).
 * Angles are in turns (0..1), 0 = 12 o'clock, clockwise.
 */

val Pixels.center: Float get() = (size - 1) / 2f

/** How much of a 1-LED-wide pixel lies inside an edge at signed distance [d] (negative = inside). */
private fun cover(d: Float): Float = (0.5f - d).coerceIn(0f, 1f)

private inline fun Pixels.each(block: (x: Int, y: Int) -> Unit) {
    for (y in 0 until size) for (x in 0 until size) if (shape.mask[y * size + x]) block(x, y)
}

private fun Pixels.light(x: Int, y: Int, v: Float) {
    if (v > 0.5f) max(x, y, v.roundToInt())
}

/** Filled circle. */
fun Pixels.disc(cx: Float, cy: Float, r: Float, v: Int) = each { x, y ->
    light(x, y, v * cover(hypot(x - cx, y - cy) - r))
}

/** Circle outline of [width] LEDs. */
fun Pixels.ring(cx: Float, cy: Float, r: Float, width: Float, v: Int) = each { x, y ->
    light(x, y, v * cover(abs(hypot(x - cx, y - cy) - r) - width / 2))
}

/** Part of a ring from [start] turning clockwise by [sweep] (turns), with soft ends. */
fun Pixels.arc(cx: Float, cy: Float, r: Float, width: Float, start: Float, sweep: Float, v: Int) {
    if (sweep <= 0f) return
    each { x, y ->
        val dx = x - cx
        val dy = y - cy
        val radial = cover(abs(hypot(dx, dy) - r) - width / 2)
        if (radial <= 0f) return@each
        val a = (((atan2(dx.toDouble(), -dy.toDouble()) / (2 * PI)).toFloat() + 1f) % 1f)
        var rel = (a - start) % 1f
        if (rel < 0f) rel += 1f
        // Soft ends: fade over half an LED, measured along the circumference.
        val c = 2f * PI.toFloat() * max(r, 0.5f)
        val inside = when {
            sweep >= 1f -> 1f
            rel <= sweep -> min((rel * c + 0.5f).coerceIn(0f, 1f), ((sweep - rel) * c + 0.5f).coerceIn(0f, 1f))
            else -> max((0.5f - (rel - sweep) * c).coerceIn(0f, 1f), (0.5f - (1f - rel) * c).coerceIn(0f, 1f))
        }
        light(x, y, v * radial * inside)
    }
}

/** Thick line segment with round caps. */
fun Pixels.line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, v: Int) {
    val vx = x1 - x0
    val vy = y1 - y0
    val len2 = vx * vx + vy * vy
    each { x, y ->
        val t = if (len2 == 0f) 0f else (((x - x0) * vx + (y - y0) * vy) / len2).coerceIn(0f, 1f)
        val d = hypot(x - (x0 + t * vx), y - (y0 + t * vy))
        light(x, y, v * cover(d - width / 2))
    }
}

/** Line from the centre outwards at [turn] (0 = up), from radius [r0] to [r1]. */
fun Pixels.ray(turn: Float, r0: Float, r1: Float, width: Float, v: Int) {
    val a = turn * 2 * PI
    val sx = kotlin.math.sin(a).toFloat()
    val sy = -kotlin.math.cos(a).toFloat()
    line(center + sx * r0, center + sy * r0, center + sx * r1, center + sy * r1, width, v)
}

/** Point on a circle at [turn], drawn as a soft dot. */
fun Pixels.dotAt(turn: Float, r: Float, size: Float, v: Int) {
    val a = turn * 2 * PI
    disc(center + kotlin.math.sin(a).toFloat() * r, center - kotlin.math.cos(a).toFloat() * r, size, v)
}

/** Turn LEDs off inside a circle (for cut-outs such as the moon's shadow). */
fun Pixels.cutDisc(cx: Float, cy: Float, r: Float) = each { x, y ->
    val keep = 1f - cover(hypot(x - cx, y - cy) - r)
    val i = y * size + x
    data[i] = (data[i] * keep).roundToInt()
}

/** Turn LEDs off where a sprite has '#' (e.g. a bolt cut out of a filled shape). */
fun Pixels.cut(rows: List<String>, x: Int, y: Int) {
    rows.forEachIndexed { dy, row ->
        row.forEachIndexed { dx, c -> if (c == '#' && shape.inBounds(x + dx, y + dy)) data[shape.index(x + dx, y + dy)] = 0 }
    }
}

/** Multiply every LED (0..1). */
fun Pixels.scale(f: Float) {
    for (i in data.indices) data[i] = (data[i] * f).roundToInt().coerceIn(0, 255)
}

/** Smooth 0..1 pulse with period [period] ticks (cosine ease). */
fun pulse(tick: Int, period: Int, phase: Float = 0f): Float {
    val t = ((tick.toFloat() / period) + phase) % 1f
    return (0.5f - 0.5f * kotlin.math.cos(2 * PI * t)).toFloat()
}

/** Ease-out 0..1. */
fun easeOut(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return 1f - (1f - c) * (1f - c)
}

/** Double a sprite (each pixel → 2×2): one big digit/letter fills the matrix. */
fun scale2(sprite: List<String>): List<String> =
    sprite.flatMap { row -> val wide = row.map { "$it$it" }.joinToString(""); listOf(wide, wide) }
