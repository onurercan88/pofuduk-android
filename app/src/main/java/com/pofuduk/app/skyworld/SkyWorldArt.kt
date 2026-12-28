package com.pofuduk.app.skyworld

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.skyworld.PofudukCloudShape
import com.pofuduk.core.skyworld.SkyBridge
import com.pofuduk.core.skyworld.SkyCameraPlan
import com.pofuduk.core.skyworld.SkyIsland
import com.pofuduk.core.skyworld.SkyIslandPlacement
import com.pofuduk.core.skyworld.SkyIslandWeather
import com.pofuduk.core.skyworld.SkySquareMotion
import com.pofuduk.core.skyworld.SkyVec3
import com.pofuduk.core.skyworld.SkyWorldLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// The flat world, drawn the way the 3D camera sees it: floating islands with a puffy top and a rocky underside,
// their scenery, rainbow bridges to the square and a name sign over each island.

private val Rock = Color(0.66f, 0.60f, 0.72f)
private val RockDark = Color(0.52f, 0.47f, 0.60f)
private val Gold = Color(1f, 0.82f, 0.30f)
private val SunOrange = Color(1f, 0.64f, 0.22f)
private val Cheek = Color(1f, 0.62f, 0.70f)
private val CloudWhite = Color(0.99f, 0.98f, 1f)
private val SignInk = Color(0.16f, 0.17f, 0.32f)
private val Water = Color(0.55f, 0.80f, 0.98f)
private val RainDrop = Color(0.42f, 0.68f, 0.98f)
private val StormDrop = Color(0.55f, 0.52f, 0.86f)
private val Bands = listOf(
    Color(0.96f, 0.36f, 0.40f), Color(1f, 0.62f, 0.30f), Color(1f, 0.86f, 0.35f), Color(0.45f, 0.80f, 0.50f),
    Color(0.35f, 0.65f, 0.95f), Color(0.50f, 0.45f, 0.88f), Color(0.78f, 0.50f, 0.90f),
)

/**
 * What moves over the square: its clock (to be read while drawing only), how much of the decoration is drawn (0 ... 1),
 * and whether islands, clouds and weather hold still. [bobs] false: the islands do in any case.
 */
internal class SquareMotion(val time: () -> Double, val density: Double, val still: Boolean, bobs: Boolean) {
    private val bobs = bobs && !still

    /** How far above its place an island is now (metres). */
    fun bob(placement: SkyIslandPlacement): Float = if (bobs) SkySquareMotion.bob(placement, time()) else 0f
}

/** Just above what stands on each island: where its sign hangs. */
private fun signHeight(island: SkyIsland): Float = when (island) {
    SkyIsland.SUN -> 1.99f
    SkyIsland.RAINFOREST -> 1.54f
    SkyIsland.SNOW -> 1.29f
    SkyIsland.STORM -> 1.94f
    SkyIsland.RAINBOW -> 0.9f
}

/** Where an island's middle is on screen (`ox`, `oy`) and how many pixels one metre is there (`u`); y is up in metres. */
private class Spot(val ox: Float, val oy: Float, val u: Float) {
    fun p(x: Float, y: Float) = Offset(ox + x * u, oy - y * u)
}

/**
 * A spot on an island's surface, as drawn: [fx] a fraction of the radius to the right, [fz] towards the viewer.
 * [center] is the island's middle on screen, [u] pixels per metre there.
 */
internal fun islandSurface(center: Offset, u: Float, radius: Float, fx: Float, fz: Float): Offset =
    Offset(center.x + fx * radius * 0.92f * u, center.y - (0.1f * radius - 0.47f * radius * fz * 0.92f) * u)

