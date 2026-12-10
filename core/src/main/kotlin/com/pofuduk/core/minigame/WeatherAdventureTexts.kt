package com.pofuduk.core.minigame

/** Everything the game says (the iOS `WeatherAdventureTexts`). Spoken lists are exactly what is on screen. */
object WeatherAdventureTexts {
    const val TITLE = "Pofuduk'un Hava Macerası"
    val invitation = listOf("Hey! Biraz eğlenmeye ne dersin?", "Benimle mini bir oyun oynamak ister misin?")
    const val ACCEPT_BUTTON = "Hadi oynayalım!"
    const val DECLINE_BUTTON = "Şimdi değil."
    val declined = listOf("Peki! Ben burada seni bekliyorum.", "Ama sonra oynayacağız, söz mü?")

    /** The answer to "yes" and the start screen's message in one go (a second "Harika!" is left out). */
    val ready = listOf(
        "Harika! Hazır ol, gökyüzünde bizi biraz macera bekliyor!",
        "Hazır mısın? Yıldırımlardan kaçıp yıldızları toplamaya gidiyoruz!",
    )

    enum class RuleIcon { SWIPE, BOLT, STAR, UMBRELLA, HEART }

    data class Rule(val icon: RuleIcon, val text: String)

    val rules = listOf(
        Rule(RuleIcon.SWIPE, "Parmağınla sağa sola sürükle."),
        Rule(RuleIcon.BOLT, "Yıldırım, dolu ve buzdan kaç."),
        Rule(RuleIcon.STAR, "Yıldız topla."),
        Rule(RuleIcon.UMBRELLA, "Şemsiye kalkanını kullan."),
        Rule(RuleIcon.HEART, "Üç canını koru."),
    )
    const val START_BUTTON = "Başla"
    const val GO = "BAŞLA!"
    const val RESUME_GO = "DEVAM!"
    const val PAUSE_TITLE = "Biraz dinlenelim mi?"
    const val RESUME_BUTTON = "Devam Et"
    const val QUIT_BUTTON = "Oyundan Çık"
    val gameOver = listOf("Ahh! Bu kez fırtına beni yakaladı.", "Bir daha deneyelim mi?")
    val victory = listOf("Başardık! Gökyüzünü birlikte fethettik.", "Harika oynadın!")
    const val PLAY_AGAIN_BUTTON = "Tekrar Oyna"
    const val HOME_BUTTON = "Ana Ekrana Dön"
    const val NEW_RECORD = "Yeni rekor!"
    const val FIELD_DESCRIPTION = "Oyun alanı. Pofuduk'u parmağınla sürükle veya ok düğmelerini kullan."

    fun resultMessage(outcome: WeatherAdventureOutcome): List<String> =
        if (outcome == WeatherAdventureOutcome.VICTORY) victory else gameOver

    fun laneName(lane: Int): String = when (lane) {
        0 -> "sol şerit"
        1 -> "orta şerit"
        else -> "sağ şerit"
    }

    /** What the screen reader says when something happens; null for events that need no words. */
    fun announcement(event: WeatherAdventureEvent): String? = when (event) {
        is WeatherAdventureEvent.Countdown -> event.label
        is WeatherAdventureEvent.LightningWarning -> "Yıldırım: ${laneName(event.lane)}"
        is WeatherAdventureEvent.WindWarning -> if (event.direction < 0) "Rüzgâr sola itecek" else "Rüzgâr sağa itecek"
        is WeatherAdventureEvent.ShieldGained -> "Şemsiye kalkanı alındı"
        is WeatherAdventureEvent.ShieldUsed -> "Kalkan seni korudu"
        is WeatherAdventureEvent.Damaged ->
            if (event.livesLeft > 0) "Çarptın! ${event.livesLeft} can kaldı" else "Çarptın!"
        WeatherAdventureEvent.Started, is WeatherAdventureEvent.WindPushed, is WeatherAdventureEvent.Collected,
        is WeatherAdventureEvent.Finished,
        -> null
    }
}
