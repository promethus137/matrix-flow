package com.matrixstudio.data

import com.matrixstudio.widget.MatrixWidget
import android.content.Context
import android.util.Log
import com.matrixstudio.core.LookSlot
import com.matrixstudio.core.UltimateSettings
import com.matrixstudio.core.VisualizerStyle
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** User choices shared between the app screen and the Glyph Toy services. */
object AppPrefs {
    private const val FILE = "matrix_studio"
    private const val KEY_ACTIVE_ANIMATION = "active_animation"

    fun activeAnimationId(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_ACTIVE_ANIMATION, null)

    fun setActiveAnimationId(context: Context, id: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACTIVE_ANIMATION, id).apply()
    }


    private const val KEY_IDLE_MODE = "ultimate_idle_mode"

    /** What Matrix Flow shows when there is no call and no music. */
    fun idleMode(context: Context): IdleMode =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_IDLE_MODE, null)
            ?.let { runCatching { IdleMode.valueOf(it) }.getOrNull() } ?: IdleMode.CLOCK

    fun setIdleMode(context: Context, mode: IdleMode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_IDLE_MODE, mode.name).apply()
        MatrixWidget.refresh(context)
    }

    /**
     * "Put this animation on the AOD": it becomes the animation of the Animations toy AND
     * what Matrix Flow shows at normal times, so it appears whichever toy is selected.
     */
    fun playOnAod(context: Context, animationId: String) {
        setActiveAnimationId(context, animationId)
        setIdleMode(context, IdleMode.ANIMATION)
    }

    private const val KEY_VISUALIZER_STYLE = "visualizer_style"

    fun visualizerStyle(context: Context): VisualizerStyle =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_VISUALIZER_STYLE, null)
            ?.let { if (it == "LYRICS_2") "LYRICS" else it } // 0.7.0's two-row lyrics were removed
            ?.let { runCatching { VisualizerStyle.valueOf(it) }.getOrNull() } ?: VisualizerStyle.BARS

    fun setVisualizerStyle(context: Context, style: VisualizerStyle) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_VISUALIZER_STYLE, style.name).apply()
    }

    // ------------------------------------------------------------------ Matrix Flow settings

    private const val KEY_FULL_LED = "full_led_range"

    /** Use the LEDs' full brightness range (0..4095). Off = the old, much dimmer output. */
    fun fullLedRange(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_FULL_LED, true)

    fun setFullLedRange(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_FULL_LED, on).apply()
    }

    private const val KEY_AOD_ON = "aod_on"

    /** Always-on display on/off. Off: the always-on toys keep the back dark (also while something plays on the back). */
    fun aodOn(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_AOD_ON, true)

    /** [byBackPlayer]: switched off only because something plays on the back (turned on again when it stops). */
    fun setAodOn(context: Context, on: Boolean, byBackPlayer: Boolean = false) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AOD_ON, on).putBoolean(KEY_AOD_OFF_BY_BACK, !on && byBackPlayer).apply()
        MatrixWidget.refresh(context)
    }

    fun aodOffByBackPlayer(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_AOD_OFF_BY_BACK, false)

    private const val KEY_AOD_OFF_BY_BACK = "aod_off_by_back"

    private const val KEY_BACK_MINUTES = "back_play_minutes"

    /** "Play on the back" duration in minutes; 0 = until stopped. */
    fun backMinutes(context: Context): Int =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY_BACK_MINUTES, 0)

    fun setBackMinutes(context: Context, minutes: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(KEY_BACK_MINUTES, minutes).apply()
    }

    private const val KEY_ULTIMATE = "ultimate_settings"

    fun ultimate(context: Context): UltimateSettings {
        val raw = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_ULTIMATE, null)
            ?: return UltimateSettings()
        return runCatching {
            val o = JSONObject(raw)
            val d = UltimateSettings()
            UltimateSettings(
                callsOn = o.optBoolean("callsOn", d.callsOn),
                notificationsOn = o.optBoolean("notificationsOn", d.notificationsOn),
                notificationSeconds = o.optInt("notificationSeconds", d.notificationSeconds),
                notificationApps = o.optJSONArray("notificationApps")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: d.notificationApps,
                timerOn = o.optBoolean("timerOn", d.timerOn),
                // "timerStyle2": 0.4.0 made Nothing's Glyph Timer the default, so older saved choices are reset once.
                timerStyle = enumOr(o.optString("timerStyle2"), d.timerStyle),
                callStyle = enumOr(o.optString("callStyle"), d.callStyle),
                notificationStyle = enumOr(o.optString("notificationStyle"), d.notificationStyle),
                chargingStyle = enumOr(o.optString("chargingStyle"), d.chargingStyle),
                lowBatteryStyle = enumOr(o.optString("lowBatteryStyle"), d.lowBatteryStyle),
                dndStyle = enumOr(o.optString("dndStyle"), d.dndStyle),
                chargingOn = o.optBoolean("chargingOn", d.chargingOn),
                // "chargingMode2": 0.8.1 made "While charging" the default, so the old saved default is reset once.
                chargingMode = enumOr(o.optString("chargingMode2"), d.chargingMode),
                musicOn = o.optBoolean("musicOn", d.musicOn),
                musicAppsOnly = o.optBoolean("musicAppsOnly", d.musicAppsOnly),
                lowBatteryOn = o.optBoolean("lowBatteryOn", d.lowBatteryOn),
                lowBatteryPercent = o.optInt("lowBatteryPercent", d.lowBatteryPercent),
                dndOn = o.optBoolean("dndOn", d.dndOn),
                clockStyle = enumOr(o.optString("clockStyle"), d.clockStyle),
                brightness = o.optInt("brightness", d.brightness),
                nightOn = o.optBoolean("nightOn", d.nightOn),
                nightStart = o.optInt("nightStart", d.nightStart),
                nightEnd = o.optInt("nightEnd", d.nightEnd),
                nightMode = enumOr(o.optString("nightMode"), d.nightMode),
                nightAllowCalls = o.optBoolean("nightAllowCalls", d.nightAllowCalls),
                customLooks = o.optJSONObject("customLooks")?.let { j ->
                    LookSlot.entries.mapNotNull { slot -> j.optString(slot.name).takeIf { it.isNotBlank() }?.let { slot to it } }.toMap()
                } ?: d.customLooks,
            )
        }.getOrDefault(UltimateSettings())
    }

    fun setUltimate(context: Context, s: UltimateSettings) {
        val o = JSONObject()
            .put("callsOn", s.callsOn).put("notificationsOn", s.notificationsOn)
            .put("notificationSeconds", s.notificationSeconds)
            .put("notificationApps", JSONArray(s.notificationApps.toList()))
            .put("timerOn", s.timerOn).put("timerStyle2", s.timerStyle.name)
            .put("callStyle", s.callStyle.name).put("notificationStyle", s.notificationStyle.name)
            .put("chargingStyle", s.chargingStyle.name).put("lowBatteryStyle", s.lowBatteryStyle.name).put("dndStyle", s.dndStyle.name)
            .put("chargingOn", s.chargingOn).put("chargingMode2", s.chargingMode.name)
            .put("musicOn", s.musicOn).put("musicAppsOnly", s.musicAppsOnly).put("lowBatteryOn", s.lowBatteryOn).put("lowBatteryPercent", s.lowBatteryPercent)
            .put("dndOn", s.dndOn).put("clockStyle", s.clockStyle.name).put("brightness", s.brightness)
            .put("nightOn", s.nightOn).put("nightStart", s.nightStart).put("nightEnd", s.nightEnd)
            .put("nightMode", s.nightMode.name).put("nightAllowCalls", s.nightAllowCalls)
            .put("customLooks", JSONObject().apply { s.customLooks.forEach { (slot, id) -> put(slot.name, id) } })
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_ULTIMATE, o.toString()).apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        runCatching { enumValueOf<E>(name!!) }.getOrDefault(fallback)

    // ------------------------------------------------------------------ timer (shown by Matrix Flow)

    private const val KEY_TIMER_END = "timer_end"
    private const val KEY_TIMER_TOTAL = "timer_total"

    /** (end time epoch ms, total ms); end = 0 when no timer. */
    fun timer(context: Context): Pair<Long, Long> {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return p.getLong(KEY_TIMER_END, 0L) to p.getLong(KEY_TIMER_TOTAL, 0L)
    }

    fun startTimer(context: Context, durationMs: Long) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putLong(KEY_TIMER_END, System.currentTimeMillis() + durationMs)
            .putLong(KEY_TIMER_TOTAL, durationMs).apply()
    }

    fun stopTimer(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putLong(KEY_TIMER_END, 0L).putLong(KEY_TIMER_TOTAL, 0L).apply()
    }

    private const val KEY_FAVORITES = "favorites"

    fun favorites(context: Context): Set<String> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getStringSet(KEY_FAVORITES, emptySet()).orEmpty().toSet()

    fun setFavorite(context: Context, id: String, favorite: Boolean) {
        val next = favorites(context).toMutableSet().apply { if (favorite) add(id) else remove(id) }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putStringSet(KEY_FAVORITES, next).apply()
        MatrixWidget.refresh(context)
    }

    // ------------------------------------------------------------------ home-screen widget

    private const val KEY_WIDGET_ANIM = "widget_animation"
    private const val KEY_FLOW_SCENE = "flow_scene"

    /** The animation the widget's ▶ plays (stepped with ◀ / ▶▶). */
    fun widgetAnimation(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_WIDGET_ANIM, null)

    fun setWidgetAnimation(context: Context, id: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_WIDGET_ANIM, id).apply()
    }

    /** What Matrix Flow is showing right now ("Music", "Charging" …), for the widget. */
    fun flowScene(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_FLOW_SCENE, null)

    fun setFlowScene(context: Context, label: String?) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_FLOW_SCENE, label).apply()
        MatrixWidget.refresh(context)
    }

    private const val KEY_BOUND_TOY = "bound_toy"
    private const val KEY_TOY_HEARTBEAT = "bound_toy_heartbeat"
    private const val HEARTBEAT_STALE_MS = 3 * 60_000L

    /** Set by the toy services while bound (same process as the app). */
    @Volatile
    private var liveToy: String? = null

    /**
     * Which of our toys is active right now (null = none of ours). Audit L3: a saved name alone
     * went stale after process death; now it's the running toy itself, or a saved name only
     * while its heartbeat (written about once a minute by a drawing toy) is fresh.
     */
    fun boundToy(context: Context): String? {
        liveToy?.let { return it }
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val beat = p.getLong(KEY_TOY_HEARTBEAT, 0L)
        return if (System.currentTimeMillis() - beat < HEARTBEAT_STALE_MS) p.getString(KEY_BOUND_TOY, null) else null
    }

    fun setBoundToy(context: Context, toy: String?) {
        liveToy = toy
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_BOUND_TOY, toy)
            .putLong(KEY_TOY_HEARTBEAT, if (toy != null) System.currentTimeMillis() else 0L)
            .apply()
    }

    /** Called by a toy that is still drawing (rate-limited by the caller). */
    fun toyHeartbeat(context: Context, toy: String) {
        liveToy = toy
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_BOUND_TOY, toy)
            .putLong(KEY_TOY_HEARTBEAT, System.currentTimeMillis())
            .apply()
    }
}

