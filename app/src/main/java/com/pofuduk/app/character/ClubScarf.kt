package com.pofuduk.app.character

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import com.pofuduk.core.matchday.ClubColor
import com.pofuduk.core.matchday.ClubScarf
import kotlin.math.sin

/**
 * The knitted scarf in a club's colours ("Maç Günü"): thicker than the weather one, with bold stripes and fringes.
 * Drawn in the 200×200 character space; the iOS `ClubScarfView` has the same numbers.
 */
internal fun DrawScope.drawClubScarf(scarf: ClubScarf, time: Double) {
    // The end behind the knot, in its shadow.
    drawScarfEnd(scarf, Rect(109f, 166f, 135f, 196f), degrees = (14 + sin(time * 1.5 + 1) * 3).toFloat(), shade = 0.12f)
    drawScarfBand(scarf)
    drawScarfEnd(scarf, Rect(127f, 162f, 153f, 196f), degrees = (-7 + sin(time * 1.5) * 3).toFloat(), shade = 0f)
}

private fun DrawScope.drawScarfBand(scarf: ClubScarf) {
    val rect = Rect(24f, 155f, 176f, 177f)
    val shape = roundedPath(rect, 11f)
    clipPath(shape) {
        drawRect(scarf.body.toColor(), rect.topLeft, rect.size)
        for (i in 0 until 6) drawRect(scarf.stripe.toColor(), Offset(29f + 26 * i, rect.top), Size(12f, rect.height))
        drawRibs(rect)
        drawRect(Color.Black.copy(alpha = 0.10f), Offset(rect.left, 170f), Size(rect.width, 7f))
    }
    drawPath(shape, ClubScarf.OUTLINE.toColor(), style = Stroke(1f))
}

/** One end of the scarf, hanging from the middle of its top edge. */
private fun DrawScope.drawScarfEnd(scarf: ClubScarf, rect: Rect, degrees: Float, shade: Float) {
    rotate(degrees, rect.topCenter) {
        val outline = ClubScarf.OUTLINE.toColor()
        for (i in 0 until 6) {
            val topLeft = Offset(rect.left + 1 + 4.16f * i, rect.bottom - 2)
            drawRoundRect(scarf.fringe.toColor(), topLeft, Size(3.2f, 9f), CornerRadius(1.6f, 1.6f))
            drawRoundRect(outline, topLeft, Size(3.2f, 9f), CornerRadius(1.6f, 1.6f), style = Stroke(1f))
        }
        val wool = roundedPath(rect, 4f)
        clipPath(wool) {
            drawRect(scarf.body.toColor(), rect.topLeft, rect.size)
            for (up in listOf(17f, 8f)) drawRect(scarf.stripe.toColor(), Offset(rect.left, rect.bottom - up), Size(rect.width, 5f))
            drawRibs(rect)
            drawRect(Color.Black.copy(alpha = shade), rect.topLeft, rect.size)
        }
        drawPath(wool, outline, style = Stroke(1f))
    }
}

/** Knitted ribs: a dark line beside a light one shows on every colour. */
private fun DrawScope.drawRibs(rect: Rect) {
    // One path each: this is drawn anew for every frame.
    fun lines(first: Float) = Path().apply {
        var x = rect.left + first
        while (x < rect.right) {
            addRect(Rect(x, rect.top, x + 1, rect.bottom))
            x += 4
        }
    }
    drawPath(lines(2f), Color.Black.copy(alpha = 0.13f))
    drawPath(lines(3f), Color.White.copy(alpha = 0.16f))
}

private fun roundedPath(rect: Rect, radius: Float) = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(radius, radius))) }

private fun ClubColor.toColor() = Color(red.toFloat(), green.toFloat(), blue.toFloat())
