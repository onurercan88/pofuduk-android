package com.pofuduk.app.share

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import com.pofuduk.core.clip.ClipRecipient
import com.pofuduk.core.clip.ClipTimeline
import com.pofuduk.core.clip.WeatherClip
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoicePlayback
import com.pofuduk.core.speech.voice.VoiceSentence
import com.pofuduk.core.speech.voice.VoiceWordTime
import java.io.File
import kotlin.concurrent.thread

/**
 * Debug builds only: pictures of invented clips, silent and without the voice model, one set per weather and with names and sentences
 * of every length.
 *
 *     adb shell am start -W -n com.pofuduk.app/.share.ClipCheckActivity ; adb logcat -s ClipCheck
 *
 * They land in the app's own folder on the shared storage (`Android/data/com.pofuduk.app/files/clip-check`).
 */
class ClipCheckActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        thread(name = "clip-check") {
            runCatching(::draw).onFailure { Log.e(TAG, "WRONG: failed", it) }
            Log.i(TAG, "done")
            finish()
        }
    }

    private class Sample(
        val theme: WeatherTheme, val place: String, val condition: String, val temperatures: String, val sentence: String,
        val greeting: String = "Canım arkadaşım, merhaba!",
    )

    private val samples = listOf(
        Sample(WeatherTheme.RAINY, "Kahramanmaraş", "Sabah ve akşam yağış ihtimali", "10° / 15°", "Yarın Kahramanmaraş'ta sabah ve akşam yağmur ihtimali var, hava en fazla 15 derece."),
        Sample(WeatherTheme.STORMY, "Mustafakemalpaşa", "Sabah ve öğlen gök gürültülü", "−25° / −18°", "Yarın Mustafakemalpaşa'da sabah ve öğlen gök gürültülü sağanak var, hava en fazla eksi 18 derece."),
        Sample(WeatherTheme.SNOWY, "Mecklenburg-Vorpommern", "Kar ihtimali", "−12° / −3°", "Yarın Mecklenburg-Vorpommern'de sabah kuvvetli yağmur ihtimali, öğlen karla karışık yağmur ihtimali, akşam kar yağışı ihtimali var, hava en fazla eksi 3 derece.", "Canım arkadaşım Abdurrahman Muhammed Can, merhaba!"),
        Sample(WeatherTheme.SUNNY, "İzmir", "Güneşli", "18° / 31°", "Yarın İzmir'de hava güneşli, en fazla 31 derece."),
        Sample(WeatherTheme.CLOUDY, "Afyonkarahisar", "Parçalı bulutlu", "9° / 14°", "Yarın Afyonkarahisar'da hava bulutlu, en fazla 14 derece."),
        Sample(WeatherTheme.WINDY, "Llanfairpwllgwyngyllgogerychwyrndrobwll", "Rüzgârlı", "9° / 14°", "Yarın Çanakkale'de hava rüzgârlı, en fazla 14 derece.", "Merhaba Abdurrahmanoğullarından, ben Pofuduk!"),
    )

    private fun draw() {
        val folder = File(getExternalFilesDir(null), "clip-check").apply { mkdirs() }
        val picture = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888)
        for (sample in samples) {
            val clip = WeatherClip(
                sample.theme, sample.place, "25 Aralık Çarşamba", sample.condition, sample.temperatures,
                listOf(sample.greeting, sample.sentence, ClipRecipient.FRIEND.invitation),
            )
            val timeline = ClipTimeline(clip, clip.sentences.map(::silent))
            val scene = ClipScene(this, timeline)
            val moments = mapOf("greeting" to 1.4, "weather" to timeline.sentences[1].to - 0.7, "invitation" to timeline.nameAt + 1.5, "outro" to timeline.duration - 0.5)
            for ((name, at) in moments) {
                scene.draw(at, picture)
                File(folder, "${sample.theme.name.lowercase()}-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        Log.i(TAG, folder.path)
    }

    /** Three seconds, the words evenly spread. */
    private fun silent(sentence: String) = SpokenWords.spoken(sentence).let { text ->
        val pieces = text.words.map { it.subtitle }.distinct<TextRange>()
        val length = 3 * VoicePlayback.PLAYBACK_RATE
        text to VoiceSentence(ShortArray(length), pieces.mapIndexed { i, piece -> VoiceWordTime(i * length / pieces.size, piece) })
    }

    private companion object {
        const val TAG = "ClipCheck"
    }
}