enum class IdleMode(val label: String) {
    CLOCK("Clock"),
    ANIMATION("My animation"),
    /** The back stays dark at normal times; calls, notifications, music… still show. */
    NOTHING("Nothing"),
}

/**
 * On-device diagnostics log, shown in Settings › Diagnostics. Keeps the last [MAX] lines.
 *
 * Audit M6: everyday events are only recorded while diagnostics are on (default: on in debug
 * builds, off in release; switch in Settings). [important] lines (errors) are always kept.
 * Logcat output only happens in debug builds. Never put notification content or app names here.
 */
object DiagLog {
    private const val FILE = "diag_log"
    private const val KEY = "lines"
    private const val KEY_ENABLED = "enabled"
    private const val MAX = 150
    private const val TAG = "MatrixStudio"
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun debuggable(context: Context) =
        context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, debuggable(context))

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    @Synchronized
    fun add(context: Context, message: String, important: Boolean = false) {
        if (!important && !isEnabled(context)) return
        if (debuggable(context)) Log.d(TAG, message)
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val lines = prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }.toMutableList()
        lines.add("${time.format(Date())}  $message")
        prefs.edit().putString(KEY, lines.takeLast(MAX).joinToString("\n")).apply()
    }

    fun read(context: Context): List<String> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .lines().filter { it.isNotBlank() }.reversed()

    fun clear(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
