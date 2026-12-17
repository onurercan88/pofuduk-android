package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.data.WorldCities
import java.util.Locale

// Which place a question names: a province, a city of the offline world list, or a name still to be looked up.
// Port of iOS `WeatherQueryParser+Places.swift`.

/** At most one of [province] and [city] is set. [cityPositions]: the words that are city names. */
internal data class ParsedLocation(
    val province: TurkishProvinces.Province?, val city: WorldCities.City?, val cityPositions: Set<Int>,
)

internal data class Mention(val name: String, val isGuess: Boolean)

/** After a name: it is a street or a square called after the city, not the city ("Bağdat Caddesi"). */
private val streetWords = listOf("cadde", "sokak", "sokag", "mahalle", "meydan", "bulvar", "koprusu", "carsisi")

/** A city name with an ending that is really a Turkish word ("limanın" is not "Lima'nın", "kabile" is a tribe). */
private val notCityTokens = setOf("limanin", "kabile")

/** Endings a place name takes after an apostrophe ("Düsseldorf'ta", "Londra'dan", "Paris'in"), normalized. */
private val mentionSuffixes = setOf(
    "da", "de", "ta", "te", "dan", "den", "tan", "ten", "a", "e", "ya", "ye", "in", "un", "nin", "nun", "i", "u", "yi",
    "yu", "daki", "deki", "taki", "teki",
)
private val locativeParticles = setOf("da", "de", "ta", "te")

/** Words that are never a place, though they stand where one would. */
private val notPlaces = setOf(
    "sen", "ben", "biz", "siz", "onlar", "bunlar", "sunlar", "orada", "burada", "surada", "nerede", "neresi", "bana",
    "sana", "bize", "size", "pofuduk", "abi", "abla", "hocam", "kardes", "canim", "dostum", "arkadas", "usta", "efendim",
    "hanim", "bey", "turkiye", "dunya", "dunyada", "avrupa", "asya", "afrika", "amerika", "bolge", "bolgede", "sehir",
    "sehirde", "ulke", "yer", "disarida", "disari", "evde", "ev", "ise", "okul", "okulda", "iste", "cadde", "caddesi",
    "sokak", "sokagi", "mahalle", "mahallesi", "meydani", "bulvari", "koprusu",
)

/** Everyday words of a question that are not names, though no topic is read from them alone. */
private val everydayWords = setOf(
    "benim", "senin", "onun", "bizim", "sizin", "onlarin", "bunun", "sunun", "guncel", "genel", "saatlik", "gunluk",
    "haftalik", "aylik", "anlik", "anki", "detayli", "son", "canli", "bolgesel", "gunun", "haftanin", "buranin",
    "oranin", "buradaki", "oradaki", "yarinki", "bugunku", "aksamki", "sehrin", "ilin", "ilcenin", "cok", "kadar",
    "merak", "acaba", "piknik", "mac", "kosu", "dugun", "yuruyus", "bisiklet", "spor", "tatil", "yolculuk", "gezi",
    "kamp", "balik", "mangal", "cocuk", "cocugum", "cocuklar", "bebek", "bebegim", "kopek", "araba", "camasir",
    "deniz", "sahil", "plaj", "balkon", "park", "yol", "dag", "yayla", "tarla", "hastane", "sinav",
    "toplanti", "bulusma", "seyahat", "is", "gezmek", "cikmak",
    "zaman", "vakit", "misin", "miyim", "miyiz", "musun", "muyum", "soyle", "soyler", "soyledigi", "anlat",
    "goster", "bak", "bakar", "lutfen", "sence", "bence", "gibi", "icinde", "boyunca", "once", "az", "biraz", "pek",
    "en", "hic", "yine", "gene", "hala", "artik", "daha", "tekrar", "simdiki", "erken", "gec", "ici", "onumuzdeki",
    "gunlerde", "durum", "durumu", "durumunu", "uygun", "gerek", "gerekir", "lazim", "yuzde", "km", "saatte", "nedir",
    "neden", "hangi", "kim", "evet", "hayir", "tamam", "guzel", "kotu", "cikar", "acar", "diner", "gelir", "gider",
    "batimi", "dogumu", "analizi", "analizini", "gerekli", "sart", "peki", "hadi", "yani", "sey", "falan", "mesela",
    // Weather nouns that mean nothing to the topic rules on their own.
    "gunes", "gunesin", "sis", "pus", "puslu", "bulut", "bulutlu", "parcali", "kapali", "acik", "ilik", "ayaz", "don",
    "buz", "buzlanma", "sel", "toz", "polen", "gok", "gokyuzu", "ay", "yildiz", "basinc", "gorus", "nemli",
)

