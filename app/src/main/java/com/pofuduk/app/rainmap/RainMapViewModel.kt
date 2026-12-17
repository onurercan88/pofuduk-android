package com.pofuduk.app.rainmap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pofuduk.app.AppClock
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapError
import com.pofuduk.core.rainmap.RainMapException
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapManifest
import com.pofuduk.core.rainmap.RainMapProviding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

class RainMapLoaded(val manifest: RainMapManifest, val frames: List<RainMapFrame>, val images: List<Bitmap>)

/** Loading while both [loaded] and [error] are null. */
data class RainMapUiState(
    val loaded: RainMapLoaded? = null,
    val error: String? = null,
    val index: Int = 0,
    val isPlaying: Boolean = false,
) {
    val image: Bitmap? get() = loaded?.images?.getOrNull(index)

    private val frame: RainMapFrame? get() = loaded?.frames?.getOrNull(index)

    /** "Şimdi", "Yarın 02.00". */
    val hourTitle: String
        get() = frame?.let { RainMap.hourLabel(it.start, AppClock.now(), TURKEY) }.orEmpty()

    /** "23.00–00.00 arasında beklenen yağış" */
    val hourDetail: String
        get() = frame?.let {
            val from = TurkishFormatting.clockTime(it.start, TURKEY)
            val to = TurkishFormatting.clockTime(it.start.plusSeconds(3600), TURKEY)
            "$from–$to arasında beklenen yağış"
        }.orEmpty()

    companion object {
        /** The map covers Turkey, so its hours are Turkey's hours. */
        val TURKEY: ZoneId = ZoneId.of("Europe/Istanbul")
    }
}

/** "Yağış Haritası": the published hourly images, and which hour is on screen (iOS `RainMapViewModel`). */
class RainMapViewModel : ViewModel() {
    private val _state = MutableStateFlow(RainMapUiState())
    val state = _state.asStateFlow()

    private var loadedFrom: RainMapProviding? = null
    private var loadedAt: Instant? = null
    private var loadJob: Job? = null
    private var playJob: Job? = null

    /** The screen opened (or "Tekrar dene"): loads what is missing and, with [autoPlay], runs the hours. */
    fun open(provider: RainMapProviding, autoPlay: Boolean) {
        stop()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            // Opened again within half an hour, in the same hour: the images on hand are still the right ones.
            val loaded = _state.value.loaded
            val at = loadedAt
            val fresh = loaded != null && at != null && loadedFrom === provider &&
                RainMap.canReuse(loaded.frames, at, AppClock.now())
            if (!fresh) load(provider)
            if (autoPlay && _state.value.loaded != null) play()
        }
    }

    private suspend fun load(provider: RainMapProviding) {
        _state.value = RainMapUiState()
        try {
            val content = provider.content(AppClock.now())
            val images = withContext(Dispatchers.Default) {
                content.images.mapNotNull { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
            if (images.size != content.frames.size) throw RainMapException(RainMapError.INVALID_DATA)
            loadedFrom = provider
            loadedAt = AppClock.now()
            _state.value = RainMapUiState(loaded = RainMapLoaded(content.manifest, content.frames, images))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A load that was cancelled (the screen closed, or opened again) must not write its late error over a newer one.
            currentCoroutineContext().ensureActive()
            _state.value = RainMapUiState(error = explain((e as? RainMapException)?.error))
        }
    }

    private fun explain(error: RainMapError?) = when (error) {
        RainMapError.OUTDATED -> "Yağış haritası bir süredir güncellenemedi. Daha sonra tekrar bak."
        RainMapError.INVALID_DATA -> "Harita verisini okuyamadım. Daha sonra tekrar dene."
        else -> "Haritayı indiremedim. İnternet bağlantını kontrol edip tekrar dene."
    }

    fun play() {
        val count = _state.value.loaded?.frames?.size ?: return
        if (count < 2) return
        playJob?.cancel()
        _state.update { it.copy(isPlaying = true) }
        playJob = viewModelScope.launch {
            while (isActive) {
                delay(700)
                _state.update { it.copy(index = (it.index + 1) % count) }
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        _state.update { it.copy(isPlaying = false) }
    }

    /** The screen closed: a load still running must not start the hours with nobody watching. */
    fun close() {
        loadJob?.cancel()
        loadJob = null
        stop()
    }

    fun select(index: Int) {
        val count = _state.value.loaded?.frames?.size ?: return
        stop()
        _state.update { it.copy(index = index.coerceIn(0, count - 1)) }
    }
}
