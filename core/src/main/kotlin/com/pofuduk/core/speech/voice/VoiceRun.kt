package com.pofuduk.core.speech.voice

/**
 * The order of one `speak()` with the on-device voice, and when to give up on it: the system voice then takes over from the
 * sentence that is not there. Only counts; the caller renders, plays and measures the waiting.
 */
class VoiceRun(sentences: Int, private val first: Int = 0) {
    sealed interface Step {
        data object Wait : Step
        data class Play(val index: Int) : Step

        /** The system voice speaks from here on. [late]: the sentence took too long, as opposed to an error. */
        data class System(val from: Int, val late: Boolean) : Step
        data object Done : Step
    }

    private enum class State { WAITING, RENDERED, FAILED }

    private val states = Array(sentences) { State.WAITING }
    private var current = first
    /** How much of the waiting went by with loading. */
    private var loading = 0.0

    fun rendered(i: Int) = set(i, State.RENDERED)
    fun failed(i: Int) = set(i, State.FAILED)
    private fun set(i: Int, state: State) { if (i in states.indices && states[i] == State.WAITING) states[i] = state }
    fun played(i: Int) { current = maxOf(current, i + 1) }
    fun mayRender(i: Int): Boolean = i in states.indices && i in current..current + PREFETCH

    /**
     * @param waited seconds since `speak()`, or since the pause after the sentence before; not while in the background.
     * @param isLoading the model is not there yet, and there is time to wait for it.
     */
    fun next(waited: Double, isLoading: Boolean = false): Step {
        if (current >= states.size) return Step.Done
        if (states[current] == State.RENDERED) return Step.Play(current)
        if (states[current] == State.FAILED) return Step.System(current, late = false)
        if (isLoading) loading = minOf(waited, LOAD_PATIENCE)
        val patience = if (current > first) GAP_PATIENCE else if (isLoading) LOAD_PATIENCE else loading + START_PATIENCE
        return if (waited >= patience) Step.System(current, late = true) else Step.Wait
    }

    companion object {
        /** Seconds to wait for the first sentence and for each following one, and for a player that stands still. */
        const val START_PATIENCE = 2.5
        const val GAP_PATIENCE = 1.5
        const val STALL_PATIENCE = 1.0

        /**
         * Seconds to wait for a model that is still being loaded; [START_PATIENCE] begins after that. Opening the app often leads
         * to a word at once (a stored forecast, no connection), and he should not greet in the other voice because of it.
         */
        const val LOAD_PATIENCE = 8.0

        /** Sentences rendered ahead of the one being heard. */
        const val PREFETCH = 2
    }
}

/** Whether the voice is worth trying in this run of the app: off after an error, or when the phone is too slow for it. */
class VoiceHealth {
    var isUsable = true
        private set
    private var lates = 0
    private var slowStarts = 0

    fun failed() { isUsable = false }
    fun late() { if (++lates >= 2) isUsable = false }
    fun onTime() { lates = 0 }

    /** True: measure once more, the phone may just have been busy. */
    fun warmedUp(seconds: Double): Boolean {
        if (seconds <= SLOW_WARM_UP) { slowStarts = 0; return false }
        if (++slowStarts >= 2) isUsable = false
        return slowStarts == 1
    }

    fun reset() { isUsable = true; lates = 0; slowStarts = 0 }

    companion object {
        /** Seconds the unheard first sentence may take. */
        const val SLOW_WARM_UP = 2.0
    }
}

/**
 * Remembers across launches that the app died while the voice was working: an error in native code cannot be caught, and must not
 * stop the app from opening again and again. [stored] goes to a small file before and after each piece of work. It also remembers
 * that the phone was too slow, so that not every launch begins with waiting for a voice that does not come.
 *
 * @param lastExitWasCrash what the system says about it; null when it does not say.
 */
class VoiceGuard(stored: String?, lastExitWasCrash: Boolean?) {
    private var crashes = 0
    private var isBusy = false
    private var slowBefore = 0
    private var isSlow = false
    private val slow: Int get() = minOf(slowBefore + if (isSlow) 1 else 0, SLOW_LAUNCHES)

    /** The launch before this one ended in the middle of the voice's work, and that counts as a crash. */
    val hasCrashed: Boolean

    init {
        val parts = stored.orEmpty().split(' ').filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
        val isValid = parts.size in 2..3 && parts[0] >= 0 && parts[1] in 0..1
        hasCrashed = isValid && parts[1] == 1 && lastExitWasCrash != false
        if (isValid) {
            crashes = minOf(parts[0], 9) + if (hasCrashed) 1 else 0
            slowBefore = (parts.getOrNull(2) ?: 0).coerceIn(0, SLOW_LAUNCHES)
        }
    }

    val isUsable: Boolean get() = crashes < 2 && slow < SLOW_LAUNCHES
    val stored: String get() = "$crashes ${if (isBusy) 1 else 0}" + if (slow > 0) " $slow" else ""
    fun begin() { isBusy = true }
    fun end() { isBusy = false }

    /**
     * Everything that was to be said was heard to its end. Not after each sentence: an error that always comes at the fourth one
     * would never count twice.
     */
    fun proven() { crashes = 0 }

    /** A sentence was not ready in time, or the unheard one took too long. Counts once in a launch. */
    fun tooSlow() { isSlow = true }

    /** The phone kept up for as long as anyone listened. */
    fun inTime() { slowBefore = 0; isSlow = false }

    /** The user switched the voice off and on. */
    fun reset() { crashes = 0; isBusy = false; inTime() }

    companion object {
        /**
         * Launches in a row in which the phone was too slow, until the voice is no longer tried. Several: a good phone may be hot or
         * save its battery for a day.
         */
        const val SLOW_LAUNCHES = 5
    }
}

/** Rendered sentences, so that a repeated briefing starts at once. The oldest go first. */
class VoiceCache {
    private class Entry(val subtitle: String, val rate: Double, val sentence: VoiceSentence)

    private val entries = ArrayList<Entry>()

    fun sentence(subtitle: String, rate: Double): VoiceSentence? =
        entries.firstOrNull { it.subtitle == subtitle && it.rate == rate }?.sentence

    fun store(sentence: VoiceSentence, subtitle: String, rate: Double) {
        entries.removeAll { it.subtitle == subtitle && it.rate == rate }
        if (sentence.samples.size > CAPACITY) return
        entries += Entry(subtitle, rate, sentence)
        while (entries.sumOf { it.sentence.samples.size } > CAPACITY) entries.removeAt(0)
    }

    fun clear() = entries.clear()

    companion object {
        /** Samples: 8 MB, about 70 seconds. */
        const val CAPACITY = 4_000_000
    }
}
