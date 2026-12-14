package com.matrixstudio.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** How the source picture is placed in the round matrix. */
enum class FitMode(val label: String) {
    FILL("Fill"),           // crop to a square (zoom / drag pick which part)
    FIT("Fit"),             // whole picture inside the square (corners cut by the circle)
    INSIDE("Inside circle") // whole picture inside the circle, nothing cut
}

/** How brightness is turned into LED levels. */
enum class Style(val label: String) {
    SMOOTH("Smooth"), // keep grey levels
    SHARP("Sharp"),   // on/off
    DITHER("Dither"), // on/off with error diffusion (keeps shading)
}

/** What lights an LED. */
enum class Subject(val label: String) {
    BRIGHTNESS("Brightness"), // bright parts of the picture light up (photos, glowing art)
    SHAPE("Shape"),           // the subject's silhouette lights up fully (logos, icons)
}

/** How each LED summarises the block of source pixels it covers. */
enum class Sampling(val label: String) {
    AVERAGE("Average"), // smooth, accurate
    BOLD("Bold"),       // any part of the subject in the block counts: thin lines survive
    NEAREST("Nearest"), // centre pixel only: keeps pixel art crisp
}

data class ConvertOptions(
    val fit: FitMode = FitMode.FILL,
    val style: Style = Style.SMOOTH,
    val subject: Subject = Subject.BRIGHTNESS,
    val sampling: Sampling = Sampling.AVERAGE,
    /** Turn the detected background colour off. */
    val removeBackground: Boolean = false,
    /** Stretch the clip's darkest..brightest parts to the full LED range. */
    val autoLevels: Boolean = false,
    /** >1 darkens mid-tones (LEDs look washed out without it). 1 = linear. */
    val gamma: Float = 1f,
    /** -100..100 */
    val brightness: Int = 0,
    /** 0.5..2.5, 1 = unchanged */
    val contrast: Float = 1f,
    val invert: Boolean = false,
    /** 0.25..3, 1 = original speed */
    val speed: Float = 1f,
    /** Smooth motion: 1 = off, 2 or 4 = cross-fade in-between frames (see [Motion]). */
    val smoothing: Int = 1,
    /** Framing for FILL: 1 = whole square, up to 6× zoom. */
    val zoom: Float = 1f,
    /** Framing for FILL: -1..1 = left/top edge .. right/bottom edge. */
    val panX: Float = 0f,
    val panY: Float = 0f,
)

/** One frame measured at matrix resolution, before any styling. */
class CellFrame(
    /** Average brightness of the subject in each cell, 0..255. */
    val lum: FloatArray,
    /** How much of each cell the subject covers, 0..1 (0 = background / transparent). */
    val coverage: FloatArray,
)

/** Brightness range used by auto-levels. */
data class Levels(val low: Float, val high: Float)

/**
 * Pure Kotlin (unit-tested): turns S×S ARGB pixels into an N×N matrix frame.
 * The Android side draws each source frame into the S×S buffer (S = N × k).
 *
 * Two steps so auto-levels can look at the whole clip:
 *   [measure] every frame → [levelsOf] all of them → [finish] each frame.
 */
object MatrixConverter {

    const val MIN_DELAY_MS = 40
    const val MAX_DELAY_MS = 10_000

    /** Colour distance (max channel difference) still counted as "background". */
    const val BACKGROUND_TOLERANCE = 48

    /** One-call version (no auto-levels across the clip). */
    fun convert(
        argb: IntArray,
        s: Int,
        n: Int,
        opts: ConvertOptions,
        mask: BooleanArray? = null,
        background: Int? = null,
    ): IntArray {
        val cells = measure(argb, s, n, opts.sampling, if (opts.removeBackground) background else null)
        val levels = if (opts.autoLevels) levelsOf(listOf(cells)) else null
        return finish(cells, n, opts, levels, mask)
    }

