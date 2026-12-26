package com.pofuduk.core.datetime

import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.util.TurkishLocale
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.roundedInt
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Locale-independent Turkish formatting (identical output on every device). */
object TurkishFormatting {
    /** "14.00" style clock time in the given time zone. */
    fun clockTime(instant: Instant, zone: ZoneId): String {
        val z = instant.atZone(zone)
        return String.format(Locale.ROOT, "%02d.%02d", z.hour, z.minute)
    }

    /** Rounded temperature as spoken text, e.g. "24 derece", "eksi 3 derece". */
    fun temperature(value: Double): String {
        val rounded = value.roundedInt()
        return if (rounded < 0) "eksi ${-rounded} derece" else "$rounded derece"
    }

    /** "4 ile 9 derece arasında", "eksi 2 ile 3 derece arasında", "5 derece civarında". */
    fun temperatureRange(low: Double, high: Double): String {
        val from = low.roundedInt()
        if (from == high.roundedInt()) return "${temperature(low)} civarında"
        return "${if (from < 0) "eksi ${-from}" else "$from"} ile ${temperature(high)} arasında"
    }

    /** Compact temperature for UI, e.g. "24°". */
    fun shortTemperature(value: Double): String = "${value.roundedInt()}°"

    val weekdayNames = listOf("Pazar", "Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi")
    val monthNames = listOf(
        "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran",
        "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık",
    )

    /** Weekday name for a Foundation-style weekday (1 = Sunday). */
    fun weekdayName(instant: Instant, zone: ZoneId): String = weekdayNames[instant.foundationWeekday(zone) - 1]

    /** "8 Aralık" */
    fun dayMonth(instant: Instant, zone: ZoneId): String {
        val d = instant.atZone(zone)
        return "${d.dayOfMonth} ${monthNames[d.monthValue - 1]}"
    }

    /** "14 Kasım Cumartesi" */
    fun longDate(instant: Instant, zone: ZoneId): String {
        val d = instant.atZone(zone)
        return "${d.dayOfMonth} ${monthNames[d.monthValue - 1]} ${weekdayName(instant, zone)}"
    }

    fun conditionName(condition: WeatherCondition, isDay: Boolean = true): String = when (condition) {
        WeatherCondition.CLEAR -> if (isDay) "güneşli" else "açık"
        WeatherCondition.PARTLY_CLOUDY -> "parçalı bulutlu"
        WeatherCondition.CLOUDY -> "bulutlu"
        WeatherCondition.FOG -> "sisli"
        WeatherCondition.DRIZZLE -> "çisentili"
        WeatherCondition.RAIN -> "yağmurlu"
        WeatherCondition.HEAVY_RAIN -> "kuvvetli yağışlı"
        WeatherCondition.THUNDERSTORM -> "gök gürültülü sağanaklı"
        WeatherCondition.SNOW -> "karlı"
        WeatherCondition.SLEET -> "karla karışık yağmurlu"
        WeatherCondition.HAIL -> "dolu yağışlı"
        WeatherCondition.WINDY -> "rüzgârlı"
    }
}

/** Minimal Turkish suffix helper for proper nouns (vowel harmony + consonant hardening). */
object TurkishGrammar {
    private val backVowels = setOf('a', 'ı', 'o', 'u')
    private val frontVowels = setOf('e', 'i', 'ö', 'ü')
    private val hardConsonants = setOf('f', 's', 't', 'k', 'ç', 'ş', 'h', 'p')

    /** "İstanbul" → "İstanbul'da", "İzmir" → "İzmir'de", "Kars" → "Kars'ta", "Rize" → "Rize'de". */
    fun locative(word: String): String = "$word'${consonant(word)}${vowel(word)}"

    /** "İstanbul" → "İstanbul'dan", "İzmir" → "İzmir'den", "Kars" → "Kars'tan". */
    fun ablative(word: String): String = "$word'${consonant(word)}${vowel(word)}n"

    /** "16.00'ya", "08.00'e": as the hour is read. */
    internal fun dative(hour: Int): String {
        val ending = when (hour) {
            0, 9, 10, 19 -> "a"
            6, 16 -> "ya"
            2, 7, 12, 17, 20, 22 -> "ye"
            else -> "e"
        }
        return String.format(Locale.ROOT, "%02d.00'", hour) + ending
    }

    private fun vowel(word: String): String {
        var last: Char? = null
        var previous: Char? = null // null after a vowel, too
        for (letter in word.lowercase(TurkishLocale)) {
            val vowel = if (letter == 'y' && previous != null) 'i' else plainVowel(letter)
            last = vowel ?: last
            previous = letter.takeIf { vowel == null && it.isLetter() }
        }
        return if (last == null || last in backVowels) "a" else "e"
    }

    /** Places abroad have letters Turkish does not: "Tromsø", "Győr", "Reykjavík". (A "y" after a consonant is an "i": "Nancy'de".) */
    private fun plainVowel(letter: Char): Char? = when (letter) {
        in backVowels, in frontVowels -> letter
        'ø', 'ő' -> 'ö'
        'ű' -> 'ü'
        else -> Normalizer.normalize(letter.toString(), Normalizer.Form.NFD).first().takeIf { it in backVowels || it in frontVowels }
    }

    private fun consonant(word: String): String =
        if (word.lowercase(TurkishLocale).lastOrNull()?.let { it in hardConsonants } == true) "t" else "d"
}
