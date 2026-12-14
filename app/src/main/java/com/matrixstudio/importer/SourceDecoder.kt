package com.matrixstudio.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.bumptech.glide.gifdecoder.GifDecoder
import com.bumptech.glide.gifdecoder.StandardGifDecoder
import android.util.Base64
import com.matrixstudio.core.GlyphFile
import com.matrixstudio.core.GlyphJson
import com.matrixstudio.core.GlyphLayouts
import com.matrixstudio.core.LedFrames
import com.matrixstudio.core.LottieLedGrid
import com.matrixstudio.core.MatrixConverter
import com.matrixstudio.data.AnimationCodec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** A decoded source, kept small (≤ [SourceDecoder.WORK_SIZE] px) so options can be re-applied instantly. */
class SourceClip(
    val name: String,
    val kind: String,
    val width: Int,
    val height: Int,
    val frames: List<Bitmap>,
    val delaysMs: List<Int>,
    /** Set when part of the file was skipped (frame limit, animated WebP, …). */
    val note: String? = null,
    /**
     * Set for files that already hold LED data (Glyph Matrix Editor JSON / Lottie, Matrix Studio .json):
     * these are imported exactly, without the picture converter. [frames] is empty then.
     */
    val led: LedFrames? = null,
) {
    val frameCount: Int get() = led?.frames?.size ?: frames.size
}

class ImportException(message: String) : Exception(message)

/** Something to import: a file the user picked/shared, or a file caught in the in-app Glyph Museum browser. */
sealed interface ImportRequest {
    data class FromUri(val uri: Uri) : ImportRequest
    class FromBytes(val bytes: ByteArray, val fileName: String) : ImportRequest
}

object SourceDecoder {
    const val MAX_FILE_BYTES = 40 * 1024 * 1024
    const val MAX_FRAMES = 400
    const val WORK_SIZE = 160

    suspend fun decode(context: Context, uri: Uri): SourceClip = decode(context, ImportRequest.FromUri(uri))

    suspend fun decode(context: Context, request: ImportRequest): SourceClip = withContext(Dispatchers.IO) {
        val (bytes, fileName) = when (request) {
            is ImportRequest.FromUri -> readBytes(context, request.uri) to (displayName(context, request.uri) ?: "Imported")
            is ImportRequest.FromBytes -> {
                if (request.bytes.size > MAX_FILE_BYTES) throw ImportException("File is too big (max 40 MB).")
                request.bytes to request.fileName
            }
        }
        val baseName = fileName.substringBeforeLast('.').ifBlank { "Imported" }.take(40)
        when {
            isGif(bytes) -> decodeGif(bytes, baseName)
            isText(bytes) -> decodeText(bytes, baseName)
            else -> decodeStill(bytes, baseName, isAnimatedWebp(bytes))
        }
    }

    // ---------------------------------------------------------------- JSON / text LED files

    private fun decodeText(bytes: ByteArray, name: String): SourceClip {
        val text = bytes.decodeToString()

        // Our own format.
        if (text.contains("\"${AnimationCodec.FORMAT}\"")) {
            val anim = try {
                AnimationCodec.decode(text, fallbackId = "tmp")
            } catch (t: Throwable) {
                throw ImportException("This Matrix Flow file is damaged (${t.message}).")
            }
            val frames = anim.frames.map { f -> IntArray(f.size) { f[it].toInt() and 0xFF } }
            return ledClip(LedFrames(anim.size, frames, anim.delays, "Matrix Flow", anim.name), name)
        }

        val parsed = try {
            GlyphJson.parse(text)
        } catch (e: IllegalArgumentException) {
            throw ImportException(e.message ?: "This file isn't a Glyph Matrix animation.")
        } catch (e: JSONException) {
            throw ImportException("This file isn't valid JSON (${e.message?.take(80)}).")
        }
        return when (parsed) {
            is GlyphFile.Led -> ledClip(parsed.frames, name)
            is GlyphFile.Lottie -> decodeLottie(parsed.json, name)
        }
    }

    private fun ledClip(led: LedFrames, fallbackName: String): SourceClip {
        val frames = if (led.frames.size > MAX_FRAMES) led.frames.take(MAX_FRAMES) else led.frames
        val trimmed = LedFrames(led.size, frames, led.delaysMs.copyOf(frames.size), led.source, led.name)
        val note = if (led.frames.size > MAX_FRAMES) "Only the first $MAX_FRAMES of ${led.frames.size} frames were imported." else null
        return SourceClip(
            name = led.name?.takeIf { it.isNotBlank() } ?: fallbackName,
            kind = led.source,
            width = led.size,
            height = led.size,
            frames = emptyList(),
            delaysMs = trimmed.delaysMs.toList(),
            note = note,
            led = trimmed,
        )
    }

