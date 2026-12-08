package com.pofuduk.app.minigame

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import com.pofuduk.core.minigame.WeatherAdventureFeedback
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import java.lang.ref.WeakReference

/**
 * The effects of the mini game. Sounds are built in the app ([WeatherAdventureSound]) and played without asking for
 * audio focus, so music of other apps goes on at its own volume. Vibration is the system's haptic feedback, which needs
 * no permission and follows the system setting.
 */
class AdventureFeedback(context: Context) : WeatherAdventureFeedback {
    private val accessibility = context.applicationContext.getSystemService(AccessibilityManager::class.java)
    private val tracks = mutableMapOf<WeatherAdventureSound, AudioTrack>()
    private var view = WeakReference<View>(null)

    /** The view the game is on: haptics are performed on it. */
    fun attach(view: View?) {
        this.view = WeakReference(view)
    }

    override fun prepare() {
        if (tracks.isNotEmpty()) return
        for (sound in WeatherAdventureSound.entries) {
            makeTrack(sound.samples())?.let { tracks[sound] = it }
        }
    }

    private fun makeTrack(samples: ShortArray): AudioTrack? = runCatching {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(WeatherAdventureSound.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        if (track.write(samples, 0, samples.size) != samples.size) {
            track.release()
            return null
        }
        track
    }.getOrNull()

    override fun play(sound: WeatherAdventureSound) {
        val track = tracks[sound] ?: return
        // A sound that cannot be played is no reason to end a game.
        runCatching {
            if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
            track.reloadStaticData()
            track.play()
        }
    }

    override fun haptic(haptic: WeatherAdventureHaptic) {
        val modern = Build.VERSION.SDK_INT >= 30
        val constant = when (haptic) {
            WeatherAdventureHaptic.COLLECT -> HapticFeedbackConstants.CLOCK_TICK
            WeatherAdventureHaptic.SHIELD -> HapticFeedbackConstants.CONTEXT_CLICK
            WeatherAdventureHaptic.DAMAGE -> HapticFeedbackConstants.LONG_PRESS
            WeatherAdventureHaptic.SUCCESS -> if (modern) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            WeatherAdventureHaptic.FAILURE -> if (modern) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        }
        view.get()?.performHapticFeedback(constant)
    }

    @Suppress("DEPRECATION")
    override fun announce(words: String) {
        val manager = accessibility?.takeIf { it.isEnabled } ?: return
        val event = if (Build.VERSION.SDK_INT >= 30) AccessibilityEvent() else AccessibilityEvent.obtain()
        event.eventType = AccessibilityEvent.TYPE_ANNOUNCEMENT
        event.packageName = view.get()?.context?.packageName
        event.text.add(words)
        manager.sendAccessibilityEvent(event)
    }

    override fun close() {
        tracks.values.forEach { it.release() }
        tracks.clear()
    }
}
