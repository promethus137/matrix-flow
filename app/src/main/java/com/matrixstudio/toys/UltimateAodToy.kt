package com.matrixstudio.toys

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.BatteryManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.matrixstudio.core.AodInputs
import com.matrixstudio.core.Scene
import com.matrixstudio.core.LookSlot
import com.matrixstudio.core.LyricsRenderer
import com.matrixstudio.core.SongLyrics
import com.matrixstudio.data.LyricsSource
import android.os.SystemClock
import com.matrixstudio.core.SceneRenderer
import com.matrixstudio.core.UltimateEngine
import com.matrixstudio.core.UltimateSettings
import com.matrixstudio.core.VisualizerRenderer
import com.matrixstudio.core.VisualizerStyle
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.IdleMode
import com.matrixstudio.glyph.GlyphToyService
import com.matrixstudio.notify.MediaInfo
import com.matrixstudio.notify.NotificationHub
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Matrix Flow (runs on the toy's own render thread, see GlyphToyService): every frame, take a snapshot of the phone, ask [UltimateEngine] which module wins
 * (call › notification › timer › charging › music › low battery › DND › normal), draw it with
 * [SceneRenderer] and apply brightness / night dimming.
 */
class UltimateAodToy : GlyphToyService("UltimateAOD") {

    private var loop: Job? = null

    /** Written by the call listener (main thread), read by the render thread. */
    @Volatile
    private var callState = TelephonyManager.CALL_STATE_IDLE

    @Volatile
    private var callStartMs = 0L
    private var telephonyCallback: TelephonyCallback? = null
    private var lastLabel: String? = null

    private val audio: AudioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val battery: BatteryManager by lazy { getSystemService(Context.BATTERY_SERVICE) as BatteryManager }
    private val notifications: NotificationManager by lazy { getSystemService(NotificationManager::class.java) }
    private val audioTap by lazy { AudioTap(this, shape.size) }

    // Slow-changing values, refreshed about once a second.
    private var settings = UltimateSettings()
    private var idleMode = IdleMode.CLOCK
    private var style = VisualizerStyle.BARS
    private var batteryPercent = 100
    private var charging = false
    private var pluggedAtMs = 0L
    private var dnd = false
    private var media: MediaInfo? = null
    private var musicFromApp: Boolean? = null
    private var musicCheckedAt = 0L
    private var slowAt = 0L

    override fun onMatrixReady() {
        startCallMonitor()
        loop?.cancel()
        loop = scope.launch {
            var tick = 0
            var idleFrame = 0
            var idleAnimId: String? = null
            var lookFrame = 0
            var lookAnimId: String? = null
            var firstBatteryRead = true
            while (isActive) {
                var wait = 1000L
                guardFrame { // C1: a failing frame is skipped, never crashes the app
                val now = System.currentTimeMillis()
                if (now - slowAt >= 1000) {
                    slowAt = now
                    settings = AppPrefs.ultimate(this@UltimateAodToy)
                    idleMode = AppPrefs.idleMode(this@UltimateAodToy)
                    style = AppPrefs.visualizerStyle(this@UltimateAodToy)
                    batteryPercent = readBatteryPercent() ?: batteryPercent // M4: keep last good value
                    // Cable in = charging, even when the battery is paused (full, or 80% protection).
                    val nowCharging = isPluggedIn() ?: battery.isCharging
                    // Just plugged in, or Matrix Flow just started while plugged in: show the charging scene now.
                    if (nowCharging && (!charging || firstBatteryRead)) pluggedAtMs = now
                    charging = nowCharging
                    firstBatteryRead = false
                    dnd = notifications.currentInterruptionFilter.let {
                        it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
                    }
                    if (!style.usesAudio) media = NotificationHub.nowPlaying(this@UltimateAodToy)
                }

                // Which app the sound comes from: checked as soon as sound starts, then once a second.
                val soundOn = audio.isMusicActive
                if (!soundOn) {
                    musicFromApp = null
                    musicCheckedAt = 0L
                } else if (musicCheckedAt == 0L || now - musicCheckedAt >= 1000) {
                    musicFromApp = NotificationHub.musicAppPlaying(this@UltimateAodToy)
                    musicCheckedAt = now
                }

                val cal = Calendar.getInstance()
                val (timerEnd, timerTotal) = AppPrefs.timer(this@UltimateAodToy)
                val inputs = AodInputs(
                    nowMs = now,
                    minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE),
                    hour = cal.get(Calendar.HOUR_OF_DAY),
                    minute = cal.get(Calendar.MINUTE),
                    second = cal.get(Calendar.SECOND),
                    ringing = callState == TelephonyManager.CALL_STATE_RINGING,
                    inCall = callState == TelephonyManager.CALL_STATE_OFFHOOK,
                    notification = NotificationHub.latest,
                    timerEndMs = timerEnd,
                    timerTotalMs = timerTotal,
                    charging = charging,
                    pluggedAtMs = pluggedAtMs,
                    batteryPercent = batteryPercent,
                    musicActive = soundOn,
                    musicFromMusicApp = musicFromApp,
                    dnd = dnd,
                    callStartMs = callStartMs,
                    systemTimerRunning = NotificationHub.systemTimerRunning,
                )
                val scene = UltimateEngine.resolve(inputs, settings)
                val label = when {
                    scene == Scene.Normal && idleMode == IdleMode.ANIMATION -> "Normal (my animation)"
                    scene == Scene.Normal && idleMode == IdleMode.NOTHING -> "Normal (dark)"
                    else -> scene.label
                }
                if (label != lastLabel) {
                    log("→ $label")
                    lastLabel = label
                    AppPrefs.setFlowScene(this@UltimateAodToy, label) // shown on the home-screen widget
                }
                if (scene != Scene.Music && audioTap.isRunning) audioTap.stop()

                // A scene can use an animation from the Library instead of its built-in look.
                val slot = when (scene) {
                    is Scene.Call -> LookSlot.CALL
                    is Scene.Notification -> LookSlot.NOTIFICATION
                    is Scene.Timer, Scene.TimerDone -> LookSlot.TIMER
                    Scene.Music -> LookSlot.MUSIC
                    is Scene.Charging -> LookSlot.CHARGING
                    is Scene.LowBattery -> LookSlot.LOW_BATTERY
                    Scene.Dnd -> LookSlot.DND
                    else -> null
                }
                val look = slot?.let { AnimationStore.find(this@UltimateAodToy, settings.customLooks[it]) }
                if (look?.id != lookAnimId) {
                    lookAnimId = look?.id
                    lookFrame = 0
                }

                // Draw the scene; each branch also says how long to wait before the next frame.
                val frame: IntArray? = if (look != null) {
                    val index = lookFrame % look.frameCountFor(shape)
                    lookFrame = index + 1
                    wait = look.delayFor(index).coerceIn(16, 1000)
                    look.frame(index, shape)
                } else when (scene) {
                    Scene.Blank -> { wait = 1000; shape.blank() }
                    is Scene.Call -> { wait = 80; SceneRenderer.call(settings.callStyle, scene.ringing, tick, shape, scene.elapsedMs) }
                    is Scene.Notification -> { wait = 80; SceneRenderer.notification(scene.info, scene.ageMs, shape, settings.notificationStyle) }
                    // Nothing's Glyph Timer owns the matrix: push nothing until it ends.
                    Scene.SystemTimer -> { wait = 500; forgetLastFrame(); null }
                    is Scene.Timer -> { wait = 250; SceneRenderer.timer(scene.remainingMs, scene.totalMs, settings.timerStyle, shape) }
                    Scene.TimerDone -> { wait = 80; SceneRenderer.timerDone(tick, shape) }
                    is Scene.Charging -> { wait = 80; SceneRenderer.charging(scene.percent, tick, shape, settings.chargingStyle) }
                    is Scene.LowBattery -> { wait = 150; SceneRenderer.lowBattery(scene.percent, tick, shape, settings.lowBatteryStyle) }
                    Scene.Dnd -> { wait = 120; SceneRenderer.dnd(tick, shape, settings.dndStyle, inputs.hour, inputs.minute) }
                    Scene.Music -> {
                        val m = media
                        when {
                            style == VisualizerStyle.COVER && m != null && NotificationHub.coverFrame(m, shape) != null -> {
                                wait = 500; NotificationHub.coverFrame(m, shape)!!
                            }
                            style.isLyrics && m != null && m.title.isNotBlank() -> {
                                wait = 40 // smooth scrolling, even for fast lines
                                val found = LyricsSource.lyricsFor(this@UltimateAodToy, m.title, m.artist, m.album, m.durationMs)
                                val lyrics = (found as? LyricsSource.State.Ready)?.lyrics ?: SongLyrics(emptyList())
                                val pos = m.positionAt(SystemClock.elapsedRealtime())
                                LyricsRenderer.render(lyrics, pos, m.durationMs, tick, shape, title = m.title, artist = m.artist)
                            }
                            !style.usesAudio && m != null && m.title.isNotBlank() -> {
                                wait = 110
                                SceneRenderer.scrollText(listOf(m.title, m.artist).filter { it.isNotBlank() }.joinToString(" - "), tick, shape)
                            }
                            else -> {
                                // Spectrum styles (or track info unavailable): real visualizer, else placeholder bars.
                                val levels = if (audioTap.start()) audioTap.levels() else null
                                val drawStyle = if (style.usesAudio) style else VisualizerStyle.BARS
                                if (levels != null) {
                                    wait = 33
                                    VisualizerRenderer.render(drawStyle, levels, shape, audioTap.peaks(), tick)
                                } else {
                                    // No audio access: same look, driven by a gentle made-up rhythm.
                                    wait = 80
                                    VisualizerRenderer.render(drawStyle, VisualizerRenderer.demoLevels(shape.size, tick), shape, VisualizerRenderer.demoPeaks(shape.size, tick), tick)
                                }
                            }
                        }
                    }
                    Scene.Normal -> {
                        if (idleMode == IdleMode.NOTHING) {
                            wait = 1000
                            shape.blank() // dark until something happens
                        } else if (idleMode == IdleMode.ANIMATION) {
                            val anim = AnimationStore.byId(this@UltimateAodToy, AppPrefs.activeAnimationId(this@UltimateAodToy))
                            if (anim.id != idleAnimId) {
                                idleAnimId = anim.id
                                idleFrame = 0
                            }
                            val index = idleFrame % anim.frameCountFor(shape)
                            idleFrame = index + 1
                            wait = anim.delayFor(index).coerceAtMost(1000)
                            anim.frame(index, shape)
                        } else {
                            wait = 1000
                            SceneRenderer.clock(settings.clockStyle, inputs.hour, inputs.minute, inputs.second, shape)
                        }
                    }
                }
                val b = UltimateEngine.brightness(inputs, settings)
                if (frame != null) show(if (b >= 0.999f) frame else IntArray(frame.size) { (frame[it] * b).roundToInt() })
                tick++
                }
                delay(wait)
            }
        }
    }

    /**
     * Audit M4: BATTERY_PROPERTY_CAPACITY can return Int.MIN_VALUE (unsupported), which used to
     * become 0 % and show "Low battery" forever. Fall back to the sticky battery broadcast,
     * and return null (keep the last value) if neither gives a real percentage.
     */
    /** Is a charger connected (AC, USB or wireless)? null if Android doesn't say. */
    private fun isPluggedIn(): Boolean? {
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
        return if (plugged < 0) null else plugged != 0
    }

    private fun readBatteryPercent(): Int? {
        val direct = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (direct in 0..100) return direct
        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
    }

    override fun onAodTick() {
        if (loop?.isActive != true) {
            log("loop had stopped: restarting")
            onMatrixReady()
        }
    }

    private fun startCallMonitor() {
        if (telephonyCallback != null) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            log("phone permission not granted: call icon off (grant it in the app)")
            return
        }
        val tm = getSystemService(TelephonyManager::class.java) ?: return
        val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                // Remember when the call was answered, for the in-call timer.
                if (state == TelephonyManager.CALL_STATE_OFFHOOK && callState != TelephonyManager.CALL_STATE_OFFHOOK) {
                    callStartMs = System.currentTimeMillis()
                }
                if (state == TelephonyManager.CALL_STATE_IDLE) callStartMs = 0L
                callState = state
            }
        }
        try {
            tm.registerTelephonyCallback(mainExecutor, cb)
            telephonyCallback = cb
            log("call monitor on")
        } catch (t: Throwable) {
            log("call monitor failed: ${t.message}")
        }
    }

    override fun onToyStopped() {
        loop?.cancel()
        telephonyCallback?.let { getSystemService(TelephonyManager::class.java)?.unregisterTelephonyCallback(it) }
        telephonyCallback = null
        lastLabel = null
        audioTap.stop()
    }
}
