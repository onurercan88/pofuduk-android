package com.pofuduk.core.engine

import com.pofuduk.core.model.WeatherCondition

/**
 * How what is falling now and the wet period of the forecast are told together, the same in both talks and in the
 * answers: never "it goes on" or "it starts again" about something the forecast does not have.
 */
internal object PrecipitationWords {
    enum class Change {
        /** The same thing goes on (drizzle and rain count as one). */
        SAME,

        /** Hail, a thunderstorm, heavy or mixed rain now, but only rain in the period: just "yağış" goes on. */
        MILDER,

        /** Something else is coming, told by its name. */
        OTHER,
    }

    /**
     * [underWay]: the period includes the current hour. Snow now is then the snow of the whole period, as in
     * [WeatherSummaryEngine.analyze].
     */
    fun change(now: WeatherCondition, period: PrecipitationOutlook, underWay: Boolean): Change {
        fun sameIf(same: Boolean) = if (same) Change.SAME else Change.OTHER
        return when (period.kind) {
            PrecipitationKind.SNOW -> sameIf(now == WeatherCondition.SNOW)
            PrecipitationKind.THUNDERSTORM -> sameIf(now == WeatherCondition.THUNDERSTORM)
            PrecipitationKind.HAIL -> sameIf(now == WeatherCondition.HAIL)
            PrecipitationKind.SLEET -> sameIf(now == WeatherCondition.SLEET || (now == WeatherCondition.SNOW && underWay))
            PrecipitationKind.RAIN -> when (now) {
                WeatherCondition.SNOW -> sameIf(underWay)
                WeatherCondition.SLEET, WeatherCondition.THUNDERSTORM, WeatherCondition.HAIL -> Change.MILDER
                WeatherCondition.HEAVY_RAIN ->
                    if (period.intensity == PrecipitationIntensity.HEAVY) Change.SAME else Change.MILDER
                else -> Change.SAME
            }
        }
    }

    /** Something else is only possible in a period under way, which may be just the current hour. */
    fun alsoPossible(start: String, p: PrecipitationOutlook): String {
        val chance = p.maxProbability?.let { "yüzde $it civarında" } ?: "var"
        return if (p.durationHours <= 1) "$start; ${noun(p.kind)} ihtimali de $chance."
        else "$start. Önümüzdeki saatlerde ${noun(p.kind)} ihtimali $chance."
    }

    /** "Hafif bir yağış bekleniyor" right after "dolu var" or "kuvvetli yağmur var", told as going on, sounds wrong. */
    fun contradicts(intensity: PrecipitationIntensity, now: WeatherCondition): Boolean =
        (intensity == PrecipitationIntensity.LIGHT || intensity == PrecipitationIntensity.MODERATE) &&
            WeatherSummaryEngine.strength(now) >= 3

    /** "kar yağışı": the voice reads a bare "kar" as "kâr" (profit). */
    fun noun(kind: PrecipitationKind): String = when (kind) {
        PrecipitationKind.RAIN -> "yağmur"
        PrecipitationKind.SNOW -> "kar yağışı"
        PrecipitationKind.SLEET -> "karla karışık yağmur"
        PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanak"
        PrecipitationKind.HAIL -> "dolu"
    }

    /** "… bekleniyor" */
    fun turningInto(kind: PrecipitationKind): String = when (kind) {
        PrecipitationKind.RAIN -> "yağmura dönmesi"
        PrecipitationKind.SNOW -> "kar yağışına dönmesi"
        PrecipitationKind.SLEET -> "karla karışık yağmura dönmesi"
        PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanağa dönmesi"
        PrecipitationKind.HAIL -> "doluya dönmesi"
    }

    /**
     * "Şu sıralar yağmur var ve yaklaşık 3 saat sürebilir." for a period that is under way or simply goes on.
     * [lasting]: "yaklaşık 3 saat sürebilir"; null when nothing is said about how long.
     */
    fun goingOn(start: String, change: Change, kind: PrecipitationKind, lasting: String?): List<String> = when (change) {
        Change.SAME -> listOf(start + (lasting?.let { " ve $it." } ?: "."))
        Change.MILDER -> listOf(start + (lasting?.let { "; yağış $it." } ?: "."))
        Change.OTHER -> listOfNotNull("$start; ${noun(kind)} da bekleniyor.", lasting?.let { "Yağış $it." })
    }
}
