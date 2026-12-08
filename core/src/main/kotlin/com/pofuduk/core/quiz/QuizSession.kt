package com.pofuduk.core.quiz

import com.pofuduk.core.util.secondsSince
import java.time.Instant
import kotlin.random.Random

/** Something that happened in a game; the statistics are kept from these. */
sealed interface QuizEvent {
    data class QuestionShown(val id: String) : QuizEvent
    data object JokerUsed : QuizEvent
    data class AnsweredCorrectly(val id: String) : QuizEvent
    data class AnsweredWrongly(val id: String) : QuizEvent
    data class TimedOut(val id: String) : QuizEvent
    data class Finished(val result: QuizResult) : QuizEvent
}

sealed interface QuizPhase {
    /** A question is waiting for its answer. */
    data object Asking : QuizPhase

    /** Answered right; the explanation is on screen. */
    data class Correct(val points: Int) : QuizPhase

    /** Wrong answer or out of time: the round is over and its score is gone. */
    data object Failed : QuizPhase

    /** All 15 answered right. */
    data object Completed : QuizPhase
}

/** The game after a move, and what happened (no events = the move was not allowed). */
data class QuizStep(val session: QuizSession, val events: List<QuizEvent> = emptyList())

/**
 * One game of 15 questions: the rules as an immutable value. Every move takes the time as an argument and returns
 * the new game with what happened.
 */
