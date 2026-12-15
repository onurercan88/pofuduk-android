package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The thirteen things Pofuduk can do in 3D. Each one is a looping, parametric clip: the rules below say where every
 * part of him is at a given time, and the renderer only applies the numbers (so a hand-made animation can replace them
 * later, and the clips are testable without a renderer).
 */
enum class PofudukAnimation(val raw: String) {
    IDLE("idle"), WALKING("walking"), FLOATING("floating"), FLYING("flying"), JUMPING("jumping"), HAPPY("happy"),
    SAD("sad"), SURPRISED("surprised"), EXCITED("excited"), TALKING("talking"), THINKING("thinking"),
    DANCING("dancing"), VICTORY("victory");

    val title: String
        get() = when (this) {
            IDLE -> "Bekliyor"
            WALKING -> "Yürüyor"
            FLOATING -> "Süzülüyor"
            FLYING -> "Uçuyor"
            JUMPING -> "Zıplıyor"
            HAPPY -> "Mutlu"
            SAD -> "Üzgün"
            SURPRISED -> "Şaşkın"
            EXCITED -> "Heyecanlı"
            TALKING -> "Konuşuyor"
            THINKING -> "Düşünüyor"
            DANCING -> "Dans ediyor"
            VICTORY -> "Zafer"
        }

    /** Seconds for one loop. */
    val period: Double
        get() = when (this) {
            IDLE -> 3.2
            WALKING -> 0.8
            FLOATING -> 3.6
            FLYING -> 1.4
            JUMPING -> 0.9
            HAPPY -> 1.2
            SAD -> 4.0
            SURPRISED -> 1.6
            EXCITED -> 0.7
            TALKING -> 1.6
            THINKING -> 3.0
            DANCING -> 1.6
            VICTORY -> 1.8
        }
}

/** Where the parts of Pofuduk are at one moment. Offsets are metres, angles radians, scales 1 = normal. */
data class PofudukPose(
    /** Whole body: x sways sideways, y lifts, z leans towards the camera. */
    var offset: SkyVec3 = SkyVec3.ZERO,
    var roll: Float = 0f,
    var yaw: Float = 0f,
    var pitch: Float = 0f,
    var scale: SkyVec3 = SkyVec3(1f, 1f, 1f),
    /** 0 closed ... 1 wide open. */
    var eyeOpen: Float = 1f,
    /** Where the eyes look, -1 ... 1 (x right, y up). */
    var lookX: Float = 0f,
    var lookY: Float = 0f,
    /** Mouth opening 0 ... 1. */
    var mouthOpen: Float = 0.1f,
    /** -1 sad ... 1 broad smile. */
    var smile: Float = 0.4f,
    var cheekGlow: Float = 0.5f,
    /** Sparkle in the eyes 0 ... 1. */
    var sparkle: Float = 0.5f,
) {
    val allFinite: Boolean
        get() = listOf(
            offset.x, offset.y, offset.z, roll, yaw, pitch, scale.x, scale.y, scale.z, eyeOpen, lookX, lookY, mouthOpen,
            smile, cheekGlow, sparkle,
        ).all { it.isFinite() }

    fun offsetBy(x: Float? = null, y: Float? = null) {
        offset = offset.copy(x = x ?: offset.x, y = y ?: offset.y)
    }
}

object PofudukPoseSampler {
    private const val TAU = (PI * 2).toFloat()
    private val PI_F = PI.toFloat()

