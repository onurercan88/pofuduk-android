package com.pofuduk.app.share

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import com.pofuduk.core.clip.ClipTimeline
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Writes pictures and one mono sound track into an MP4 (H.264 and AAC), with the phone's own encoders. One thread only. */
class ClipFile(private val file: File, private val framesPerSecond: Int) : AutoCloseable {
    private class PictureEncoder(val codec: MediaCodec, val input: Surface, val width: Int, val height: Int)

    private val encoder = startedEncoder()
    val width get() = encoder.width
    val height get() = encoder.height

    /** @param picture frame n, [width] x [height]; it is copied before the next one is asked for. */
    fun write(frames: Int, samples: ShortArray, picture: (Int) -> Bitmap) {
        val unfinished = File("${file.path}.part")
        var muxer: MediaMuxer? = null
        try {
            val (soundFormat, sound) = encoded(samples)
            val codec = encoder.codec
            val target = MediaMuxer(unfinished.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val info = MediaCodec.BufferInfo()
            var pictureTrack = -1
            var soundTrack = -1
            var nextSound = 0

            fun writeSound(until: Long) {
                while (nextSound < sound.size && sound[nextSound].micros <= until) {
                    val piece = sound[nextSound++]
                    val about = MediaCodec.BufferInfo().apply { set(0, piece.bytes.size, piece.micros, MediaCodec.BUFFER_FLAG_KEY_FRAME) }
                    target.writeSampleData(soundTrack, ByteBuffer.wrap(piece.bytes), about)
                }
            }

            /** Takes what is ready. True after the last picture. */
            fun drain(wait: Long, patience: Patience? = null): Boolean {
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, wait)
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        pictureTrack = target.addTrack(codec.outputFormat)
                        soundTrack = target.addTrack(soundFormat)
                        target.start()
                    } else if (i >= 0) {
                        patience?.reset()
                        // The codec's own settings are in the format already.
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            writeSound(info.presentationTimeUs)
                            target.writeSampleData(pictureTrack, checkNotNull(codec.getOutputBuffer(i)), info)
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    } else {
                        return false
                    }
                }
            }

            PictureInput(encoder.input, width, height).use { input ->
                for (n in 0 until frames) {
                    input.show(picture(n), n * 1_000_000_000L / framesPerSecond)
                    drain(0)
                }
            }
            codec.signalEndOfInputStream()
            val patience = Patience()
            while (!drain(WAIT, patience)) patience.check()
            writeSound(Long.MAX_VALUE)
            target.stop()
            if (!unfinished.renameTo(file)) throw IOException("cannot rename the clip")
        } finally {
            muxer?.let { runCatching { it.release() } }
            unfinished.delete()
        }
    }

    override fun close() {
        encoder.codec.release()
        encoder.input.release()
    }

    /** Phones differ in what they can encode, so the first encoder that starts is taken: full size before the smaller one. */
    private fun startedEncoder(): PictureEncoder {
        var trouble: Throwable? = null
        for ((width, height) in SIZES) {
            for (codecInfo in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                if (!codecInfo.isEncoder || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && codecInfo.isAlias)) continue
                if (MediaFormat.MIMETYPE_VIDEO_AVC !in codecInfo.supportedTypes) continue
                val can = codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities ?: continue
                if (!can.areSizeAndRateSupported(width, height, framesPerSecond.toDouble())) continue
                var codec: MediaCodec? = null
                try {
                    codec = MediaCodec.createByCodecName(codecInfo.name)
                    codec.configure(pictureFormat(width, height), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    val input = codec.createInputSurface()
                    codec.start()
                    return PictureEncoder(codec, input, width, height)
                } catch (e: Exception) {
                    codec?.release()
                    trouble = e
                }
            }
        }
        throw IllegalStateException("no encoder for pictures", trouble)
    }

    private fun pictureFormat(width: Int, height: Int) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, width * height * 2) // about 4 Mbit/s for 1080 x 1920
        setInteger(MediaFormat.KEY_FRAME_RATE, framesPerSecond)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
        setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    }

    private class SoundPiece(val bytes: ByteArray, val micros: Long)

    /** The whole track at once: a few hundred kilobytes. */
    private fun encoded(samples: ShortArray): Pair<MediaFormat, List<SoundPiece>> {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, ClipTimeline.RATE, 1).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            codec.start()
            val pieces = ArrayList<SoundPiece>()
            var format: MediaFormat? = null
            val info = MediaCodec.BufferInfo()
            // The encoder puts this much silence in front of what it gets, so it gets that much less of the clip's silent beginning.
            var at = minOf(PRIMING, samples.size)
            var isFed = false
            val patience = Patience()
            while (true) {
                val i = if (isFed) -1 else codec.dequeueInputBuffer(WAIT)
                if (i >= 0) {
                    patience.reset()
                    val buffer = checkNotNull(codec.getInputBuffer(i))
                    val count = minOf(buffer.remaining() / 2, samples.size - at)
                    buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(samples, at, count)
                    isFed = count == 0
                    val micros = (at - PRIMING).coerceAtLeast(0) * 1_000_000L / ClipTimeline.RATE
                    codec.queueInputBuffer(i, 0, count * 2, micros, if (isFed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    at += count
                }
                val o = codec.dequeueOutputBuffer(info, WAIT)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
                if (o < 0) {
                    patience.check()
                    continue
                }
                patience.reset()
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val buffer = checkNotNull(codec.getOutputBuffer(o))
                    pieces += SoundPiece(ByteArray(info.size).also { buffer.position(info.offset); buffer.get(it) }, info.presentationTimeUs)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return checkNotNull(format) to pieces
            }
        } finally {
            codec.release()
        }
    }

    /** A codec that says nothing for too long ends the work instead of holding it up for ever. */
    class Patience {
        private var since = SystemClock.elapsedRealtime()

        fun reset() {
            since = SystemClock.elapsedRealtime()
        }

        fun check() {
            if (SystemClock.elapsedRealtime() - since > 10_000) throw IOException("the codec does not answer")
        }
    }

    private companion object {
        val SIZES = listOf(1080 to 1920, 720 to 1280)

        /** Microseconds. */
        const val WAIT = 10_000L

        /** Samples; what Android's AAC encoder adds. */
        const val PRIMING = 2_048
    }
}

