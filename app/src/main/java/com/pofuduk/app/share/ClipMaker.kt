package com.pofuduk.app.share

import android.content.Context
import android.graphics.Bitmap
import com.pofuduk.app.speech.RealisticVoice
import com.pofuduk.core.clip.ClipTimeline
import com.pofuduk.core.clip.WeatherClip
import com.pofuduk.core.speech.SpokenWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Makes the MP4 of a clip, all of it on this phone. One at a time. */
class ClipMaker(private val context: Context, private val voice: RealisticVoice) {
    private val folder = File(context.cacheDir, "clips")

    /** [onProgress] (0...1) is called on other threads. Stops soon after its coroutine is cancelled, and then leaves nothing behind. */
    suspend fun make(clip: WeatherClip, onProgress: (Double) -> Unit): File {
        val texts = clip.sentences.map(SpokenWords::spoken)
        val spoken = voice.sentences(texts) { onProgress(VOICE_SHARE * it / texts.size) }
        return withContext(Dispatchers.IO) {
            val timeline = ClipTimeline(clip, texts.zip(spoken))
            clear(before = System.currentTimeMillis() - AN_HOUR) // not a clip that another app may still be sending
            folder.mkdirs()
            val file = File(folder, "pofuduk-${System.currentTimeMillis()}.mp4")
            draw(timeline, file) { onProgress(VOICE_SHARE + (1 - VOICE_SHARE) * it) }
            file
        }
    }

    fun clear(before: Long = Long.MAX_VALUE) {
        folder.listFiles()?.forEach { if (it.lastModified() < before) it.delete() }
    }

    /** Drawing takes the longest, so several painters share the pictures: painter p draws p, p + count, p + 2 x count … */
    private suspend fun draw(timeline: ClipTimeline, file: File, onProgress: (Double) -> Unit) {
        val working = currentCoroutineContext()
        val frames = (timeline.duration * FRAMES_PER_SECOND).toInt()
        val count = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)
        val threads = Executors.newFixedThreadPool(count)
        try {
            ClipFile(file, FRAMES_PER_SECOND).use { output ->
                val painters = List(count) { ClipScene(context, timeline) to Bitmap.createBitmap(output.width, output.height, Bitmap.Config.ARGB_8888) }
                fun drawn(n: Int): Bitmap {
                    val (scene, picture) = painters[n % count]
                    scene.draw(n.toDouble() / FRAMES_PER_SECOND, picture)
                    return picture
                }
                drawn(0) // what the painters share is made by one of them
                val coming = ArrayDeque<Future<Bitmap>>()
                fun order(n: Int) {
                    if (n < frames) coming += threads.submit(Callable { drawn(n) })
                }
                repeat(count, ::order)
                output.write(frames, timeline.samples) { n ->
                    working.ensureActive()
                    if (n > 0) order(n - 1 + count) // the picture before is in the file, so its painter is free
                    onProgress(n.toDouble() / frames)
                    coming.removeFirst().get()
                }
            }
        } finally {
            threads.shutdownNow()
        }
    }

    private companion object {
        const val FRAMES_PER_SECOND = 30
        const val VOICE_SHARE = 0.25
        const val AN_HOUR = 3_600_000L
    }
}