    /**
     * @param intensity 1 normal; lower (reduced motion) shrinks every movement toward the resting pose.
     * @param speechEnergy 0 ... 1, the loudness-like value that opens the mouth while he talks (word cues).
     */
    fun pose(animation: PofudukAnimation, time: Double, intensity: Double = 1.0, speechEnergy: Double = 0.0): PofudukPose {
        val k = min(max(intensity, 0.0), 1.0).toFloat()
        val p = phase(time, animation.period)
        val s = sin(TAU * p)
        val c = cos(TAU * p)
        val pose = PofudukPose()

        when (animation) {
            PofudukAnimation.IDLE -> {
                pose.offsetBy(y = 0.025f * s)
                pose.scale = SkyVec3(1 - 0.012f * s, 1 + 0.018f * s, 1f)
                pose.lookX = 0.2f * sin(TAU * p * 0.5f)
            }
            PofudukAnimation.WALKING -> {
                pose.offsetBy(x = 0.02f * s, y = 0.05f * abs(s))
                pose.roll = 0.06f * s
                pose.scale = SkyVec3(1 + 0.02f * c, 1 - 0.03f * c, 1f)
                pose.smile = 0.5f
            }
            PofudukAnimation.FLOATING -> {
                pose.offsetBy(y = 0.10f * s)
                pose.roll = 0.04f * sin(TAU * p * 0.5f)
                pose.scale = SkyVec3(1 + 0.015f * s, 1 - 0.015f * s, 1f)
                pose.smile = 0.55f
                pose.lookY = 0.2f
            }
            PofudukAnimation.FLYING -> {
                pose.offsetBy(y = 0.06f * s)
                pose.pitch = -0.28f
                pose.roll = 0.10f * sin(TAU * p)
                pose.scale = SkyVec3(1 - 0.04f, 1 + 0.03f * s, 1.04f)
                pose.smile = 0.7f
                pose.mouthOpen = 0.25f
                pose.sparkle = 0.9f
                pose.lookY = 0.1f
            }
            PofudukAnimation.JUMPING -> {
                // One hop per loop: up on a parabola, a little squash at take-off and landing, stretch in the air.
                val hop = max(0f, 4 * p * (1 - p))
                pose.offsetBy(y = 0.55f * hop)
                val stretch = 1 + 0.12f * (-c)
                pose.scale = SkyVec3(1 / sqrt(stretch), stretch, 1 / sqrt(stretch))
                pose.smile = 0.8f
                pose.mouthOpen = 0.35f
                pose.sparkle = 0.9f
            }
            PofudukAnimation.HAPPY -> {
                pose.offsetBy(y = 0.05f * abs(s))
                pose.roll = 0.10f * s
                pose.scale = SkyVec3(1 + 0.02f * abs(s), 1 + 0.02f * abs(s), 1f)
                pose.smile = 1f
                pose.mouthOpen = 0.35f
                pose.cheekGlow = 1f
                pose.sparkle = 1f
                pose.eyeOpen = 0.9f
            }
            PofudukAnimation.SAD -> {
                pose.offsetBy(y = -0.06f + 0.012f * s)
                pose.pitch = 0.18f
                pose.scale = SkyVec3(1.03f, 0.95f + 0.01f * s, 1f)
                pose.smile = -0.7f
                pose.mouthOpen = 0.05f
                pose.eyeOpen = 0.75f
                pose.lookY = -0.6f
                pose.cheekGlow = 0.2f
                pose.sparkle = 0.2f
            }
            PofudukAnimation.SURPRISED -> {
                val pop = max(0f, 1 - 4 * p) // a quick start, then holds
                pose.offsetBy(y = 0.16f * pop + 0.02f * s)
                pose.scale = SkyVec3(1 - 0.05f * pop, 1 + 0.10f * pop, 1f)
                pose.eyeOpen = 1f
                pose.mouthOpen = 0.8f
                pose.smile = 0f
                pose.sparkle = 1f
                pose.cheekGlow = 0.6f
            }
            PofudukAnimation.EXCITED -> {
                pose.offsetBy(x = 0.04f * c, y = 0.10f * abs(s))
                pose.roll = 0.14f * s
                pose.scale = SkyVec3(1 + 0.04f * abs(s), 1 - 0.02f * abs(s), 1f)
                pose.smile = 1f
                pose.mouthOpen = 0.55f
                pose.cheekGlow = 1f
                pose.sparkle = 1f
            }
            PofudukAnimation.TALKING -> {
                pose.offsetBy(y = 0.015f * s)
                pose.roll = 0.03f * s
                pose.smile = 0.5f
                val motion = min(max(speechEnergy, 0.0), 1.0).toFloat()
                // Without word cues a gentle talking motion; with them the mouth follows the energy.
                pose.mouthOpen = if (speechEnergy > 0) 0.1f + 0.8f * motion else 0.25f + 0.25f * abs(sin(TAU * p * 2))
                pose.lookX = 0.1f * s
            }
            PofudukAnimation.THINKING -> {
                pose.roll = 0.12f
                pose.yaw = 0.15f * sin(TAU * p)
                pose.offsetBy(y = 0.02f * s)
                pose.lookX = 0.7f
                pose.lookY = 0.6f
                pose.smile = 0.1f
                pose.mouthOpen = 0.08f
                pose.eyeOpen = 0.9f
            }
            PofudukAnimation.DANCING -> {
                pose.offsetBy(x = 0.10f * s, y = 0.08f * abs(c))
                pose.roll = 0.20f * s
                pose.yaw = 0.25f * s
                pose.scale = SkyVec3(1 + 0.03f * abs(c), 1 - 0.03f * abs(c), 1f)
                pose.smile = 1f
                pose.mouthOpen = 0.4f
                pose.cheekGlow = 1f
                pose.sparkle = 1f
            }
            PofudukAnimation.VICTORY -> {
                // Two quick jumps, then a proud hold, then the loop starts again.
                val jump = max(0f, sin(TAU * min(p * 1.6f, 1f) * 2)) * (if (p < 0.625f) 1f else 0f)
                pose.offsetBy(y = 0.35f * jump)
                pose.pitch = -0.10f
                pose.roll = 0.08f * s
                pose.scale = SkyVec3(1f, 1 + 0.06f * jump, 1f)
                pose.smile = 1f
                pose.mouthOpen = 0.6f
                pose.cheekGlow = 1f
                pose.sparkle = 1f
            }
        }
        return damped(pose, k)
    }

    /** 1 → 0 → 1 once every few seconds, for blinking on top of any clip (applied to `eyeOpen` by the renderer). */
    fun blink(time: Double): Float {
        val period = 3.6
        val local = time % period
        val wrapped = if (local < 0) local + period else local
        val start = period - 0.18
        if (wrapped <= start) return 1f
        val x = ((wrapped - start) / 0.18).toFloat() // 0 ... 1
        return 1 - sin(x * PI_F)
    }

    internal fun phase(time: Double, period: Double): Float {
        if (period <= 0 || !time.isFinite()) return 0f
        val t = time % period
        return ((if (t < 0) t + period else t) / period).toFloat()
    }

    /** Shrinks the movement (not the face) toward rest; face values stay as designed. */
    private fun damped(pose: PofudukPose, k: Float): PofudukPose {
        if (k >= 1) return pose
        val ones = SkyVec3(1f, 1f, 1f)
        return pose.copy(
            offset = pose.offset * k,
            roll = pose.roll * k,
            yaw = pose.yaw * k,
            pitch = pose.pitch * k,
            scale = ones + (pose.scale - ones) * k,
        )
    }
}
