package com.matrixstudio.importer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import com.matrixstudio.core.CellFrame
import com.matrixstudio.core.ClipInfo
import com.matrixstudio.core.ConvertOptions
import com.matrixstudio.core.FitMode
import com.matrixstudio.core.LedFrames
import com.matrixstudio.core.LedPipeline
import com.matrixstudio.core.Motion
import com.matrixstudio.core.MatrixConverter
import com.matrixstudio.core.MatrixShape
import com.matrixstudio.core.Sampling
import kotlin.math.min

/** Matrix-ready result of an import: frames (0..255 per LED) + per-frame delays. */
class ConvertedClip(val frames: List<IntArray>, val delaysMs: IntArray) {
    val totalMs: Long get() = delaysMs.sumOf { it.toLong() }
}

/** Draws each source frame into an S×S buffer and runs [MatrixConverter] on it. */
object ClipRenderer {

    /** Oversampling: each LED is the average of K×K source pixels. */
    private const val K = 8

    /** Look at the first frame once: background colour, light/dark edge, size. */
    fun analyze(clip: SourceClip): ClipInfo {
        // FILL render, so the edge we look at is the picture's own edge (no letterbox bars).
        val s = 64
        val buffer = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        draw(Canvas(buffer), Paint(Paint.FILTER_BITMAP_FLAG), clip.frames.first(), ConvertOptions(fit = FitMode.FILL), s)
        val px = IntArray(s * s)
        buffer.getPixels(px, 0, s, 0, 0, s, s)
        buffer.recycle()
        return ClipInfo(
            width = clip.width,
            height = clip.height,
            background = MatrixConverter.detectBackground(px, s),
            lightBackground = MatrixConverter.edgeBrightness(px, s) > 170f,
        )
    }

    fun render(clip: SourceClip, info: ClipInfo, opts: ConvertOptions, shape: MatrixShape): ConvertedClip {
        val n = shape.size
        val s = n * K
        val buffer = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(buffer)
        // Pixel art: no smoothing when scaling, so hard edges survive.
        val paint = if (opts.sampling == Sampling.NEAREST) Paint() else Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val px = IntArray(s * s)
        val removeColor = if (opts.removeBackground) info.background.color else null

        val cells: List<CellFrame> = clip.frames.map { src ->
            draw(canvas, paint, src, opts, s)
            buffer.getPixels(px, 0, s, 0, 0, s, s)
            MatrixConverter.measure(px, s, n, opts.sampling, removeColor)
        }
        buffer.recycle()

        val levels = if (opts.autoLevels) MatrixConverter.levelsOf(cells) else null
        val frames = cells.map { MatrixConverter.finish(it, n, opts, levels, shape.mask) }
        val delays = MatrixConverter.timing(clip.delaysMs, opts.speed)
        val (f, d) = MatrixConverter.dedupe(frames, delays)
        val (sf, sd) = Motion.blend(f, d, opts.smoothing)
        return ConvertedClip(sf, sd)
    }

    /** Files that already hold LED data: no picture conversion, just device size, brightness, speed, smoothing. */
    fun renderLed(led: LedFrames, opts: ConvertOptions, shape: MatrixShape): ConvertedClip {
        val (f, d) = LedPipeline.render(led, opts, shape)
        return ConvertedClip(f, d)
    }

    private fun draw(canvas: Canvas, paint: Paint, src: Bitmap, opts: ConvertOptions, s: Int) {
        // Transparent background: letterbox areas and transparent GIF pixels stay off.
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val dst = when (opts.fit) {
            FitMode.FILL -> {
                // Scale so the picture covers the square, then zoom and pan inside it.
                val scale = maxOf(s / w, s / h) * opts.zoom
                val dw = w * scale
                val dh = h * scale
                val spareX = (dw - s) / 2 // how far we can move left/right
                val spareY = (dh - s) / 2
                val left = -spareX - opts.panX.coerceIn(-1f, 1f) * spareX
                val top = -spareY - opts.panY.coerceIn(-1f, 1f) * spareY
                RectF(left, top, left + dw, top + dh)
            }
            FitMode.FIT, FitMode.INSIDE -> {
                // INSIDE: the picture's box fits inside the circle (side = diameter / √2).
                val box = (if (opts.fit == FitMode.INSIDE) s / 1.4142f else s.toFloat()) * opts.zoom
                val scale = min(box / w, box / h)
                val dw = w * scale
                val dh = h * scale
                RectF((s - dw) / 2, (s - dh) / 2, (s + dw) / 2, (s + dh) / 2)
            }
        }
        canvas.drawBitmap(src, null, dst, paint)
    }
}
