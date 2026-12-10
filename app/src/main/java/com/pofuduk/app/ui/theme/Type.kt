package com.pofuduk.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.pofuduk.app.R

/** One variable font file; each weight is a setting of its weight axis. */
@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: FontWeight) =
    Font(R.font.nunito, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

/** Pofuduk's rounded letters (iOS uses SF Rounded). Nunito, SIL OFL 1.1: assets/licenses/Nunito-OFL.txt. */
val Nunito = FontFamily(
    nunito(FontWeight.Normal), nunito(FontWeight.Medium), nunito(FontWeight.SemiBold),
    nunito(FontWeight.Bold), nunito(FontWeight.ExtraBold), nunito(FontWeight.Black),
)

/** Material's text styles in Nunito, without the extra letter spacing that was tuned for Roboto. */
val PofudukTypography: Typography = Typography().run {
    fun TextStyle.rounded() = copy(fontFamily = Nunito, letterSpacing = 0.sp)
    copy(
        displayLarge = displayLarge.rounded(), displayMedium = displayMedium.rounded(), displaySmall = displaySmall.rounded(),
        headlineLarge = headlineLarge.rounded(), headlineMedium = headlineMedium.rounded(), headlineSmall = headlineSmall.rounded(),
        titleLarge = titleLarge.rounded(), titleMedium = titleMedium.rounded(), titleSmall = titleSmall.rounded(),
        // The style of every Text() that names none: each size keeps the font's own line height.
        bodyLarge = bodyLarge.rounded().copy(lineHeight = TextUnit.Unspecified),
        bodyMedium = bodyMedium.rounded(), bodySmall = bodySmall.rounded(),
        labelLarge = labelLarge.rounded(), labelMedium = labelMedium.rounded(), labelSmall = labelSmall.rounded(),
    )
}