    /**
     * Lottie with image layers (Glyph Matrix Editor's export for Nothing Playground).
     * Its own grid is read back exactly; other image Lottie files go through the picture converter.
     */
    private fun decodeLottie(json: JSONObject, name: String): SourceClip {
        val fr = json.optDouble("fr", 30.0).takeIf { it > 0 } ?: 30.0
        val w = json.optInt("w")
        val h = json.optInt("h")

        val images = HashMap<String, ByteArray>()
        json.optJSONArray("assets")?.let { assets ->
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val p = a.optString("p")
                if (p.startsWith("data:image") && p.contains("base64,")) {
                    images[a.optString("id")] = Base64.decode(p.substringAfter("base64,"), Base64.DEFAULT)
                }
            }
        }
        val layers = json.optJSONArray("layers") ?: JSONArray()
        val imageLayers = (0 until layers.length()).mapNotNull { layers.optJSONObject(it) }
            .filter { it.optInt("ty") == 2 && images.containsKey(it.optString("refId")) }
            .sortedBy { it.optDouble("ip") }
        if (imageLayers.isEmpty()) {
            throw ImportException(
                "This Lottie animation is made of vector shapes. For now only image-based Lottie files " +
                    "(like Glyph Matrix Editor's export for Nothing Playground) can be imported.",
            )
        }

        val count = minOf(imageLayers.size, MAX_FRAMES)
        val delays = imageLayers.take(count).map { l ->
            ((l.optDouble("op") - l.optDouble("ip")) * 1000.0 / fr).roundToInt().coerceAtLeast(1)
        }
        val note = if (imageLayers.size > MAX_FRAMES) "Only the first $MAX_FRAMES of ${imageLayers.size} frames were imported." else null

        // Audit M8: decode one full-size frame at a time and free it straight away
        // (a 1412 px frame is ~8 MB; holding them all could run out of memory).
        val layersToRead = imageLayers.take(count)
        fun <T> eachFrame(use: (Bitmap) -> T): List<T> = layersToRead.map { l ->
            val png = images.getValue(l.optString("refId"))
            val bmp = BitmapFactory.decodeByteArray(png, 0, png.size) ?: throw ImportException("A Lottie frame couldn't be read.")
            try {
                use(bmp)
            } finally {
                bmp.recycle()
            }
        }

