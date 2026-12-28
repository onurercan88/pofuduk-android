package com.pofuduk.core.clip

import com.pofuduk.core.TestClock
import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.provider.WeatherProvider
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.voice.VoiceAlphabet
import com.pofuduk.core.speech.voice.VoiceChunker
import com.pofuduk.core.speech.voice.VoicePlayback
import com.pofuduk.core.speech.voice.VoiceSentence
import com.pofuduk.core.speech.voice.VoiceWordTime
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the iOS `WeatherClipTests`. */
class WeatherClipTest {
    private val engine = WeatherClipEngine()
    private val now = TestClock.date(20) // Saturday, 14 November 2026

    /** Tomorrow is 15 November; [hours] says what each of its hours from 06.00 on brings, null = no hourly data. */
    private fun snapshot(
        condition: WeatherCondition, chance: Int? = null, low: Double = 8.0, high: Double = 15.0, wind: Double? = null, mm: Double? = null,
        place: Place? = null, hours: ((Int) -> Pair<WeatherCondition, Int>)? = null,
    ): WeatherSnapshot {
        val tomorrow = DailyForecast(
            date = TestClock.date(0, day = 15), minTemperature = low, maxTemperature = high, condition = condition,
            precipitationProbability = chance, precipitationSumMm = mm, maxWindKmh = wind,
        )
        val hourly = hours?.let { of ->
            (0 until 24).map { i ->
                val (sky, probability) = of(i)
                HourlyForecast(TestClock.date(6, day = 15).plusSeconds(i * 3600L), 10.0, 10.0, sky, precipitationProbability = probability)
            }
        }.orEmpty()
        val made = TestClock.snapshot(hourly, now = now, daily = listOf(tomorrow))
        return if (place == null) made else made.copy(place = place)
    }

    private fun clip(snapshot: WeatherSnapshot, recipient: ClipRecipient = ClipRecipient.EVERYONE) = assertNotNull(engine.clip(snapshot, recipient, now))

    // What is said

    @Test fun rainForEveryone() {
        val clip = clip(snapshot(WeatherCondition.RAIN, chance = 90, low = 10.3, high = 14.7))
        assertEquals(
            listOf(
                "Merhaba, ben Pofuduk!", "Yarın İstanbul'da yağmur var, hava en fazla 15 derece.", "Şemsiyeni yanına almayı unutma!",
                "Beni telefonuna ücretsiz yükleyebilirsin!",
            ),
            clip.sentences, "his name once",
        )
        assertEquals(WeatherTheme.RAINY, clip.theme)
        assertEquals("İstanbul", clip.place)
        assertEquals("15 Kasım Pazar", clip.date, "a clip is still around when \"yarın\" is over")
        assertEquals("Yağmurlu", clip.condition)
        assertEquals("10° / 15°", clip.temperatures)
    }

    @Test fun snowForMother() {
        val clip = clip(snapshot(WeatherCondition.SNOW, chance = 80, low = -7.0, high = -3.2), ClipRecipient.MOTHER)
        assertEquals(
            listOf(
                "Anneciğim, merhaba!", "Yarın İstanbul'da kar yağışı var, hava en fazla eksi 3 derece.", "Atkını ve bereni takmayı unutma!",
                "Seni çok seviyorum!", "Beni telefonuna ücretsiz yükleyebilirsin, adım Pofuduk!",
            ),
            clip.sentences,
        )
        assertEquals("−7° / −3°", clip.temperatures)
    }

    @Test fun whatIsOnlyPossibleIsCalledPossible() {
        val rain = clip(snapshot(WeatherCondition.RAIN, chance = 45))
        assertEquals("Yarın İstanbul'da yağmur ihtimali var, hava en fazla 15 derece.", rain.sentences[1])
        assertEquals("Yağış ihtimali", rain.condition)
        assertEquals("Kar ihtimali", clip(snapshot(WeatherCondition.SNOW, chance = 45)).condition)
        // Cloudy as a whole, but with a chance that must not be kept back.
        assertEquals("Yarın İstanbul'da yağış ihtimali var, hava en fazla 15 derece.", clip(snapshot(WeatherCondition.CLOUDY, chance = 40)).sentences[1])
    }

