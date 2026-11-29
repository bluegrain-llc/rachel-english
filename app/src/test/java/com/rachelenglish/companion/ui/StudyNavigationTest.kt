package com.rachelenglish.companion.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StudyNavigationTest {
    @Test fun dashboardShortcutReturnsToRoot() {
        assertEquals(listOf("dashboard"), studyNavigationHistory(listOf("dashboard", "Essentials", "course:1", "lesson:2"), "dashboard"))
    }

    @Test fun curriculumSwitchReplacesCurrentLesson() {
        assertEquals(listOf("dashboard", "course:1", "lesson:3"), studyNavigationHistory(listOf("dashboard", "course:1", "lesson:2"), "lesson:3"))
    }

    @Test fun courseContentsReturnsToExistingCourse() {
        assertEquals(listOf("dashboard", "course:1"), studyNavigationHistory(listOf("dashboard", "course:1", "lesson:2"), "course:1"))
    }

    @Test fun courseContentsFromDashboardDoesNotKeepLessonBehindIt() {
        assertEquals(listOf("dashboard", "course:1"), studyNavigationHistory(listOf("dashboard", "lesson:2"), "course:1"))
    }

    @Test fun offlineCourseKeepsManagementInBackHistory() {
        assertEquals(listOf("dashboard", "offline", "course:1"), studyNavigationHistory(listOf("dashboard", "offline"), "course:1"))
    }

    @Test fun repeatedSettingsDestinationDoesNotGrowHistory() {
        val history = listOf("dashboard", "account")
        assertEquals(history, studyNavigationHistory(history, "account"))
    }
}
