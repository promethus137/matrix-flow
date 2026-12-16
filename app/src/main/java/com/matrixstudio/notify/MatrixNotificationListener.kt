package com.matrixstudio.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.matrixstudio.core.ConvertOptions
import com.matrixstudio.core.MatrixConverter
import com.matrixstudio.core.MatrixShape
import com.matrixstudio.core.NotificationInfo
import com.matrixstudio.core.Preset
import com.matrixstudio.core.Presets
import com.matrixstudio.core.Sampling
import com.matrixstudio.core.Style
import com.matrixstudio.core.Subject
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.DiagLog
import com.matrixstudio.glyph.DeviceProfile
import com.matrixstudio.importer.ClipRenderer
import com.matrixstudio.importer.SourceClip

/** Song info for the Now playing / Album cover music styles. */
data class MediaInfo(
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val album: String = "",
    /** Song length, 0 if unknown. */
    val durationMs: Long = 0,
    /** Play position when this was read ([readAtElapsed], SystemClock.elapsedRealtime). */
    val positionMs: Long = 0,
    val readAtElapsed: Long = 0,
    val playing: Boolean = false,
    val speed: Float = 1f,
) {
    /** Where the song is now (moves on by itself while playing). */
    fun positionAt(nowElapsed: Long): Long =
        if (playing) positionMs + ((nowElapsed - readAtElapsed) * speed).toLong() else positionMs
}

/**
 * Shared between the notification listener and the Matrix Flow toy (same app process).
 * Only the latest notification is kept, and only what the matrix needs: app name and a 13×13 icon.
 * Message text is never read or stored.
 */
object NotificationHub {
    @Volatile
    var latest: NotificationInfo? = null

    /** Key of Nothing's running Glyph Timer notification, or null. Only the fact that it runs is kept. */
    @Volatile
    var systemTimerKey: String? = null

    val systemTimerRunning: Boolean get() = systemTimerKey != null

    /** Nothing's Glyph Timer (com.nothing.glyph) posts a silent ongoing notification while it counts down. */
    fun isSystemTimer(sbn: StatusBarNotification): Boolean =
        sbn.packageName == SYSTEM_GLYPH_PACKAGE && sbn.isOngoing &&
            (sbn.notification.channelId == "GlyphTimerNotification" || sbn.notification.category == Notification.CATEGORY_ALARM)

    const val SYSTEM_GLYPH_PACKAGE = "com.nothing.glyph"

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    private fun component(context: Context) = ComponentName(context, MatrixNotificationListener::class.java)

    /** Apps that are music players even if they don't say so to Android. */
    private val MUSIC_APPS = setOf(
        "com.spotify.music", "com.google.android.apps.youtube.music", "com.apple.android.music",
        "com.jio.media.jiobeats", "com.bsbportal.music", "com.gaana", "com.amazon.mp3",
        "com.soundcloud.android", "deezer.android.app", "com.aspiro.tidal", "com.maxmpz.audioplayer",
        "com.sec.android.app.music", "com.google.android.music", "com.miui.player", "in.krosbits.musicolet",
        "com.musicplayer.blackplayerfree", "com.kodarkooperativet.blackplayerex", "com.shaiban.audioplayer.mplayer",
        "com.awedea.nyx", "com.hiresmusic", "com.qobuz.music", "com.pandora.android", "com.anghami",
        "com.hungama.myplay.activity", "com.resso.android", "com.tidal.android",
    )

    /**
     * Is the sound playing right now from a music app? true / false, or null when we can't tell
     * (no notification access). Sound with no playing music-app session — games, video apps
     * (Instagram, YouTube, browsers…), ringtones — is false.
     */
    fun musicAppPlaying(context: Context): Boolean? {
        if (!hasAccess(context)) return null
        return try {
            val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
            val sessions = msm.getActiveSessions(component(context))
            sessions.any {
                val state = it.playbackState?.state
                (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) &&
                    isMusicApp(context, it.packageName)
            }
        } catch (t: Throwable) {
            null
        }
    }

    private val musicAppCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun isMusicApp(context: Context, pkg: String): Boolean = musicAppCache.getOrPut(pkg) {
        pkg in MUSIC_APPS || runCatching {
            context.packageManager.getApplicationInfo(pkg, 0).category == android.content.pm.ApplicationInfo.CATEGORY_AUDIO
        }.getOrDefault(false)
    }