    @Test fun hoursDecide() {
        // Likely rain in the morning, snow only possible in the evening.
        val mixed = clip(snapshot(WeatherCondition.SNOW, chance = 90) { i ->
            if (i < 3) WeatherCondition.RAIN to 80 else if (i in 12..14) WeatherCondition.SNOW to 35 else WeatherCondition.CLOUDY to 0
        })
        assertEquals("Yarın İstanbul'da sabah yağmur, akşam kar yağışı ihtimali var, hava en fazla 15 derece.", mixed.sentences[1])
        assertEquals(WeatherTheme.RAINY, mixed.theme)
        // The day is called wet, but no hour is.
        val vague = clip(snapshot(WeatherCondition.RAIN, chance = 90) { WeatherCondition.CLOUDY to 20 })
        assertEquals("Yarın İstanbul'da yağmur ihtimali var, hava en fazla 15 derece.", vague.sentences[1])
        // The hours are dry: the chance of the day as a whole belongs to the night before.
        val dry = clip(snapshot(WeatherCondition.CLOUDY, chance = 70) { WeatherCondition.CLOUDY to 5 })
        assertEquals("Yarın İstanbul'da hava bulutlu, en fazla 15 derece.", dry.sentences[1])
    }

    @Test fun itSaysWhenItFalls() {
        val dry = WeatherCondition.CLOUDY to 0
        fun rain(chance: Int) = WeatherCondition.RAIN to chance
        fun check(
            falling: String, card: String, morning: Pair<WeatherCondition, Int> = dry, afternoon: Pair<WeatherCondition, Int> = dry,
            evening: Pair<WeatherCondition, Int> = dry, night: Pair<WeatherCondition, Int> = dry,
        ) {
            val clip = clip(snapshot(WeatherCondition.RAIN, chance = 90) { i -> listOf(morning, afternoon, evening, night)[i / 6] })
            assertEquals("Yarın İstanbul'da $falling var, hava en fazla 15 derece.", clip.sentences[1])
            assertEquals(card, clip.condition, falling)
        }
        check("sabah yağmur", "Sabah yağmurlu", morning = rain(80))
        check("akşam yağmur ihtimali", "Akşam yağış ihtimali", evening = rain(45))
        check("öğlen kar yağışı ihtimali", "Öğlen kar ihtimali", afternoon = WeatherCondition.SNOW to 35)
        check("akşam yağmur", "Akşam yağmurlu", evening = rain(80), night = rain(90))
        check("gün boyu yağmur", "Yağmurlu", rain(90), rain(90), rain(90), rain(90))
        check("gün boyu yağmur ihtimali", "Yağış ihtimali", rain(45), rain(45), rain(45))
        // The same thing is said once, whatever is in between.
        check("sabah ve akşam yağmur", "Sabah ve akşam yağmurlu", morning = rain(80), evening = rain(80))
        check("sabah ve akşam yağmur, öğlen kuvvetli yağmur", "Sağanak", rain(80), WeatherCondition.HEAVY_RAIN to 80, rain(80))
        // Two things: a time on the card would be wrong for one of them.
        check("sabah yağmur, akşam kar yağışı ihtimali", "Yağmurlu", morning = rain(80), evening = WeatherCondition.SNOW to 35)
        check("sabah yağmur, akşam yağmur ihtimali", "Yağmurlu", morning = rain(80), evening = rain(45))
    }

    @Test fun aShowerInEachPartIsNotAllDay() {
        fun said(chance: Int, wet: List<Int>) = clip(snapshot(WeatherCondition.RAIN, chance = 90) { i ->
            if (i in wet) WeatherCondition.RAIN to chance else WeatherCondition.CLOUDY to 0
        }).let { it.sentences[1] to it.condition }
        // At 11, 12 and 18; the hours after midnight do not count.
        assertEquals("Yarın İstanbul'da sabah, öğlen ve akşam yağmur var, hava en fazla 15 derece." to "Yağmurlu", said(80, listOf(5, 6, 12) + (18..23)))
        assertEquals("Yarın İstanbul'da sabah, öğlen ve akşam yağmur ihtimali var, hava en fazla 15 derece." to "Yağış ihtimali", said(45, listOf(5, 6, 12)))
        // From 10 to 18, nine of the eighteen hours.
        assertEquals("Yarın İstanbul'da gün boyu yağmur var, hava en fazla 15 derece." to "Yağmurlu", said(80, (4..12).toList()))
        // Likely at 11, 12 and 18, merely possible in every other hour: only the possible lasts all day.
        val mixed = clip(snapshot(WeatherCondition.RAIN, chance = 90) { i -> WeatherCondition.RAIN to if (i in listOf(5, 6, 12)) 80 else 30 })
        assertEquals("Yarın İstanbul'da sabah, öğlen ve akşam yağmur var, hava en fazla 15 derece.", mixed.sentences[1])
        val possible = clip(snapshot(WeatherCondition.RAIN, chance = 45) { WeatherCondition.RAIN to 30 })
        assertEquals("Yarın İstanbul'da gün boyu yağmur ihtimali var, hava en fazla 15 derece.", possible.sentences[1])
    }

