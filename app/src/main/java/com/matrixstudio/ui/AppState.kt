package com.matrixstudio.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.matrixstudio.core.AnimationLibrary
import com.matrixstudio.core.GlyphExport
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.core.StoredAnimation
import com.matrixstudio.core.UltimateSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.matrixstudio.core.VisualizerStyle
import com.matrixstudio.notify.MatrixNotificationListener
import com.matrixstudio.notify.NotificationHub
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.toys.BackPlayerService
import com.matrixstudio.data.DiagLog
import com.matrixstudio.data.IdleMode
import com.matrixstudio.glyph.DeviceProfile
import com.matrixstudio.glyph.GlyphBridge

/** What the app itself is showing on the matrix right now (only while the app is open). */
sealed interface MatrixPreview {
    /** Mirror the selected animation on the back. */
    data object Live : MatrixPreview

    /** A few seconds of one Matrix Flow module, so it can be checked without a real call / song. */
    data class Module(val module: AodModule) : MatrixPreview
}

enum class AodModule { CALL, NOTIFICATION, TIMER, CHARGING, MUSIC, LOW_BATTERY, DND, NORMAL }

/** Toy names as the toy services report them (see GlyphToyService). */
object ToyIds {
    const val ANIMATIONS = "Animations"
    const val ULTIMATE = "UltimateAOD"
}

/**
 * Everything the screens share. Plain class with Compose state, created once in [AppRoot].
 * The toy services read the same values from [AppPrefs] / [AnimationStore].
 */
class AppState(private val context: Context) {
    val shape = DeviceProfile.shape
    val bridge = GlyphBridge(context, "App")

    /** Bumped whenever the saved library changes, so lists re-read [AnimationStore]. */
    var libraryVersion by mutableIntStateOf(0)
        private set

    var activeId by mutableStateOf(AppPrefs.activeAnimationId(context) ?: AnimationLibrary.RING_PULSE.id)
        private set
    var idleMode by mutableStateOf(AppPrefs.idleMode(context))
        private set
    var visualizerStyle by mutableStateOf(AppPrefs.visualizerStyle(context))
        private set
    var favorites by mutableStateOf(AppPrefs.favorites(context))
        private set
    var boundToy by mutableStateOf(AppPrefs.boundToy(context))
        private set
    var phoneGranted by mutableStateOf(granted(Manifest.permission.READ_PHONE_STATE))
        private set
    var audioGranted by mutableStateOf(granted(Manifest.permission.RECORD_AUDIO))
        private set
    var connected by mutableStateOf(false)
        private set
    var logLines by mutableStateOf(DiagLog.read(context))
        private set
    var matrixPreview by mutableStateOf<MatrixPreview?>(null)

    // ------------------------------------------------------------------ Matrix Flow (Round B)

    var ultimate by mutableStateOf(AppPrefs.ultimate(context))
        private set
    var notificationAccess by mutableStateOf(NotificationHub.hasAccess(context))
        private set
    /** Timer end (epoch ms, 0 = none) and total length. */
    var timerEnd by mutableStateOf(AppPrefs.timer(context).first)
        private set
    var timerTotal by mutableStateOf(AppPrefs.timer(context).second)
        private set

    fun updateUltimate(change: (UltimateSettings) -> UltimateSettings) {
        val next = change(ultimate)
        AppPrefs.setUltimate(context, next)
        ultimate = next
    }

    fun startTimer(minutes: Int) {
        AppPrefs.startTimer(context, minutes * 60_000L)
        val (e, t) = AppPrefs.timer(context)
        timerEnd = e
        timerTotal = t
        DiagLog.add(context, "[App] timer started: $minutes min")
    }

    fun stopTimer() {
        AppPrefs.stopTimer(context)
        timerEnd = 0
        timerTotal = 0
    }