    fun measure(argb: IntArray, s: Int, n: Int, sampling: Sampling, removeColor: Int? = null): CellFrame {
        require(s % n == 0 && argb.size >= s * s) { "S must be a multiple of N" }
        val k = s / n
        val cells = k * k
        val lum = FloatArray(n * n)
        val cov = FloatArray(n * n)

        for (cy in 0 until n) for (cx in 0 until n) {
            val i = cy * n + cx
            if (sampling == Sampling.NEAREST) {
                val p = argb[(cy * k + k / 2) * s + cx * k + k / 2]
                val a = alphaOf(p, removeColor)
                cov[i] = a
                lum[i] = if (a > 0f) luminance(p) else 0f
                continue
            }
            var sumA = 0f
            var sumLA = 0f
            var maxA = 0f
            for (dy in 0 until k) {
                val row = (cy * k + dy) * s + cx * k
                for (dx in 0 until k) {
                    val p = argb[row + dx]
                    val a = alphaOf(p, removeColor)
                    sumA += a
                    sumLA += luminance(p) * a
                    if (a > maxA) maxA = a
                }
            }
            if (sumA <= 0f) continue
            lum[i] = sumLA / sumA
            cov[i] = when (sampling) {
                Sampling.BOLD -> if (sumA / cells >= 0.06f) maxA else sumA / cells
                else -> sumA / cells
            }
        }
        return CellFrame(lum, cov)
    }

    /** 2nd..98th percentile of subject brightness over all frames. */
    fun levelsOf(frames: List<CellFrame>): Levels? {
        val values = ArrayList<Float>()
        for (f in frames) for (i in f.lum.indices) if (f.coverage[i] >= 0.5f) values += f.lum[i]
        if (values.size < 4) return null
        values.sort()
        val low = values[(values.size * 0.02f).toInt()]
        val high = values[((values.size - 1) * 0.98f).toInt()]
        return if (high - low < 24f) null else Levels(low, high) // flat picture: leave it alone
    }

    fun finish(cells: CellFrame, n: Int, opts: ConvertOptions, levels: Levels?, mask: BooleanArray?): IntArray {
        val value = FloatArray(n * n)
        for (i in value.indices) {
            val c = cells.coverage[i]
            if (c <= 0f) continue
            value[i] = when (opts.subject) {
                Subject.SHAPE -> {
                    // Silhouette: brightness only scales the overall level.
                    (255f * c + opts.brightness * 1.5f * c).coerceIn(0f, 255f)
                }
                Subject.BRIGHTNESS -> {
                    var v = cells.lum[i]
                    if (levels != null) v = (v - levels.low) / (levels.high - levels.low) * 255f
                    v = (v - 128f) * opts.contrast + 128f + opts.brightness * 2.55f
                    v = v.coerceIn(0f, 255f)
                    if (opts.invert) v = 255f - v
                    if (opts.gamma != 1f) v = 255f * (v / 255f).pow(opts.gamma)
                    v * c
                }
            }
        }

        val out = IntArray(n * n)
        when (opts.style) {
            Style.SMOOTH -> for (i in out.indices) out[i] = value[i].roundToInt().coerceIn(0, 255)
            Style.SHARP -> for (i in out.indices) out[i] = if (value[i] >= 110f) 255 else 0
            Style.DITHER -> dither(value, n, mask, out)
        }
        if (mask != null) for (i in out.indices) if (!mask[i]) out[i] = 0
        return out
    }

    /** Pixel alpha 0..1, or 0 when it matches the colour being removed. */
    private fun alphaOf(p: Int, removeColor: Int?): Float {
        val a = (p ushr 24) / 255f
        if (a == 0f || removeColor == null) return a
        return if (colorDistance(p, removeColor) <= BACKGROUND_TOLERANCE) 0f else a
    }

