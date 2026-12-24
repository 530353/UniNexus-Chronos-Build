package com.example.timetable.data

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class LearningToolsTest {
    @Test fun timerPauseAndRestartUseStoredRemaining() {
        val running = FocusSession(title = "讀書", durationMs = 60000, remainingMs = 60000, startedAt = 1000)
        assertEquals(45000, running.remaining(16000))
        val paused = running.copy(state = "PAUSED", remainingMs = running.remaining(16000))
        assertEquals(45000, paused.remaining(90000))
        assertEquals(30000, paused.copy(state = "RUNNING", startedAt = 90000).remaining(105000))
    }
    @Test fun timerNeverGoesNegativeOrGainsTimeWhenClockMovesBackwards() {
        val timer = FocusSession(title = "", durationMs = 60000, remainingMs = 60000, startedAt = 1000)
        assertEquals(0, timer.remaining(999999))
        assertEquals(60000, timer.remaining(0))
    }
    @Test fun dailyCheckIsUniqueAndUndoable() {
        val today = LocalDate.of(2026, 10, 18)
        val item = LearningItem(kind = "HABIT", title = "閱讀")
        val checked = LearningProgress.toggleToday(item, today)
        assertEquals(1, LearningProgress.dates(checked).size)
        assertEquals(1, LearningProgress.streak(checked, today))
        assertEquals("", LearningProgress.toggleToday(checked, today).checkedDates)
    }
    @Test fun streakIncludesYesterdayBeforeTodaysCheckAndResetsAfterGap() {
        val item = LearningItem(kind = "HABIT", title = "閱讀", checkedDates = "2026-10-16\n2026-10-17")
        assertEquals(2, LearningProgress.streak(item, LocalDate.of(2026, 10, 18)))
        assertEquals(0, LearningProgress.streak(item, LocalDate.of(2026, 10, 19)))
    }
    @Test(expected = IllegalArgumentException::class) fun readingCannotExceedPageCount() {
        LearningProgress.validate(LearningItem(kind = "READING", title = "書", total = 10, progress = 11))
    }
    @Test(expected = IllegalArgumentException::class) fun resourcesRejectExecutableUris() {
        LearningProgress.validate(LearningItem(kind = "RESOURCE", title = "教材", subject = "javascript:alert(1)"))
    }
    @Test fun allTenRecordKindsHaveValidInputs() {
        LearningKind.entries.forEach { kind ->
            LearningProgress.validate(LearningItem(kind = kind.name, title = kind.label,
                targetDate = "2026-10-18", total = 30, subject = "https://example.com/material"))
        }
    }
}
