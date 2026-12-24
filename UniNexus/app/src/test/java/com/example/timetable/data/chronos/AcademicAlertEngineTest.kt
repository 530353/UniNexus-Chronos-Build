package com.example.timetable.data.chronos

import com.example.timetable.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AcademicAlertEngineTest {
    private val subjects = listOf(
        Subject(id = 1, name = "國語文Ⅰ", credits = 4, category = SubjectCategory.REQUIRED, teacher = null, color = "#90CAF9"),
        Subject(id = 2, name = "數學Ⅰ", credits = 4, category = SubjectCategory.REQUIRED, teacher = null, color = "#FFCC80")
    )

    // 1 period per week -> 18 periods total in an 18-week semester
    // 20% = 3.6 -> 4 periods triggers AMBER; 28% = 5.04 -> 6 periods triggers RED; 1/3 = 6 max allowed
    private val entries = listOf(
        TimetableEntry(id = 1, dayOfWeek = 1, period = 1, subjectId = 1), // Mon p1 = 國語文
        TimetableEntry(id = 2, dayOfWeek = 2, period = 1, subjectId = 2)  // Tue p1 = 數學
    )

    @Test
    fun officialLeave_isStrictlyExcluded_andPersonalLeaveTriggersAmberAndRed() {
        val creditSummary = CreditCalculator.calculate(
            CreditRules(),
            listOf(
                CreditCourse(1, "國語文Ⅰ", SubjectCategory.REQUIRED, 4, 80.0),
                CreditCourse(2, "數學Ⅰ", SubjectCategory.REQUIRED, 4, 75.0)
            )
        )

        val overrides = mutableListOf<PeriodOverride>()
        // 4 personal leaves on Mon (國語文): 4 / 18 = 22.2% -> AMBER
        val monStart = LocalDate.of(2026, 9, 7) // Monday
        for (w in 0 until 4) {
            overrides.add(
                PeriodOverride(
                    date = monStart.plusWeeks(w.toLong()).toString(),
                    period = 1,
                    overrideType = "personal_leave",
                    leaveSubtype = "事假",
                    title = "事假"
                )
            )
        }
        // 6 OFFICIAL leaves on Tue (數學): MUST NOT count! 0 / 18 = 0% -> GREEN
        val tueStart = LocalDate.of(2026, 9, 8) // Tuesday
        for (w in 0 until 6) {
            overrides.add(
                PeriodOverride(
                    date = tueStart.plusWeeks(w.toLong()).toString(),
                    period = 1,
                    overrideType = "official_leave",
                    leaveSubtype = "公假",
                    title = "科展公假"
                )
            )
        }

        val alert = AcademicAlertEngine.evaluate(creditSummary, subjects, entries, overrides, semesterWeeks = 18)
        val chinese = alert.subjectAlerts.first { it.subjectId == 1L }
        val math = alert.subjectAlerts.first { it.subjectId == 2L }

        assertEquals(4, chinese.countedAbsencePeriods)
        assertEquals(AlertLevel.AMBER, chinese.level)
        assertEquals(2, chinese.remainingSafePeriods) // 6 - 4

        assertEquals(0, math.countedAbsencePeriods)
        assertEquals(6, math.excludedOfficialLeavePeriods)
        assertEquals(AlertLevel.GREEN, math.level)
        assertEquals(6, math.remainingSafePeriods)

        assertEquals(AlertLevel.AMBER, alert.attendanceLevel)
        assertEquals(AlertLevel.AMBER, alert.graduationLevel)

        // Add 2 more personal leaves on Mon (total 6 / 18 = 33.3% >= 28%) -> RED
        overrides.add(PeriodOverride(date = monStart.plusWeeks(4).toString(), period = 1, overrideType = "personal_leave", leaveSubtype = "病假", title = "病假"))
        overrides.add(PeriodOverride(date = monStart.plusWeeks(5).toString(), period = 1, overrideType = "absent", leaveSubtype = "曠課", title = "曠課"))

        val redAlert = AcademicAlertEngine.evaluate(creditSummary, subjects, entries, overrides, semesterWeeks = 18)
        assertEquals(AlertLevel.RED, redAlert.subjectAlerts.first { it.subjectId == 1L }.level)
        assertEquals(AlertLevel.RED, redAlert.attendanceLevel)
        assertEquals(AlertLevel.RED, redAlert.graduationLevel)
    }
}