data class QuizSession(
    /** At least one, in playing order ([MeteorologyQuizEngine.makeGame]). */
    val questions: List<QuizQuestion>,
    val index: Int = 0,
    val phase: QuizPhase = QuizPhase.Asking,
    val score: Int = 0,
    val correctCount: Int = 0,
    val timer: QuizTimerEngine = QuizTimerEngine(questions[index].difficultyLevel.timeLimit),
    val jokerUsed: Boolean = false,
    /** Options the joker took away from the current question. */
    val removedOptionIds: Set<String> = emptySet(),
    val selectedOptionId: String? = null,
    val result: QuizResult? = null,
    /** The time ran out while the app was in the background. */
    val expiredWhileAway: Boolean = false,
    private val startedAt: Instant? = null,
    private val leftAt: Instant? = null,
    /** The current question is on screen. */
    private val isShown: Boolean = false,
) {
    val current: QuizQuestion get() = questions[index]
    val number: Int get() = index + 1
    val isLastQuestion: Boolean get() = index == questions.size - 1
    val isFinalQuestion: Boolean get() = current.difficultyLevel == QuizDifficulty.FINAL
    val visibleOptions: List<QuizAnswer> get() = current.options.filter { it.id !in removedOptionIds }
    val canUseJoker: Boolean get() = phase == QuizPhase.Asking && !jokerUsed && isShown

    /** The question is on screen and being read: its countdown has not started yet. */
    val isCountdownWaiting: Boolean get() = phase == QuizPhase.Asking && isShown && timer.startedAt == null

    /**
     * The question is on screen: its countdown starts (calling this again does not restart it).
     * @param beingRead it is about to be read aloud, so the countdown waits for [startCountdown].
     */
    fun questionAppeared(now: Instant, beingRead: Boolean = false): QuizStep {
        if (phase != QuizPhase.Asking || isShown) return QuizStep(this)
        var next = copy(isShown = true, startedAt = startedAt ?: now)
        if (!beingRead) next = next.startCountdown(now)
        return QuizStep(next, listOf(QuizEvent.QuestionShown(current.id)))
    }

    /**
     * The reading is over (finished, stopped or interrupted). Answering, the joker and leaving the app also end the
     * wait. Only the first call for a question starts the countdown.
     */
    fun startCountdown(now: Instant): QuizSession =
        if (phase == QuizPhase.Asking && isShown) copy(timer = timer.start(now)) else this

    /** One answer per question. After the time is up it counts as a timeout, whatever was chosen. */
    fun answer(optionId: String, now: Instant): QuizStep {
        if (phase != QuizPhase.Asking || !isShown || visibleOptions.none { it.id == optionId }) return QuizStep(this)
        val started = startCountdown(now)
        if (started.timer.isExpired(now)) return started.fail(QuizResult.Outcome.TIMED_OUT, now)
        val chosen = started.copy(selectedOptionId = optionId)
        if (optionId != current.correctOptionId) return chosen.fail(QuizResult.Outcome.WRONG_ANSWER, now)
        val earned = QuizScoringEngine.points(current.difficultyLevel)
        var next = chosen.copy(
            timer = chosen.timer.stop(now),
            score = QuizScoringEngine.score(score, current.difficultyLevel),
            correctCount = correctCount + 1,
            phase = QuizPhase.Correct(earned),
        )
        val events = mutableListOf<QuizEvent>(QuizEvent.AnsweredCorrectly(current.id))
        if (isLastQuestion) {
            val done = next.makeResult(QuizResult.Outcome.SUCCESS, now)
            next = next.copy(result = done)
            events += QuizEvent.Finished(done)
        }
        return QuizStep(next, events)
    }

    /** Ends the game if the time is up. */
    fun tick(now: Instant): QuizStep =
        if (phase == QuizPhase.Asking && timer.isExpired(now)) fail(QuizResult.Outcome.TIMED_OUT, now) else QuizStep(this)

    fun useJoker(now: Instant, random: Random = Random.Default): QuizStep {
        if (!canUseJoker || timer.isExpired(now)) return QuizStep(this)
        val next = startCountdown(now).copy(
            removedOptionIds = FiftyFiftyJokerEngine.optionsToRemove(current, random),
            jokerUsed = true,
        )
        return QuizStep(next, listOf(QuizEvent.JokerUsed))
    }

    /** From the explanation on to the next question, or to the success screen after the last one. */
    fun advance(): QuizSession {
        if (phase !is QuizPhase.Correct) return this
        if (isLastQuestion) return copy(phase = QuizPhase.Completed)
        return copy(
            index = index + 1,
            timer = QuizTimerEngine(questions[index + 1].difficultyLevel.timeLimit),
            removedOptionIds = emptySet(),
            selectedOptionId = null,
            isShown = false,
            phase = QuizPhase.Asking,
        )
    }

    /** The time away counts also during the reading, which is then no time to look the answer up. */
    fun appDidLeave(now: Instant): QuizSession {
        val started = startCountdown(now)
        return if (started.leftAt == null) started.copy(leftAt = now) else started
    }

    /** The countdown kept running in the background; if it ended there, [expiredWhileAway] says so. */
    fun appDidReturn(now: Instant): QuizStep {
        val step = tick(now)
        return step.copy(session = step.session.copy(leftAt = null))
    }

    private fun fail(outcome: QuizResult.Outcome, now: Instant): QuizStep {
        val id = current.id
        // Whoever notices first (the running countdown or the return to the app), the screen is told the same.
        val deadline = timer.deadline
        val away = outcome == QuizResult.Outcome.TIMED_OUT && leftAt != null && deadline != null && deadline > leftAt
        var next = copy(
            expiredWhileAway = expiredWhileAway || away,
            timer = timer.stop(now),
            score = QuizScoringEngine.SCORE_AFTER_FAILURE,
            phase = QuizPhase.Failed,
        )
        // A timeout noticed late (after the background) ends at the deadline.
        val end = if (outcome == QuizResult.Outcome.TIMED_OUT) minOf(now, next.timer.deadline ?: now) else now
        val done = next.makeResult(outcome, end)
        next = next.copy(result = done)
        val first = if (outcome == QuizResult.Outcome.TIMED_OUT) QuizEvent.TimedOut(id) else QuizEvent.AnsweredWrongly(id)
        return QuizStep(next, listOf(first, QuizEvent.Finished(done)))
    }

    private fun makeResult(outcome: QuizResult.Outcome, end: Instant) = QuizResult(
        outcome = outcome,
        score = score,
        correctCount = correctCount,
        duration = maxOf(0.0, end.secondsSince(startedAt ?: end)),
        jokerUsed = jokerUsed,
        questionNumber = number,
    )
}
