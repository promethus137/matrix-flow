package com.matrixstudio.data

import android.content.Context
import android.util.Base64
import com.matrixstudio.core.AnimationLibrary
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.core.StoredAnimation
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Matrix Studio animation file (.json), also used for sharing:
 * {
 *   "format": "matrixstudio.animation", "version": 1,
 *   "name": "Heart", "size": 13, "createdAt": 1764200000000,
 *   "delays": [100, 100, ...],          // ms per frame
 *   "frames": ["<base64 of size*size bytes>", ...]   // brightness 0..255 per LED, row-major
 * }
 */
object AnimationCodec {
    const val FORMAT = "matrixstudio.animation"
    const val VERSION = 1

    fun encode(a: StoredAnimation): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("id", a.id)
        put("name", a.name)
        put("size", a.size)
        put("createdAt", a.createdAt)
        put("delays", JSONArray().apply { a.delays.forEach { put(it) } })
        put("frames", JSONArray().apply { a.frames.forEach { put(Base64.encodeToString(it, Base64.NO_WRAP)) } })
    }.toString()

    fun decode(text: String, fallbackId: String): StoredAnimation {
        val o = JSONObject(text)
        require(o.optString("format") == FORMAT) { "not a Matrix Flow file" }
        val size = o.getInt("size")
        require(size in 5..64) { "bad size $size" }
        val frameArr = o.getJSONArray("frames")
        val frames = (0 until frameArr.length()).map { i ->
            Base64.decode(frameArr.getString(i), Base64.NO_WRAP).also {
                require(it.size == size * size) { "frame $i has ${it.size} bytes, expected ${size * size}" }
            }
        }
        require(frames.isNotEmpty()) { "no frames" }
        val delayArr = o.optJSONArray("delays")
        val delays = IntArray(frames.size) { i -> delayArr?.optInt(i, 100) ?: 100 }
        return StoredAnimation(
            id = o.optString("id").ifBlank { fallbackId },
            name = o.optString("name", "Imported"),
            size = size,
            frames = frames,
            delays = delays,
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        )
    }
}

/**
 * Saved animations live in app storage (files/animations/<id>.json).
 * The app screen and the Glyph Toys run in the same process, so one in-memory cache serves both.
 */
object AnimationStore {
    private var cache: List<StoredAnimation>? = null

    private fun dir(context: Context) = File(context.filesDir, "animations").apply { mkdirs() }

    @Synchronized
    fun imported(context: Context): List<StoredAnimation> {
        cache?.let { return it }
        val loaded = dir(context).listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { f ->
            try {
                AnimationCodec.decode(f.readText(), fallbackId = f.nameWithoutExtension)
            } catch (t: Throwable) {
                DiagLog.add(context, "[Store] skipped broken file ${f.name}: ${t.message}")
                null
            }
        }.sortedByDescending { it.createdAt }
        cache = loaded
        return loaded
    }

    /** For the Library: imported first (newest first), then built-ins; test patterns only with diagnostics on. */
    fun all(context: Context): List<MatrixAnimation> =
        imported(context) + AnimationLibrary.showcase + (if (DiagLog.isEnabled(context)) AnimationLibrary.diagnostics else emptyList())

    /** The animation with this id, or null if it was deleted (no fallback). */
    fun find(context: Context, id: String?): MatrixAnimation? =
        if (id == null) null else imported(context).firstOrNull { it.id == id } ?: AnimationLibrary.all.firstOrNull { it.id == id }

    /** Any playable animation by id, including hidden test patterns. */
    fun byId(context: Context, id: String?): MatrixAnimation =
        imported(context).firstOrNull { it.id == id } ?: AnimationLibrary.byId(id)

    @Synchronized
    fun save(context: Context, animation: StoredAnimation) {
        val target = File(dir(context), "${animation.id}.json")
        val tmp = File(dir(context), "${animation.id}.json.tmp")
        tmp.writeText(AnimationCodec.encode(animation))
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
        cache = null
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        File(dir(context), "$id.json").delete()
        cache = null
    }
}
