package com.pofuduk.app.background

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pofuduk.app.graph
import com.pofuduk.app.widget.WidgetUpdater
import com.pofuduk.core.widget.WidgetRefresh
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Best-effort hourly forecast refresh for notifications and the home screen widget. Never asks for location in the background:
 * it uses the user's chosen city or the last place, coarsened to ~1 km. Does nothing unless notifications are enabled or a
 * widget is placed; for the widget alone it asks for a forecast only about every two hours ([WidgetRefresh]).
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        val notifications = graph.notifications
        fun notifies() = with(notifications.state.value) { preferences.isEnabled || morning.sendsNotification }
        if (!notifies() && !WidgetUpdater.isPlaced(applicationContext)) return Result.success()
        val place = graph.location.preference.backgroundPlace ?: return Result.success()
        if (!notifies() && !WidgetRefresh.isDue(WidgetUpdater.store(applicationContext).load(), place, Instant.now())) {
            WidgetUpdater.update(applicationContext)
            return Result.success()
        }
        return try {
            val snapshot = graph.repository.snapshot(place, forceRefresh = false)
            // Another place was chosen meanwhile, or none is left ("Verilerimi sil").
            fun isWanted() = graph.location.preference.backgroundPlace == place
            if (!isWanted()) return Result.success()
            WidgetUpdater.publish(applicationContext, snapshot, ::isWanted)
            if (notifies()) notifications.refresh(snapshot)
            Log.d("Pofuduk", "background refresh done")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val NAME = "pofuduk.refresh"
        private const val FIRST_WIDGET = "pofuduk.widget.first"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.HOURS)
                .setConstraints(connected())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** For the first widget on the home screen. */
        fun refreshOnce(context: Context) {
            val request = OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(connected()).build()
            WorkManager.getInstance(context).enqueueUniqueWork(FIRST_WIDGET, ExistingWorkPolicy.KEEP, request)
        }

        private fun connected() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    }
}
