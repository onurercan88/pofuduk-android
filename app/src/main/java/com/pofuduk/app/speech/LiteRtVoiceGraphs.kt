package com.pofuduk.app.speech

import android.content.res.AssetManager
import com.pofuduk.core.speech.voice.VoiceGraphs
import com.pofuduk.core.speech.voice.VoiceStepTable
import com.pofuduk.voice.VoiceModelFile
import java.io.File

/**
 * The voice's four graphs from the model files in `assets/voice`. Loading takes a while and belongs to one background thread, like
 * every call. [packed]: folder for the prepared weights, 31 MB (see [VoiceModelFile]).
 */
class LiteRtVoiceGraphs(assets: AssetManager, packed: File, threads: Int) : VoiceGraphs, AutoCloseable {
    private val open = ArrayList<VoiceModelFile>()
    private val text: VoiceModelFile
    private val align: VoiceModelFile
    private val step: VoiceModelFile
    private val decoder: VoiceModelFile

    init {
        fun file(name: String) = VoiceModelFile(assets, "$FOLDER/$name", threads, File(packed, name).path).also { open += it }
        try {
            text = file(TEXT)
            align = file(ALIGN)
            step = file(STEP)
            decoder = file(DECODER)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun text(ids: IntArray, mask: FloatArray, letters: Int): VoiceGraphs.Read {
        val (features, durations) = text.run("ema_text_L$letters", mapOf("ids" to ids, "mask" to mask), "output_0", "output_1")
        return VoiceGraphs.Read(features, durations)
    }

    override fun align(
        features: FloatArray, letterPositions: FloatArray, framePositions: FloatArray, allow: FloatArray, letters: Int, frames: Int,
    ): FloatArray = align.run(
        "ema_align_L${letters}_T$frames",
        mapOf("h" to features, "cg" to letterPositions, "fg" to framePositions, "allow" to allow), "output_0",
    )[0]

    override fun step(x: FloatArray, condition: FloatArray, bc: FloatArray, sg: FloatArray, bias: FloatArray, frames: Int): FloatArray =
        step.run("ema_step_T$frames", mapOf("x" to x, "cond" to condition, "bc" to bc, "sg" to sg, "fbias" to bias), "output_0")[0]

    override fun decode(latents: FloatArray, masks: List<FloatArray>, frames: Int): FloatArray =
        decoder.run("ema_decoder_P$frames", mapOf("z" to latents) + masks.withIndex().associate { (i, mask) -> "m$i" to mask }, "output_0")[0]

    override fun close() {
        open.forEach { runCatching { it.close() } }
        open.clear()
    }

    companion object {
        private const val TEXT = "ema_text_multi_fp32.tflite"
        private const val ALIGN = "ema_align_multi_fp32.tflite"
        private const val STEP = "ema_step_multi_fp32.tflite"
        private const val DECODER = "ema_decoder_multi_fp16.tflite"

        private const val FOLDER = "voice"

        fun stepTable(assets: AssetManager): VoiceStepTable? =
            VoiceStepTable.of(assets.open("$FOLDER/ema_step_table.bin").use { it.readBytes() })
    }
}