    @Test fun drizzleJoinsTheRain() {
        fun check(falling: String, card: String, afternoon: Pair<WeatherCondition, Int>) {
            val clip = clip(snapshot(WeatherCondition.RAIN, chance = 90) { i ->
                if (i < 6) WeatherCondition.DRIZZLE to 80 else if (i < 12) afternoon else WeatherCondition.CLOUDY to 0
            })
            assertEquals("Yarın İstanbul'da $falling var, hava en fazla 15 derece.", clip.sentences[1])
            assertEquals(card, clip.condition, falling)
        }
        check("sabah ve öğlen yağmur", "Sabah ve öğlen yağmurlu", WeatherCondition.RAIN to 80)
        // Not rain that is only possible; and on its own it stays what it is.
        check("sabah çisenti, öğlen yağmur ihtimali", "Çisenti", WeatherCondition.RAIN to 45)
        check("sabah çisenti", "Sabah çisenti", WeatherCondition.CLOUDY to 0)
    }

    @Test fun aPossibleStormDoesNotHideTheLikelyRainBesideIt() {
        // Both in the afternoon: rain at 13, a storm at 16.
        fun day(storm: Int) = clip(snapshot(WeatherCondition.THUNDERSTORM, chance = 80) { i ->
            if (i == 7) WeatherCondition.RAIN to 80 else if (i == 10) WeatherCondition.THUNDERSTORM to storm else WeatherCondition.CLOUDY to 0
        })
        val rain = day(storm = 35)
        assertEquals("Yarın İstanbul'da öğlen yağmur var, hava en fazla 15 derece.", rain.sentences[1])
        assertEquals("Öğlen yağmurlu", rain.condition)
        assertEquals(WeatherTheme.RAINY, rain.theme)
        val storm = day(storm = 70)
        assertEquals("Yarın İstanbul'da öğlen gök gürültülü sağanak var, hava en fazla 15 derece.", storm.sentences[1])
        assertEquals("Öğlen gök gürültülü", storm.condition)
        assertEquals(WeatherTheme.STORMY, storm.theme)
    }

    @Test fun theHoursAfterMidnightAreAnotherDay() {
        val home = snapshot(WeatherCondition.CLOUDY, chance = 5) { i -> if (i >= 18) WeatherCondition.RAIN to 90 else WeatherCondition.CLOUDY to 0 }
        val dry = "Yarın İstanbul'da hava bulutlu, en fazla 15 derece."
        assertEquals(dry, clip(home).sentences[1])
        assertEquals("Bulutlu", clip(home).condition)
        // Tonight is wet too, which makes the day as a whole "rainy".
        val wetNights = home.copy(
            daily = home.daily.map { it.copy(condition = WeatherCondition.RAIN) },
            hourly = (0..5).map {
                HourlyForecast(TestClock.date(it, day = 15), 10.0, 10.0, WeatherCondition.RAIN, precipitationProbability = 90)
            } + home.hourly,
        )
        assertEquals(dry, clip(wetNights).sentences[1])
        assertEquals(WeatherTheme.CLOUDY, clip(wetNights).theme)
    }

    @Test fun aDryDayIsNamedAfterMostOfIt() {
        // Fog before dawn makes the day as a whole "foggy".
        val sunny = clip(snapshot(WeatherCondition.FOG, chance = 0) { WeatherCondition.CLEAR to 0 })
        assertEquals("Yarın İstanbul'da hava güneşli, en fazla 15 derece.", sunny.sentences[1])
        assertEquals("Güzel bir gün seni bekliyor!", sunny.sentences[2])
        assertEquals("Güneşli", sunny.condition)
        assertEquals(WeatherTheme.SUNNY, sunny.theme)
    }

    @Test fun aPlaceWithoutANameIsNotForOthers() {
        val place = snapshot(WeatherCondition.CLEAR).place
        assertTrue(PlaceMention.hasName(place))
        for (name in listOf(PlaceMention.UNNAMED_HERE, PlaceMention.UNNAMED_PLACE)) assertFalse(PlaceMention.hasName(place.copy(name = name)))
    }

