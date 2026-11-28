package com.rachelenglish.companion.ui.lesson

import org.junit.Assert.assertEquals
import org.junit.Test

class LessonTextTest {
    @Test fun audioFallbackDoesNotBecomeTheAnswerLabel() {
        val html = """<audio controls><source src="https://example.test/answer.mp3" type="audio/mpeg">If you are reading this, it is because your browser does not support the audio element.</audio>"""
        assertEquals("", plainLessonText(html))
    }

    @Test fun surroundingAnswerTextSurvivesWhileInactiveMediaAndCodeTextAreRemoved() {
        val html = """<p>Choose <strong>the stressed phrase</strong>.</p><audio>Audio fallback</audio><video>Video fallback<track src="captions.vtt"></video><script>hiddenCode()</script><style>.hidden { color: red; }</style><p>Listen, then answer.</p>"""
        assertEquals("Choose the stressed phrase. Listen, then answer.", plainLessonText(html))
    }
}
