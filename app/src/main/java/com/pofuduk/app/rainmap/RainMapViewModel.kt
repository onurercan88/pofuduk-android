package com.pofuduk.app.rainmap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pofuduk.app.AppClock
import com.pofuduk.core.model.Place
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapContent
import com.pofuduk.core.rainmap.RainMapError
import com.pofuduk.core.rainmap.RainMapException
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapProviding
import com.pofuduk.core.rainmap.RainMapSample
import com.pofuduk.core.rainmap.RainMapSurroundings
import com.pofuduk.core.rainmap.RainMapTotals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

enum class RainMapMode {
    /** Six hours at a time, and all of them together. */
    PERIODS,

    /** Hour by hour, with a slider. */
    HOURS,
}

/** Loading while both [loaded] and [error] are null. */
data class RainMapUiState(
    val loaded: RainMapContent? = null,
    val error: String? = null,
    val mode: RainMapMode = RainMapMode.PERIODS,
    /** The hour on the slider. */
    val hour: Int = 0,
    /** The chosen period; one past the last is all of them together. */
    val period: Int = 0,
    val isPlaying: Boolean = false,
    /** Hour by hour, "Toplam yağış" adds up the hours to the one on the slider (false) or all the hours of the map (true). */
    val totalsWholeMap: Boolean = false,
    /** Where the rain is around the place, in words. */
    val surroundings: String = "",
) {
    /** What the map shows. */
    val frame: RainMapFrame?
        get() = if (mode == RainMapMode.HOURS) loaded?.hours?.getOrNull(hour) else loaded?.periods?.getOrNull(period) ?: loaded?.total

    /** The amounts at which its colours begin. */
    val levels: List<Double>
        get() = when {
            loaded == null -> emptyList()
            mode == RainMapMode.HOURS -> loaded.hourLevels
            period in loaded.periods.indices -> loaded.periodLevels
            else -> loaded.totalLevels
        }

    /** "Şimdi", "Yarın 02.00"; "Bugün 12.00–18.00", "Bugün 12.00 – Yarın 12.00". */
    val title: String
        get() = frame?.let {
            if (mode == RainMapMode.HOURS) RainMap.hourLabel(it.start, AppClock.now(), TURKEY) else RainMap.spanLabel(it, AppClock.now(), TURKEY)
        }.orEmpty()

    /** "23.00–00.00 arasında beklenen yağış"; "6 saatlik toplam yağış". */
    val detail: String
        get() = frame?.let {
            if (mode == RainMapMode.HOURS) "${RainMap.clockSpan(it, TURKEY)} arasında beklenen yağış" else "${it.hours} saatlik toplam yağış"
        }.orEmpty()

    /** The hours that "Toplam yağış" adds up. */
    fun totalsWindow(now: Instant): Pair<Instant, Instant>? = when {
        loaded == null -> null
        mode == RainMapMode.HOURS -> RainMapTotals.window(loaded.hours.map { it.start }, hour, totalsWholeMap)
        else -> frame?.let { RainMapTotals.window(it, now) }
    }

    companion object {
        /** The map covers Turkey, so its hours are Turkey's hours. */
        val TURKEY: ZoneId = ZoneId.of("Europe/Istanbul")
    }
}

/** "Yağış Haritası": the published rain areas, and which period or hour is on screen (iOS `RainMapViewModel`). */
class RainMapViewModel : ViewModel() {
    private val _state = MutableStateFlow(RainMapUiState())
    val state = _state.asStateFlow()

    private var loadedFrom: RainMapProviding? = null
    private var loadedAt: Instant? = null
    private var loadJob: Job? = null
    private var playJob: Job? = null

