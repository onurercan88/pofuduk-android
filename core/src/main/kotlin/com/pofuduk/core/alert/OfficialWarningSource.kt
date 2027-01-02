package com.pofuduk.core.alert

import com.pofuduk.core.model.Place

/** Whose official warnings count for a place, and what the card on the home screen says about them: MGM's only in Turkey. */
enum class OfficialWarningSource(val title: String, val reason: String, val linkTitle: String, val page: String) {
    MGM(
        title = "Resmi MGM uyarıları",
        reason = ConfiguredMGMWarningProvider.UNAVAILABLE_REASON,
        linkTitle = "Resmi uyarıları mgm.gov.tr'de kontrol et",
        page = MGMOfficialPage.WARNINGS,
    ),

    /** MeteoAlarm has Europe's warnings only, so the link says so. Its Turkish page is half translated (checked 2027-01-02). */
    ABROAD(
        title = "Resmi hava uyarıları",
        reason = "Pofuduk resmi hava uyarılarını gösteremiyor. Buradaki güncel uyarılar için bu ülkenin meteoroloji kurumuna bakabilirsin.",
        linkTitle = "Avrupa'nın resmi uyarıları: meteoalarm.org (İngilizce)",
        page = "https://meteoalarm.org/en/live/",
    );

    companion object {
        fun of(place: Place): OfficialWarningSource = if (place.isInTurkey) MGM else ABROAD
    }
}