/** Endings of verbs ("yıkatmak", "ettim", "çıkacağım", "düzelecek"): not names. */
private val verbEndings = listOf(
    "mak", "mek", "acagim", "ecegim", "acagiz", "ecegiz", "acak", "ecek", "iyor", "uyor", "yorum", "yoruz", "ttim",
    "rdim", "ldim", "ndim", "rken", "ayim", "eyim", "mali", "meli",
)

/**
 * "-da" after a voiced sound, "-ta" after a voiceless one ("Kadıköy'de", "Kaş'ta"): the endings a word can carry
 * without an apostrophe ("kadıköyde hava").
 */
private val locativeEndings = listOf("daki", "deki", "taki", "teki", "da", "de", "ta", "te")
private val voiceless = setOf('f', 's', 't', 'k', 'c', 'h', 'p')

private fun isApostrophe(c: Char) = c == '\'' || c == '’'

/**
 * The province or city the question names. "İstanbul'dan Londra'ya" → the destination (dative) wins; otherwise a
 * province before a city ("Ankara Kazan'da" is the district, not Kazan), and of two alike the one mentioned last.
 */
internal fun WeatherQueryParser.parseLocation(tokens: List<String>): ParsedLocation {
    data class Match(val province: TurkishProvinces.Province?, val city: WorldCities.City?, val suffix: String)

    val matches = mutableListOf<Match>()
    val cityPositions = mutableSetOf<Int>()
    for ((position, token) in tokens.withIndex()) {
        for (province in TurkishProvinces.all) {
            val name = TurkishProvinces.normalize(province.name)
            if (!token.startsWith(name)) continue
            val suffix = token.substring(name.length)
            if (suffix in WeatherQueryParser.caseSuffixes) matches += Match(province, null, suffix)
        }
        // A city of several words starts here ("tel aviv'de" → "tel", "avivde").
        for ((words, city) in WorldCities.index) {
            val end = position + words.size
            if (end > tokens.size || !token.startsWith(words[0])) continue
            if (tokens.subList(position, end - 1) != words.dropLast(1)) continue
            val last = tokens[end - 1]
            if (!last.startsWith(words.last()) || last in notCityTokens) continue
            val suffix = last.substring(words.last().length)
            if (suffix !in WeatherQueryParser.caseSuffixes) continue
            if (end < tokens.size && streetWords.any { tokens[end].startsWith(it) }) continue
            matches += Match(null, city, suffix)
            cityPositions += position until end
        }
    }
    val chosen = matches.lastOrNull { it.suffix in WeatherQueryParser.dativeSuffixes }
        ?: matches.lastOrNull { it.province != null } ?: matches.lastOrNull()
    return ParsedLocation(chosen?.province, chosen?.city, cityPositions)
}

/** A word the parser itself reads as part of a weather question (a topic, a day, a part of the day). */
private fun WeatherQueryParser.isQuestionWord(token: String): Boolean {
    val joined = " $token "
    fun has(phrases: Array<String>) = phrases.any { joined.contains(" $it") }
    if (resolveTopic(listOf(token), null, ::has).first != WeatherTopic.UNKNOWN) return true
    return parseDate(listOf(token), ::has) != null || parseDayPart(listOf(token), ::has) != null
}

