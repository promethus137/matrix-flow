package com.matrixstudio.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// =====================================================================================================
// Matrix Flow: settings → engine (which module wins right now) → renderer (draws it on 13×13).
// All pure Kotlin: the toy feeds real phone data in, the app feeds demo data in for previews.
// =====================================================================================================

enum class ClockStyle(val label: String) { DIGITAL("Digital"), RING("Ring"), ANALOG("Analog"), MINIMAL("Minimal"), BINARY("Binary") }

/**
 * SYSTEM = Nothing's own Glyph Timer (com.nothing.glyph): it draws its own animation, and Matrix Flow
 * steps aside while it runs. The others are drawn by Matrix Flow for timers started in this app.
 */
enum class TimerStyle(val label: String) { SYSTEM("Nothing Glyph Timer"), DIGITS("Digits"), RING("Ring"), SAND("Sand"), DOTS("Dots") }
enum class CallStyle(val label: String) { RIPPLES("Ripples"), GLOW("Glow"), BOUNCE("Bounce"), VOICE("Voice wave") }
enum class NotificationStyle(val label: String) { REVEAL("Reveal"), FLASH("Flash"), HALO("Halo"), NAME("App name") }
enum class ChargingStyle(val label: String) { LIQUID("Liquid"), RING("Ring"), PERCENT("Percent"), SPARKS("Sparks") }
enum class LowBatteryStyle(val label: String) { BATTERY("Battery"), RING("Ring"), PERCENT("Percent") }
enum class DndStyle(val label: String) { MOON("Moon"), SLEEPY("Sleepy Z's"), DIM_CLOCK("Dim clock"), OFF("Matrix off") }
enum class ChargingMode(val label: String) { WHILE_CHARGING("While charging"), ON_PLUG("10 s after plugging in") }
enum class NightMode(val label: String) { OFF("Matrix off"), DIM("Dim") }

/** How long a notification stays on the matrix. 0 = until it is dismissed / read. */
val NOTIFICATION_DURATIONS_S = listOf(5, 10, 30, 0)

/** Scenes whose built-in look can be swapped for an animation from the Library. */
enum class LookSlot(val label: String) {
    CALL("Call"), NOTIFICATION("Notification"), TIMER("Timer"), CHARGING("Charging"),
    MUSIC("Music"), LOW_BATTERY("Low battery"), DND("Do not disturb"),
}

data class UltimateSettings(
    val callsOn: Boolean = true,
    val callStyle: CallStyle = CallStyle.RIPPLES,
    val notificationStyle: NotificationStyle = NotificationStyle.REVEAL,
    val chargingStyle: ChargingStyle = ChargingStyle.LIQUID,
    val lowBatteryStyle: LowBatteryStyle = LowBatteryStyle.BATTERY,
    val dndStyle: DndStyle = DndStyle.MOON,
    val notificationsOn: Boolean = true,
    /** Seconds; 0 = until the notification is dismissed. */
    val notificationSeconds: Int = 10,
    /** Empty = every app that makes a sound or pops up; otherwise only these packages. */
    val notificationApps: Set<String> = emptySet(),
    val timerOn: Boolean = true,
    val timerStyle: TimerStyle = TimerStyle.SYSTEM,
    val chargingOn: Boolean = true,
    val chargingMode: ChargingMode = ChargingMode.WHILE_CHARGING,
    val musicOn: Boolean = true,
    /** Only music apps count as music (videos in Instagram, YouTube, browsers… don't). */
    val musicAppsOnly: Boolean = true,
    val lowBatteryOn: Boolean = true,
    val lowBatteryPercent: Int = 15,
    val dndOn: Boolean = false,
    val clockStyle: ClockStyle = ClockStyle.DIGITAL,
    /** 10..100 % for everything on the matrix. */
    val brightness: Int = 100,
    val nightOn: Boolean = false,
    /** Minutes after midnight. */
    val nightStart: Int = 23 * 60,
    val nightEnd: Int = 7 * 60,
    val nightMode: NightMode = NightMode.DIM,
    val nightAllowCalls: Boolean = true,
    /** Per scene: an animation id from the Library to play instead of the built-in look. */
    val customLooks: Map<LookSlot, String> = emptyMap(),
) {
    fun isNight(minuteOfDay: Int): Boolean {
        if (!nightOn || nightStart == nightEnd) return false
        return if (nightStart < nightEnd) minuteOfDay in nightStart until nightEnd
        else minuteOfDay >= nightStart || minuteOfDay < nightEnd
    }
}

