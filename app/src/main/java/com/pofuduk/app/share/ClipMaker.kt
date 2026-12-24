package com.pofuduk.app.share

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.pofuduk.app.speech.RealisticVoice
import com.pofuduk.core.clip.ClipSounds
import com.pofuduk.core.clip.ClipTimeline
import com.pofuduk.core.clip.WeatherClip
import com.pofuduk.core.model.TapReaction
import com.pofuduk.core.speech.SpokenWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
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
            val laugh = decoded(context.assets, "voice/${checkNotNull(TapReaction.recording(clip.laugh))}")
            val timeline = ClipTimeline(clip, texts.zip(spoken), laugh)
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

/** A mono sound file of the app, at the clip's rate. */
internal fun decoded(assets: AssetManager, name: String): ShortArray {
    val extractor = MediaExtractor()
    try {
        assets.openFd(name).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        val format = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        val codec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val pieces = ArrayList<ShortArray>()
            val info = MediaCodec.BufferInfo()
            val patience = ClipFile.Patience()
            var isFed = false
            while (true) {
                val i = if (isFed) -1 else codec.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(i)), 0)
                    isFed = size < 0
                    codec.queueInputBuffer(i, 0, maxOf(size, 0), maxOf(extractor.sampleTime, 0), if (isFed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    extractor.advance()
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o < 0) {
                    patience.check()
                    continue
                }
                patience.reset()
                val buffer = checkNotNull(codec.getOutputBuffer(o)).order(ByteOrder.nativeOrder()).asShortBuffer()
                pieces += ShortArray(info.size / 2).also { buffer.get(it) }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            check(codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1) { "$name is not mono" }
            val all = ShortArray(pieces.sumOf { it.size })
            pieces.fold(0) { at, piece -> piece.copyInto(all, at); at + piece.size }
            return ClipSounds.resampled(all, codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE), ClipTimeline.RATE)
        } finally {
            codec.release()
        }
    } finally {
        extractor.release()
    }
}
