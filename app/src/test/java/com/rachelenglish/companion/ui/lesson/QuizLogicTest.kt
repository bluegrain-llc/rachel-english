package com.rachelenglish.companion.ui.lesson

import com.rachelenglish.companion.domain.*
import org.junit.Assert.*
import org.junit.Test

class QuizLogicTest {
    private val radio = QuizQuestion(1, "Prompt", listOf(QuizChoice(11, "A", true), QuizChoice(12, "B", false)))
    private val multiple = QuizQuestion(2, "Prompt", listOf(QuizChoice(21, "A", true), QuizChoice(22, "B", true), QuizChoice(23, "C", false)), multiple = true)

    @Test fun radioReplacesRatherThanAccumulatesAnswers() {
        val attempt = QuizAttempt("local", 42)
        val selected = QuizLogic.select(QuizLogic.select(attempt, radio, 11), radio, 12)
        assertEquals(listOf(12L), selected.answers[1])
    }
    @Test fun confirmationRequiresAnActualSelectionAndLocksIt() {
        val empty = QuizAttempt("local", 42)
        assertTrue(QuizLogic.confirm(empty, radio).confirmed.isEmpty())
        val locked = QuizLogic.confirm(QuizLogic.select(empty, radio, 11), radio)
        assertEquals(locked, QuizLogic.select(locked, radio, 12))
    }
    @Test fun multipleChoiceUsesAnExactSetForCredit() {
        val partial = QuizLogic.select(QuizAttempt("local", 42), multiple, 21)
        assertEquals(false, QuizLogic.isCorrect(partial, multiple))
        val full = QuizLogic.select(partial, multiple, 22)
        assertEquals(true, QuizLogic.isCorrect(full, multiple))
        assertEquals(false, QuizLogic.isCorrect(QuizLogic.select(full, multiple, 23), multiple))
    }
    @Test fun incompleteOrUnknownGradingNeverProducesAFabricatedScore() {
        val selected = QuizLogic.select(QuizAttempt("local", 42), radio, 11)
        assertNull(QuizLogic.score(selected, Quiz(listOf(radio), gradingSupported = true)))
        val confirmed = QuizLogic.confirm(selected, radio)
        assertNull(QuizLogic.score(confirmed, Quiz(listOf(radio), gradingSupported = false)))
        assertEquals(100, QuizLogic.score(confirmed, Quiz(listOf(radio), gradingSupported = true)))
        val unknown = radio.copy(choices = radio.choices.map { it.copy(correct = null) })
        assertNull(QuizLogic.score(confirmed, Quiz(listOf(unknown), gradingSupported = true)))
    }
}
