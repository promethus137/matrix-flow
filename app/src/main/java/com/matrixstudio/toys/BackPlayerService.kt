package com.matrixstudio.toys

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.matrixstudio.R
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.DiagLog
import com.matrixstudio.glyph.DeviceProfile
import com.matrixstudio.glyph.GlyphBridge
import com.matrixstudio.glyph.MatrixHandOff
import com.matrixstudio.ui.MainActivity
import com.matrixstudio.widget.MatrixWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * "Play on the back": shows one animation on the Glyph Matrix right now, whatever the phone is
 * doing (screen on, other apps open), not only as the always-on display. Runs as a foreground
 * service with a Stop button in its notification, until stopped or until its time is up.
 * Uses the app matrix (setAppMatrixFrame); the always-on toy is left as it is underneath.
 */
class BackPlayerService : Service() {

    data class Playing(val animationId: String, val name: String, val endsAtMs: Long)

    companion object {
        private const val CHANNEL = "back_player"
        private const val NOTIFICATION_ID = 7
        private const val EXTRA_ID = "id"
        private const val EXTRA_MINUTES = "minutes"
        private const val ACTION_STOP = "com.matrixstudio.STOP_BACK_PLAYER"

        /** Durations offered in the app; 0 = until stopped. */
        val DURATIONS_MIN = listOf(0, 5, 15, 60)

        private val _playing = MutableStateFlow<Playing?>(null)
        /** What is playing on the back right now (null = nothing). */
        val playing: StateFlow<Playing?> = _playing

        fun startIntent(context: Context, animationId: String, minutes: Int): Intent =
            Intent(context, BackPlayerService::class.java).putExtra(EXTRA_ID, animationId).putExtra(EXTRA_MINUTES, minutes)

        fun stopIntent(context: Context): Intent = Intent(context, BackPlayerService::class.java).setAction(ACTION_STOP)

        fun start(context: Context, animationId: String, minutes: Int) {
            context.startForegroundService(startIntent(context, animationId, minutes))
        }

        fun stop(context: Context) {
            context.startService(stopIntent(context))
        }
    }

    private lateinit var bridge: GlyphBridge
    private lateinit var thread: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope
    private var loop: Job? = null
    @Volatile private var ready = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        thread = Executors.newSingleThreadExecutor { r -> Thread(r, "glyph-BackPlayer") }.asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + thread)
        bridge = GlyphBridge(this, "BackPlayer")
        bridge.connect { ready = true }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish("stopped")
            return START_NOT_STICKY
        }
        val id = intent?.getStringExtra(EXTRA_ID)
        val anim = id?.let { AnimationStore.find(this, it) }
        if (anim == null) {
            // Must still enter the foreground once, then leave.
            startForeground(NOTIFICATION_ID, notification("Matrix Flow"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            finish("animation not found")
            return START_NOT_STICKY
        }
        val minutes = intent.getIntExtra(EXTRA_MINUTES, 0)
        val endsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        startForeground(NOTIFICATION_ID, notification(anim.name, endsAt), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        _playing.value = Playing(anim.id, anim.name, endsAt)
        AppPrefs.setWidgetAnimation(this, anim.id)
        MatrixWidget.refresh(this)
        // Always-on is off while something plays on the back (unless you had already turned it off).
        if (AppPrefs.aodOn(this)) AppPrefs.setAodOn(this, false, byBackPlayer = true)
        DiagLog.add(this, "[BackPlayer] playing '${anim.name}'" + if (minutes > 0) " for $minutes min" else " until stopped")

        loop?.cancel()
        loop = scope.launch {
            val shape = DeviceProfile.shape
            val count = anim.frameCountFor(shape).coerceAtLeast(1)
            var i = 0
            while (isActive) {
                if (endsAt > 0 && System.currentTimeMillis() >= endsAt) {
                    finish("time is up")
                    break
                }
                if (ready && bridge.isReady) {
                    val b = AppPrefs.ultimate(this@BackPlayerService).brightness.coerceIn(10, 100) / 100f
                    val frame = anim.frame(i, shape)
                    bridge.pushApp(if (b >= 0.999f) frame else IntArray(frame.size) { (frame[it] * b).roundToInt() })
                    delay(anim.delayFor(i).coerceIn(16, 2000))
                    i = (i + 1) % count
                } else {
                    delay(200) // still connecting to the Glyph service
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(why: String) {
        DiagLog.add(this, "[BackPlayer] $why")
        loop?.cancel()
        handBack()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Give the matrix back to the always-on display. */
    private fun handBack() {
        if (_playing.value == null) return
        _playing.value = null
        if (bridge.isReady) bridge.closeApp()
        if (AppPrefs.aodOffByBackPlayer(this)) AppPrefs.setAodOn(this, true)
        MatrixHandOff.released()
        MatrixWidget.refresh(this)
    }

    override fun onDestroy() {
        loop?.cancel()
        handBack()
        bridge.release(turnOff = false)
        scope.cancel()
        thread.close()
        super.onDestroy()
    }

    private fun notification(name: String, endsAtMs: Long = 0): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Playing on the back", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while an animation plays on the Glyph Matrix"
                    setShowBadge(false)
                },
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BackPlayerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_matrix)
            .setContentTitle("Playing on the back")
            .setContentText(name)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (endsAtMs > 0) setWhen(endsAtMs).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true)
            }
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }
}
