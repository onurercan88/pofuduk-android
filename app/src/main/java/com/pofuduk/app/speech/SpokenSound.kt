package com.pofuduk.app.speech

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.pofuduk.core.speech.SpeechLoss

/**
 * The phone's sound while he speaks or laughs or a video plays (iOS `SharedSpokenSession`): other apps are turned down meanwhile, and [onLost]
 * tells when it is taken away: headphones pulled out (Android would go on through the loudspeaker), a call, another player. It is
 * closed then, and nothing opens it again by itself. Main thread only, except [closeSoon].
 *
 * @param contentType one of `AudioAttributes.CONTENT_TYPE_*`
 */
class SpokenSound(context: Context, contentType: Int) {
    var onLost: () -> Unit = {}

    private val context = context.applicationContext
    private val audio = this.context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var isOpen = false
    private val closing = Runnable { close() }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = lose()
    }

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(contentType).build())
        .setOnAudioFocusChangeListener({ change -> if (SpeechLoss.byFocus(change)) lose() }, main)
        .build()

    /** Just before the first sound. Already open, it stays so. */
    fun open() {
        main.removeCallbacks(closing)
        if (isOpen) return
        isOpen = true
        ContextCompat.registerReceiver(
            context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        audio.requestAudioFocus(focus) // refused, he is heard all the same
    }

    /** Unless something else is said until then: other apps' music must not swell up between two parts of a narration. Any thread. */
    fun closeSoon(after: Long = LINGER_MILLIS) {
        main.removeCallbacks(closing)
        main.postDelayed(closing, after)
    }

    fun close() {
        main.removeCallbacks(closing)
        if (!isOpen) return
        isOpen = false
        context.unregisterReceiver(unplugged)
        audio.abandonAudioFocusRequest(focus)
    }

    private fun lose() {
        if (!isOpen) return // was on its way when it was closed
        close()
        onLost()
    }

    private companion object {
        /** Longer than the pause between two parts (1 s, `HomeViewModel`). */
        const val LINGER_MILLIS = 1_500L
    }
}