        val grid = LottieLedGrid.forCanvas(w, h)
        if (grid != null) {
            val frames = eachFrame { bmp -> sampleGrid(bmp, grid, w) }
            val device = GlyphLayouts.bySize(grid.size)?.name ?: "${grid.size}×${grid.size}"
            return ledClip(LedFrames(grid.size, frames, delays.toIntArray(), "Glyph Matrix Editor Lottie · $device"), name)
                .let { if (note != null) SourceClip(it.name, it.kind, it.width, it.height, it.frames, it.delaysMs, note, it.led) else it }
        }
        val limit = workSizeFor(count)
        return SourceClip(name, "Lottie (images)", w, h, eachFrame { shrink(it, limit) }, delays, note)
    }

    /** Read each LED's brightness from the centre of its square in a Glyph Matrix Editor Lottie frame. */
    private fun sampleGrid(bmp: Bitmap, grid: LottieLedGrid, canvasWidth: Int): IntArray {
        val scale = bmp.width.toFloat() / canvasWidth
        val out = IntArray(grid.size * grid.size)
        for (r in 0 until grid.size) for (c in 0 until grid.size) {
            val x = (grid.centerX(c) * scale).toInt().coerceIn(0, bmp.width - 1)
            val y = (grid.centerY(r) * scale).toInt().coerceIn(0, bmp.height - 1)
            val p = bmp.getPixel(x, y)
            val v = MatrixConverter.luminance(p).roundToInt()
            out[r * grid.size + c] = if ((p ushr 24) < 128 || v <= grid.offLevel + 6) 0 else v.coerceIn(0, 255)
        }
        return out
    }

    // ---------------------------------------------------------------- GIF

    private fun decodeGif(bytes: ByteArray, name: String): SourceClip {
        val decoder = StandardGifDecoder(SimpleBitmapProvider)
        val status = decoder.read(bytes)
        if (status != GifDecoder.STATUS_OK && status != GifDecoder.STATUS_PARTIAL_DECODE) {
            throw ImportException("This GIF couldn't be read (error $status).")
        }
        val total = decoder.frameCount
        if (total <= 0) throw ImportException("This GIF has no frames.")
        val count = minOf(total, MAX_FRAMES)
        val limit = workSizeFor(count)
        val frames = ArrayList<Bitmap>(count)
        val delays = ArrayList<Int>(count)
        repeat(count) {
            decoder.advance()
            val delay = decoder.nextDelay
            val frame = decoder.nextFrame ?: return@repeat
            frames += shrink(frame, limit)
            delays += delay
        }
        val w = decoder.width
        val h = decoder.height
        decoder.clear()
        if (frames.isEmpty()) throw ImportException("This GIF has no readable frames.")
        val note = if (total > MAX_FRAMES) "Only the first $MAX_FRAMES of $total frames were imported." else null
        return SourceClip(name, "GIF", w, h, frames, delays, note)
    }

    // ---------------------------------------------------------------- still images

    private fun decodeStill(bytes: ByteArray, name: String, animatedWebp: Boolean): SourceClip {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw ImportException("Unsupported file. Use a GIF, PNG, JPG, WebP or Matrix Flow .json file.")
        }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= WORK_SIZE) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: throw ImportException("This image couldn't be read.")
        val note = if (animatedWebp) "Animated WebP isn't supported yet: only the first frame was imported." else null
        return SourceClip(name, "Image", bounds.outWidth, bounds.outHeight, listOf(shrink(bmp)), listOf(1000), note)
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Audit M8: longest side kept per frame, so all frames together stay within [FRAME_MEMORY_BUDGET].
     * 1 frame → 160 px; 400 frames → 100 px (enough for 13×13 even when zoomed in).
     */
    fun workSizeFor(frameCount: Int): Int {
        val perFrame = FRAME_MEMORY_BUDGET / (frameCount.coerceAtLeast(1) * 4L)
        return kotlin.math.sqrt(perFrame.toDouble()).toInt().coerceIn(MIN_WORK_SIZE, WORK_SIZE)
    }

    private const val FRAME_MEMORY_BUDGET = 16L * 1024 * 1024
    private const val MIN_WORK_SIZE = 64

    private fun shrink(src: Bitmap, limit: Int = WORK_SIZE): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= limit) return src.copy(Bitmap.Config.ARGB_8888, false)
        val scale = limit.toFloat() / longest
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun readBytes(context: Context, uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw ImportException("Couldn't open the file.")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buf)
                if (read < 0) break
                out.write(buf, 0, read)
                if (out.size() > MAX_FILE_BYTES) throw ImportException("File is too big (max 40 MB).")
            }
            return out.toByteArray()
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    } catch (t: Throwable) {
        uri.lastPathSegment
    }

    private fun isGif(b: ByteArray) = b.size > 6 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte()

    /**
     * Text file (JSON, pixel data, JS array)? Images and GIFs start with binary magic bytes,
     * so a printable start is a safe sign.
     */
    private fun isText(b: ByteArray): Boolean {
        var i = 0
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) i = 3 // UTF-8 BOM
        while (i < b.size && b[i].toInt().toChar().isWhitespace()) i++
        if (i >= b.size) return false
        val first = b[i].toInt().toChar()
        if (first !in "{[\"-0123456789clv") return false
        val probe = b.copyOfRange(i, minOf(b.size, i + 512))
        return probe.none { it.toInt() == 0 }
    }

    /** RIFF....WEBPVP8X with the animation flag set. */
    private fun isAnimatedWebp(b: ByteArray): Boolean =
        b.size > 21 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" &&
            String(b, 12, 4, Charsets.US_ASCII) == "VP8X" && (b[20].toInt() and 0x02) != 0

    private object SimpleBitmapProvider : GifDecoder.BitmapProvider {
        override fun obtain(width: Int, height: Int, config: Bitmap.Config): Bitmap = Bitmap.createBitmap(width, height, config)
        override fun release(bitmap: Bitmap) {} // let GC handle it; we copy every frame anyway
        override fun obtainByteArray(size: Int) = ByteArray(size)
        override fun release(bytes: ByteArray) {}
        override fun obtainIntArray(size: Int) = IntArray(size)
        override fun release(array: IntArray) {}
    }
}