/** A day, a month or a word like "hava": never a name, apostrophe or not ("Cumartesi'ye", "Kasım'da"). */
private fun WeatherQueryParser.isCalendarOrFiller(token: String): Boolean {
    val joined = " $token "
    fun has(phrases: Array<String>) = phrases.any { joined.contains(" $it") }
    return isStructural(token) || token in WeatherQueryParser.weatherWords ||
        parseDate(listOf(token), ::has) != null || parseDayPart(listOf(token), ::has) != null
}

/** A word that belongs to asking about the weather or to everyday speech: not a name. */
private fun WeatherQueryParser.isEverydayWord(token: String): Boolean =
    token.length < 3 || token.firstOrNull()?.isDigit() == true || token in notPlaces || token in everydayWords ||
        isQuestionWord(token) || verbEndings.any { token.endsWith(it) }

/** "kadikoyde" → "kadikoy"; null when the word carries no such ending. */
private fun withoutLocative(token: String): String? {
    for (ending in locativeEndings) {
        if (!token.endsWith(ending)) continue
        val stem = token.dropLast(ending.length)
        if (stem.length < 3) continue
        val last = stem.last()
        // "c" stands for both "c" and "ç" here, so it goes with either.
        if (last == 'c' || (last in voiceless) == ending.startsWith("t")) return stem
    }
    return null
}

/**
 * The name in the question that looks like a place but is in no offline list; the app looks it up, and what comes
 * back must match it ([PlaceMention]). Only a weather question has one.
 *
 * A word with an apostrophe ending is a proper name ("Kadıköy'de"): not finding it is said. Without one, the name is
 * only a guess: the single word of the question that is no everyday word ("kadıköyde hava nasıl", "bodrum da yağmur
 * var mı"), taken when a place is called exactly that and otherwise ignored. With two or more such words the question
 * is a sentence about something else, and nothing is guessed.
 */
internal fun WeatherQueryParser.placeMention(text: String, topic: WeatherTopic, stormNames: Set<String> = emptySet()): Mention? {
    if (topic == WeatherTopic.UNKNOWN || topic.isSmallTalk) return null
    // "Yıldırım hava durumu": the lightning words that stand for a place are names here, not everyday words.
    fun isEveryday(token: String): Boolean = token !in stormNames && isEverydayWord(token)
    val words = text.split(Regex("[^\\p{L}\\p{N}'’]+")).filter { it.isNotEmpty() }
    val turkish = Locale.forLanguageTag("tr-TR")
    fun named(name: String): String = name.lowercase(turkish).replaceFirstChar { it.titlecase(turkish) }

    for (word in words.asReversed()) {
        val apostrophe = word.indexOfFirst(::isApostrophe)
        if (apostrophe < 0) continue
        val stem = word.substring(0, apostrophe)
        val ending = WorldCities.normalize(word.substring(apostrophe + 1))
        val normalized = WorldCities.normalize(stem)
        if (ending !in mentionSuffixes || normalized.length < 3 || !normalized.all { it.isLetter() }) continue
        if (normalized in notPlaces || isCalendarOrFiller(normalized)) continue
        return Mention(named(stem), isGuess = false)
    }

    val normalized = words.map { WorldCities.normalize(it) }
    val unknown = words.indices.filter { words[it].none(::isApostrophe) && !isEveryday(normalized[it]) }
    val index = unknown.singleOrNull() ?: return null
    val next = normalized.getOrElse(index + 1) { "" }
    if (streetWords.any { next.startsWith(it) }) return null
    var stem = words[index]
    var bare = normalized[index]
    // Before "da/de" or "için" the word is the name as it stands ("Gökçeada da").
    if (next !in locativeParticles && next != "icin") {
        withoutLocative(bare)?.let { shorter ->
            stem = stem.dropLast(bare.length - shorter.length)
            bare = shorter
        }
    }
    if (!bare.all { it.isLetter() } || isEveryday(bare)) return null
    return Mention(named(stem), isGuess = true)
}
