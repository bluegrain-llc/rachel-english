package com.rachelenglish.companion.data.source

import com.rachelenglish.companion.domain.Library
import com.rachelenglish.companion.domain.Lesson
import com.rachelenglish.companion.domain.LessonContent
import java.io.IOException

interface AcademySource {
    suspend fun loadLibrary(): Library
    suspend fun loadContent(lesson: Lesson): LessonContent
    fun hasSession(): Boolean
    suspend fun clearSession() {}
}

class SourceException(message: String, val authenticationRequired: Boolean = false) : IOException(message)
