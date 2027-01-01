package com.pofuduk.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.pofuduk.app.data.SharedPreferencesStore
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.widget.WidgetContent
import com.pofuduk.core.widget.WidgetForecast
import com.pofuduk.core.widget.WidgetForecastStore
import com.pofuduk.core.widget.WidgetTimeline
import java.time.Instant

/** Keeps the forecast of the home screen widget and draws the widget from it. Not for the main thread: it draws pictures. */
object WidgetUpdater {
    private const val TAG = "Pofuduk"
    private const val WINDOW_MS = 10 * 60 * 1000L

    fun store(context: Context) = WidgetForecastStore(SharedPreferencesStore(context, "pofuduk.widget"))

    fun component(context: Context) = ComponentName(context, PofudukWidget::class.java)

    fun isPlaced(context: Context): Boolean = ids(context).isNotEmpty()

    /** null on devices without home screen widgets. */
    private fun manager(context: Context): AppWidgetManager? = AppWidgetManager.getInstance(context)

    private fun ids(context: Context): IntArray = manager(context)?.getAppWidgetIds(component(context)) ?: IntArray(0)

    /**
     * After a live load, or when the place on screen is known better. Kept even when no widget is placed, so that a new one is filled at once. [isWanted] is asked under
     * the same lock as [clear]: a load that was overtaken by another place or by "Verilerimi sil" must not undo it.
     */
    @Synchronized
    fun publish(context: Context, snapshot: WeatherSnapshot, isWanted: () -> Boolean) {
        if (!isWanted()) return
        val store = store(context)
        WidgetForecast.of(snapshot)?.let { WidgetForecast.toStore(store.load(), it) }?.let(store::save)
        update(context)
    }

    /** "Verilerimi sil". */
    @Synchronized
    fun clear(context: Context) {
        store(context).clear()
        update(context)
    }

    /** Draws every placed widget for this moment and sets the alarm for the next look. Always the whole widget, never a part. */
    @Synchronized
    fun update(context: Context) {
        val manager = manager(context) ?: return
        val ids = ids(context)
        if (ids.isEmpty()) return
        val now = Instant.now()
        val forecast = store(context).load()
        // A launcher that refuses it must not take the app down; the next hour tries again.
        runCatching {
            val renderer = WidgetRenderer(context, WidgetContent(forecast, now))
            ids.forEach { manager.updateAppWidget(it, renderer.render(manager.getAppWidgetOptions(it))) }
        }.onFailure { Log.w(TAG, "widget not drawn", it) }
        val next = forecast?.let { WidgetTimeline.changes(it, now).firstOrNull() }
        if (next == null) cancelAlarm(context) else setAlarm(context, next)
    }

    /** RTC without WAKEUP: while the screen is off nobody looks, so the phone is not woken up for it. */
    private fun setAlarm(context: Context, at: Instant) {
        context.getSystemService(AlarmManager::class.java).setWindow(AlarmManager.RTC, at.toEpochMilli(), WINDOW_MS, tick(context))
    }

    fun cancelAlarm(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(tick(context))

    private fun tick(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, PofudukWidget::class.java).setAction(PofudukWidget.ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
