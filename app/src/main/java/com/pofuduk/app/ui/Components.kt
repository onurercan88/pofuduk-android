package com.pofuduk.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import android.graphics.BlurMaskFilter
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.pofuduk.app.ui.theme.LocalPalette

/** Springs down a little while pressed (iOS SquishButtonStyle). */
fun Modifier.squish(interaction: InteractionSource, pressedScale: Float = 0.92f): Modifier = composed {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "squish",
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** The accent, a little lighter at the top (iOS `accent.gradient`). */
fun accentBrush(accent: Color): Brush = Brush.verticalGradient(listOf(lerp(accent, Color.White, 0.10f), accent))

/**
 * Round icon button. Prominent: filled with the accent and lifted by a soft shadow. Compact is for inside a card,
 * where a plain button is tinted so that it shows.
 */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    compact: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val diameter = if (prominent && !compact) 56.dp else 48.dp
    val interaction = remember { MutableInteractionSource() }
    val fill = when {
        prominent -> Modifier.background(accentBrush(palette.accent), CircleShape)
        compact -> Modifier.background(palette.accent.copy(alpha = 0.14f), CircleShape)
        else -> Modifier.background(palette.surface, CircleShape).border(1.dp, palette.surfaceStroke, CircleShape)
    }
    Box(
        modifier
            .squish(interaction)
            .size(diameter)
            .alpha(if (enabled) 1f else 0.4f)
            .then(
                if (prominent && enabled) {
                    Modifier.shadow(if (compact) 5.dp else 9.dp, CircleShape, ambientColor = palette.accent, spotColor = palette.accent)
                } else {
                    Modifier
                },
            )
            .then(fill)
            .clip(CircleShape)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (prominent) palette.inkInverse else palette.ink, modifier = Modifier.size(22.dp))
    }
}

/** Capsule button: [primary] is the screen's main action, otherwise a quiet outlined one. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = true,
    enabled: Boolean = true,
    trailingIcon: ImageVector? = null,
    loading: Boolean = false,
    horizontalPadding: Dp = 20.dp,
) {
    val palette = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val content = when {
        !enabled -> palette.inkSecondary
        primary -> palette.inkInverse
        else -> palette.ink
    }
    val fill = if (!enabled) {
        Modifier.background(palette.ink.copy(alpha = 0.08f), CircleShape)
    } else if (primary) {
        Modifier.background(accentBrush(palette.accent), CircleShape)
    } else {
        Modifier
            .background(palette.surfaceStrong, CircleShape)
            .border(BorderStroke(1.dp, palette.inkSecondary.copy(alpha = 0.45f)), CircleShape)
    }
    Row(
        modifier
            .squish(interaction, pressedScale = 0.96f)
            .heightIn(min = 48.dp)
            .then(
                if (primary && enabled) {
                    Modifier.shadow(6.dp, CircleShape, ambientColor = palette.accent, spotColor = palette.accent)
                } else {
                    Modifier
                },
            )
            .then(fill)
            .clip(CircleShape)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(color = content, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
        } else {
            icon?.let { Icon(it, contentDescription = null, tint = content, modifier = Modifier.size(20.dp)) }
            Text(text, color = content, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            trailingIcon?.let { Icon(it, contentDescription = null, tint = content, modifier = Modifier.size(16.dp)) }
        }
    }
}

/** The "Kapat" of a full-screen page, as a small capsule (like the iOS sheets). */
@Composable
fun CloseButton(onClick: () -> Unit, modifier: Modifier = Modifier, text: String = "Kapat") {
    val palette = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .padding(vertical = 4.dp)
            .squish(interaction)
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(palette.accent.copy(alpha = 0.12f), CircleShape)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * The status and navigation bars sit on the page colour, so their symbols follow it (dark on white, light on dark).
 * For a dialog that reaches under them (`decorFitsSystemWindows = false`); the others leave the dimmed home screen there.
 */
@Composable
fun DialogBarIcons(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/**
 * The same for the activity's window: at night the app is dark on a phone in light mode too. The whole edge-to-edge
 * setting is made again because up to Android 9 it also colours the navigation bar.
 */
@Composable
fun ActivityBarIcons(dark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    SideEffect {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.Transparent.toArgb(), Color.Transparent.toArgb()) { dark },
            // The library's own two colours.
            navigationBarStyle = SystemBarStyle.auto(Color(0xE6FFFFFF).toArgb(), Color(0x801B1B1B).toArgb()) { dark },
        )
    }
}

/** A dark pill with its own symbol, readable on every sky (iOS Badge). */
@Composable
fun InfoBadge(text: String, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Row(
        modifier.background(palette.ink.copy(alpha = 0.88f), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PofudukIcons.Info, contentDescription = null, tint = palette.inkInverse, modifier = Modifier.size(13.dp))
        Text(text, color = palette.inkInverse, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A line of text led by one of Pofuduk's symbols (card titles, labels). The symbol is decoration. */
@Composable
fun IconLabel(
    icon: ImageVector,
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    iconColor: Color = color,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
        Text(text, color = color, fontSize = fontSize, fontWeight = fontWeight)
    }
}

/** A bar pinned to the bottom of a screen: a line where the page ends, and its own colour down to the edge, also behind the navigation bar. */
@Composable
fun Modifier.bottomBar(): Modifier {
    val palette = LocalPalette.current
    return background(palette.surfaceStrong.copy(alpha = 1f))
        .drawBehind { drawLine(palette.inkSecondary.copy(alpha = 0.25f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = 16.dp, vertical = 8.dp)
}

/** Speech bubble: a rounded card with a small tail pointing up at Pofuduk (iOS BubbleShape). */
object BubbleShape : Shape {
    val tail: Dp = 12.dp

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val tailHeight = with(density) { tail.toPx() }
        val radius = with(density) { 26.dp.toPx() }
        val half = tailHeight
        val mid = size.width / 2
        val body = Path().apply { addRoundRect(RoundRect(0f, tailHeight, size.width, size.height, CornerRadius(radius, radius))) }
        val point = Path().apply {
            moveTo(mid - half, tailHeight + 1)
            quadraticTo(mid - half * 0.3f, tailHeight * 0.7f, mid, 0f)
            quadraticTo(mid + half * 0.3f, tailHeight * 0.7f, mid + half, tailHeight + 1)
            close()
        }
        return Outline.Generic(Path().apply { op(body, point, PathOperation.Union) })
    }
}

/**
 * The bubble's fill, outline and soft shadow. Drawn by hand: a platform elevation shadow needs a convex outline on
 * older phones. Below Android 9 the blur is ignored and only a faint offset edge remains.
 */
fun Modifier.bubble(fill: Color, stroke: Color): Modifier = drawBehind {
    val outline = BubbleShape.createOutline(size, layoutDirection, this)
    drawIntoCanvas { canvas ->
        val paint = Paint()
        paint.asFrameworkPaint().apply {
            color = Color.Black.copy(alpha = 0.10f).toArgb()
            maskFilter = BlurMaskFilter(12.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.translate(0f, 6.dp.toPx())
        canvas.drawPath((outline as Outline.Generic).path, paint)
        canvas.restore()
    }
    drawOutline(outline, fill)
    drawOutline(outline, stroke, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
}
