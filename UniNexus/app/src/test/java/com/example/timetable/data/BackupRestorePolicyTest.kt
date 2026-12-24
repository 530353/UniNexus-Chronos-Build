package com.example.timetable.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupRestorePolicyTest {
    private val exam = Exam(id = 42, subjectId = 7, title = "小考", type = ExamType.QUIZ,
        scope = null, examAt = 123456L, score = null, fullScore = 100, createdAt = 987L,
        remindDaysBefore = 8)

    @Test fun legacyExamMatchesWithoutUsingImportedPrimaryKey() {
        assertEquals(exam, BackupRestorePolicy.matchExam(exam.copy(id = 0, remindDaysBefore = 3), listOf(exam)))
    }
    @Test fun differentExamDoesNotOverwriteExistingGradeOwner() {
        assertNull(BackupRestorePolicy.matchExam(exam.copy(createdAt = 988L), listOf(exam)))
    }
    @Test(expected = IllegalArgumentException::class) fun ambiguousExamAbortsInsteadOfGuessing() {
        BackupRestorePolicy.matchExam(exam, listOf(exam, exam.copy(id = 43)))
    }
    @Test(expected = IllegalArgumentException::class) fun emptyObjectIsNotAnEmptyBackup() {
        BackupRestorePolicy.validate(JSONObject("{}"))
    }
    @Test(expected = IllegalArgumentException::class) fun futureBackupIsRejected() {
        BackupRestorePolicy.validate(JSONObject("""{"version":6,"exams":[]}"""))
    }
    @Test(expected = IllegalArgumentException::class) fun nullSectionIsNotPermissionToDelete() {
        BackupRestorePolicy.validate(JSONObject("""{"version":4,"homeworks":null}"""))
    }
    @Test fun legacyPartialBackupIsSupported() {
        BackupRestorePolicy.validate(JSONObject("""{"version":4,"periodTimes":[]}"""))
    }
    @Test(expected = IllegalArgumentException::class) fun truncatedCurrentBackupIsRejected() {
        BackupRestorePolicy.validate(JSONObject("""{"version":5,"exams":[]}"""))
    }
    @Test fun decimalGradeSurvivesJsonRoundTrip() {
        val root = JSONObject("""{"version":5,"homeworks":[],"periodTimes":[],"selfStudyLogs":[],
            "exams":[{"remindDaysBefore":8,"grade":{"score":85.5,"fullScore":100,
            "rank":5,"classAvg":78.25,"note":"保留","createdAt":987}}]}""")
        val roundTrip = JSONObject(root.toString())
        BackupRestorePolicy.validate(roundTrip)
        val grade = roundTrip.getJSONArray("exams").getJSONObject(0).getJSONObject("grade")
        assertEquals(85.5, grade.getDouble("score"), 0.0)
        assertEquals(78.25, grade.getDouble("classAvg"), 0.0)
        assertEquals(5, grade.getInt("rank"))
        assertEquals("保留", grade.getString("note"))
    }
}
