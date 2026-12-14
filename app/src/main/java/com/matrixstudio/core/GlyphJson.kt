package com.matrixstudio.core

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.roundToInt

/**
 * LED layouts of real Glyph Matrix hardware: how many LEDs each row has, centred.
 * Same numbers as the community Glyph Matrix Editor (glypheditor.pauwma.com).
 */
class RowLayout(val name: String, val size: Int, val rows: IntArray) {
    val ledCount: Int = rows.sum()

    private fun start(row: Int) = (size - rows[row]) / 2

    /** LED list (row by row, real LEDs only) → full size×size grid. */
    fun toGrid(values: IntArray): IntArray {
        require(values.size == ledCount) { "expected $ledCount values, got ${values.size}" }
        val out = IntArray(size * size)
        var k = 0
        for (r in 0 until size) for (c in start(r) until start(r) + rows[r]) out[r * size + c] = values[k++]
        return out
    }

    /** Full grid → LED list. */
    fun fromGrid(grid: IntArray): IntArray {
        val out = IntArray(ledCount)
        var k = 0
        for (r in 0 until size) for (c in start(r) until start(r) + rows[r]) out[k++] = grid[r * size + c]
        return out
    }
}

object GlyphLayouts {
    val PHONE_4A_PRO = RowLayout("Phone (4a) Pro", 13, intArrayOf(5, 9, 11, 11, 13, 13, 13, 13, 13, 11, 11, 9, 5))
    val PHONE_3 = RowLayout(
        "Phone (3)", 25,
        intArrayOf(7, 11, 15, 17, 19, 21, 21, 23, 23, 25, 25, 25, 25, 25, 25, 25, 23, 23, 21, 21, 19, 17, 15, 11, 7),
    )
    val all = listOf(PHONE_4A_PRO, PHONE_3)

    fun byLedCount(count: Int) = all.firstOrNull { it.ledCount == count }
    fun bySize(size: Int) = all.firstOrNull { it.size == size }
}

/** Animation that is already LED data (no picture conversion needed). */
class LedFrames(
    /** Grid size of [frames] (13 or 25). */
    val size: Int,
    /** size×size brightness 0..255 per frame. */
    val frames: List<IntArray>,
    val delaysMs: IntArray,
    /** Where it came from, for the import screen, e.g. "Glyph Matrix Editor · Phone (4a) Pro". */
    val source: String,
    val name: String? = null,
)

/** Result of reading a text/JSON file. */
sealed interface GlyphFile {
    class Led(val frames: LedFrames) : GlyphFile
    /** A Lottie animation; decoding its images needs Android, so the caller handles it. */
    class Lottie(val json: JSONObject) : GlyphFile
}

/**
 * Reads LED animation files made by other Glyph Matrix tools. Supported:
 * - Glyph Matrix Editor "Data → JSON": {"v":4,"frames":[{"d":100,"p":[…137 values…]}]}  (v1 = Phone (3))
 * - Glyph Matrix Editor "Pixel Data": "0,255,128,…" (one frame)
 * - Glyph Matrix Editor "JavaScript Array": "const pixelData = [ … ];" (full grid, one frame)
 * - Generic: [[…],[…]] or {"frames":[[…]]} or {"frames":[{"pixels"|"data"|"p":[…], "duration"|"delay"|"d":ms}]}
 *   with 137/169 (Phone (4a) Pro) or 489/625 (Phone (3)) values per frame.
 * - Lottie JSON (detected and handed back; see [GlyphFile.Lottie]).
 * Brightness 0..255; 0..1 and 0..4095 ranges are rescaled.
 */
object GlyphJson {

    const val DEFAULT_DELAY_MS = 100

    fun parse(text: String): GlyphFile {
        val t = text.trim().removePrefix("﻿").trim()
        require(t.isNotEmpty()) { "The file is empty." }

        // "const pixelData = [ … ];"
        if (t.startsWith("const") || t.startsWith("let") || t.startsWith("var")) {
            val body = t.substringAfter('[', "").substringBeforeLast(']', "")
            return GlyphFile.Led(fromFrames(listOf(numbers(body)), null, "JavaScript array", null))
        }
        // "0,255,128,…" (Glyph Matrix Editor pixel data)
        if (t.first().isDigit() || t.first() == '-') {
            return GlyphFile.Led(fromFrames(listOf(numbers(t)), null, "Pixel data", null))
        }

        var root: Any = JSONTokener(t).nextValue()
        if (root is String) root = JSONTokener(root).nextValue() // JSON pasted as a quoted string

        return when (root) {
            is JSONObject -> parseObject(root)
            is JSONArray -> GlyphFile.Led(parseFrameArray(root, null, "JSON frames", null))
            else -> throw IllegalArgumentException("Not an animation file.")
        }
    }

