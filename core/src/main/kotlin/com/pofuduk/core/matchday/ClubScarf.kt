package com.pofuduk.core.matchday

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** One of a club's colours, as the club table gives it ("#FFED00"). [rgb]: 0xRRGGBB. */
data class ClubColor(val rgb: Int) {
    // 0...1
    val red: Double get() = (rgb shr 16 and 0xFF) / 255.0
    val green: Double get() = (rgb shr 8 and 0xFF) / 255.0
    val blue: Double get() = (rgb and 0xFF) / 255.0

    /** Contrast ratio of two colours (WCAG): 1 (none) to 21 (black on white). */
    internal fun contrast(other: ClubColor): Double =
        (max(luminance, other.luminance) + 0.05) / (min(luminance, other.luminance) + 0.05)

    private val luminance: Double
        get() {
            fun linear(value: Double) = if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
            return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
        }

    companion object {
        private val HEX = Regex("#[0-9A-Fa-f]{6}")

        /** null unless the text is exactly "#" and six hex digits. */
        fun of(hex: String): ClubColor? = if (HEX.matches(hex)) ClubColor(hex.drop(1).toInt(16)) else null
    }
}

/** The scarf Pofuduk wears on the "Maç Günü" screen: only the club's colours, no crest and no name (those are the club's). */
data class ClubScarf(val body: ClubColor, val stripe: ClubColor, val fringe: ClubColor) {
    companion object {
        /** The thin line around it, for every club: a white scarf would be lost on the cloud, a navy one on the dark page. */
        val OUTLINE = ClubColor(0x8A8FA8)

        private val WHITE = ClubColor(0xFFFFFF)
        private val DARK = ClubColor(0x1F2233)

        /**
         * The main colour for the wool, the second for the stripes, the third (else the second) for the fringe. A club with
         * one colour gets white or dark stripes, whichever shows better on it. null without a colour: he wears no scarf then.
         */
        fun of(colors: List<ClubColor>): ClubScarf? {
            val body = colors.firstOrNull() ?: return null
            val stripe = colors.getOrNull(1) ?: if (body.contrast(WHITE) >= body.contrast(DARK)) WHITE else DARK
            return ClubScarf(body, stripe, fringe = colors.getOrNull(2) ?: stripe)
        }
    }
}

val Club.scarf: ClubScarf? get() = ClubScarf.of(colors)