/** A snapshot of the phone, taken by the toy about 30 times a second (cheap values only). */
data class AodInputs(
    val nowMs: Long,
    val minuteOfDay: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
    val ringing: Boolean = false,
    val inCall: Boolean = false,
    /** Latest notification that passed the filters, or null. */
    val notification: NotificationInfo? = null,
    /** Timer end time (epoch ms) or 0 when no timer. */
    val timerEndMs: Long = 0,
    val timerTotalMs: Long = 0,
    val charging: Boolean = false,
    /** When the charger was plugged in (epoch ms), 0 if unknown. */
    val pluggedAtMs: Long = 0,
    val batteryPercent: Int = 100,
    val musicActive: Boolean = false,
    /** Is the sound from a music app? null = can't tell (then any sound counts). */
    val musicFromMusicApp: Boolean? = null,
    val dnd: Boolean = false,
    /** When the current call was answered (epoch ms), 0 if not in a call / unknown. */
    val callStartMs: Long = 0,
    /** Nothing's own Glyph Timer is running (seen through its ongoing notification). */
    val systemTimerRunning: Boolean = false,
)

/** A notification already reduced to what the matrix needs. */
data class NotificationInfo(
    val key: String,
    val appLabel: String,
    /** size×size icon frame (0..255), or null to draw the app's first letter. */
    val icon: IntArray?,
    val postedAtMs: Long,
    /** False once the user dismissed it (only matters for "until read"). */
    val active: Boolean = true,
)

/** What the matrix should show. */
sealed interface Scene {
    data object Blank : Scene
    /** [elapsedMs]: how long the call has been going (0 while ringing or unknown). */
    data class Call(val ringing: Boolean, val elapsedMs: Long = 0) : Scene
    data class Notification(val info: NotificationInfo, val ageMs: Long) : Scene
    data class Timer(val remainingMs: Long, val totalMs: Long) : Scene
    data object TimerDone : Scene
    /** Nothing's Glyph Timer is running: Matrix Flow draws nothing so the system animation shows. */
    data object SystemTimer : Scene
    data class Charging(val percent: Int) : Scene
    data object Music : Scene
    data class LowBattery(val percent: Int) : Scene
    data object Dnd : Scene
    data object Normal : Scene

    val label: String
        get() = when (this) {
            Blank -> "Night (off)"
            is Call -> if (ringing) "Incoming call" else "In a call"
            is Notification -> "Notification"
            is Timer -> "Timer"
            TimerDone -> "Timer done"
            SystemTimer -> "Glyph Timer (Nothing)"
            is Charging -> "Charging"
            Music -> "Music"
            is LowBattery -> "Low battery"
            Dnd -> "Do Not Disturb"
            Normal -> "Normal"
        }
}

object UltimateEngine {
    const val TIMER_DONE_SHOW_MS = 10_000L
    const val ON_PLUG_SHOW_MS = 10_000L

    /** Highest-priority thing that is happening right now. */
    fun resolve(i: AodInputs, s: UltimateSettings): Scene {
        val night = s.isNight(i.minuteOfDay)
        val call = s.callsOn && (i.ringing || i.inCall)

        if (night && s.nightMode == NightMode.OFF && !(call && s.nightAllowCalls)) return Scene.Blank
        if (call) return Scene.Call(
            ringing = i.ringing,
            elapsedMs = if (!i.ringing && i.callStartMs > 0) (i.nowMs - i.callStartMs).coerceAtLeast(0) else 0,
        )

        i.notification?.let { n ->
            val age = i.nowMs - n.postedAtMs
            val showing = if (s.notificationSeconds == 0) n.active else age in 0 until s.notificationSeconds * 1000L
            if (s.notificationsOn && showing) return Scene.Notification(n, age)
        }

        if (s.timerOn && s.timerStyle == TimerStyle.SYSTEM && i.systemTimerRunning) return Scene.SystemTimer
        if (s.timerOn && i.timerEndMs > 0) {
            val left = i.timerEndMs - i.nowMs
            if (left > 0) return Scene.Timer(left, i.timerTotalMs.coerceAtLeast(left))
            if (-left < TIMER_DONE_SHOW_MS) return Scene.TimerDone
        }

        // Do Not Disturb means "keep it quiet": it outranks charging, music and low battery.
        if (s.dndOn && i.dnd) return Scene.Dnd

        if (s.chargingOn && i.charging) {
            val justPlugged = i.pluggedAtMs > 0 && i.nowMs - i.pluggedAtMs in 0 until ON_PLUG_SHOW_MS
            if (s.chargingMode == ChargingMode.WHILE_CHARGING || justPlugged) return Scene.Charging(i.batteryPercent)
        }

        if (s.musicOn && i.musicActive && !(s.musicAppsOnly && i.musicFromMusicApp == false)) return Scene.Music
        if (s.lowBatteryOn && !i.charging && i.batteryPercent <= s.lowBatteryPercent) return Scene.LowBattery(i.batteryPercent)
        return Scene.Normal
    }

    /** Overall brightness for this moment (settings × night dimming), 0..1. */
    fun brightness(i: AodInputs, s: UltimateSettings): Float {
        val base = s.brightness.coerceIn(10, 100) / 100f
        return if (s.isNight(i.minuteOfDay) && s.nightMode == NightMode.DIM) base * 0.25f else base
    }
}