    private fun parseObject(o: JSONObject): GlyphFile {
        if (o.has("layers") && (o.has("fr") || o.has("assets"))) return GlyphFile.Lottie(o)
        val frames = o.optJSONArray("frames")
            ?: throw IllegalArgumentException("No \"frames\" in this JSON.")
        // Glyph Museum (app.glyphmuseum.com) downloads add {"meta":{"title","author","url",…}}.
        val meta = o.optJSONObject("meta")
        val name = (meta?.optString("title") ?: "").ifBlank { o.optString("name") }.takeIf { it.isNotBlank() }
        val author = meta?.optString("author")?.takeIf { it.isNotBlank() }
        val defaultDelay = when {
            o.has("frameDuration") -> o.optInt("frameDuration", DEFAULT_DELAY_MS)
            o.has("fps") -> (1000.0 / o.optDouble("fps", 10.0)).roundToInt()
            else -> null
        }
        val app = when {
            meta?.optString("url")?.contains("glyphmuseum", ignoreCase = true) == true -> "Glyph Museum"
            o.has("v") -> "Glyph Matrix Editor"
            else -> "JSON frames"
        }
        val device = when (o.optInt("v", -1)) {
            4 -> " · Phone (4a) Pro"
            1 -> " · Phone (3)"
            else -> ""
        }
        val source = app + device + (author?.let { " · by $it" } ?: "")
        return GlyphFile.Led(parseFrameArray(frames, defaultDelay, source, name))
    }

    private fun parseFrameArray(arr: JSONArray, defaultDelay: Int?, source: String, name: String?): LedFrames {
        require(arr.length() > 0) { "The file has no frames." }
        // A single flat list of numbers = one frame.
        if (arr.opt(0) is Number) return fromFrames(listOf(numbers(arr)), defaultDelay?.let { listOf(it) }, source, name)

        val values = ArrayList<DoubleArray>(arr.length())
        val delays = ArrayList<Int>(arr.length())
        for (i in 0 until arr.length()) {
            when (val f = arr.get(i)) {
                is JSONArray -> {
                    values += numbers(f)
                    delays += defaultDelay ?: DEFAULT_DELAY_MS
                }
                is JSONObject -> {
                    val px = f.optJSONArray("p") ?: f.optJSONArray("pixels") ?: f.optJSONArray("data")
                        ?: f.optJSONArray("leds")
                        ?: throw IllegalArgumentException("Frame ${i + 1} has no pixel list.")
                    values += numbers(px)
                    delays += when {
                        f.has("d") -> f.optInt("d")
                        f.has("duration") -> f.optInt("duration")
                        f.has("delay") -> f.optInt("delay")
                        else -> defaultDelay ?: DEFAULT_DELAY_MS
                    }.takeIf { it > 0 } ?: (defaultDelay ?: DEFAULT_DELAY_MS)
                }
                else -> throw IllegalArgumentException("Frame ${i + 1} isn't a list of LED values.")
            }
        }
        return fromFrames(values, delays, source, name)
    }

    /** Turn raw value lists into grids, working out the device from the value count. */
    private fun fromFrames(frames: List<DoubleArray>, delays: List<Int>?, source: String, name: String?): LedFrames {
        val count = frames.first().size
        require(frames.all { it.size == count }) { "Frames have different numbers of LEDs." }

        val layout = GlyphLayouts.byLedCount(count)
        val gridLayout = GlyphLayouts.all.firstOrNull { it.size * it.size == count }
        val size = layout?.size ?: gridLayout?.size ?: throw IllegalArgumentException(
            "Each frame has $count values. Expected 137 or 169 (Phone (4a) Pro), or 489 or 625 (Phone (3)).",
        )

        val max = frames.maxOf { f -> f.maxOrNull() ?: 0.0 }
        val fractional = frames.any { f -> f.any { it != Math.floor(it) } }
        val scale = when {
            max <= 1.0 && fractional -> 255.0
            max > 255.0 && max <= 4095.0 -> 255.0 / 4095.0
            else -> 1.0
        }
        val grids = frames.map { f ->
            val levels = IntArray(f.size) { (f[it] * scale).roundToInt().coerceIn(0, 255) }
            layout?.toGrid(levels) ?: levels
        }
        val d = IntArray(grids.size) { i -> delays?.getOrNull(i)?.takeIf { it > 0 } ?: DEFAULT_DELAY_MS }
        val deviceName = GlyphLayouts.bySize(size)?.name ?: "${size}×$size"
        val label = if (source.contains("Phone")) source else "$source · $deviceName"
        return LedFrames(size, grids, d, label, name)
    }

