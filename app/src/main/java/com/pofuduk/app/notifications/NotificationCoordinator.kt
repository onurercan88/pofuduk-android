package com.pofuduk.app.notifications

import android.content.Context
import com.pofuduk.app.AppClock
import com.pofuduk.core.model.OfficialWarning
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.notification.MorningBriefingEngine
import com.pofuduk.core.notification.MorningBriefingSettings
import com.pofuduk.core.notification.MorningBriefingStore
import com.pofuduk.core.notification.NotificationCategory
import com.pofuduk.core.notification.NotificationPlanner
import com.pofuduk.core.notification.NotificationPreferenceStore
import com.pofuduk.core.notification.NotificationPreferences
import com.pofuduk.core.notification.PlannedNotification
import com.pofuduk.core.notification.StoredNotificationLog
import com.pofuduk.core.store.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.ZoneId

data class NotificationState(
    val preferences: NotificationPreferences,
    val morning: MorningBriefingSettings,
    val permissionGranted: Boolean,
    /** The morning alone is switched off in the Android settings. */
    val isMorningBlocked: Boolean = false,
    /** The user already tried to turn notifications on (so a missing permission means "denied", not "not asked"). */
    val askedBefore: Boolean = false,
    /** For the settings screen: of the mornings only the next one. */
    val lastPlanned: List<PlannedNotification> = emptyList(),
) {
    /** Whether the morning notification really comes: it needs the switch of all notifications and the permission too. */
    val sendsMorningNotification: Boolean get() = morning.sendsNotification && preferences.isEnabled && permissionGranted && !isMorningBlocked
}

/** Glue between preferences, the core planner and the alarm scheduler (shared by UI and background refresh). */
class NotificationCoordinator(private val context: Context, private val kv: KeyValueStore) {
    private val store = NotificationPreferenceStore(kv)
    private val morningStore = MorningBriefingStore(kv)
    private val log = StoredNotificationLog(kv)
    private val planner = NotificationPlanner()
    private val morningEngine = MorningBriefingEngine()
    private val scheduler = NotificationScheduler(context)
    private var lastSnapshot: WeatherSnapshot? = null
    private var lastWarnings: List<OfficialWarning> = emptyList()

    private val _state = MutableStateFlow(
        NotificationState(store.load(), morningStore.load(), NotificationChannels.permissionGranted(context), kv.getString(ASKED) == "1"),
    )
    val state: StateFlow<NotificationState> = _state.asStateFlow()

    // Morning briefing ("Pofuduk Günaydın")

    fun shouldGreet(zone: ZoneId, now: Instant = AppClock.now()): Boolean = morningEngine.shouldGreet(now, _state.value.morning, zone)

    fun markGreeted(zone: ZoneId, now: Instant = AppClock.now()) =
        updateMorning { it.copy(lastGreetedDay = MorningBriefingEngine.dayKey(now, zone)) }

    fun updateMorning(change: (MorningBriefingSettings) -> MorningBriefingSettings) {
        _state.update { it.copy(morning = change(it.morning)) }
        morningStore.save(_state.value.morning)
        replan(morningsOnly = true)
    }

    /** Turning on the morning text notification also turns notifications on (permission asked by the UI first). */
    fun setMorningNotification(on: Boolean) {
        if (on && !_state.value.preferences.isEnabled) setEnabled(true)
        updateMorning { it.copy(sendsNotification = on && _state.value.preferences.isEnabled) }
    }

    // Weather notifications

    /** Call after the permission prompt (Android 13+) has been answered, or when switching off. */
    fun setEnabled(enabled: Boolean) {
        val granted = NotificationChannels.permissionGranted(context)
        if (enabled) kv.putString(ASKED, "1")
        _state.update {
            it.copy(permissionGranted = granted, askedBefore = it.askedBefore || enabled, preferences = it.preferences.copy(isEnabled = enabled && granted))
        }
        store.save(_state.value.preferences)
        replan()
    }

    fun update(change: (NotificationPreferences) -> NotificationPreferences) {
        _state.update { it.copy(preferences = change(it.preferences)) }
        store.save(_state.value.preferences)
        replan()
    }

    /** The permission may have changed in the Android settings. */
    fun refreshPermission() {
        val s = _state.value
        if (NotificationChannels.permissionGranted(context) != s.permissionGranted || isMorningBlocked() != s.isMorningBlocked) {
            replan(morningsOnly = lastSnapshot?.isStale(Instant.now()) ?: true)
        }
    }

    /** Call after every fresh real forecast (foreground load or background refresh). Demo data plans nothing. */
    fun refresh(snapshot: WeatherSnapshot, warnings: List<OfficialWarning> = emptyList()) {
        lastSnapshot = snapshot
        lastWarnings = warnings
        replan()
    }

    /** "Verilerimi sil": defaults, delivery log cleared, pending notifications cancelled. */
    fun reset() {
        store.save(NotificationPreferences())
        morningStore.save(MorningBriefingSettings())
        log.prune(Instant.MAX)
        kv.remove(ASKED)
        lastSnapshot = null
        _state.update { NotificationState(NotificationPreferences(), MorningBriefingSettings(), NotificationChannels.permissionGranted(context)) }
        replan()
        scheduler.forget()
    }

    private fun isMorningBlocked() = NotificationChannels.isBlocked(context, NotificationCategory.MORNING_BRIEFING)

    private companion object {
        const val ASKED = "pofuduk.notificationsAsked"
    }

    /** The time zone of the phone has changed: the mornings would come at the old hour. */
    fun onTimeZoneChanged() = replan(morningsOnly = true)

    /**
     * A change that has nothing to do with the weather is [morningsOnly]: the forecast at hand may be too old to plan the
     * pending rain again.
     */
    @Synchronized
    private fun replan(morningsOnly: Boolean = false) {
        val granted = NotificationChannels.permissionGranted(context)
        val s = _state.value
        val now = Instant.now()
        val isOn = s.preferences.isEnabled && granted
        val blocked = isMorningBlocked()
        val morning = if (blocked) s.morning.copy(sendsNotification = false) else s.morning
        val othersStay = morningsOnly && isOn // switched off, everything goes
        val planned = planner.plan(lastSnapshot, lastWarnings, s.preferences, morning, granted, log, now, ZoneId.systemDefault(), othersStay)
        scheduler.replacePending(planned, othersStay, now) {
            isOn && (it.category != NotificationCategory.MORNING_BRIEFING || MorningBriefingEngine.isWanted(it.id, morning))
        }
        _state.update { state ->
            val kept = if (othersStay) state.lastPlanned.filter { it.category != NotificationCategory.MORNING_BRIEFING } else emptyList()
            state.copy(permissionGranted = granted, isMorningBlocked = blocked, lastPlanned = kept + NotificationPlanner.listed(planned))
        }
    }
}
