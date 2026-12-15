package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where Pofuduk stands in the 3D world and how he flies between those places. The square is home; on a chosen island
 * he stands at the front of it, smaller, so the island stays in view behind him.
 */
object SkyFlight {
    data class Stand(
        val position: SkyVec3,
        val scale: Float,
        /** Straight up out of the ground under him; his shadow lies flat against it. */
        val up: SkyVec3 = SkyVec3(0f, 1f, 0f),
    )

    val square = Stand(SkyVec3(0f, 1.0f, 0f), 1.5f)

    /** How far under his middle the shadow lies, at scale 1. */
    const val SHADOW_DROP = 0.5f

    /** null: back home on the square. */
    fun stand(island: SkyIsland?): Stand {
        if (island == null) return square
        val placement = SkyWorldLayout.placement(island)
        val radius = placement.radius
        // The island's top is a dome, so the ground at the front of it is lower than in the middle.
        val x = radius * 0.45f
        val z = radius * 0.62f
        val height = radius * SkyWorldLayout.ISLAND_DOME
        val ground = height * sqrt(1 - (x * x + z * z) / (radius * radius))
        val scale = 0.9f
        val feet = SkyVec3(x, ground + 0.01f, z)
        return Stand(
            position = placement.position + feet + SkyVec3(0f, SHADOW_DROP * scale, 0f),
            scale = scale,
            up = SkyVec3(x / (radius * radius), ground / (height * height), z / (radius * radius)).normalized,
        )
    }

    /** Seconds in the air; with reduced motion he is simply there. */
    fun duration(reduceMotion: Boolean): Double = if (reduceMotion) 0.0 else 1.4

    /** A soft arc from one place to the other, `t` from 0 to 1. */
    fun point(from: Stand, to: Stand, t: Float): Stand {
        val e = SkyCameraPlan.ease(t)
        val flat = SkyVec3.lerp(from.position, to.position, e)
        val height = 0.35f + from.position.distanceTo(to.position) * 0.12f
        val position = flat.copy(y = flat.y + sin(e * PI.toFloat()) * height)
        return Stand(position, from.scale + (to.scale - from.scale) * e, SkyVec3.lerp(from.up, to.up, e).normalized)
    }
}

/**
 * The small weather over each island: rain, snow, sparkles. Positions are worked out from the time, so nothing is
 * created or stored while the world runs.
 */
object SkyIslandWeather {
    enum class Kind { SPARKLES, RAIN, SNOW, STORM_RAIN, TWINKLES }

    data class Particle(
        /** From the island's centre. */
        val offset: SkyVec3,
        /** 0 (not seen) ... 1 (full size). */
        val size: Float,
    )

    fun kind(island: SkyIsland): Kind = when (island) {
        SkyIsland.SUN -> Kind.SPARKLES
        SkyIsland.RAINFOREST -> Kind.RAIN
        SkyIsland.SNOW -> Kind.SNOW
        SkyIsland.STORM -> Kind.STORM_RAIN
        SkyIsland.RAINBOW -> Kind.TWINKLES
    }

    /** How many there are at full effect density. */
    fun count(kind: Kind): Int = when (kind) {
        Kind.SPARKLES -> 8
        Kind.RAIN -> 16
        Kind.SNOW -> 18
        Kind.STORM_RAIN -> 12
        Kind.TWINKLES -> 10
    }

    /** How high above the island's centre falling things start. */
    internal const val CEILING = 1.35f

    /** Enough to keep a whole drop or flake behind a sign. */
    internal const val BEHIND_SIGN = 0.06f

    fun particle(kind: Kind, index: Int, time: Double, radius: Float): Particle {
        val a = fraction(index * 0.618_034 + 0.13)
        val b = fraction(index * 0.754_878 + 0.51)
        val angle = a.toFloat() * 2f * PI.toFloat()
        val spread = radius * 0.85f * sqrt(b).toFloat()
        val x = cos(angle) * spread
        val z = sin(angle) * spread
        val top = radius * 0.24f
        return when (kind) {
            Kind.RAIN, Kind.STORM_RAIN, Kind.SNOW -> {
                val speed = if (kind == Kind.SNOW) 0.22 else 0.85
                val fallen = fraction(time * speed + a + b).toFloat()
                val sway = if (kind == Kind.SNOW) 0.09f * sin(time * 1.3 + index).toFloat() else 0f
                val y = top + CEILING * (1 - fallen)
                // Fades in at the top and out just above the ground.
                val size = min(1f, min(fallen, 1 - fallen) * 8)
                // Rain and snow fall past the island's name sign (at z = 0), so they keep behind it, but close behind:
                // further back the trees would hide most of them. The storm's sign hangs above its drops.
                val depth = if (kind == Kind.STORM_RAIN) z else -BEHIND_SIGN - abs(z) * 0.25f
                Particle(SkyVec3(x + sway, y, depth), size)
            }
            Kind.SPARKLES, Kind.TWINKLES -> {
                val y = top + 0.35f + fraction(index * 0.381_966).toFloat() * 1.1f
                val pulse = sin(time * 2.2 + a * 12).toFloat()
                // The rainbow's sign hangs low, so its stars keep behind it.
                Particle(SkyVec3(x * 1.1f, y, if (kind == Kind.TWINKLES) -abs(z) else z), max(0f, 0.35f + 0.65f * pulse))
            }
        }
    }

    /** The storm's bolts blink twice now and then (never a fast strobe). */
    fun boltsShow(time: Double): Boolean {
        val phase = time % 3.6
        return !((phase > 2.9 && phase < 3.05) || (phase > 3.3 && phase < 3.45))
    }

    private fun fraction(value: Double): Double = value - floor(value)
}