    /** Largest per-channel difference between two colours (alpha ignored). */
    fun colorDistance(a: Int, b: Int): Int = max(
        abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
        max(abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)), abs((a and 0xFF) - (b and 0xFF))),
    )

    /** Floyd–Steinberg to on/off, only spreading error onto real LEDs. */
    private fun dither(v: FloatArray, n: Int, mask: BooleanArray?, out: IntArray) {
        val buf = v.copyOf()
        fun live(x: Int, y: Int) = x in 0 until n && y in 0 until n && (mask == null || mask[y * n + x])
        fun spread(x: Int, y: Int, e: Float) {
            if (live(x, y)) buf[y * n + x] += e
        }
        for (y in 0 until n) for (x in 0 until n) {
            val i = y * n + x
            if (!live(x, y)) continue
            val old = buf[i]
            val new = if (old >= 128f) 255f else 0f
            out[i] = new.toInt()
            val err = old - new
            spread(x + 1, y, err * 7 / 16)
            spread(x - 1, y + 1, err * 3 / 16)
            spread(x, y + 1, err * 5 / 16)
            spread(x + 1, y + 1, err * 1 / 16)
        }
    }

    /** Perceived brightness 0..255 (Rec. 709 weights), ignoring alpha. */
    fun luminance(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /**
     * Average brightness of the opaque pixels on the outer edge of an S×S frame.
     * A bright edge usually means "dark drawing on white", which looks better inverted.
     */
    fun edgeBrightness(argb: IntArray, s: Int): Float {
        var sum = 0f
        var count = 0
        forEachEdgePixel(argb, s) { p ->
            if ((p ushr 24) > 128) {
                sum += luminance(p)
                count++
            }
        }
        return if (count == 0) 0f else sum / count
    }

    /** What the edge of a picture says about its background. */
    data class Background(
        /** Dominant opaque edge colour, or null if the edge is mostly transparent. */
        val color: Int?,
        /** Share of edge pixels that are transparent or match [color]. */
        val uniformity: Float,
        val transparent: Boolean,
    ) {
        /** A plain background we can safely remove (or that is already transparent). */
        val isPlain get() = uniformity >= 0.7f
    }

    fun detectBackground(argb: IntArray, s: Int): Background {
        val buckets = HashMap<Int, IntArray>() // 4-bit RGB bucket → [count, rSum, gSum, bSum]
        var transparentCount = 0
        var total = 0
        forEachEdgePixel(argb, s) { p ->
            total++
            if ((p ushr 24) < 128) {
                transparentCount++
            } else {
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                val acc = buckets.getOrPut(key) { IntArray(4) }
                acc[0]++; acc[1] += r; acc[2] += g; acc[3] += b
            }
        }
        if (total == 0) return Background(null, 0f, false)
        if (transparentCount * 2 >= total) {
            return Background(null, transparentCount.toFloat() / total, transparent = true)
        }
        val top = buckets.values.maxBy { it[0] }
        val color = (0xFF shl 24) or ((top[1] / top[0]) shl 16) or ((top[2] / top[0]) shl 8) or (top[3] / top[0])
        var matching = transparentCount
        forEachEdgePixel(argb, s) { p ->
            if ((p ushr 24) >= 128 && colorDistance(p, color) <= BACKGROUND_TOLERANCE) matching++
        }
        return Background(color, matching.toFloat() / total, transparent = false)
    }

    private inline fun forEachEdgePixel(argb: IntArray, s: Int, action: (Int) -> Unit) {
        for (x in 0 until s) {
            action(argb[x])
            action(argb[(s - 1) * s + x])
        }
        for (y in 1 until s - 1) {
            action(argb[y * s])
            action(argb[y * s + s - 1])
        }
    }

    /** GIF-style timing: ≤10 ms means "default" (100 ms), then speed and safety limits. */
    fun timing(sourceDelaysMs: List<Int>, speed: Float): IntArray =
        IntArray(sourceDelaysMs.size) { i ->
            val d = sourceDelaysMs[i].let { if (it <= 10) 100 else it }
            (d / speed).roundToInt().coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
        }

    /** Merge identical consecutive frames (adding up their time) to save space and work. */
    fun dedupe(frames: List<IntArray>, delays: IntArray): Pair<List<IntArray>, IntArray> {
        if (frames.isEmpty()) return frames to delays
        val outFrames = ArrayList<IntArray>(frames.size)
        val outDelays = ArrayList<Int>(frames.size)
        frames.forEachIndexed { i, f ->
            if (outFrames.isNotEmpty() && outFrames.last().contentEquals(f)) {
                outDelays[outDelays.lastIndex] = (outDelays.last() + delays[i]).coerceAtMost(MAX_DELAY_MS)
            } else {
                outFrames += f
                outDelays += delays[i]
            }
        }
        return outFrames to outDelays.toIntArray()
    }
}
