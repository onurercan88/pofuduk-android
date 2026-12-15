package com.pofuduk.core.skyworld

import kotlin.math.hypot
import kotlin.math.max

/**
 * How hard the journey is. Rahat Keşif cannot be lost and has no clock; Usta adds a fourth option, a time for each
 * question and no hints.
 */
data class WaterCycleTuning(
    /** null: nothing can be lost. */
    val lives: Int?,
    /** Seconds for each question; null: as long as the player likes. */
    val timeLimit: Double?,
    val optionCount: Int,
    val givesHints: Boolean,
    /** How close a dragged piece must be let go, as a share of the scene's width. */
    val dropRadius: Double,
) {
    companion object {
        /** `timed = false` removes the clock (easy controls, or a screen reader that needs its own pace). */
        fun make(difficulty: SkyDifficulty, easyControls: Boolean = false, timed: Boolean = true): WaterCycleTuning {
            var tuning = when (difficulty) {
                SkyDifficulty.EASY -> WaterCycleTuning(lives = null, timeLimit = null, optionCount = 3, givesHints = true, dropRadius = 0.2)
                SkyDifficulty.ADVENTURE -> WaterCycleTuning(lives = 3, timeLimit = null, optionCount = 3, givesHints = true, dropRadius = 0.16)
                SkyDifficulty.MASTER -> WaterCycleTuning(lives = 3, timeLimit = 20.0, optionCount = 4, givesHints = false, dropRadius = 0.14)
            }
            if (easyControls) tuning = tuning.copy(dropRadius = 0.24, timeLimit = null)
            if (!timed) tuning = tuning.copy(timeLimit = null)
            return tuning
        }
    }
}

enum class WaterPhase {
    /** Which of the options happens next? */
    QUESTION,

    /** The pieces are carried to their places. */
    ACTION,

    /** What just happened; the player goes on when ready. */
    EXPLANATION,

    /** The four names of the cycle, in order. */
    ORDERING,
    FINISHED,
}

enum class WaterOutcome { COMPLETED, OUT_OF_LIVES }

sealed interface WaterEvent {
    data object Correct : WaterEvent
    data class Miss(val livesLeft: Int?) : WaterEvent
    data object Moved : WaterEvent
    data object ActionDone : WaterEvent
    data object OrderStep : WaterEvent
    data class Finished(val outcome: WaterOutcome) : WaterEvent
}

/**
 * The journey: six steps of question, pieces and explanation, then the cycle put in order. Deterministic: the same seed
 * shuffles the same way, and the clock only moves through [tick].
 */
class WaterCycleEngine(val tuning: WaterCycleTuning, seed: Long? = null) {
    var stageIndex = 0
        private set
    var phase = WaterPhase.QUESTION
        private set

    /** The options on screen, shuffled. */
    var options: List<WaterOption> = emptyList()
        private set

    /** Wrong options already tried for this question. */
    var ruledOut: Set<String> = emptySet()
        private set
    var doneMoves: List<Int> = emptyList()
        private set

    /** The four names as laid out, shuffled. */
    var orderCards: List<WaterStep> = emptyList()
        private set
    var placedSteps: List<WaterStep> = emptyList()
        private set

    /** Cards already tried for the place being filled: they stay struck out, and cost nothing more. */
    var wrongCards: Set<WaterStep> = emptySet()
        private set
    var lives: Int? = tuning.lives
        private set
    var mistakes = 0
        private set

    /** Questions answered right at once. */
    var firstTries = 0
        private set
    var score = 0
        private set
    var timeLeft: Double? = null
        private set

    /** Shown after a miss, until the right answer. */
    var hint: String? = null
        private set
    var outcome: WaterOutcome? = null
        private set
    private var events = mutableListOf<WaterEvent>()
    private val random = SkyRandom(seed)

    init {
        startQuestion()
    }

    val stage: WaterStage get() = WaterStage.entries[stageIndex]
    val question: WaterQuestion get() = stage.question
    val action: WaterAction get() = stage.action

    /** Steps finished, of the six and the ordering at the end. */
    val stepsDone: Int
        get() {
            if (outcome == WaterOutcome.COMPLETED) return STEP_COUNT
            return when (phase) {
                WaterPhase.QUESTION, WaterPhase.ACTION -> stageIndex
                WaterPhase.EXPLANATION -> stageIndex + 1
                WaterPhase.ORDERING -> WaterStage.entries.size
                WaterPhase.FINISHED -> stageIndex
            }
        }

    /** The moves that can be made now. */
    val openMoves: List<WaterMove>
        get() {
            if (phase != WaterPhase.ACTION) return emptyList()
            val left = action.moves.filter { it.id !in doneMoves }
            return if (action.isOrdered) left.take(1) else left
        }

    /**
     * The move made by letting the dragged piece go at `spot` in a scene of the given size; null when that is not near
     * enough to where it belongs. The last step's one piece may go to any of its places.
     */
    fun landing(moveId: Int, spot: WaterSpot, width: Double, height: Double): Int? {
        val open = openMoves
        if (open.none { it.id == moveId }) return null
        val action = action
        val candidates = if (action.required < action.moves.size) open else open.filter { it.id == moveId }
        fun distance(move: WaterMove): Double = hypot((move.to.x - spot.x) * width, (move.to.y - spot.y) * height)
        val nearest = candidates.minByOrNull { distance(it) } ?: return null
        return if (distance(nearest) <= tuning.dropRadius * width) nearest.id else null
    }