/** The rainbow bridges: five stripes side by side on a low arch from the square's rim to each island. */
internal fun DrawScope.drawBridges(bridges: List<SkyBridge>) {
    val aspect = size.width / max(1f, size.height)
    for (bridge in bridges) {
        val dx = bridge.end.x - bridge.start.x
        val dy = bridge.end.y - bridge.start.y
        val dz = bridge.end.z - bridge.start.z
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        val side = bridge.axes.side
        for (stripe in 0 until 5) {
            val offset = (stripe - 2) * 0.07f
            val color = Bands[(stripe * 3 / 2) % Bands.size]
            var previous: Offset? = null
            for (step in 0..20) {
                val t = step / 20f
                val lift = sin(PI * t).toFloat() * 0.16f * length
                val point = SkyVec3(
                    bridge.start.x + dx * t + side.x * offset,
                    bridge.start.y + dy * t + lift + side.y * offset,
                    bridge.start.z + dz * t + side.z * offset,
                )
                val projected = SkyCameraPlan.overview.project(point, aspect)
                if (projected == null) {
                    previous = null
                    continue
                }
                val at = Offset((projected.x + 1) / 2 * size.width, (1 - projected.y) / 2 * size.height)
                previous?.let { drawLine(color, it, at, max(2f, 0.075f * projected.size * size.height / 2), StrokeCap.Butt) }
                previous = at
            }
        }
    }
}

/**
 * One island with its weather and its sign, a button that chooses it. [center] is where its middle is on screen, [u]
 * pixels per metre. Everything of it bobs together, the touch area too.
 */
@Composable
internal fun IslandSpot(placement: SkyIslandPlacement, center: Offset, u: Float, selected: Boolean, showSign: Boolean, motion: SquareMotion, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            translationY = -motion.bob(placement) * u
        },
    ) { IslandBody(placement, center, u, selected, showSign, motion, onClick) }
}

@Composable
private fun IslandBody(placement: SkyIslandPlacement, center: Offset, u: Float, selected: Boolean, showSign: Boolean, motion: SquareMotion, onClick: () -> Unit) {
    val density = LocalDensity.current
    val palette = LocalPalette.current
    val island = placement.island
    val halfWidth = 1.9f * u
    val top = (signHeight(island) + 0.3f) * u
    val bottom = 1.65f * placement.radius * u
    val width = with(density) { (halfWidth * 2).toDp() }
    val height = with(density) { (top + bottom).toDp() }
    val name = island.displayName
    // The sign's letters are as big as the island's distance allows, never smaller than a screen can read.
    val fontSize = with(density) { (0.34f * u).coerceIn(12.dp.toPx(), 16.dp.toPx()).toSp() }
    Box(
        Modifier
            .offset { IntOffset((center.x - halfWidth).roundToInt(), (center.y - top).roundToInt()) }
            .size(width, height),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawIsland(island, placement.radius, Spot(halfWidth, top, u), selected, palette.accent)
        }
        // In a layer of its own, so the island under it is not drawn again with every frame.
        val star = remember { starPath(0f, 0f, 100f, inner = 0.47f) }
        Canvas(Modifier.fillMaxSize().graphicsLayer()) { drawIslandWeather(island, placement.radius, Spot(halfWidth, top, u), motion, star) }
        // The sign chooses the island too. Close up a name would be huge, so it is only shown from the square.
        if (showSign) {
            Text(
                name, color = SignInk, fontSize = fontSize, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .clip(RoundedCornerShape(50))
                    .background(CloudWhite)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clearAndSetSemantics { },
            )
        }
    }
    // The island itself: only as wide as the island, so a neighbour's sign or body never takes the touch.
    val bodyLeft = center.x - placement.radius * u * 1.05f
    val bodyTop = center.y - (signHeight(island) - 0.3f).coerceAtLeast(0.5f) * u
    val bodyWidth = with(density) { (placement.radius * u * 2.1f).toDp() }
    val bodyHeight = with(density) { (center.y + bottom - bodyTop).toDp() }
    Box(
        Modifier
            .offset { IntOffset(bodyLeft.roundToInt(), bodyTop.roundToInt()) }
            .size(bodyWidth, bodyHeight)
            .clip(RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = name },
    )
}

private fun shade(color: Color, by: Float) = Color(color.red * by, color.green * by, color.blue * by)

