package com.pofuduk.core.notification

import com.pofuduk.core.model.OfficialWarning
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import java.time.Instant
import java.time.ZoneId

/**
 * What to schedule after each forecast or change of the settings. Pure: the caller replaces the pending notifications
 * with the result. Uses clock times in texts (Android delivery may shift by minutes). Mirrors NotificationPlanner.swift.
 */
class NotificationPlanner(
    private val rain: RainNotificationEngine = RainNotificationEngine(relativeTimes = false),
    private val morning: MorningBriefingEngine = MorningBriefingEngine(),
) {
    /** Without a forecast ([snapshot] null), or with [morningsOnly], only the mornings are planned: they do not need one. */
    fun plan(
        snapshot: WeatherSnapshot?,
        warnings: List<OfficialWarning>,
        preferences: NotificationPreferences,
        morningSettings: MorningBriefingSettings,
        permissionGranted: Boolean,
        log: NotificationDeliveryLog,
        now: Instant,
        zone: ZoneId,
        morningsOnly: Boolean = false,
    ): List<PlannedNotification> {
        // Never from demo data, never without the user's opt-in and the system permission.
        if (snapshot?.source == WeatherDataSource.DEMO || !preferences.isEnabled || !permissionGranted) return emptyList()
        log.prune(now.minusSeconds(2 * 86_400))
        val planned = snapshot?.takeIf { !morningsOnly }?.let { rain.plan(it, warnings, preferences, log, now) }.orEmpty()
        planned.forEach { log.record(it.id, it.fireDate) }
        // Morning briefing: user-chosen time, so quiet hours don't apply. The log knows moments, not the phone's clock: after a
        // flight to the west it would call a morning delivered that is still to come. Day and minute in the id are enough.
        return planned + morning.notifications(snapshot, morningSettings, now, zone)
    }

    companion object {
        /** For the list on the settings screen: of the mornings only the next one. */
        fun listed(planned: List<PlannedNotification>): List<PlannedNotification> {
            val next = planned.firstOrNull { it.category == NotificationCategory.MORNING_BRIEFING }?.id
            return planned.filter { it.category != NotificationCategory.MORNING_BRIEFING || it.id == next }
        }
    }
}
