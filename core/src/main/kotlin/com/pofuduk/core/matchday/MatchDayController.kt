package com.pofuduk.core.matchday

import com.pofuduk.core.model.Briefing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** What the "Maç Günü" card and screen show (iOS `MatchDayViewModel.State`). [club]: null until the user picks one. */
sealed interface MatchDayState {
    val club: Club?

    data object NoClub : MatchDayState {
        override val club: Club? = null
    }

    data class Loading(override val club: Club) : MatchDayState
    data class Loaded(override val club: Club, val report: MatchDayReport) : MatchDayState
    data class Failed(override val club: Club, val reason: String) : MatchDayState
}

/**
 * The favourite club's next match and the weather at its ground, for the home card and the screen (iOS `MatchDayViewModel`).
 * Called on one thread, the one [scope] runs on; a load belongs to that scope, not to the screen, so closing the screen
 * never leaves "loading" behind.
 */
class MatchDayController(
    private val scope: CoroutineScope,
    /** null = not offered. */
    private val service: () -> MatchDayService?,
    /** Where the report is put together. */
    private val context: CoroutineContext = Dispatchers.Default,
) {
    private val _state = MutableStateFlow<MatchDayState>(MatchDayState.NoClub)
    val state: StateFlow<MatchDayState> = _state.asStateFlow()
    private var running: Job? = null

    /** Another favourite, or none. */
    fun show(club: Club?) {
        if (club == _state.value.club) return
        running?.cancel()
        _state.value = if (club == null) MatchDayState.NoClub else MatchDayState.Loading(club)
    }

    /**
     * What is on screen stays until the answer is there. A load that is already running is enough, unless the user asked
     * for fresh data. Returns the load to wait for (pull to refresh); null when there is nothing to load.
     */
    fun load(forceRefresh: Boolean = false): Job? {
        running?.takeIf { !forceRefresh && it.isActive }?.let { return it }
        val club = _state.value.club ?: return null
        val service = service() ?: return null
        running?.cancel()
        if (_state.value !is MatchDayState.Loaded) _state.value = MatchDayState.Loading(club)
        // A cancelled load writes nothing: another one has taken its place.
        return scope.launch {
            _state.value = try {
                MatchDayState.Loaded(club, withContext(context) { service.report(club, forceRefresh = forceRefresh) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MatchDayState.Failed(club, ((e as? MatchDayFailure)?.error ?: MatchDayError.NETWORK).turkishExplanation)
            }
        }.also { running = it }
    }

    /** The data comes from somewhere else now (sample data on or off): nothing of the old stays on screen. */
    fun restart() {
        val club = _state.value.club
        show(null)
        show(club)
        load()
    }

    /** "Pofuduk anlatsın"; null before there is something to tell. */
    fun briefing(): Briefing? = (_state.value as? MatchDayState.Loaded)?.report?.briefing

    /** "Verilerimi sil": nothing from before stays on screen. */
    fun reset() = show(null)
}