private fun DrawScope.drawIsland(island: SkyIsland, r: Float, s: Spot, selected: Boolean, accent: Color) {
    val ground = island.ground()
    // Rocky underside: a hanging cone with a darker spike poking out below.
    drawPath(
        Path().apply {
            moveTo(s.p(-0.92f * r, 0f).x, s.p(-0.92f * r, 0f).y)
            quadraticTo(s.p(-0.62f * r, -0.75f * r).x, s.p(-0.62f * r, -0.75f * r).y, s.p(0f, -1.25f * r).x, s.p(0f, -1.25f * r).y)
            quadraticTo(s.p(0.62f * r, -0.75f * r).x, s.p(0.62f * r, -0.75f * r).y, s.p(0.92f * r, 0f).x, s.p(0.92f * r, 0f).y)
            close()
        },
        Rock,
    )
    drawPath(
        Path().apply {
            moveTo(s.p(0.2f * r - 0.3f * r, -0.45f * r).x, s.p(0f, -0.45f * r).y)
            lineTo(s.p(0.2f * r, -1.55f * r).x, s.p(0f, -1.55f * r).y)
            lineTo(s.p(0.2f * r + 0.3f * r, -0.45f * r).x, s.p(0f, -0.45f * r).y)
            close()
        },
        RockDark,
    )
    // Puffy top: a side band a shade darker under the lit surface.
    val a = r * s.u
    val b = 0.47f * r * s.u
    val surface = s.p(0f, 0.1f * r)
    val rim = s.p(0f, -0.02f * r)
    drawOval(shade(ground, 0.82f), Offset(rim.x - a, rim.y - b), Size(a * 2, b * 2))
    drawOval(ground, Offset(surface.x - a, surface.y - b), Size(a * 2, b * 2))
    drawOval(Color.White.copy(alpha = 0.35f), Offset(surface.x - a * 0.8f, surface.y - b * 0.8f), Size(a * 1.6f, b * 1.6f), style = Stroke(1.5.dp.toPx()))
    if (selected) {
        drawOval(accent, Offset(surface.x - a - 3.dp.toPx(), surface.y - b - 3.dp.toPx()), Size(a * 2 + 6.dp.toPx(), b * 2 + 6.dp.toPx()), style = Stroke(4.dp.toPx()))
    }
    // On the surface: a fraction of the radius right, and a fraction towards the viewer.
    fun on(x: Float, z: Float) = s.p(x * r * 0.92f, 0.1f * r - 0.47f * r * z * 0.92f)
    when (island) {
        SkyIsland.SUN -> sunScenery(s, r, ::on)
        SkyIsland.RAINFOREST -> forestScenery(s, r, ::on)
        SkyIsland.SNOW -> snowScenery(s, r, ::on)
        SkyIsland.STORM -> Unit // its cloud and bolts belong to its weather
        SkyIsland.RAINBOW -> rainbowScenery(s, r, ::on)
    }
}

private fun DrawScope.sunScenery(s: Spot, r: Float, on: (Float, Float) -> Offset) {
    val sun = s.p(-0.75f, 0.45f * r + 0.9f)
    for (ray in 0 until 8) {
        val angle = ray * PI.toFloat() / 4
        val from = Offset(sun.x + cos(angle) * 0.47f * s.u, sun.y + sin(angle) * 0.47f * s.u)
        val to = Offset(sun.x + cos(angle) * 0.66f * s.u, sun.y + sin(angle) * 0.66f * s.u)
        drawLine(Gold, from, to, 0.06f * s.u * 1.3f, StrokeCap.Round)
    }
    drawCircle(SunOrange, 0.38f * s.u, sun)
    val petals = listOf(Cheek, Gold, CloudWhite)
    for ((index, spot) in listOf(-0.12f to -0.58f, -0.2f to 0.62f, -0.38f to 0.45f, -0.55f to 0.2f, -0.65f to -0.2f).withIndex()) {
        val base = on(spot.first, spot.second)
        drawLine(Color(0.45f, 0.72f, 0.35f), base, Offset(base.x, base.y - 0.22f * s.u), 0.05f * s.u * 1.4f, StrokeCap.Round)
        drawCircle(petals[index % 3], 0.11f * s.u, Offset(base.x, base.y - 0.23f * s.u))
    }
}

