package com.rachelenglish.companion.ui.lesson

import com.rachelenglish.companion.domain.Quiz
import com.rachelenglish.companion.domain.QuizAttempt
import com.rachelenglish.companion.domain.QuizQuestion

object QuizLogic {
    fun select(attempt: QuizAttempt, question: QuizQuestion, choiceId: Long): QuizAttempt {
        if (question.id in attempt.confirmed || question.choices.none { it.id == choiceId }) return attempt
        val selected = attempt.answers[question.id].orEmpty()
        val choices = if (question.multiple) {
            if (choiceId in selected) selected - choiceId else selected + choiceId
        } else listOf(choiceId)
        return attempt.copy(answers = attempt.answers + (question.id to choices))
    }

    fun confirm(attempt: QuizAttempt, question: QuizQuestion): QuizAttempt {
        val selected = attempt.answers[question.id].orEmpty()
        if (selected.isEmpty() || selected.any { id -> question.choices.none { it.id == id } }) return attempt
        if (!question.multiple && selected.size != 1) return attempt
        return attempt.copy(confirmed = attempt.confirmed + question.id)
    }

    fun isCorrect(attempt: QuizAttempt, question: QuizQuestion): Boolean? {
        if (question.choices.any { it.correct == null }) return null
        return attempt.answers[question.id].orEmpty().toSet() == question.choices.filter { it.correct == true }.map { it.id }.toSet()
    }

    fun score(attempt: QuizAttempt, quiz: Quiz): Int? {
        if (!quiz.gradingSupported || quiz.questions.isEmpty() || quiz.questions.any { it.id !in attempt.confirmed }) return null
        val results = quiz.questions.map { isCorrect(attempt, it) ?: return null }
        return (results.count { it } * 100.0 / results.size).toInt()
    }
}
