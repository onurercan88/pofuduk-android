package com.pofuduk.core.skyworld

import kotlin.math.max

/** The four things done in the workshop, in order. Each ends with one finished crystal. */
enum class SnowPuzzle {
    MISSING_ARM, RINGS, SYMMETRY, MEMORY;

    val title: String
        get() = when (this) {
            MISSING_ARM -> "Eksik kolu bul"
            RINGS -> "Halkaları çevir"
            SYMMETRY -> "Simetriyi tamamla"
            MEMORY -> "Aklında tut"
        }
}

data class SnowflakeTuning(
    val lives: Int?,
    /** Seconds for one puzzle (null: as long as it takes). */
    val timeLimit: Double?,
    /** How many arms there are to choose from. */
    val optionCount: Int,
    /** Places along an arm where something can grow: in the first two crystals, and in the last two. */
    val earlyPlaces: Int,
    val latePlaces: Int,
    val kinds: List<SnowBranch>,
    /**
     * In how many places the arms to choose from differ. Wherever they differ, every one of them is different, so the
     * answer cannot be told by counting which part is the most common.
     */
    val variedPlaces: Int,
    /** Turning a ring also turns the next one outwards. */
    val linksRings: Boolean,
    /** The broken crystal: on how many arms each place survived (0: one arm is whole and the rest are broken). */
    val clueArms: Int,
    /** How long the crystal to remember is shown (null: until the player says so). */
    val lookSeconds: Double?,
    val hints: Boolean,
) {
    fun places(puzzle: SnowPuzzle): Int = if (puzzle.ordinal < 2) earlyPlaces else latePlaces

    companion object {
        fun make(difficulty: SkyDifficulty, easyControls: Boolean, timed: Boolean = true): SnowflakeTuning {
            var tuning = when (difficulty) {
                SkyDifficulty.EASY -> SnowflakeTuning(
                    lives = null, timeLimit = null, optionCount = 3, earlyPlaces = 2, latePlaces = 2,
                    kinds = listOf(SnowBranch.NONE, SnowBranch.SHORT, SnowBranch.LONG), variedPlaces = 2,
                    linksRings = false, clueArms = 0, lookSeconds = null, hints = true,
                )
                SkyDifficulty.ADVENTURE -> SnowflakeTuning(
                    lives = difficulty.lives, timeLimit = null, optionCount = 3, earlyPlaces = 2, latePlaces = 3,
                    kinds = SnowBranch.entries, variedPlaces = 2, linksRings = false, clueArms = 2,
                    lookSeconds = 5.0, hints = true,
                )
                SkyDifficulty.MASTER -> SnowflakeTuning(
                    lives = difficulty.lives, timeLimit = 60.0, optionCount = 4, earlyPlaces = 3, latePlaces = 3,
                    kinds = SnowBranch.entries, variedPlaces = 1, linksRings = true, clueArms = 1,
                    lookSeconds = 3.0, hints = false,
                )
            }
            // Easy controls and a screen reader: nothing runs out while it is being read or reached.
            if (easyControls || !timed) tuning = tuning.copy(timeLimit = null, lookSeconds = null)
            return tuning
        }
    }
}

enum class SnowPhase {
    /** The crystal to remember is on screen. */
    LOOKING,
    PUZZLE,

    /** The finished crystal and what it teaches. */
    EXPLANATION,
    FINISHED,
}

enum class SnowOutcome { COMPLETED, OUT_OF_LIVES }

sealed interface SnowEvent {
    data class Miss(val livesLeft: Int?) : SnowEvent
    data object Moved : SnowEvent
    data class Solved(val puzzle: SnowPuzzle) : SnowEvent

    /** The crystal to remember has been put away. */
    data object Hidden : SnowEvent
    data class Finished(val outcome: SnowOutcome) : SnowEvent
}

/** The rules of the workshop. Nothing here draws or speaks. */
class SnowflakeEngine(val tuning: SnowflakeTuning, seed: Long? = null) {
    var puzzle = SnowPuzzle.MISSING_ARM
        private set
    var phase = SnowPhase.PUZZLE
        private set