private fun DrawScope.forestScenery(s: Spot, r: Float, on: (Float, Float) -> Offset) {
    // A waterfall over the right rim: a short stream that breaks into drops.
    val rim = s.p(0.95f * r, 0.0f)
    drawRect(Water, Offset(rim.x - 0.09f * s.u, rim.y), Size(0.18f * s.u, 0.6f * s.u))
    drawOval(Water, Offset(rim.x - 0.15f * s.u, rim.y - 0.09f * s.u), Size(0.3f * s.u, 0.18f * s.u))
    for ((drop, size) in listOf(0.7f to 0.08f, 0.88f to 0.065f, 1.03f to 0.05f)) drawCircle(Water, size * s.u, s.p(0.99f * r, -drop))
    val puddle = on(-0.1f, 0.1f)
    drawOval(Water, Offset(puddle.x - 0.45f * s.u, puddle.y - 0.1f * s.u), Size(0.9f * s.u, 0.2f * s.u))
    // Trees, the farthest first.
    for ((x, z) in listOf(0.0f to -0.55f, 0.62f to -0.25f, -0.65f to 0.0f, -0.4f to 0.4f)) {
        val base = on(x, z)
        drawRect(Color(0.55f, 0.38f, 0.28f), Offset(base.x - 0.045f * s.u, base.y - 0.4f * s.u), Size(0.09f * s.u, 0.4f * s.u))
        drawCircle(Color(0.30f, 0.66f, 0.40f), 0.32f * s.u, Offset(base.x, base.y - 0.55f * s.u))
        drawCircle(Color(0.40f, 0.75f, 0.46f), 0.22f * s.u, Offset(base.x + 0.1f * s.u, base.y - 0.76f * s.u))
    }
}

private fun DrawScope.triangle(color: Color, base: Offset, width: Float, height: Float) {
    drawPath(
        Path().apply {
            moveTo(base.x - width / 2, base.y)
            lineTo(base.x, base.y - height)
            lineTo(base.x + width / 2, base.y)
            close()
        },
        color,
    )
}

private fun DrawScope.snowScenery(s: Spot, r: Float, on: (Float, Float) -> Offset) {
    for ((x, z) in listOf(-0.1f to -0.5f, 0.45f to -0.3f, -0.5f to 0.15f, -0.35f to 0.5f)) {
        val base = on(x, z)
        triangle(Color(0.25f, 0.52f, 0.45f), base, 0.6f * s.u, 0.55f * s.u)
        triangle(Color(0.30f, 0.58f, 0.50f), Offset(base.x, base.y - 0.3f * s.u), 0.44f * s.u, 0.45f * s.u)
        triangle(CloudWhite, Offset(base.x, base.y - 0.56f * s.u), 0.18f * s.u, 0.19f * s.u)
    }
    // At the front middle: an ice crystal.
    triangle(Color(0.62f, 0.88f, 1f), on(-0.05f, 0.68f), 0.32f * s.u, 0.55f * s.u)
}

/** The island's own small weather (`SkyIslandWeather`): stars, rain, snow, or the storm's rain, cloud and blinking bolts. */
private fun DrawScope.drawIslandWeather(island: SkyIsland, r: Float, s: Spot, motion: SquareMotion, star: Path) {
    val kind = SkyIslandWeather.kind(island)
    val time = if (motion.still) STILL_WEATHER else motion.time()
    val thinnest = 1.dp.toPx()
    for (index in 0 until SkySquareMotion.shown(SkyIslandWeather.count(kind), motion.density)) {
        val particle = SkyIslandWeather.particle(kind, index, time, r)
        if (particle.size <= 0.01f) continue
        // Over the drawn surface, which lies lower than the 3D dome; nearer to the viewer is lower on the screen.
        val at = s.p(particle.offset.x, particle.offset.y - (SkyWorldLayout.ISLAND_DOME - 0.1f) * r - 0.47f * particle.offset.z)
        when (kind) {
            SkyIslandWeather.Kind.RAIN, SkyIslandWeather.Kind.STORM_RAIN -> {
                val half = (if (kind == SkyIslandWeather.Kind.RAIN) 0.065f else 0.075f) * particle.size * s.u
                val color = if (kind == SkyIslandWeather.Kind.RAIN) RainDrop else StormDrop
                drawLine(color, Offset(at.x, at.y - half), Offset(at.x, at.y + half), max(thinnest, 0.022f * s.u) * particle.size, StrokeCap.Round)
            }
            SkyIslandWeather.Kind.SNOW -> drawCircle(Color.White, max(thinnest, 0.042f * s.u) * particle.size, at)
            SkyIslandWeather.Kind.SPARKLES, SkyIslandWeather.Kind.TWINKLES -> {
                val reach = (if (kind == SkyIslandWeather.Kind.SPARKLES) 0.09f else 0.102f) * particle.size * s.u
                withTransform({
                    translate(at.x, at.y)
                    scale(reach / 100, reach / 100, Offset.Zero)
                }) { drawPath(star, if (kind == SkyIslandWeather.Kind.SPARKLES) Gold else Bands[index % Bands.size]) }
            }
        }
    }
    if (island == SkyIsland.STORM) stormScenery(s, r, boltsShow = motion.still || SkyIslandWeather.boltsShow(time))
}