    @Test fun dryDays() {
        val sunny = clip(snapshot(WeatherCondition.CLEAR, chance = 0, high = 24.0))
        assertEquals("Yarın İstanbul'da hava güneşli, en fazla 24 derece.", sunny.sentences[1])
        assertEquals("Güneş gözlüğünü takmayı unutma!", sunny.sentences[2])
        assertEquals(WeatherTheme.SUNNY, sunny.theme)
        assertEquals("Bol bol su içmeyi unutma!", clip(snapshot(WeatherCondition.CLEAR, chance = 0, high = 34.0)).sentences[2])
        assertEquals("Sıkı giyinmeyi unutma!", clip(snapshot(WeatherCondition.CLEAR, chance = 0, high = 4.0)).sentences[2])
        assertEquals("Parçalı bulutlu", clip(snapshot(WeatherCondition.PARTLY_CLOUDY, chance = 0)).condition)
        val windy = clip(snapshot(WeatherCondition.CLEAR, chance = 0, wind = 45.0))
        assertEquals(WeatherTheme.WINDY, windy.theme)
        assertEquals("Rüzgâra dikkat et, şapkan uçmasın!", windy.sentences[2])
    }

    @Test fun themes() {
        val expected = mapOf(
            WeatherCondition.THUNDERSTORM to WeatherTheme.STORMY, WeatherCondition.HAIL to WeatherTheme.STORMY,
            WeatherCondition.SLEET to WeatherTheme.SNOWY, WeatherCondition.DRIZZLE to WeatherTheme.RAINY,
            WeatherCondition.HEAVY_RAIN to WeatherTheme.RAINY, WeatherCondition.FOG to WeatherTheme.CLOUDY,
            WeatherCondition.WINDY to WeatherTheme.WINDY, WeatherCondition.PARTLY_CLOUDY to WeatherTheme.SUNNY,
        )
        for ((condition, theme) in expected) {
            assertEquals(theme, clip(snapshot(condition, chance = if (condition.isPrecipitation) 80 else 0)).theme, "$condition")
        }
    }

    @Test fun onlyTheCityIsNamed() {
        val home = TestClock.snapshot(emptyList(), now = now).place.copy(district = "Kadıköy")
        val clip = clip(snapshot(WeatherCondition.CLOUDY, chance = 0, place = home))
        assertEquals("İstanbul", clip.place)
        assertTrue(clip.sentences.none { "Kadıköy" in it })
    }

    @Test fun noClipWithoutTomorrow() {
        assertNull(engine.clip(TestClock.snapshot(emptyList(), now = now), ClipRecipient.EVERYONE, now))
    }

    @Test fun theVoiceKnowsEveryLetter() {
        for (condition in WeatherCondition.entries) for (chance in listOf(0, 45, 90)) for (recipient in ClipRecipient.entries) {
            for (sentence in clip(snapshot(condition, chance = chance, high = -12.0), recipient).sentences) {
                val pieces = VoiceChunker.pieces(SpokenWords.spoken(sentence).text, VoicePlayback.modelSpeed(1.0))
                assertTrue(pieces.isNotEmpty() && pieces.all { VoiceAlphabet.ids(it.text) != null }, sentence)
            }
        }
    }

    // When it is heard

    /** A second per sentence, its words evenly spread. */
    private fun voice(sentence: String) = SpokenWords.spoken(sentence).let { text ->
        val pieces = text.words.map { it.subtitle }.distinct()
        text to VoiceSentence(
            ShortArray(VoicePlayback.PLAYBACK_RATE) { 1_000 },
            pieces.mapIndexed { i, range -> VoiceWordTime(i * VoicePlayback.PLAYBACK_RATE / pieces.size, range) },
        )
    }

    private fun timeline(): ClipTimeline {
        val clip = clip(snapshot(WeatherCondition.RAIN, chance = 90))
        return ClipTimeline(clip, clip.sentences.map(::voice))
    }

    @Test fun oneAfterTheOther() {
        val timeline = timeline()
        assertEquals(listOf(0.7, 2.05, 3.4, 4.75), timeline.sentences.map { Math.round(it.from * 1000) / 1000.0 })
        assertEquals(4.75, timeline.nameAt, 1e-9)
        assertEquals(5.75 + 1.6, timeline.duration, 1e-9)
        assertEquals((timeline.duration * 48_000).toInt(), timeline.samples.size)
        fun heard(at: Double) = timeline.samples[(at * 48_000).toInt()].toInt()
        assertEquals(0, heard(0.3), "it begins with a silent smile")
        assertEquals(1_000, heard(1.2))
        assertEquals(0, heard(1.9), "a pause between the sentences")
        assertEquals(1_000, heard(2.5))
        assertEquals(1_000, heard(4.9), "the invitation")
        assertEquals(0, heard(5.8), "no giggle")
        assertEquals(0, heard(timeline.duration - 0.1))
        assertEquals(2, timeline.changes.size)
        timeline.changes.zip(listOf(0.7, 5.87)).forEach { (change, at) -> assertEquals(at, change, 1e-9) }
    }