    /** The arm of this puzzle's crystal: what is to be found, lined up, rebuilt or remembered. */
    var arm = SnowArm(emptyList())
        private set
    var options: List<SnowArm> = emptyList()
        private set
    var ruledOut: Set<Int> = emptySet()
        private set

    /** Which of the six arms is missing. */
    var missingArm = 0
        private set

    /** How far each ring is turned (0: in line), inner first. */
    var turns: List<Int> = emptyList()
        private set

    /** The arm the player is rebuilding; null where nothing has been chosen yet. */
    var draft: List<SnowBranch?> = emptyList()
        private set

    /** The draft was checked and found wrong: checking it again costs nothing until a place is changed. */
    var checked = false
        private set

    /** The broken crystal: `survives[arm][place]` is true where that arm's part is still there. */
    var survives: List<List<Boolean>> = emptyList()
        private set
    var lookLeft: Double? = null
        private set
    var timeLeft: Double? = null
        private set
    var lives: Int? = tuning.lives
        private set
    var score = 0
        private set
    var mistakes = 0
        private set
    var firstTries = 0
        private set

    /** Crystals finished. */
    var solved = 0
        private set
    var hint: String? = null
        private set
    var outcome: SnowOutcome? = null
        private set
    private var missedThisPuzzle = false
    private var ringTaps = 0
    private var fewestRingTaps = 0
    private var events = mutableListOf<SnowEvent>()
    private val random = SkyRandom(seed)

    init {
        start(SnowPuzzle.MISSING_ARM)
    }

    fun drainEvents(): List<SnowEvent> {
        val drained = events
        events = mutableListOf()
        return drained
    }

    /** Every place of the rebuilt arm has something chosen. */
    val isDraftFilled: Boolean get() = draft.isNotEmpty() && draft.none { it == null }

    /**
     * The broken crystal in words, so it can be rebuilt without seeing it: what each arm still shows (arms with nothing
     * left are only counted).
     */
    val brokenSummary: String
        get() {
            val names = SnowArm.placeNames(arm.branches.size)
            val lines = mutableListOf<String>()
            for ((index, parts) in survives.withIndex()) {
                if (true !in parts) continue
                val words = names.zip(parts.indices).joinToString(", ") { (name, place) ->
                    "$name ${if (parts[place]) arm.branches[place].displayName else "kırık"}"
                }
                lines += "${index + 1}. kol: $words"
            }
            val empty = survives.count { true !in it }
            if (empty > 0) lines += "Diğer $empty kol kırık"
            return lines.joinToString(". ") + "."
        }

    // Actions

    /** Choosing the arm that is missing, or the arm of the remembered crystal. */
    fun pick(index: Int): Boolean {
        if (phase != SnowPhase.PUZZLE || (puzzle != SnowPuzzle.MISSING_ARM && puzzle != SnowPuzzle.MEMORY) ||
            index !in options.indices || index in ruledOut
        ) return false
        if (options[index] != arm) {
            ruledOut = ruledOut + index
            miss(if (puzzle == SnowPuzzle.MEMORY) SkyWorldTexts.SNOW_MEMORY_HINT else SkyWorldTexts.SNOW_ARM_HINT)
            // The crystal is shown again, so the next choice is remembered and not guessed.
            if (puzzle == SnowPuzzle.MEMORY && outcome == null) look()
            return false
        }
        solve()
        return true
    }

    /** One sixth of the way round in four turns (`step` -1 turns back); a linked ring takes the next one with it. */
    fun turnRing(ring: Int, step: Int = 1): Boolean {
        if (phase != SnowPhase.PUZZLE || puzzle != SnowPuzzle.RINGS || ring !in turns.indices || (step != 1 && step != -1)) return false
        val whole = SnowGeometry.TURNS_PER_ARM
        val next = turns.toMutableList()
        next[ring] = (next[ring] + step + whole) % whole
        if (tuning.linksRings && ring + 1 in next.indices) {
            next[ring + 1] = (next[ring + 1] + step + whole) % whole
        }
        turns = next
        ringTaps += 1
        events += SnowEvent.Moved
        if (turns.all { it == 0 }) {
            if (ringTaps > fewestRingTaps + SPARE_TURNS) missedThisPuzzle = true
            solve()
        }
        return true
    }