private fun DrawScope.stormScenery(s: Spot, r: Float, boltsShow: Boolean) {
    val dark = Color(0.36f, 0.30f, 0.55f)
    val base = s.p(0f, 0.2f * r + 0.9f)
    for ((x, y, radius) in listOf(Triple(-0.6f, 0f, 0.36f), Triple(-0.2f, 0.18f, 0.5f), Triple(0.3f, 0.1f, 0.44f), Triple(0.7f, -0.05f, 0.32f), Triple(0.05f, -0.08f, 0.42f))) {
        drawCircle(dark, radius * s.u, Offset(base.x + x * s.u, base.y - y * s.u))
    }
    if (!boltsShow) return
    for (step in 0 until 3) {
        val y = 0.2f * r + 0.5f - step * 0.17f
        val at = s.p(-0.35f + (if (step % 2 == 0) 0.04f else -0.04f), y)
        drawLine(Gold, Offset(at.x - 0.03f * s.u, at.y - 0.1f * s.u), Offset(at.x + 0.03f * s.u, at.y + 0.1f * s.u), 0.08f * s.u, StrokeCap.Round)
    }
}

private fun DrawScope.rainbowScenery(s: Spot, r: Float, on: (Float, Float) -> Offset) {
    val centre = s.p(0f, 0.1f * r + 0.47f * r * 0.35f)
    for ((index, color) in Bands.withIndex()) {
        val radius = (1.15f - index * 0.11f) * s.u
        drawArc(
            color, 180f, 180f, false, Offset(centre.x - radius, centre.y - radius), Size(radius * 2, radius * 2),
            style = Stroke(0.12f * s.u),
        )
    }
    for ((index, spot) in listOf(-0.6f to 0.3f, 0.75f to -0.1f, 0.0f to 0.7f).withIndex()) {
        triangle(listOf(Bands[4], Bands[0], Bands[3])[index], on(spot.first, spot.second), 0.28f * s.u, 0.4f * s.u)
    }
}

/** The moment the weather holds at with less movement (as on iOS). */
private const val STILL_WEATHER = 1.7

/** The clouds behind the islands, where the 3D camera sees them; a frame only moves them sideways. */
internal class SkyClouds(private val width: Float, private val height: Float) {
    /** [y]: how far down the screen; [u]: pixels per metre there; [edge]: where a puff turns round. */
    private class Seen(val index: Int, val isPuff: Boolean, val cloud: SkySquareMotion.Cloud, val y: Float, val u: Float, val edge: Float)

    private val shapes = (0 until 3).map { cloudOutline(it) }
    private val white = Brush.verticalGradient(listOf(Color.White, Color(0.89f, 0.90f, 1f)), startY = -40f, endY = 35f)
    private val pink = Brush.verticalGradient(listOf(Color(1f, 0.97f, 0.99f), Color(0.97f, 0.86f, 0.94f)), startY = -40f, endY = 35f)

