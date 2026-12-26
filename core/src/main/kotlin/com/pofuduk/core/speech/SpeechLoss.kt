package com.pofuduk.core.speech

/** When what is being said counts as lost although nobody stopped it. */
object SpeechLoss {
    /**
     * [change] is what Android's `AudioManager` reports (`AUDIOFOCUS_*`; there is no Android in this module). A call or another player
     * ends his speech. "May duck" does not: it comes with every message sound, and with TalkBack reading his own speech card.
     */
    fun byFocus(change: Int): Boolean = change == FOCUS_LOSS || change == FOCUS_LOSS_TRANSIENT

    /**
     * Milliseconds without any sign from a voice until it is given up: one that dies does not say so. Grows with the sentence, for
     * voices that report no single words.
     */
    fun patienceMillis(sentence: String): Long = 5_000L + 150L * sentence.length

    private const val FOCUS_LOSS = -1
    private const val FOCUS_LOSS_TRANSIENT = -2
}
