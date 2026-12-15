package com.pofuduk.core.skyworld

import kotlin.math.max

/** The four things done on Rainbow Island, in order. Each repairs a quarter of the rainbow. */
enum class RainbowStage {
    ORDER, MISSING, MEMORY, CLUES;

    val title: String
        get() = when (this) {
            ORDER -> "Sıraya diz"
            MISSING -> "Eksik rengi bul"
            MEMORY -> "Aklında tut"
            CLUES -> "İpuçlarını çöz"
        }
}

/** What a wrong choice is answered with. */
enum class RainbowHintStyle {
    /** The colour that belongs there. */
    NAME,

    /** Only which colour it comes after. */
    NEIGHBOUR,
    NONE,
}

data class RainbowTuning(
    val lives: Int?,
    /** Seconds for one puzzle (null: as long as it takes). */
    val timeLimit: Double?,
    /** Bands already in their places in the first puzzle. */
    val givenBands: Int,
    /** The place being filled in the first puzzle shows the shape that belongs there. */
    val showsShape: Boolean,
    /** The strip cut from the rainbow in the second puzzle, and how much of it is missing. */
    val stripLength: Int,
    val gaps: Int,
    /** Crystals to choose from in the second puzzle. */
    val choiceCount: Int,
    /** The strip comes from the second rainbow, whose colours run the other way. */
    val secondBow: Boolean,
    val memoryCount: Int,
    val memoryChoices: Int,
    /** How long the row to remember is shown (null: until the player says so). */
    val lookSeconds: Double?,
    /** Crystals to put in order from the clues. */
    val platforms: Int,
    val hints: RainbowHintStyle,
) {
    companion object {
        fun make(difficulty: SkyDifficulty, easyControls: Boolean, timed: Boolean = true): RainbowTuning {
            var tuning = when (difficulty) {
                SkyDifficulty.EASY -> RainbowTuning(
                    lives = null, timeLimit = null, givenBands = 4, showsShape = true, stripLength = 3, gaps = 1,
                    choiceCount = 3, secondBow = false, memoryCount = 3, memoryChoices = 4,
                    lookSeconds = null, platforms = 3, hints = RainbowHintStyle.NAME,
                )
                SkyDifficulty.ADVENTURE -> RainbowTuning(
                    lives = difficulty.lives, timeLimit = null, givenBands = 2, showsShape = false,
                    stripLength = 4, gaps = 2, choiceCount = 4, secondBow = false, memoryCount = 4,
                    memoryChoices = 6, lookSeconds = 5.0, platforms = 4, hints = RainbowHintStyle.NEIGHBOUR,
                )
                SkyDifficulty.MASTER -> RainbowTuning(
                    lives = difficulty.lives, timeLimit = 60.0, givenBands = 0, showsShape = false,
                    stripLength = 5, gaps = 3, choiceCount = 5, secondBow = true, memoryCount = 5,
                    memoryChoices = 7, lookSeconds = 4.0, platforms = 5, hints = RainbowHintStyle.NONE,
                )
            }
            // Easy controls and a screen reader: nothing runs out while it is being read or reached.
            if (easyControls || !timed) tuning = tuning.copy(timeLimit = null, lookSeconds = null)
            return tuning
        }
    }
}

enum class RainbowPhase {
    /** The row to remember is on screen. */
    LOOKING,
    PUZZLE,

    /** A repaired quarter and what it teaches. */
    EXPLANATION,
    FINISHED,
}

enum class RainbowOutcome { COMPLETED, OUT_OF_LIVES }

sealed interface RainbowEvent {
    data class Miss(val livesLeft: Int?) : RainbowEvent
    data class Placed(val color: RainbowColor) : RainbowEvent
    data object TakenBack : RainbowEvent
    data class Solved(val stage: RainbowStage) : RainbowEvent

    /** The row to remember has been put away. */
    data object Hidden : RainbowEvent
    data class Finished(val outcome: RainbowOutcome) : RainbowEvent
}

/** The rules of Rainbow Island. Nothing here draws or speaks. */
class RainbowEngine(val tuning: RainbowTuning, seed: Long? = null) {
    var stage = RainbowStage.ORDER
        private set
    var phase = RainbowPhase.PUZZLE
        private set

    /** What belongs in each place, in the order the places are filled: outermost band first, or left to right. */
    var target: List<RainbowColor> = emptyList()
        private set

    /** What stands in each place now. */
    var slots: List<RainbowColor?> = emptyList()
        private set

    /** Places that were filled from the start. */
    var given: Set<Int> = emptySet()
        private set

    /** The crystals to choose from. */
    var choices: List<RainbowColor> = emptyList()
        private set

    /** Chosen for the current place and found wrong. */
    var tried: Set<RainbowColor> = emptySet()
        private set
    var clues: List<RainbowClue> = emptyList()
        private set

