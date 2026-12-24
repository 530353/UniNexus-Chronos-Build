package com.example.timetable.data.chronos

import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import com.example.timetable.data.TimetableEntry
import org.junit.Assert.*
import org.junit.Test

class PackingListEngineTest {
    @Test
    fun generatesPeLabTextbooksAndDeduplicatesConstants() {
        val subjects = listOf(
            Subject(id = 1, name = "體育Ⅰ", credits = 2, category = SubjectCategory.REQUIRED, teacher = null, color = "#80CBC4"),
            Subject(id = 2, name = "動手做科學", credits = 1, category = SubjectCategory.ELECTIVE, teacher = null, color = "#FFF59D"),
            Subject(id = 3, name = "數學Ⅰ", credits = 4, category = SubjectCategory.REQUIRED, teacher = null, color = "#FFCC80"),
            Subject(id = 4, name = "午休", credits = 0, category = SubjectCategory.FIXED, teacher = null, color = "#BDBDBD")
        )
        val entries = listOf(
            TimetableEntry(id = 1, dayOfWeek = 3, period = 1, subjectId = 1),
            TimetableEntry(id = 2, dayOfWeek = 3, period = 2, subjectId = 1), // duplicate PE
            TimetableEntry(id = 3, dayOfWeek = 3, period = 3, subjectId = 2),
            TimetableEntry(id = 4, dayOfWeek = 3, period = 4, subjectId = 3),
            TimetableEntry(id = 5, dayOfWeek = 3, period = 99, subjectId = 4) // FIXED ignored
        )

        val list = PackingListEngine.generateForDay(dayOfWeek = 3, subjects = subjects, timetableEntries = entries)
        val labels = list.map { it.label }

        assertTrue(labels.contains("學生證"))
        assertTrue(labels.contains("悠遊卡"))
        assertTrue(labels.contains("運動服"))
        assertTrue(labels.contains("水壺"))
        assertTrue(labels.contains("實驗紀錄本"))
        assertTrue(labels.contains("實驗用品"))
        assertTrue(labels.contains("數學課本／講義"))
        assertFalse(labels.any { it.contains("午休") })

        // Ensure 水壺 and all items are strictly deduplicated
        assertEquals(labels.size, labels.distinct().size)
    }
}
