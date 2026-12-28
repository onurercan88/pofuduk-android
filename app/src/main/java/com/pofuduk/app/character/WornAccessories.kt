package com.pofuduk.app.character

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import com.pofuduk.app.ui.theme.CharacterColors
import com.pofuduk.core.skyworld.SkyAccessory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The Sky World's items on the flat Pofuduk, drawn in the 200×200 character space. `SkyOutfit.drawn` has already left
// out what his weather look shows. Port of the iOS WornAccessories.

private val wool = Color(0.33f, 0.55f, 0.92f)

/** What goes under the body: wings, the cloud trail, the protecting ring and the hand-held umbrella. */
internal fun DrawScope.drawWornBehind(items: List<SkyAccessory>, time: Double) {
    if (SkyAccessory.STORM_SHIELD in items) {
        drawCircle(Color(1f, 0.82f, 0.36f, 0.75f), radius = 103f, center = Offset(100f, 104f), style = Stroke(5f))
    }
    if (SkyAccessory.WINGS in items) {
        val flap = (sin(time * 3) * 8).toFloat()
        drawWing(Offset(14f, 100f), anchor = Offset(40f, 100f), degrees = -24f - flap)
        drawWing(Offset(186f, 100f), anchor = Offset(160f, 100f), degrees = 24f + flap)
    }
    if (SkyAccessory.CLOUD_TRAIL in items) {
        drawPuff(Offset(12f, 164f), 30f)
        drawPuff(Offset(-10f, 176f), 21f)
        drawPuff(Offset(-26f, 184f), 13f)
    }
    if (SkyAccessory.UMBRELLA in items) drawUmbrella(time, Offset(156f, 18f), twirl = null)
}

private fun DrawScope.drawWing(center: Offset, anchor: Offset, degrees: Float) {
    rotate(degrees, anchor) {
        val topLeft = Offset(center.x - 26f, center.y - 15f)
        // An ellipse: a rounded rectangle with the full radius.
        drawRoundRect(Color(1f, 0.82f, 0.90f), topLeft, Size(52f, 30f), CornerRadius(26f, 15f))
        drawRoundRect(Color(0.86f, 0.55f, 0.72f), topLeft, Size(52f, 30f), CornerRadius(26f, 15f), style = Stroke(1.5f))
    }
}

private fun DrawScope.drawPuff(center: Offset, side: Float) {
    drawCircle(Color.White, side / 2, center)
    drawCircle(CharacterColors.cloudShade.copy(alpha = 0.7f), side / 2, center, style = Stroke(1.5f))
}

/** The yellow raincoat over the lower body (under the mouth, inside the cloud). */
internal fun DrawScope.drawWornCoat(cloudPath: Path) {
    val coat = Color(1f, 0.84f, 0.25f)
    val shade = Color(0.86f, 0.62f, 0.10f)
    clipPath(cloudPath) {
        drawRect(coat, Offset(-10f, 156f), Size(220f, 28f))
    }
    drawRoundRect(shade, Offset(25f, 155.5f), Size(150f, 3f), CornerRadius(1.5f, 1.5f))
    drawCircle(shade, 3.5f, Offset(100f, 164f))
    drawCircle(shade, 3.5f, Offset(100f, 173f))
}

/** What goes over the body and face: scarf, glasses and hats. [faceShift]: how far his face has turned from the middle. */
internal fun DrawScope.drawWornInFront(items: List<SkyAccessory>, time: Double, faceShift: Offset = Offset.Zero) {
    if (SkyAccessory.SCARF in items) drawScarf(time, Offset(100f, 167f), windy = false)
    if (SkyAccessory.SUNGLASSES in items) drawSunglasses(Offset(100f, 117f) + faceShift, toss = null)
    if (SkyAccessory.BEANIE in items) drawBeanie()
    if (SkyAccessory.RAINBOW_HAT in items) drawRainbowHat()
}

private fun DrawScope.drawBeanie() {
    // The dome: rounded on top, flat underneath (70 × 30 at the head).
    val dome = Path().apply {
        addRoundRect(
            RoundRect(
                Rect(73f, 5f, 143f, 35f),
                topLeft = CornerRadius(34f, 30f), topRight = CornerRadius(34f, 30f),
                bottomRight = CornerRadius.Zero, bottomLeft = CornerRadius.Zero,
            ),
        )
    }
    drawPath(dome, wool)
    drawRoundRect(Color(0.24f, 0.40f, 0.74f), Offset(69f, 30.5f), Size(78f, 11f), CornerRadius(5.5f, 5.5f))
    drawCircle(Color.White, 8.5f, Offset(108f, 3f))
    drawCircle(wool.copy(alpha = 0.5f), 8.5f, Offset(108f, 3f), style = Stroke(1.5f))
}

private fun DrawScope.drawRainbowHat() {
    val pivot = Offset(106f, 36f)
    rotate(-10f, pivot) {
        val hat = Path().apply {
            moveTo(106f, -16f)
            lineTo(129f, 36f)
            quadraticTo(106f, 36f + 52f * 0.14f, 83f, 36f)
            close()
        }
        val colors = listOf(
            Color.Red, Color(1f, 0.58f, 0f), Color.Yellow, Color(0.2f, 0.78f, 0.35f),
            Color(0f, 0.48f, 1f), Color(0.35f, 0.34f, 0.84f), Color(0.69f, 0.32f, 0.87f),
        )
        drawPath(hat, Brush.verticalGradient(colors, startY = -16f, endY = 36f))
        drawPath(hat, Color.White.copy(alpha = 0.8f), style = Stroke(1.5f))
    }
    drawStar(Offset(101f, -17f), 8.5f, Color(1f, 0.80f, 0.25f))
}

private fun DrawScope.drawStar(center: Offset, radius: Float, color: Color) {
    val path = Path()
    for (point in 0 until 10) {
        val r = if (point % 2 == 0) radius else radius * 0.45f
        val angle = -PI / 2 + point * PI / 5
        val x = center.x + (cos(angle) * r).toFloat()
        val y = center.y + (sin(angle) * r).toFloat()
        if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}