    /** The next thing that can grow at a place of the arm being rebuilt. */
    fun cycle(place: Int): Boolean {
        if (phase != SnowPhase.PUZZLE || puzzle != SnowPuzzle.SYMMETRY || place !in draft.indices) return false
        val current = draft[place]
        val at = if (current == null) -1 else tuning.kinds.indexOf(current)
        val next = draft.toMutableList()
        next[place] = tuning.kinds[(at + 1) % tuning.kinds.size]
        draft = next
        hint = null
        checked = false
        events += SnowEvent.Moved
        return true
    }

    /** "Kontrol et" for the rebuilt crystal. */
    fun check(): Boolean {
        if (phase != SnowPhase.PUZZLE || puzzle != SnowPuzzle.SYMMETRY || !isDraftFilled || checked) return false
        val wrong = arm.branches.indices.firstOrNull { draft[it] != arm.branches[it] }
        if (wrong == null) {
            solve()
            return true
        }
        checked = true
        miss(SkyWorldTexts.snowSymmetryHint(SnowArm.placeNames(arm.branches.size)[wrong]))
        return false
    }

    /** The player has looked long enough. */
    fun ready() {
        if (phase != SnowPhase.LOOKING) return
        phase = SnowPhase.PUZZLE
        lookLeft = null
        timeLeft = tuning.timeLimit
        hint = null // "look again" has been done
        events += SnowEvent.Hidden
    }

    /** "Devam" under a finished crystal. */
    fun next() {
        if (phase != SnowPhase.EXPLANATION) return
        val following = SnowPuzzle.entries.getOrNull(puzzle.ordinal + 1)
        if (following != null) start(following) else finish(SnowOutcome.COMPLETED)
    }

    fun tick(dt: Double) {
        if (dt <= 0) return
        val look = lookLeft
        val time = timeLeft
        if (phase == SnowPhase.LOOKING && look != null) {
            if (look - dt > 0) lookLeft = look - dt else ready()
        } else if (phase == SnowPhase.PUZZLE && time != null) {
            if (time - dt > 0) {
                timeLeft = time - dt
            } else {
                miss(SkyWorldTexts.SNOW_TIME_UP, always = true)
                if (outcome == null) timeLeft = tuning.timeLimit
            }
        }
    }

    fun result(difficulty: SkyDifficulty): SkyGameResult? {
        val outcome = outcome ?: return null
        val completed = outcome == SnowOutcome.COMPLETED
        val tier = if (!completed) SkyTier.NONE else if (mistakes <= 1) SkyTier.GOLD else if (mistakes <= 3) SkyTier.SILVER else SkyTier.BRONZE
        return SkyGameResult.of(
            game = SkyGame.SNOWFLAKE_WORKSHOP, difficulty = difficulty, score = score, completed = completed,
            tier = tier, metrics = SkyGameMetrics(puzzlesSolved = solved),
        )
    }

    // Inside

    private fun miss(text: String, always: Boolean = false) {
        mistakes += 1
        missedThisPuzzle = true
        hint = if (tuning.hints || always) text else SkyWorldTexts.SNOW_THINK_AGAIN
        lives?.let { lives = max(0, it - 1) }
        events += SnowEvent.Miss(lives)
        if (lives == 0) finish(SnowOutcome.OUT_OF_LIVES)
    }

    private fun solve() {
        solved += 1
        if (missedThisPuzzle) {
            score += LATER_TRY_POINTS
        } else {
            score += FIRST_TRY_POINTS
            firstTries += 1
        }
        hint = null
        timeLeft = null
        phase = SnowPhase.EXPLANATION
        events += SnowEvent.Solved(puzzle)
    }

    private fun finish(how: SnowOutcome) {
        outcome = how
        if (how == SnowOutcome.COMPLETED && mistakes == 0) score += FLAWLESS_BONUS
        phase = SnowPhase.FINISHED
        timeLeft = null
        lookLeft = null
        events += SnowEvent.Finished(how)
    }

