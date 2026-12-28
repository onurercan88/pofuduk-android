package com.pofuduk.core.skyworld

/**
 * Plays Pofuduk's clips one at a time: a resting clip that loops, and clips for a moment that fall back to it. The iOS
 * app's `CharacterAnimationController` without the drawing: the screen asks for the pose and draws it.
 */
class PofudukClipPlayer(animation: PofudukAnimation = PofudukAnimation.IDLE) {
    var current: PofudukAnimation = animation
        private set
    private var resting = animation
    private var returnAt: Double? = null
    private var following: Pair<PofudukAnimation, Double>? = null
    private var startedAt = 0.0

    /** Switches the resting clip (what he does when nothing special happens). */
    fun rest(animation: PofudukAnimation, time: Double) {
        resting = animation
        if (returnAt == null && current != animation) {
            current = animation
            startedAt = time
        }
    }

    /** A clip for a moment (a hop of joy), then back to the resting one. */
    fun play(animation: PofudukAnimation, seconds: Double, time: Double) {
        current = animation
        startedAt = time
        returnAt = time + seconds
        following = null
    }

    /** Two clips one after the other (fly, then be glad). */
    fun play(animation: PofudukAnimation, seconds: Double, next: PofudukAnimation, after: Double, time: Double) {
        play(animation, seconds, time)
        following = next to after
    }

    /** Once per frame: a clip whose time is over makes room for the next one or the resting one. */
    fun update(time: Double) {
        val end = returnAt ?: return
        if (time < end) return
        val next = following
        following = null
        current = next?.first ?: resting
        returnAt = next?.let { time + it.second }
        startedAt = time
    }

    /** [intensity]: see [PofudukPoseSampler.pose]. */
    fun pose(time: Double, intensity: Double = 1.0): PofudukPose =
        PofudukPoseSampler.pose(current, time - startedAt, intensity)
}