    // The far ones first.
    private val seen = (
        SkySquareMotion.clouds.mapIndexedNotNull { index, cloud -> see(index, false, cloud) } +
            SkySquareMotion.puffs.mapIndexedNotNull { index, cloud -> see(index, true, cloud) }
        ).sortedBy { it.cloud.position.z }

    private fun see(index: Int, isPuff: Boolean, cloud: SkySquareMotion.Cloud): Seen? {
        // The camera looks straight ahead, so a cloud that moves sideways keeps its height and its size.
        val p = SkyCameraPlan.overview.project(cloud.position.copy(x = 0f), width / max(1f, height)) ?: return null
        val u = p.size * height / 2
        val edge = if (isPuff) SkySquareMotion.puffEdge(index, halfWidth = width / 2 / u) else 0f
        return Seen(index, isPuff, cloud, (1 - p.y) / 2 * height, u, edge)
    }

    fun draw(scope: DrawScope, motion: SquareMotion) = with(scope) {
        val time = if (motion.still) 0.0 else motion.time()
        val large = max(2, SkySquareMotion.shown(SkySquareMotion.clouds.size, motion.density))
        val small = SkySquareMotion.shown(SkySquareMotion.puffs.size, motion.density)
        for (one in seen) {
            if (one.index >= (if (one.isPuff) small else large)) continue
            val metres = if (one.isPuff) SkySquareMotion.puffX(one.index, time, one.edge) else SkySquareMotion.cloudX(one.index, time)
            val x = width / 2 + metres * one.u
            val k = one.cloud.scale * one.u / 100
            val reach = SkySquareMotion.CLOUD_REACH * 100 * k
            if (x + reach < 0 || x - reach > width) continue
            withTransform({
                translate(x, one.y)
                scale(k, k, Offset.Zero)
            }) { drawPath(shapes[one.cloud.seed], if (one.cloud.isPink) pink else white, alpha = 0.8f) }
        }
    }

    /** The outline of the 3D cloud's lumps seen from the front, in centimetres. */
    private fun cloudOutline(seed: Int): Path {
        var outline = Path()
        for (blob in PofudukCloudShape.backgroundCloudBlobs(seed)) {
            val x = blob.center.x * 100
            val y = -blob.center.y * 100
            val lump = Path().apply { addOval(Rect(x - blob.radii.x * 100, y - blob.radii.y * 100, x + blob.radii.x * 100, y + blob.radii.y * 100)) }
            outline = Path().apply { op(outline, lump, PathOperation.Union) }
        }
        return outline
    }
}

// The clouds between the square and a game

/**
 * The clouds between the square and a game: a new screen comes out of them as they drift apart. [cover] 1 covers the
 * screen, 0 is gone; [still] only fades.
 */
@Composable
internal fun SkyCloudCurtain(cover: Float, still: Boolean) {
    if (cover <= 0f) return
    val cloud = remember { cloudBodyPath() }
    val bounds = remember { cloud.getBounds() }
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val w = size.width
        val h = size.height
        val apart = if (still) 0f else 1 - cover
        val top = Color.White
        val bottom = Color(0.86f, 0.88f, 1f)
        val alpha = minOf(1f, cover * 1.5f)
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top.copy(alpha = alpha * if (still) 1f else cover), bottom.copy(alpha = alpha * if (still) 1f else cover))),
        )
        if (still) return@Canvas
        val cloudWidth = w * 0.95f
        val cloudHeight = w * 0.8f
        for (index in 0 until 7) {
            val side = if (index % 2 == 0) -1f else 1f
            val cx = w / 2 + side * w * 0.3f + side * apart * w * 1.3f
            val cy = h * index / 6f
            withTransform({
                translate(cx - cloudWidth / 2, cy - cloudHeight / 2)
                scale(cloudWidth / bounds.width, cloudHeight / bounds.height, Offset.Zero)
                translate(-bounds.left, -bounds.top)
            }) {
                drawPath(cloud, top.copy(alpha = alpha))
                drawPath(cloud, Color(0.74f, 0.76f, 0.96f).copy(alpha = 0.6f * alpha), style = Stroke(2.dp.toPx() * bounds.width / cloudWidth))
            }
        }
    }
}