    private fun numbers(arr: JSONArray) = DoubleArray(arr.length()) { arr.optDouble(it, 0.0) }

    private fun numbers(text: String): DoubleArray =
        text.split(',', ' ', '\n', '\r', '\t', ';').filter { it.isNotBlank() }.map {
            it.trim().toDoubleOrNull() ?: throw IllegalArgumentException("“${it.trim().take(12)}” isn't a number.")
        }.toDoubleArray()
}

/**
 * Grid used by Glyph Matrix Editor's Lottie export (one PNG per frame, drawn on a known grid),
 * so its LEDs can be read back exactly instead of being re-converted as a picture.
 */
data class LottieLedGrid(
    val size: Int,
    val padding: Float,
    val step: Float,
    val pixel: Float,
    /** Grey used for "off" LEDs in the export. */
    val offLevel: Int,
) {
    fun centerX(col: Int) = padding + col * step + pixel / 2
    fun centerY(row: Int) = padding + row * step + pixel / 2

    companion object {
        fun forCanvas(width: Int, height: Int): LottieLedGrid? = when {
            width != height -> null
            width == 700 -> LottieLedGrid(13, 68f, 44f, 36f, 0x1A)                       // Phone (4a) Pro
            width == 1412 -> LottieLedGrid(25, 99f, 17.7896f * 36f / 13.05f, 36f, 0x1C) // Phone (3)
            else -> null
        }
    }
}

/** Resize LED grids between devices (e.g. Phone (3) 25×25 → Phone (4a) Pro 13×13) by area averaging. */
object LedResample {
    fun resize(grid: IntArray, from: Int, to: Int): IntArray {
        if (from == to) return grid.copyOf()
        val out = IntArray(to * to)
        val sub = 4 // 4×4 samples per destination LED
        for (y in 0 until to) for (x in 0 until to) {
            var sum = 0
            for (sy in 0 until sub) for (sx in 0 until sub) {
                val fx = ((x + (sx + 0.5f) / sub) * from / to).toInt().coerceIn(0, from - 1)
                val fy = ((y + (sy + 0.5f) / sub) * from / to).toInt().coerceIn(0, from - 1)
                sum += grid[fy * from + fx]
            }
            out[y * to + x] = sum / (sub * sub)
        }
        return out
    }
}

/** "Smooth motion": cross-fades between frames so short animations look fluid on the LEDs. */
object Motion {
    /** Longest cross-fade at the end of each frame; the rest of the frame is held. */
    const val MAX_FADE_MS = 240

    fun blend(frames: List<IntArray>, delays: IntArray, factor: Int, loop: Boolean = true): Pair<List<IntArray>, IntArray> {
        if (factor <= 1 || frames.size < 2) return frames to delays
        val outFrames = ArrayList<IntArray>()
        val outDelays = ArrayList<Int>()
        for (i in frames.indices) {
            val a = frames[i]
            val last = i == frames.lastIndex
            val b = if (last) (if (loop) frames[0] else a) else frames[i + 1]
            val d = delays[i]
            val fade = minOf(d, MAX_FADE_MS)
            val steps = minOf(factor, maxOf(1, fade / MatrixConverter.MIN_DELAY_MS))
            if (steps <= 1 || a.contentEquals(b)) {
                outFrames += a
                outDelays += d
                continue
            }
            val stepMs = fade / steps
            outFrames += a
            outDelays += d - fade + stepMs + (fade - stepMs * steps) // hold + first step (+ rounding)
            for (s in 1 until steps) {
                val t = s.toFloat() / steps
                outFrames += IntArray(a.size) { k -> (a[k] + (b[k] - a[k]) * t).roundToInt() }
                outDelays += stepMs
            }
        }
        return outFrames to outDelays.toIntArray()
    }
}

/** Exact pipeline for [LedFrames]: resize to the device, brightness, speed, smoothing. */
object LedPipeline {
    fun render(led: LedFrames, opts: ConvertOptions, shape: MatrixShape): Pair<List<IntArray>, IntArray> {
        val factor = (1f + opts.brightness / 100f).coerceIn(0f, 2f)
        val frames = led.frames.map { src ->
            val g = LedResample.resize(src, led.size, shape.size)
            IntArray(g.size) { i -> if (shape.mask[i]) (g[i] * factor).roundToInt().coerceIn(0, 255) else 0 }
        }
        val delays = MatrixConverter.timing(led.delaysMs.toList(), opts.speed)
        val (f, d) = MatrixConverter.dedupe(frames, delays)
        return Motion.blend(f, d, opts.smoothing)
    }
}