/** The encoder's input: shows bitmaps with a time stamp, which only OpenGL can set. */
private class PictureInput(surface: Surface, private val width: Int, private val height: Int) : AutoCloseable {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE

    /** OpenGL reads it again for every picture, and holds only its address. */
    private val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
    private var isNew = true

    init {
        try {
            open(surface)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun open(surface: Surface) {
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "eglInitialize" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            RECORDABLE, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0) { "eglChooseConfig" }
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        window = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, window, window, context)) { "eglMakeCurrent" }

        val program = GLES20.glCreateProgram()
        for ((type, source) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(program, shader)
        }
        GLES20.glLinkProgram(program)
        val isLinked = IntArray(1).also { GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, it, 0) }[0] == GLES20.GL_TRUE
        check(isLinked) { "glLinkProgram" }
        GLES20.glUseProgram(program)
        val place = GLES20.glGetAttribLocation(program, "place")
        GLES20.glEnableVertexAttribArray(place)
        GLES20.glVertexAttribPointer(place, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0])
        for ((key, value) in listOf(
            GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_NEAREST, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_NEAREST,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE,
        )) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, key, value)
        GLES20.glViewport(0, 0, width, height)
    }

    fun show(picture: Bitmap, nanos: Long) {
        if (isNew) GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0) else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, picture)
        isNew = false
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, window, nanos)
        check(EGL14.eglSwapBuffers(display, window)) { "eglSwapBuffers ${EGL14.eglGetError()}" }
    }

    override fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        // Not eglTerminate: the display belongs to the whole process, and the map or the screen may be using it.
        EGL14.eglReleaseThread()
    }

    private companion object {
        /** EGL_RECORDABLE_ANDROID; the constant itself is newer than our oldest Android. */
        const val RECORDABLE = 0x3142
        const val VERTEX = "attribute vec2 place; varying vec2 at; void main() { at = vec2(place.x, -place.y) * 0.5 + 0.5; gl_Position = vec4(place, 0.0, 1.0); }"
        const val FRAGMENT = "precision highp float; varying vec2 at; uniform sampler2D picture; void main() { gl_FragColor = texture2D(picture, at); }"
    }
}
