package com.matrixstudio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.RemoteViews
import com.matrixstudio.R
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.core.MatrixShape
import com.matrixstudio.core.SceneRenderer
import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.data.DiagLog
import com.matrixstudio.data.IdleMode
import com.matrixstudio.glyph.DeviceProfile
import com.matrixstudio.glyph.MatrixHandOff
import com.matrixstudio.toys.BackPlayerService
import com.matrixstudio.ui.MainActivity
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/**
 * Home-screen widget: a preview of the chosen animation, what the back is doing right now
 * (playing on the back / always-on: Matrix Flow's current scene / off), and quick controls:
 * previous · play/stop on the back · next, and an always-on switch. Tap anywhere else to open the app.
 *
 * ◀ / ▶▶ step through your favorites (or the whole Library if you have fewer than two). While
 * something plays on the back, they switch what's playing.
 */
class MatrixWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        draw(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREV -> step(context, -1)
            ACTION_NEXT -> step(context, +1)
            ACTION_AOD -> toggleAod(context)
            else -> return super.onReceive(context, intent)
        }
        refresh(context)
    }

    private fun step(context: Context, by: Int) {
        val list = cycle(context)
        if (list.isEmpty()) return
        val current = BackPlayerService.playing.value?.animationId ?: selectedId(context, list)
        val i = list.indexOfFirst { it.id == current }
        val next = list[((if (i < 0) 0 else i + by) % list.size + list.size) % list.size]
        AppPrefs.setWidgetAnimation(context, next.id)
        // While something plays on the back, ◀ / ▶▶ change what's playing.
        if (BackPlayerService.playing.value != null) BackPlayerService.start(context, next.id, AppPrefs.backMinutes(context))
    }

    private fun toggleAod(context: Context) {
        if (BackPlayerService.playing.value != null) {
            BackPlayerService.stop(context) // stopping hands the back to always-on (turns it on)
            return
        }
        val on = !AppPrefs.aodOn(context)
        AppPrefs.setAodOn(context, on)
        MatrixHandOff.released()
        DiagLog.add(context, "[Widget] always-on ${if (on) "on" else "off"}")
    }

    companion object {
        private const val ACTION_PREV = "com.matrixstudio.widget.PREV"
        private const val ACTION_NEXT = "com.matrixstudio.widget.NEXT"
        private const val ACTION_AOD = "com.matrixstudio.widget.AOD"

        /** Redraw every placed widget (cheap; call after anything the widget shows changes). */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, MatrixWidget::class.java))
            if (ids.isNotEmpty()) runCatching { draw(context, manager, ids) }
        }

        /** Favorites if you have at least two, else the whole Library. */
        private fun cycle(context: Context): List<MatrixAnimation> {
            val all = AnimationStore.all(context)
            val favs = AppPrefs.favorites(context)
            val favorites = all.filter { it.id in favs }
            return if (favorites.size >= 2) favorites else all
        }

        private fun selectedId(context: Context, list: List<MatrixAnimation>): String? =
            AppPrefs.widgetAnimation(context)?.takeIf { id -> list.any { it.id == id } }
                ?: AppPrefs.activeAnimationId(context)?.takeIf { id -> list.any { it.id == id } }
                ?: list.firstOrNull()?.id

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val shape = DeviceProfile.shape
            val playing = BackPlayerService.playing.value
            val list = cycle(context)
            val anim: MatrixAnimation? = playing?.let { AnimationStore.find(context, it.animationId) }
                ?: selectedId(context, list)?.let { AnimationStore.find(context, it) }
            val aodOn = AppPrefs.aodOn(context)

            val v = RemoteViews(context.packageName, R.layout.widget_matrix)
            v.setTextViewText(R.id.widget_name, anim?.name ?: "No animations yet")
            v.setImageViewBitmap(R.id.widget_preview, preview(anim, shape))

            val status = when {
                playing != null -> "▶ Playing on the back" +
                    if (playing.endsAtMs > 0) " · until ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(playing.endsAtMs))}" else " · until stopped"
                !aodOn -> "Always-on is off · the back stays dark"
                else -> "Always-on · " + alwaysOnSummary(context)
            }
            v.setTextViewText(R.id.widget_status, status)

            // ▶ starts the chosen animation on the back; ■ stops it.
            if (playing != null) {
                v.setTextViewText(R.id.widget_play, "■")
                v.setContentDescription(R.id.widget_play, "Stop")
                v.setOnClickPendingIntent(R.id.widget_play, PendingIntent.getService(
                    context, 10, BackPlayerService.stopIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
            } else {
                v.setTextViewText(R.id.widget_play, "▶")
                v.setContentDescription(R.id.widget_play, "Play on the back")
                val start = anim?.let { BackPlayerService.startIntent(context, it.id, AppPrefs.backMinutes(context)) }
                if (start != null) {
                    v.setOnClickPendingIntent(R.id.widget_play, PendingIntent.getForegroundService(
                        context, 11, start, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ))
                }
            }
            v.setOnClickPendingIntent(R.id.widget_prev, broadcast(context, ACTION_PREV, 12))
            v.setOnClickPendingIntent(R.id.widget_next, broadcast(context, ACTION_NEXT, 13))

            val aodShown = aodOn && playing == null
            v.setTextViewText(R.id.widget_aod, if (aodShown) "AOD ON" else "AOD OFF")
            v.setTextColor(R.id.widget_aod, if (aodShown) Color.BLACK else Color.WHITE)
            v.setInt(R.id.widget_aod, "setBackgroundResource", if (aodShown) R.drawable.widget_button_on else R.drawable.widget_button)
            v.setOnClickPendingIntent(R.id.widget_aod, broadcast(context, ACTION_AOD, 14))

            v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
                context, 15, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            manager.updateAppWidget(ids, v)
        }

        /** What the always-on display is showing: Matrix Flow's current scene, the animation, or the clock. */
        private fun alwaysOnSummary(context: Context): String {
            val toy = AppPrefs.boundToy(context)
            val scene = AppPrefs.flowScene(context)
            val idle = AppPrefs.idleMode(context)
            val active = AnimationStore.find(context, AppPrefs.activeAnimationId(context))?.name
            return when {
                toy == null -> "pick a Matrix Flow toy in Glyph settings"
                scene != null && !scene.startsWith("Normal") -> scene
                idle == IdleMode.NOTHING -> "dark until something happens"
                idle == IdleMode.ANIMATION && active != null -> active
                else -> "clock"
            }
        }

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, code, Intent(context, MatrixWidget::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        /** First frame of [anim] (or the clock) drawn as round LEDs on black. */
        private fun preview(anim: MatrixAnimation?, shape: MatrixShape): Bitmap {
            val frame = anim?.frame(0, shape) ?: Calendar.getInstance().let {
                SceneRenderer.clock(com.matrixstudio.core.ClockStyle.DIGITAL, it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE), 0, shape)
            }
            val n = shape.size
            val cell = 14
            val size = n * cell
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = Color.BLACK
            c.drawCircle(size / 2f, size / 2f, size / 2f, paint)
            for (y in 0 until n) for (x in 0 until n) {
                val i = y * n + x
                if (!shape.mask[i]) continue
                val v = frame.getOrElse(i) { 0 }.coerceIn(0, 255)
                val g = if (v == 0) 0x24 else (0x50 + (0xFF - 0x50) * v / 255)
                paint.color = Color.rgb(g, g, g)
                c.drawCircle(x * cell + cell / 2f, y * cell + cell / 2f, cell * 0.38f, paint)
            }
            return bmp
        }
    }
}