    /** What's playing right now (needs notification access), or null. */
    fun nowPlaying(context: Context): MediaInfo? {
        if (!hasAccess(context)) return null
        return try {
            val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
            val sessions = msm.getActiveSessions(component(context))
            // Prefer a music app's session (a video playing elsewhere shouldn't hide the song).
            val live = sessions.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            val session = live.firstOrNull { isMusicApp(context, it.packageName) } ?: live.firstOrNull() ?: sessions.firstOrNull()
            val md = session?.metadata ?: return null
            val title = md.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
            val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            val state = session.playbackState
            val now = android.os.SystemClock.elapsedRealtime()
            val playing = state?.state == PlaybackState.STATE_PLAYING
            val speed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f
            val pos = when {
                state == null || state.position < 0 -> 0L
                playing && state.lastPositionUpdateTime > 0 -> state.position + ((now - state.lastPositionUpdateTime) * speed).toLong()
                else -> state.position
            }
            MediaInfo(
                title, artist, art,
                album = md.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
                durationMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
                positionMs = pos.coerceAtLeast(0), readAtElapsed = now, playing = playing, speed = speed,
            )
        } catch (t: Throwable) {
            null
        }
    }

    // Album cover → matrix, cached per track.
    private var coverKey: String? = null
    private var coverFrame: IntArray? = null

    fun coverFrame(info: MediaInfo, shape: MatrixShape): IntArray? {
        val art = info.art ?: return null
        val key = "${info.title}|${info.artist}|${art.width}x${art.height}"
        if (key == coverKey) return coverFrame
        val frame = runCatching {
            val small = Bitmap.createScaledBitmap(art, 128, 128, true)
            val clip = SourceClip("cover", "Cover", small.width, small.height, listOf(small), listOf(1000))
            val clipInfo = ClipRenderer.analyze(clip)
            ClipRenderer.render(clip, clipInfo, Presets.options(Preset.PHOTO, clipInfo, ConvertOptions()), shape).frames.first()
        }.getOrNull()
        coverKey = key
        coverFrame = frame
        return frame
    }
}

class MatrixNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        DiagLog.add(this, "[Notifications] access on")
        NotificationHub.systemTimerKey = runCatching { activeNotifications.orEmpty().firstOrNull { NotificationHub.isSystemTimer(it) }?.key }.getOrNull()
    }

    override fun onListenerDisconnected() {
        NotificationHub.systemTimerKey = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (NotificationHub.isSystemTimer(sbn)) {
            if (NotificationHub.systemTimerKey == null) DiagLog.add(this, "[Notifications] Nothing Glyph Timer started")
            NotificationHub.systemTimerKey = sbn.key
            return
        }
        if (!worthShowing(sbn, rankingMap)) return
        val settings = AppPrefs.ultimate(this)
        if (!settings.notificationsOn) return
        if (settings.notificationApps.isNotEmpty() && sbn.packageName !in settings.notificationApps) return

        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName.substringAfterLast('.'))
        val icon = runCatching { IconMatrix.fromNotification(this, sbn, DeviceProfile.shape) }.getOrNull()
        NotificationHub.latest = NotificationInfo(sbn.key, label, icon, System.currentTimeMillis())
        DiagLog.add(this, "[Notifications] notification shown") // no app names in the log (M6)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == NotificationHub.systemTimerKey) {
            NotificationHub.systemTimerKey = null
            DiagLog.add(this, "[Notifications] Nothing Glyph Timer ended")
        }
        val current = NotificationHub.latest ?: return
        if (current.key == sbn.key) NotificationHub.latest = current.copy(active = false)
    }

    /** Skip silent, ongoing, grouped-summary, media/progress/system notifications and our own. */
    private fun worthShowing(sbn: StatusBarNotification, rankingMap: RankingMap): Boolean {
        if (sbn.packageName == packageName) return false
        val n = sbn.notification
        if (sbn.isOngoing) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.category in setOf(
                Notification.CATEGORY_SERVICE, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_TRANSPORT,
                Notification.CATEGORY_SYSTEM, Notification.CATEGORY_CALL, Notification.CATEGORY_STATUS,
            )
        ) return false
        val ranking = Ranking()
        if (rankingMap.getRanking(sbn.key, ranking) && ranking.importance < NotificationManager.IMPORTANCE_DEFAULT) return false
        return true
    }
}

/** Notification small icons are white silhouettes: ideal for the matrix. */
object IconMatrix {
    fun fromNotification(context: Context, sbn: StatusBarNotification, shape: MatrixShape): IntArray? {
        val drawable = sbn.notification.smallIcon?.loadDrawable(context) ?: return null
        return silhouette(drawable, shape)
    }

    fun silhouette(drawable: Drawable, shape: MatrixShape): IntArray? {
        val n = shape.size
        val s = n * 8
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val d = drawable.mutate()
        d.setTint(Color.WHITE)
        val inset = s / 8 // keep the icon off the round edge
        d.setBounds(inset, inset, s - inset, s - inset)
        d.draw(canvas)
        val px = IntArray(s * s)
        bmp.getPixels(px, 0, s, 0, 0, s, s)
        bmp.recycle()
        val cells = MatrixConverter.measure(px, s, n, Sampling.BOLD)
        val frame = MatrixConverter.finish(
            cells, n, ConvertOptions(subject = Subject.SHAPE, style = Style.SHARP), null, shape.mask,
        )
        return frame.takeIf { f -> f.count { it > 0 } >= 6 }
    }
}
