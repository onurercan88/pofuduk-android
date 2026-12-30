package com.pofuduk.app.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import com.pofuduk.app.AppClock
import com.pofuduk.app.speech.RealisticVoice
import com.pofuduk.core.clip.ClipForecast
import com.pofuduk.core.clip.ClipName
import com.pofuduk.core.clip.ClipRecipient
import com.pofuduk.core.clip.WeatherClip
import com.pofuduk.core.clip.WeatherClipEngine
import com.pofuduk.core.clip.WeatherClipTexts
import com.pofuduk.core.model.WeatherSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ClipUiState(
    val recipient: ClipRecipient = ClipRecipient.EVERYONE,
    /** Whom he greets by name and who sends his regards, as typed. Gone with the screen, never saved. */
    val receiver: String = "",
    val sender: String = "",
    val isFetching: Boolean = false,
    /** What he is going to say; null until the forecast is there. */
    val clip: WeatherClip? = null,
    /** 0...1 while the video is being made. */
    val progress: Double? = null,
    val file: File? = null,
    /** What went wrong, in words for the user. */
    val problem: String? = null,
) {
    val receiverCheck: ClipName.Check get() = ClipName.check(if (recipient.takesName) receiver else "")
    val senderCheck: ClipName.Check get() = ClipName.check(sender)
}

/**
 * "Pofuduk'tan Video Gönder", from the forecast to the finished file (iOS `ClipStudio.swift`). For the main thread.
 *
 * @param keepsVoice whether the voice is needed after a clip: false while "Gerçekçi ses" is off.
 */
class ClipStudio(
    private val context: Context,
    private val scope: CoroutineScope,
    private val voice: RealisticVoice,
    private val forecast: ClipForecast,
    private val keepsVoice: () -> Boolean,
) {
    private val _state = MutableStateFlow<ClipUiState?>(null)
    /** null = the screen is closed. */
    val state: StateFlow<ClipUiState?> = _state.asStateFlow()

    private val engine = WeatherClipEngine()
    private val maker = ClipMaker(context, voice)
    private var home: WeatherSnapshot? = null
    private var told: WeatherSnapshot? = null
    private var job: Job? = null

    /** The latest video: the next one waits until it has really stopped. */
    private var making: Job? = null

    /** False on a phone that turned out to be too slow for the voice, or where it does not work. */
    val isAvailable: Boolean get() = voice.isUsable

    fun open(home: WeatherSnapshot) {
        this.home = home
        told = null
        _state.value = ClipUiState()
        fetch()
    }

    fun fetch() {
        val home = home ?: return
        told = null
        show { copy(isFetching = true, clip = null, problem = null) }
        start {
            val snapshot = forecast.snapshot(home, AppClock.now())
            currentCoroutineContext().ensureActive()
            told = snapshot
            show { copy(isFetching = false).written() }
            if (_state.value?.clip == null) show { copy(problem = WeatherClipTexts.NO_FORECAST) }
        }
    }

    /**
     * The screen may have been open for long: by now the forecast can be old, and "yarın" another day. True when the
     * text is being written anew.
     */
    fun renewIfOld(): Boolean {
        val state = _state.value ?: return false
        val told = told ?: return false
        if (state.file?.exists() == true || state.progress != null) return false
        val now = AppClock.now()
        if (!told.isStale(now) && engine.clip(told, state.recipient, now)?.date == state.clip?.date) return false
        fetch()
        return true
    }

    fun choose(recipient: ClipRecipient) = show { copy(recipient = recipient).written() }
    fun nameReceiver(typed: String) = show { copy(receiver = typed).written() }
    fun nameSender(typed: String) = show { copy(sender = typed).written() }

    /** The words follow the choice and the names; a name that he refuses is not in them. */
    private fun ClipUiState.written() = copy(
        clip = told?.let { engine.clip(it, recipient, AppClock.now(), receiverCheck.name, senderCheck.name) }, problem = null,
    )

    /** Makes nothing while a name is refused. */
    fun make() {
        val state = _state.value ?: return
        val clip = state.clip ?: return
        if (state.receiverCheck.refusal != null || state.senderCheck.refusal != null) return
        if (state.progress != null || renewIfOld()) return
        show { copy(progress = 0.0, file = null, problem = null) }
        making = start(after = making) {
            try {
                val file = coroutineScope {
                    val progress = MutableStateFlow(0.0)
                    val shown = launch { progress.collect { done -> show { copy(progress = done) } } }
                    maker.make(clip) { progress.value = it }.also { shown.cancel() }
                }
                show { copy(progress = null, file = file) }
            } finally {
                if (!keepsVoice()) voice.remove()
            }
        }
    }

    /** Back to the choice of whom to greet. */
    fun again() {
        show { copy(file = null, problem = null) }
        renewIfOld()
    }

    fun cancel(problem: String? = null) {
        job?.cancel()
        show { copy(progress = null, isFetching = false, problem = problem) }
    }

    /** Without a screen the phone would soon stop the work, and its memory is needed by others. */
    fun appLeftScreen() {
        if (_state.value?.progress != null) cancel(WeatherClipTexts.INTERRUPTED)
    }

    fun close() {
        job?.cancel()
        _state.value = null
    }

    /** "Verilerimi sil". */
    fun erase() {
        close()
        maker.clear()
    }

    private fun start(after: Job? = null, work: suspend () -> Unit): Job {
        job?.cancel()
        return scope.launch {
            after?.join()
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ensureActive()
                Log.w("Pofuduk", "Clip failed: ${e.javaClass.simpleName}: ${e.message}")
                show { copy(isFetching = false, progress = null, problem = if (clip == null) WeatherClipTexts.NO_FORECAST else WeatherClipTexts.FAILED) }
            }
        }.also { job = it }
    }

    private fun show(change: ClipUiState.() -> ClipUiState) = _state.update { it?.change() }
}

/** Opens the system's sheet of apps that take a video. */
fun shareClip(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.clips", file)
    val send = Intent(Intent.ACTION_SEND).setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, WeatherClipTexts.MESSAGE)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newUri(context.contentResolver, WeatherClipTexts.CARD_TITLE, uri)
    context.startActivity(Intent.createChooser(send, null))
}