    private fun look() {
        phase = SnowPhase.LOOKING
        lookLeft = tuning.lookSeconds
        timeLeft = null
    }

    private fun start(next: SnowPuzzle) {
        puzzle = next
        phase = SnowPhase.PUZZLE
        hint = null
        missedThisPuzzle = false
        ruledOut = emptySet()
        options = emptyList()
        turns = emptyList()
        draft = emptyList()
        checked = false
        survives = emptyList()
        lookLeft = null
        timeLeft = tuning.timeLimit
        val places = tuning.places(next)
        when (next) {
            SnowPuzzle.MISSING_ARM -> {
                arm = randomArm(places)
                missingArm = random.int(0 until SnowGeometry.ARM_COUNT)
                options = choices()
            }
            SnowPuzzle.RINGS -> {
                // Something grows at every place, so a turned ring is plain to see.
                arm = randomArm(places, filled = true)
                do {
                    turns = arm.branches.map { random.int(1 until SnowGeometry.TURNS_PER_ARM) }
                    // All turned alike would look like a whole crystal held at an angle.
                } while (turns.toSet().size == 1)
                ringTaps = 0
                fewestRingTaps = fewestTurns(turns)
            }
            SnowPuzzle.SYMMETRY -> {
                arm = randomArm(places)
                draft = List(places) { null }
                survives = brokenCrystal(places)
            }
            SnowPuzzle.MEMORY -> {
                arm = randomArm(places)
                options = choices()
                look()
            }
        }
    }

    /** The fewest ring turns that bring every ring into line (inner rings first when they are linked). */
    internal fun fewestTurns(start: List<Int>): Int {
        val whole = SnowGeometry.TURNS_PER_ARM
        var carried = 0
        var total = 0
        for (turn in start) {
            val needed = (whole - (turn + carried) % whole) % whole
            total += needed
            carried = if (tuning.linksRings) needed else 0
        }
        return total
    }

    /** At least one thing grows on it (`filled`: at every place). */
    private fun randomArm(places: Int, filled: Boolean = false): SnowArm {
        val kinds = if (filled) tuning.kinds.filter { it != SnowBranch.NONE } else tuning.kinds
        while (true) {
            val candidate = SnowArm(List(places) { if (kinds.isEmpty()) SnowBranch.SHORT else random.pick(kinds) })
            if (candidate.branches.any { it != SnowBranch.NONE }) return candidate
        }
    }

    /** The right arm among others. In each varied place all of them differ. */
    private fun choices(): List<SnowArm> {
        val list = MutableList(tuning.optionCount) { arm }
        val varied = random.shuffled(arm.branches.indices.toList()).take(tuning.variedPlaces)
        for (place in varied) {
            val others = random.shuffled(tuning.kinds.filter { it != arm.branches[place] }).toMutableList()
            for (index in 1 until list.size) {
                val other = others.removeLastOrNull() ?: break
                list[index] = SnowArm(list[index].branches.toMutableList().also { it[place] = other })
            }
        }
        return random.shuffled(list)
    }

    /**
     * Which parts are still there. With no clue count one arm is whole; otherwise every place survives on that many
     * arms, spread so that no arm shows all of it.
     */
    private fun brokenCrystal(places: Int): List<List<Boolean>> {
        val parts = MutableList(SnowGeometry.ARM_COUNT) { MutableList(places) { false } }
        val arms = random.shuffled((0 until SnowGeometry.ARM_COUNT).toList())
        if (tuning.clueArms == 0) {
            parts[arms[0]] = MutableList(places) { true }
        } else {
            for (slot in 0 until minOf(places * tuning.clueArms, arms.size)) {
                parts[arms[slot]][slot / tuning.clueArms] = true
            }
        }
        return parts
    }

    companion object {
        const val FIRST_TRY_POINTS = 100
        const val LATER_TRY_POINTS = 50
        const val FLAWLESS_BONUS = 100

        /** Turns of the rings beyond the fewest that still count as solving them at once. */
        const val SPARE_TURNS = 2
    }
}