    /** The screen opened (or "Tekrar dene"): loads what is missing. */
    fun open(provider: RainMapProviding, place: Place?) {
        stop()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // Opened again within half an hour, in the same hour: what is on hand is still right.
            val loaded = _state.value.loaded
            val at = loadedAt
            if (loaded != null && at != null && loadedFrom === provider && RainMap.canReuse(loaded, at, AppClock.now())) {
                val text = surroundings(loaded, place)
                _state.update { it.copy(surroundings = text) }
            } else {
                load(provider, place)
            }
        }
    }

    private suspend fun load(provider: RainMapProviding, place: Place?) {
        _state.update { RainMapUiState(mode = it.mode, totalsWholeMap = it.totalsWholeMap) }
        try {
            // Reading the files is work too, not only fetching them.
            val content = withContext(Dispatchers.Default) { provider.content(AppClock.now()) }
            val text = surroundings(content, place)
            loadedFrom = provider
            loadedAt = AppClock.now()
            _state.update { it.copy(loaded = content, surroundings = text) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A load that was cancelled (the screen closed, or opened again) must not write its late error over a newer one.
            currentCoroutineContext().ensureActive()
            _state.update { it.copy(error = explain((e as? RainMapException)?.error)) }
        }
    }

    /** Back to the app: hours may have ended meanwhile. What is on the map stays when there is nothing newer. */
    fun refresh(provider: RainMapProviding, place: Place?) {
        val loaded = _state.value.loaded ?: return
        val at = loadedAt ?: return
        if (loadJob?.isActive == true || RainMap.canReuse(loaded, at, AppClock.now())) return
        loadJob = viewModelScope.launch {
            val content = try {
                withContext(Dispatchers.Default) { provider.content(AppClock.now()) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            val text = surroundings(content, place)
            stop()
            loadedFrom = provider
            loadedAt = AppClock.now()
            _state.update { it.copy(loaded = content, surroundings = text, hour = 0, period = 0) }
        }
    }

    /** Reads all the areas at some 700 points: once, not on every redraw. */
    private suspend fun surroundings(content: RainMapContent, place: Place?): String = withContext(Dispatchers.Default) {
        place?.let {
            RainMapSurroundings.text(content.periods, content.periodLevels, content.bounds, it, AppClock.now(), RainMapUiState.TURKEY)
        }.orEmpty()
    }

    private fun explain(error: RainMapError?) = when (error) {
        RainMapError.OUTDATED -> "Yağış haritası bir süredir güncellenemedi. Daha sonra tekrar bak."
        RainMapError.INVALID_DATA -> "Harita verisini okuyamadım. Daha sonra tekrar dene."
        else -> "Haritayı indiremedim. İnternet bağlantını kontrol edip tekrar dene."
    }

    fun play() {
        val state = _state.value
        val loaded = state.loaded ?: return
        val hourly = state.mode == RainMapMode.HOURS
        val count = if (hourly) loaded.hours.size else loaded.periods.size
        if (count < 2) return
        playJob?.cancel()
        _state.update { it.copy(isPlaying = true) }
        playJob = viewModelScope.launch {
            while (isActive) {
                // A period has more to look at than an hour. After "all of them together" comes the first.
                delay(if (hourly) 700 else 1600)
                _state.update { if (hourly) it.copy(hour = (it.hour + 1) % count) else it.copy(period = if (it.period + 1 < count) it.period + 1 else 0) }
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        _state.update { it.copy(isPlaying = false) }
    }

    /** Hour by hour plays by itself, the periods wait to be read. */
    fun select(mode: RainMapMode, autoPlay: Boolean) {
        if (mode == _state.value.mode) return
        stop()
        _state.update { it.copy(mode = mode) }
        if (mode == RainMapMode.HOURS && autoPlay) play()
    }

    fun selectHour(hour: Int) {
        val count = _state.value.loaded?.hours?.size ?: return
        stop()
        _state.update { it.copy(hour = hour.coerceIn(0, count - 1)) }
    }

    fun selectPeriod(period: Int) {
        val loaded = _state.value.loaded ?: return
        stop()
        val last = if (loaded.total == null) loaded.periods.size - 1 else loaded.periods.size
        _state.update { it.copy(period = period.coerceIn(0, last)) }
    }

    fun selectTotals(wholeMap: Boolean) = _state.update { it.copy(totalsWholeMap = wholeMap) }

    /** The screen went away (closed, or the phone was turned): nothing goes on with nobody watching. */
    fun pause() {
        loadJob?.cancel()
        loadJob = null
        stop()
    }

    /** Closed: it opens again with the periods. */
    fun close() {
        pause()
        _state.update { it.copy(mode = RainMapMode.PERIODS, totalsWholeMap = false) }
    }
}

/** Demo mode: made-up showers, so the screen can be seen without a network. */
object DemoRainMapProvider : RainMapProviding {
    override suspend fun content(now: Instant): RainMapContent = RainMapSample.content(now)
}
