package com.example.timetable.data

import org.junit.Assert.*
import org.junit.Test

class PlanChecklistTest {
    @Test fun editingKeepsCompletedMatchingTasksAndStableIds() {
        val old = PlanChecklist.encode(listOf(PlanTask("a", "讀講義", true), PlanTask("b", "寫習題")))
        val updated = PlanChecklist.decode(PlanChecklist.reconcile(old, "讀講義\n訂正\n寫習題"))
        assertEquals("a", updated[0].id)
        assertTrue(updated[0].done)
        assertEquals("b", updated[2].id)
        assertFalse(updated[1].done)
    }
    @Test fun duplicateLabelsRemainSeparateTasks() {
        val tasks = PlanChecklist.decode(PlanChecklist.reconcile("[]", "複習\n複習"))
        assertEquals(2, tasks.size)
        assertNotEquals(tasks[0].id, tasks[1].id)
        val toggled = PlanChecklist.toggle(PlanChecklist.encode(tasks), tasks[0].id, true)
        assertEquals(listOf(true, false), PlanChecklist.decode(toggled).map { it.done })
        assertFalse(PlanChecklist.completed(toggled))
    }
    @Test fun emptyPlanIsNotAutomaticallyCompleted() {
        assertFalse(PlanChecklist.completed("[]"))
    }
    @Test fun checklistCannotExceedOneHundredTasks() {
        assertTrue(runCatching { PlanChecklist.reconcile("[]", (1..101).joinToString("\n")) }.isFailure)
    }
    @Test fun rejectsInvalidOrDuplicateTaskIds() {
        val raw = """[{"id":"a","text":"第一項","done":false},{"id":"a","text":"第二項","done":true}]"""
        assertTrue(runCatching { PlanChecklist.decode(raw) }.isFailure)
    }
    @Test fun onlyMistakesMayContainPhotosAndOnlyPlansMayContainTasks() {
        val tasks = PlanChecklist.reconcile("[]", "複習")
        assertTrue(runCatching { LearningProgress.validate(LearningItem(kind = "NOTE", title = "筆記", tasks = tasks)) }.isFailure)
        assertTrue(runCatching { LearningProgress.validate(LearningItem(kind = "MISTAKE", title = "錯題", photoBase64 = "broken")) }.isFailure)
    }
}