    // Whose forecast

    @Test fun alwaysOpenMeteosForecast() = runTest {
        val forecast = ClipForecast(object : WeatherProvider {
            override val source = WeatherDataSource.OPEN_METEO
            override val maxForecastDays = 7
            override suspend fun fetchSnapshot(place: Place) = snapshot(WeatherCondition.SNOW, chance = 90)
        })
        suspend fun told(home: WeatherSnapshot) = forecast.snapshot(home, now).daily.first().condition
        val own = snapshot(WeatherCondition.RAIN, chance = 90)
        assertEquals(WeatherCondition.RAIN, told(own))
        assertEquals(WeatherCondition.SNOW, told(own.copy(crossCheckSource = WeatherDataSource.APPLE_WEATHER)))
        assertEquals(WeatherCondition.SNOW, told(own.copy(source = WeatherDataSource.APPLE_WEATHER)))
        assertEquals(WeatherCondition.SNOW, told(own.copy(expiresAt = now)))
    }

    @Test fun picturesFollowTheSound() {
        val timeline = timeline()
        val smile = timeline.moment(0.3)
        assertNull(smile.sentence)
        assertEquals(CharacterMood.HAPPY, smile.appearance.mood)
        assertNull(smile.appearance.speechCue)

        // "Yarın İstanbul'da yağmur var, hava en fazla 15 derece.": nine pieces, the eighth is "15".
        val number = timeline.moment(2.05 + 7.5 / 9)
        assertEquals(CharacterMood.SPEAKING, number.appearance.mood)
        assertEquals("15", number.sentence?.text?.let { text -> number.spoken?.let { text.substring(it.location, it.location + it.length) } })
        assertEquals("onbeş", number.appearance.speechCue?.word, "the mouth says the number")
        assertEquals(7.5 / 9, number.sentenceAge, 1e-9)

        val pause = timeline.moment(3.2)
        assertEquals("Yarın İstanbul'da yağmur var, hava en fazla 15 derece.", pause.sentence?.text, "it stays until the next one")
        assertNull(pause.spoken)
        assertNull(pause.outroAge)

        // The app's name comes with the invitation, whose words are followed like all the others.
        val inviting = timeline.moment(timeline.nameAt + 0.5)
        assertEquals(CharacterMood.SPEAKING, inviting.appearance.mood)
        assertEquals(ClipRecipient.EVERYONE.invitation, inviting.sentence?.text)
        assertNotNull(inviting.spoken)
        assertEquals(0.5, assertNotNull(inviting.outroAge), 1e-9)

        val outro = timeline.moment(timeline.duration - 0.1)
        assertEquals(CharacterMood.CELEBRATING, outro.appearance.mood)
        assertEquals(ClipRecipient.EVERYONE.invitation, outro.sentence?.text, "it stays to be read")
        assertNull(outro.spoken)
        assertEquals(2.5, assertNotNull(outro.outroAge), 1e-9)
        // He does not laugh in a video.
        assertTrue((0..73).all { timeline.moment(it / 10.0).appearance.tapReaction == null })
    }

    // Another sample rate

    private fun tone(hertz: Double, rate: Int) = ShortArray(rate / 4) { (20_000 * sin(2 * PI * hertz * it / rate)).toInt().toShort() }

    private fun loudness(sound: List<Double>) = sqrt(sound.drop(500).dropLast(500).sumOf { it * it } / (sound.size - 1_000))

    @Test fun tonesComeThrough() {
        for (hertz in listOf(200.0, 3_000.0, 12_000.0)) {
            val made = ClipSounds.resampled(tone(hertz, 56_640), 56_640, 48_000)
            assertEquals(12_000, made.size)
            val ideal = tone(hertz, 48_000)
            val error = loudness(made.indices.map { (made[it] - ideal[it]).toDouble() })
            assertTrue(20 * log10(14_142 / error) > 80, "$hertz Hz")
        }
        // Above half the new rate: gone, not heard as another tone.
        val gone = loudness(ClipSounds.resampled(tone(26_000.0, 56_640), 56_640, 48_000).map { it.toDouble() })
        assertTrue(20 * log10(maxOf(gone, 0.1) / 14_142) < -70)
    }
}