    /** The clue the checked row does not keep (only where hints are given). */
    var broken: RainbowClue? = null
        private set

    /** The row was checked and found wrong: checking it again costs nothing until it is changed. */
    var checked = false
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

    /** Quarters of the rainbow repaired. */
    var solved = 0
        private set
    var hint: String? = null
        private set
    var outcome: RainbowOutcome? = null
        private set
    private var missedThisStage = false
    private var events = mutableListOf<RainbowEvent>()
    private val random = SkyRandom(seed)

    init {
        start(RainbowStage.ORDER)
    }

    fun drainEvents(): List<RainbowEvent> {
        val drained = events
        events = mutableListOf()
        return drained
    }

    /** The place the next crystal goes to. */
    val nextSlot: Int? get() = slots.indexOf(null).takeIf { it >= 0 }

    val isRowFull: Boolean get() = slots.isNotEmpty() && slots.none { it == null }

    /** A crystal that stands in a place cannot be chosen again. */
    fun isPlaced(color: RainbowColor): Boolean = color in slots

    // Actions

    /** Choosing a crystal for the next place. */
    fun pick(color: RainbowColor): Boolean {
        val next = nextSlot
        if (phase != RainbowPhase.PUZZLE || color !in choices || isPlaced(color) || color in tried || next == null) return false
        // With clues the row is judged as a whole, when it is checked.
        if (stage != RainbowStage.CLUES && color != target[next]) {
            tried = tried + color
            miss(hintText(target[next]))
            // The row is shown again, so the next try is remembered and not guessed.
            if (stage == RainbowStage.MEMORY && outcome == null) {
                clearRow()
                look()
            }
            return false
        }
        slots = slots.toMutableList().also { it[next] = color }
        tried = emptySet()
        hint = null
        unchecked()
        events += RainbowEvent.Placed(color)
        if (stage != RainbowStage.CLUES && isRowFull) solve()
        return true
    }

    /** Taking a crystal back off its platform (the puzzle with clues). */
    fun takeBack(index: Int): Boolean {
        if (phase != RainbowPhase.PUZZLE || stage != RainbowStage.CLUES || index !in slots.indices || slots[index] == null) return false
        slots = slots.toMutableList().also { it[index] = null }
        hint = null
        unchecked()
        events += RainbowEvent.TakenBack
        return true
    }

    /** "Kontrol et" for the row built from the clues. */
    fun check(): Boolean {
        if (phase != RainbowPhase.PUZZLE || stage != RainbowStage.CLUES || !isRowFull || checked) return false
        val row = slots.filterNotNull()
        val wrong = clues.firstOrNull { !it.holds(row) }
        if (wrong == null) {
            solve()
            return true
        }
        checked = true
        broken = if (tuning.hints == RainbowHintStyle.NONE) null else wrong
        miss(if (tuning.hints == RainbowHintStyle.NONE) SkyWorldTexts.RAINBOW_THINK_AGAIN else SkyWorldTexts.RAINBOW_CLUE_HINT)
        return false
    }

    /** The player has looked long enough. */
    fun ready() {
        if (phase != RainbowPhase.LOOKING) return
        phase = RainbowPhase.PUZZLE
        lookLeft = null
        timeLeft = tuning.timeLimit
        hint = null // "look again" has been done
        events += RainbowEvent.Hidden
    }

    /** "Devam" under a repaired quarter. */
    fun next() {
        if (phase != RainbowPhase.EXPLANATION) return
        val following = RainbowStage.entries.getOrNull(stage.ordinal + 1)
        if (following != null) start(following) else finish(RainbowOutcome.COMPLETED)
    }

    fun tick(dt: Double) {
        if (dt <= 0) return
        val look = lookLeft
        val time = timeLeft
        if (phase == RainbowPhase.LOOKING && look != null) {
            if (look - dt > 0) lookLeft = look - dt else ready()
        } else if (phase == RainbowPhase.PUZZLE && time != null) {
            if (time - dt > 0) {
                timeLeft = time - dt
            } else {
                miss(SkyWorldTexts.RAINBOW_TIME_UP)
                if (outcome == null) timeLeft = tuning.timeLimit
            }
        }
    }

    fun result(difficulty: SkyDifficulty): SkyGameResult? {
        val outcome = outcome ?: return null
        val completed = outcome == RainbowOutcome.COMPLETED
        val tier = if (!completed) SkyTier.NONE else if (mistakes <= 1) SkyTier.GOLD else if (mistakes <= 3) SkyTier.SILVER else SkyTier.BRONZE
        return SkyGameResult.of(
            game = SkyGame.RAINBOW_RESCUE, difficulty = difficulty, score = score, completed = completed,
            tier = tier, metrics = SkyGameMetrics(puzzlesSolved = solved),
        )
    }

