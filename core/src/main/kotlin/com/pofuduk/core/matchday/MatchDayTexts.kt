package com.pofuduk.core.matchday

import com.pofuduk.core.datetime.TurkishFormatting
import java.time.Instant
import java.time.ZoneId

/** Fixed words of the "Maç günü" card, screen and club picker (the iOS app shows the same ones). */
object MatchDayTexts {
    const val TITLE = "Maç Günü"
    const val CHOOSE_CLUB = "Takımını seç, maçının havasını söyleyeyim."
    const val LOADING = "Maça ve havasına bakıyorum…"
    const val FAILURE_TITLE = "Maç bilgisi alınamadı"

    /** Above the sources of the card's weather, when they are not the ones of the home forecast. */
    const val CARD_SOURCE = "Maç Günü kartının kaynağı:"

    // Club picker and settings
    const val CLUB_SETTING = "Takımın"
    const val NO_CLUB = "Seçilmedi"
    const val PICKER_TITLE = "Takımını seç"
    const val SEARCH_PROMPT = "Takım ara"
    const val NOTHING_FOUND = "Bu adla bir takım bulamadım."
    const val CHANGE_CLUB = "Takımı değiştir"
    const val REMOVE_CLUB = "Takımı kaldır"
    const val SETTINGS_NOTE = "Pofuduk, takımının sıradaki maçında stadın havasını söyler. Takım seçimin bu cihazda saklanır."

    // Screen
    const val TELL = "Pofuduk anlatsın"
    const val FORECAST_TITLE = "Stadın havası"
    const val COMMENT_TITLE = "Pofuduk'un yorumu"
    const val COMING_TITLE = "Stadın çevresinde önümüzdeki günler"
    const val COMING_NOTE = "İleriki günlerin tahmini değişebilir."
    const val DISCLAIMER = "Maçların günü ve saati değişebilir, bazı lig ve kupa maçları listede olmayabilir. Pofuduk'un kulüplerle bir bağlantısı yoktur."

    /** What a screen reader says for Pofuduk at the top of the screen. */
    fun scarfLabel(club: String): String = "Pofuduk, $club renklerinde bir atkı takmış"

    /** "Maç bilgisi güncellemesi: 22 Aralık 09.00" */
    fun fixturesUpdated(at: Instant, zone: ZoneId): String =
        "Maç bilgisi güncellemesi: ${TurkishFormatting.dayMonth(at, zone)} ${TurkishFormatting.clockTime(at, zone)}"
}
