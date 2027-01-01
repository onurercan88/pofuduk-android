package com.pofuduk.app.widget

import android.graphics.Bitmap
import android.util.DisplayMetrics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.pofuduk.app.character.STILL_TIME
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.drawPofuduk
import com.pofuduk.app.home.drawWeatherIcon
import com.pofuduk.app.ui.theme.PofudukPalette
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherTheme
import kotlin.math.roundToInt

/** Still pictures for the widget, from the app's own renderers. */
internal object WidgetPicture {
    private const val HEIGHT = 384

    /** More than 16 KB on purpose: a smaller bitmap would be copied into the Binder call instead of being shared. */
    private const val ICON = 72

    /** The part of his 200x200 design space that is shown: umbrella, hat and kite reach higher. */
    private fun window(theme: WeatherTheme): Rect = when (theme) {
        WeatherTheme.RAINY, WeatherTheme.WINDY, WeatherTheme.STORMY -> Rect(Offset(-12f, -50f), Size(230f, 258f))
        else -> Rect(Offset(-12f, -16f), Size(224f, 224f))
    }

    fun character(theme: WeatherTheme, mood: CharacterMood): Bitmap {
        val window = window(theme)
        val k = HEIGHT / window.height
        return picture((window.width * k).roundToInt(), HEIGHT) {
            scale(k, k, pivot = Offset.Zero) {
                translate(-window.left, -window.top) {
                    drawPofuduk(CharacterAppearance(mood, theme), STILL_TIME, cloudBodyPath(), showsShadow = false)
                }
            }
        }.apply { density = DisplayMetrics.DENSITY_MEDIUM } // 384 dp high, so that the view only ever shrinks it
    }

    fun icon(condition: WeatherCondition, night: Boolean, palette: PofudukPalette): Bitmap =
        picture(ICON, ICON) { drawWeatherIcon(condition, night, palette) }

    private fun picture(w: Int, h: Int, block: DrawScope.() -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(w.toFloat(), h.toFloat()), block)
        return bitmap
    }
}