    // Inside

    private fun hintText(color: RainbowColor): String {
        if (stage == RainbowStage.MEMORY) return SkyWorldTexts.RAINBOW_MEMORY_HINT
        return when (tuning.hints) {
            RainbowHintStyle.NAME -> SkyWorldTexts.rainbowNameHint(color)
            RainbowHintStyle.NEIGHBOUR -> SkyWorldTexts.rainbowNeighbourHint(color)
            RainbowHintStyle.NONE -> SkyWorldTexts.RAINBOW_THINK_AGAIN
        }
    }

    private fun unchecked() {
        checked = false
        broken = null
    }

    private fun miss(text: String) {
        mistakes += 1
        missedThisStage = true
        hint = text
        lives?.let { lives = max(0, it - 1) }
        events += RainbowEvent.Miss(lives)
        if (lives == 0) finish(RainbowOutcome.OUT_OF_LIVES)
    }

    private fun solve() {
        solved += 1
        score += if (missedThisStage) LATER_TRY_POINTS else FIRST_TRY_POINTS
        hint = null
        timeLeft = null
        phase = RainbowPhase.EXPLANATION
        events += RainbowEvent.Solved(stage)
    }

    private fun finish(how: RainbowOutcome) {
        outcome = how
        if (how == RainbowOutcome.COMPLETED && mistakes == 0) score += FLAWLESS_BONUS
        phase = RainbowPhase.FINISHED
        timeLeft = null
        lookLeft = null
        events += RainbowEvent.Finished(how)
    }

    private fun look() {
        phase = RainbowPhase.LOOKING
        lookLeft = tuning.lookSeconds
        timeLeft = null
    }

    private fun clearRow() {
        slots = List(target.size) { null }
        tried = emptySet()
    }

    private fun start(next: RainbowStage) {
        stage = next
        phase = RainbowPhase.PUZZLE
        hint = null
        missedThisStage = false
        given = emptySet()
        clues = emptyList()
        unchecked()
        lookLeft = null
        timeLeft = tuning.timeLimit
        when (next) {
            RainbowStage.ORDER -> {
                target = RainbowColor.entries.toList()
                given = random.shuffled(target.indices.toList()).take(tuning.givenBands).toSet()
                fill(given)
                choices = mixed(missing(), answer = missing())
            }
            RainbowStage.MISSING -> {
                val bow = if (tuning.secondBow) RainbowColor.entries.reversed() else RainbowColor.entries.toList()
                val first = random.int(0..(bow.size - tuning.stripLength))
                target = bow.subList(first, first + tuning.stripLength).toList()
                // One gap sits between two colours; more are anywhere.
                val holes: Set<Int> = if (tuning.gaps == 1) {
                    setOf(tuning.stripLength / 2)
                } else {
                    random.shuffled(target.indices.toList()).take(tuning.gaps).toSet()
                }
                given = target.indices.toSet() - holes
                fill(given)
                // No crystal shown in the strip is offered, so nothing can be ruled out by looking at it.
                val outside = random.shuffled(RainbowColor.entries.filter { it !in target })
                choices = mixed(missing() + outside.take(tuning.choiceCount - tuning.gaps), answer = missing())
            }
            RainbowStage.MEMORY -> {
                target = random.shuffled(RainbowColor.entries.toList()).take(tuning.memoryCount)
                clearRow()
                val others = random.shuffled(RainbowColor.entries.filter { it !in target })
                choices = random.shuffled(target + others.take(tuning.memoryChoices - target.size))
                look()
            }
            RainbowStage.CLUES -> {
                target = random.shuffled(RainbowColor.entries.toList()).take(tuning.platforms)
                clearRow()
                clues = RainbowClueMaker.clues(target, random)
                choices = mixed(target, answer = target)
            }
        }
    }

    private fun fill(shown: Set<Int>) {
        slots = target.indices.map { if (it in shown) target[it] else null }
        tried = emptySet()
    }

    /** What the empty places are waiting for, in order. */
    private fun missing(): List<RainbowColor> =
        target.zip(slots).mapNotNull { (color, slot) -> if (slot == null) color else null }

    /** Shuffled, and never so that tapping from the left solves it. */
    private fun mixed(colors: List<RainbowColor>, answer: List<RainbowColor>): List<RainbowColor> {
        var list = random.shuffled(colors)
        // A single answer may stand anywhere, the front included.
        while (answer.size > 1 && list.take(answer.size) == answer) list = random.shuffled(colors)
        return list
    }

    companion object {
        const val FIRST_TRY_POINTS = 100
        const val LATER_TRY_POINTS = 50
        const val FLAWLESS_BONUS = 100
    }
}