    /** Opens Android's notification-access page for this app. */
    fun openNotificationAccess() {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(context, MatrixNotificationListener::class.java).flattenToString(),
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(detail)
        } catch (t: Throwable) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Share an animation as a Glyph Matrix Editor / Glyph Museum JSON file (Android share sheet). */
    fun shareAsGlyphJson(anim: MatrixAnimation) = scope.launch {
        try {
            // L6: build and write the file in the background; only the share sheet opens on main.
            val uri = withContext(Dispatchers.IO) {
                val count = anim.frameCountFor(shape).coerceAtMost(400)
                val frames = (0 until count).map { anim.frame(it, shape) }
                val delays = IntArray(count) { anim.delayFor(it).toInt() }
                val json = GlyphExport.toGlyphEditorJson(anim.name, frames, delays, shape.size)
                val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
                val safe = anim.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "glyph" }.replace(' ', '-')
                val file = java.io.File(dir, "$safe.json").apply { writeText(json) }
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            }
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/json")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, anim.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Share “${anim.name}”").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            DiagLog.add(context, "[App] shared an animation as Glyph JSON")
        } catch (t: Throwable) {
            DiagLog.add(context, "[App] share failed: ${t.javaClass.simpleName}: ${t.message}", important = true)
        }
    }

    /** Apps with a launcher icon, for the notification filter (package → label), sorted by label. */
    fun launcherApps(): List<Pair<String, String>> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    // Audit L6: the library is read from disk on a background thread into this state;
    // screens never touch the disk while drawing.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var library by mutableStateOf<List<MatrixAnimation>>(AnimationLibrary.showcase)

    init {
        reloadLibrary()
    }

    private fun reloadLibrary() {
        scope.launch { library = withContext(Dispatchers.IO) { AnimationStore.all(context) } }
    }

    fun animations(): List<MatrixAnimation> = library

    /** Save a drawing / text animation in the background, then update the library and run [then]. */
    fun saveAnimation(anim: StoredAnimation, putOnAod: Boolean, then: () -> Unit = {}) {
        scope.launch {
            withContext(Dispatchers.IO) { AnimationStore.save(context, anim) }
            if (putOnAod) AppPrefs.playOnAod(context, anim.id)
            DiagLog.add(context, "[Create] saved · ${anim.frames.size} frames${if (putOnAod) " · on AOD" else ""}")
            libraryChanged()
            then()
        }
    }

    /** Called when the app screen goes away. */
    fun dispose() = scope.cancel()

    fun animation(id: String?): MatrixAnimation = AnimationStore.byId(context, id)

    val activeAnimation: MatrixAnimation get() = animations().firstOrNull { it.id == activeId } ?: AnimationLibrary.RING_PULSE

    /** Tap on an animation: it goes on the AOD, whichever of our toys is selected. */
    fun playOnAod(anim: MatrixAnimation) {
        AppPrefs.playOnAod(context, anim.id)
        activeId = anim.id
        idleMode = IdleMode.ANIMATION
        DiagLog.add(context, "[App] on AOD: '${anim.name}'")
    }

    // ------------------------------------------------------------------ play on the back (any time)

    var backMinutes by mutableStateOf(AppPrefs.backMinutes(context))
        private set

    fun chooseBackMinutes(minutes: Int) {
        AppPrefs.setBackMinutes(context, minutes)
        backMinutes = minutes
    }

    /** Plays [anim] on the back right now, in the background, until stopped or [backMinutes] pass. */
    fun playOnBack(anim: MatrixAnimation) {
        matrixPreview = null // the app's own preview would fight over the same matrix
        BackPlayerService.start(context, anim.id, backMinutes)
    }

    fun stopBack() = BackPlayerService.stop(context)

    /** Always-on display on/off (off automatically while something plays on the back). */
    var aodOn by mutableStateOf(AppPrefs.aodOn(context))
        private set

    fun changeAod(on: Boolean) {
        if (on && BackPlayerService.playing.value != null) stopBack() // stopping hands the back to always-on
        AppPrefs.setAodOn(context, on)
        aodOn = on
        DiagLog.add(context, "[App] always-on ${if (on) "on" else "off"}")
    }

    fun setIdle(mode: IdleMode) {
        AppPrefs.setIdleMode(context, mode)
        idleMode = mode
        DiagLog.add(context, "[App] Matrix Flow normal times: ${mode.label}")
    }

    fun setStyle(style: VisualizerStyle) {
        AppPrefs.setVisualizerStyle(context, style)
        visualizerStyle = style
    }

    fun toggleFavorite(id: String) {
        val fav = id !in favorites
        AppPrefs.setFavorite(context, id, fav)
        favorites = AppPrefs.favorites(context)
    }

    fun delete(anim: MatrixAnimation) {
        scope.launch {
            withContext(Dispatchers.IO) { AnimationStore.delete(context, anim.id) }
            if (anim.id in favorites) toggleFavorite(anim.id)
            if (activeId == anim.id) {
                AppPrefs.setActiveAnimationId(context, AnimationLibrary.RING_PULSE.id)
                activeId = AnimationLibrary.RING_PULSE.id
            }
            DiagLog.add(context, "[App] deleted an animation")
            libraryChanged()
        }
    }

    /** After an import / save / delete, or when diagnostics are switched (test patterns). */
    fun libraryChanged() {
        com.matrixstudio.widget.MatrixWidget.refresh(context)
        libraryVersion++
        activeId = AppPrefs.activeAnimationId(context) ?: activeId
        idleMode = AppPrefs.idleMode(context)
        reloadLibrary()
    }

    /** Called about once a second while the app is open. */
    fun refresh() {
        aodOn = AppPrefs.aodOn(context)
        connected = bridge.isReady
        logLines = DiagLog.read(context)
        boundToy = AppPrefs.boundToy(context)
        phoneGranted = granted(Manifest.permission.READ_PHONE_STATE)
        audioGranted = granted(Manifest.permission.RECORD_AUDIO)
        notificationAccess = NotificationHub.hasAccess(context)
        val (e, t) = AppPrefs.timer(context)
        timerEnd = e
        timerTotal = t
    }

    fun clearLog() {
        DiagLog.clear(context)
        logLines = emptyList()
    }

    fun onPermissionResult(permission: String, ok: Boolean) {
        DiagLog.add(context, "[App] ${permission.substringAfterLast('.')} ${if (ok) "granted" else "denied"}")
        refresh()
    }

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Opens Nothing's "Manage Glyph Toys" screen (system version 20250829+), else system Settings. */
    fun openGlyphToys() {
        val intent = Intent()
            .setComponent(ComponentName("com.nothing.thirdparty", "com.nothing.thirdparty.matrix.toys.manager.ToysManagerActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (t: Throwable) {
            DiagLog.add(context, "[App] Glyph Toys manager not found, opening Settings")
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Opens Nothing's own Glyph Timer (the same dialog as its Quick Settings tile). Returns false if
     * this phone doesn't have it. Pick a time there and tap Start (or flip the phone).
     */
    fun openSystemTimer(): Boolean = try {
        context.startActivity(
            Intent("com.nothing.settings.glyph.timer.activity")
                .setPackage("com.nothing.glyph")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (t: Throwable) {
        DiagLog.add(context, "[App] Nothing Glyph Timer not found on this phone")
        false
    }
}
