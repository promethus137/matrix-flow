package com.matrixstudio.data

import android.content.Context
import com.matrixstudio.core.LrcParser
import com.matrixstudio.core.SongLyrics
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Time-synced lyrics from LRCLIB (lrclib.net, free and open, no account). Only the song's title,
 * artist, album and length are sent. Found lyrics are cached on the phone, so each song is looked up
 * once. Never blocks: the toy asks every frame and gets [State.Loading] until the answer arrives.
 */
object LyricsSource {

    sealed interface State {
        data object Loading : State
        data class Ready(val lyrics: SongLyrics) : State
        /** No synced lyrics for this song (or offline). */
        data object None : State
    }

    private const val API = "https://lrclib.net/api"
    private const val USER_AGENT = "MatrixFlow/0.7 (Android; Glyph Matrix lyrics)"
    private const val RETRY_NONE_MS = 30 * 60_000L

    private val memory = ConcurrentHashMap<String, State>()
    private val missedAt = ConcurrentHashMap<String, Long>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "lyrics").apply { isDaemon = true } }

    fun key(title: String, artist: String) = "${artist.trim().lowercase()}|${title.trim().lowercase()}"

    /** Current answer for this song; starts a lookup the first time it is asked. */
    fun lyricsFor(context: Context, title: String, artist: String, album: String, durationMs: Long): State {
        if (title.isBlank()) return State.None
        val k = key(title, artist)
        memory[k]?.let { st ->
            if (st != State.None || System.currentTimeMillis() - (missedAt[k] ?: 0) < RETRY_NONE_MS) return st
        }
        memory[k] = State.Loading
        val app = context.applicationContext
        worker.execute {
            val result = runCatching { load(app, k, title, artist, album, durationMs) }.getOrNull()
            if (result == null || result.isEmpty) {
                missedAt[k] = System.currentTimeMillis()
                memory[k] = State.None
                DiagLog.add(app, "[Lyrics] none found")
            } else {
                memory[k] = State.Ready(result)
                DiagLog.add(app, "[Lyrics] ${result.lines.size} lines")
            }
        }
        return State.Loading
    }

    private fun cacheFile(context: Context, k: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(k.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, "lyrics").apply { mkdirs() }, "$hash.lrc")
    }

    private fun load(context: Context, k: String, title: String, artist: String, album: String, durationMs: Long): SongLyrics? {
        val cached = cacheFile(context, k)
        if (cached.exists()) return LrcParser.parse(cached.readText())

        val seconds = durationMs / 1000
        val exact = buildString {
            append("$API/get?track_name=").append(enc(title)).append("&artist_name=").append(enc(artist))
            if (album.isNotBlank()) append("&album_name=").append(enc(album))
            if (seconds > 0) append("&duration=").append(seconds)
        }
        var lrc = get(exact)?.let { JSONObject(it).optString("syncedLyrics").takeIf { s -> s.isNotBlank() && s != "null" } }
        if (lrc == null) {
            // Looser search: same title and artist, closest length.
            val list = get("$API/search?track_name=${enc(title)}&artist_name=${enc(artist)}")?.let { JSONArray(it) }
            if (list != null) {
                lrc = (0 until list.length()).map { list.getJSONObject(it) }
                    .filter { it.optString("syncedLyrics").let { s -> s.isNotBlank() && s != "null" } }
                    .filter { seconds <= 0 || kotlin.math.abs(it.optDouble("duration", 0.0) - seconds) <= 4 }
                    .minByOrNull { if (seconds > 0) kotlin.math.abs(it.optDouble("duration", 0.0) - seconds) else 0.0 }
                    ?.optString("syncedLyrics")
            }
        }
        if (lrc.isNullOrBlank()) return null
        val parsed = LrcParser.parse(lrc)
        if (!parsed.isEmpty) runCatching { cached.writeText(lrc) }
        return parsed
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Body of a 200 response, null on 404 / errors. */
    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 6000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
