package com.rachelenglish.companion.ui

/** Return to an existing destination without adding a second copy to Android Back history. */
internal fun studyNavigationHistory(history: List<String>, destination: String): List<String> {
    val existing = history.indexOf(destination)
    if (existing >= 0) return history.take(existing + 1)
    val leavingLesson = history.lastOrNull()?.startsWith("lesson:") == true
    return if (leavingLesson && (destination.startsWith("lesson:") || destination.startsWith("course:"))) {
        history.dropLast(1) + destination
    } else history + destination
}
