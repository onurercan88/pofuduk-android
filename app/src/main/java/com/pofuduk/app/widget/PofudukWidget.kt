package com.pofuduk.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.pofuduk.app.background.RefreshWorker
import com.pofuduk.app.graph
import com.pofuduk.core.widget.WidgetRefresh
import java.time.Instant
import kotlin.concurrent.thread

/** The home screen widget "Pofuduk". The system calls it when one is added, resized or after a restart; an alarm at every change. */
class PofudukWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TICK) draw(context) else super.onReceive(context, intent)
    }

    // No work is enqueued here: WorkManager switches a receiver of its own on and off, which brings the next onUpdate at once.
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context)

    /** The first widget: nobody wants to wait an hour for the worker. */
    override fun onEnabled(context: Context) {
        val place = context.graph.location.preference.backgroundPlace ?: return
        if (WidgetRefresh.isDue(WidgetUpdater.store(context).load(), place, Instant.now())) RefreshWorker.refreshOnce(context)
    }

    override fun onDisabled(context: Context) = WidgetUpdater.cancelAlarm(context)

    private fun draw(context: Context) {
        val pending = goAsync()
        thread(name = "widget") {
            try {
                WidgetUpdater.update(context.applicationContext)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        const val ACTION_TICK = "com.pofuduk.app.WIDGET_TICK"
    }
}