    /** True when the option is the right one (for the screen's mark after it was chosen). */
    fun isAnswer(option: WaterOption): Boolean = option.id == question.answer.id

    // Playing

    fun choose(id: String): Boolean {
        if (phase != WaterPhase.QUESTION || id in ruledOut || options.none { it.id == id }) return false
        if (id != question.answer.id) {
            ruledOut = ruledOut + id
            miss(question.hint)
            return false
        }
        if (ruledOut.isEmpty() && hint == null) {
            score += FIRST_TRY_POINTS
            firstTries += 1
        } else {
            score += LATER_TRY_POINTS
        }
        hint = null
        timeLeft = null
        doneMoves = emptyList()
        phase = WaterPhase.ACTION
        events += WaterEvent.Correct
        return true
    }

    fun perform(moveId: Int): Boolean {
        if (openMoves.none { it.id == moveId }) return false
        doneMoves = doneMoves + moveId
        score += MOVE_POINTS
        events += WaterEvent.Moved
        if (doneMoves.size >= action.required) {
            phase = WaterPhase.EXPLANATION
            events += WaterEvent.ActionDone
        }
        return true
    }

    /** "Devam" after an explanation. */
    fun next() {
        if (phase != WaterPhase.EXPLANATION) return
        if (stageIndex + 1 < WaterStage.entries.size) {
            stageIndex += 1
            startQuestion()
        } else {
            startOrdering()
        }
    }

    /** One of the four names, as the next step of the cycle. */
    fun place(step: WaterStep): Boolean {
        if (phase != WaterPhase.ORDERING || step in placedSteps || step in wrongCards) return false
        if (step != WaterStep.entries[placedSteps.size]) {
            wrongCards = wrongCards + step
            miss(SkyWorldTexts.WATER_ORDER_HINT)
            return false
        }
        placedSteps = placedSteps + step
        wrongCards = emptySet()
        score += ORDER_POINTS
        hint = null
        if (placedSteps.size == WaterStep.entries.size) {
            finish(WaterOutcome.COMPLETED)
        } else {
            timeLeft = tuning.timeLimit
            events += WaterEvent.OrderStep
        }
        return true
    }

    /** The question's clock (Usta). Running out counts as a miss and starts the time again. */
    fun tick(dt: Double) {
        val left = timeLeft
        if (dt <= 0 || left == null || (phase != WaterPhase.QUESTION && phase != WaterPhase.ORDERING)) return
        if (left > dt) timeLeft = left - dt else miss(SkyWorldTexts.WATER_TIME_UP)
    }

    fun drainEvents(): List<WaterEvent> {
        val drained = events
        events = mutableListOf()
        return drained
    }

    /** The finished journey for the reward system; null until it is over. */
    fun result(difficulty: SkyDifficulty): SkyGameResult? {
        val outcome = outcome ?: return null
        val completed = outcome == WaterOutcome.COMPLETED
        val tier = if (!completed) SkyTier.NONE else if (mistakes <= 1) SkyTier.GOLD else if (mistakes <= 3) SkyTier.SILVER else SkyTier.BRONZE
        return SkyGameResult.of(
            game = SkyGame.WATER_CYCLE, difficulty = difficulty, score = score, completed = completed, tier = tier,
            metrics = SkyGameMetrics(puzzlesSolved = if (completed) 1 else 0),
        )
    }

    // Inside

    private fun startQuestion() {
        val question = stage.question
        val wrong = question.distractors.take(tuning.optionCount - 1)
        options = random.shuffled(listOf(question.answer) + wrong)
        ruledOut = emptySet()
        doneMoves = emptyList()
        hint = null
        timeLeft = tuning.timeLimit
        phase = WaterPhase.QUESTION
    }

    private fun startOrdering() {
        var cards = random.shuffled(WaterStep.entries)
        // Never already in order: that would be no puzzle.
        if (cards == WaterStep.entries) cards = cards.drop(1) + cards.first()
        orderCards = cards
        placedSteps = emptyList()
        wrongCards = emptySet()
        hint = null
        timeLeft = tuning.timeLimit
        phase = WaterPhase.ORDERING
    }

    private fun miss(newHint: String) {
        mistakes += 1
        hint = if (tuning.givesHints || newHint == SkyWorldTexts.WATER_TIME_UP) newHint else SkyWorldTexts.WATER_THINK_AGAIN
        lives?.let { lives = max(0, it - 1) }
        events += WaterEvent.Miss(lives)
        if (lives == 0) finish(WaterOutcome.OUT_OF_LIVES) else timeLeft = tuning.timeLimit
    }

    private fun finish(how: WaterOutcome) {
        outcome = how
        phase = WaterPhase.FINISHED
        timeLeft = null
        if (how == WaterOutcome.COMPLETED && mistakes == 0) score += FLAWLESS_BONUS
        events += WaterEvent.Finished(how)
    }

    companion object {
        const val FIRST_TRY_POINTS = 100
        const val LATER_TRY_POINTS = 50
        const val MOVE_POINTS = 10
        const val ORDER_POINTS = 25
        const val FLAWLESS_BONUS = 100

        val STEP_COUNT: Int get() = WaterStage.entries.size + 1
    }
}
