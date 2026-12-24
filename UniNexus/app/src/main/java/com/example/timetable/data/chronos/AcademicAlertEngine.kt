package com.example.timetable.data.chronos

import com.example.timetable.data.CreditCalculation
import com.example.timetable.data.CreditStatus
import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import com.example.timetable.data.TimetableEntry
import java.time.LocalDate
import kotlin.math.floor

enum class AlertLevel {
    GREEN,
    AMBER,
    RED
}

data class SubjectAttendanceAlert(
    val subjectId: Long,
    val subjectName: String,
    val weeklyPeriods: Int,
    val semesterTotalPeriods: Int,
    val countedAbsencePeriods: Int,
    val excludedOfficialLeavePeriods: Int,
    val absenceRatio: Double,
    val maxAllowedPeriodsBeforeFail: Int,
    val remainingSafePeriods: Int,
    val level: AlertLevel
)

data class ThreeInOneAcademicAlert(
    val creditLevel: AlertLevel,
    val creditMessage: String,
    val attendanceLevel: AlertLevel,
    val attendanceMessage: String,
    val graduationLevel: AlertLevel,
    val graduationMessage: String,
    val subjectAlerts: List<SubjectAttendanceAlert>
)

/**
 * Pure Kotlin 3-in-1 Academic Alert Engine (Module 2):
 * 1. Credit alert (from CreditCalculator / CreditSummary)
 * 2. Attendance / 1/3扣考 alert (from period_overrides)
 *    - >= 20%: AMBER (黃燈提醒)
 *    - >= 28%: RED (紅燈警告)
 *    - 1/3 (33.3%): 扣考紅線
 *    - CRITICAL: override_type == "official_leave" (公假抽離) MUST BE COMPLETELY EXCLUDED.
 * 3. Graduation threshold alert (combined worst-case status)
 */
object AcademicAlertEngine {
    const val DEFAULT_SEMESTER_WEEKS = 18
    const val AMBER_THRESHOLD = 0.20
    const val RED_THRESHOLD = 0.28
    const val FAIL_LINE_RATIO = 1.0 / 3.0

    fun evaluate(
        creditSummary: CreditCalculation,
        subjects: List<Subject>,
        timetableEntries: List<TimetableEntry>,
        periodOverrides: List<PeriodOverride>,
        semesterWeeks: Int = DEFAULT_SEMESTER_WEEKS
    ): ThreeInOneAcademicAlert {
        val activeSubjects = subjects.filter { it.category != SubjectCategory.FIXED }
        val entriesByDayPeriod = timetableEntries.associateBy { it.dayOfWeek to it.period }
        val weeklyCountBySubject = timetableEntries.groupingBy { it.subjectId }.eachCount()

        val activeOverrides = periodOverrides.filter { it.deletedAt == null }
        val countedBySubject = mutableMapOf<Long, Int>()
        val officialExcludedBySubject = mutableMapOf<Long, Int>()

        for (ov in activeOverrides) {
            if (ov.period !in 1..8) continue
            val dow = runCatching { LocalDate.parse(ov.date).dayOfWeek.value }.getOrNull() ?: continue
            if (dow !in 1..5) continue
            val entry = entriesByDayPeriod[dow to ov.period] ?: continue

            if (ov.overrideType == "official_leave") {
                // CRITICAL: Official leave (公假抽離) NEVER counts toward absence / 扣考!
                officialExcludedBySubject[entry.subjectId] = (officialExcludedBySubject[entry.subjectId] ?: 0) + 1
            } else if (ov.overrideType == "personal_leave" || ov.overrideType == "absent") {
                countedBySubject[entry.subjectId] = (countedBySubject[entry.subjectId] ?: 0) + 1
            }
        }

        val subjectAlerts = activeSubjects.mapNotNull { subject ->
            val weekly = weeklyCountBySubject[subject.id] ?: 0
            if (weekly <= 0) return@mapNotNull null
            val total = weekly * semesterWeeks.coerceAtLeast(1)
            val counted = countedBySubject[subject.id] ?: 0
            val excludedOfficial = officialExcludedBySubject[subject.id] ?: 0
            val ratio = counted.toDouble() / total.toDouble()
            val maxAllowed = floor(total * FAIL_LINE_RATIO).toInt()
            val remaining = (maxAllowed - counted).coerceAtLeast(0)
            val level = when {
                ratio >= RED_THRESHOLD -> AlertLevel.RED
                ratio >= AMBER_THRESHOLD -> AlertLevel.AMBER
                else -> AlertLevel.GREEN
            }
            SubjectAttendanceAlert(
                subjectId = subject.id,
                subjectName = subject.name,
                weeklyPeriods = weekly,
                semesterTotalPeriods = total,
                countedAbsencePeriods = counted,
                excludedOfficialLeavePeriods = excludedOfficial,
                absenceRatio = ratio,
                maxAllowedPeriodsBeforeFail = maxAllowed,
                remainingSafePeriods = remaining,
                level = level
            )
        }.sortedByDescending { it.absenceRatio }

        // 1. Credit alert
        val failedCount = creditSummary.statusByCourseId.values.count { it == CreditStatus.NOT_EARNED }
        val creditLevel = when {
            failedCount >= 2 -> AlertLevel.RED
            failedCount == 1 -> AlertLevel.AMBER
            else -> AlertLevel.GREEN
        }
        val creditMessage = when (creditLevel) {
            AlertLevel.GREEN -> "學分正常（已取得 ${creditSummary.earnedTotal} 學分）"
            AlertLevel.AMBER -> "有 1 科未達及格，留意補考"
            AlertLevel.RED -> "有 $failedCount 科未達及格，建議儘早規劃補救"
        }

        // 2. Attendance alert
        val redSubjects = subjectAlerts.count { it.level == AlertLevel.RED }
        val amberSubjects = subjectAlerts.count { it.level == AlertLevel.AMBER }
        val attendanceLevel = when {
            redSubjects > 0 -> AlertLevel.RED
            amberSubjects > 0 -> AlertLevel.AMBER
            else -> AlertLevel.GREEN
        }
        val attendanceMessage = when (attendanceLevel) {
            AlertLevel.GREEN -> "出席安全（公假不計入扣考）"
            AlertLevel.AMBER -> "$amberSubjects 科缺曠達 20% 提醒"
            AlertLevel.RED -> "$redSubjects 科逼近 1/3 扣考紅線"
        }

        // 3. Graduation threshold alert
        val graduationLevel = when {
            creditLevel == AlertLevel.RED || attendanceLevel == AlertLevel.RED -> AlertLevel.RED
            creditLevel == AlertLevel.AMBER || attendanceLevel == AlertLevel.AMBER -> AlertLevel.AMBER
            else -> AlertLevel.GREEN
        }
        val graduationMessage = when (graduationLevel) {
            AlertLevel.GREEN -> "符合畢業門檻進度"
            AlertLevel.AMBER -> "部分指標需留意"
            AlertLevel.RED -> "高風險，請檢視明細"
        }

        return ThreeInOneAcademicAlert(
            creditLevel = creditLevel,
            creditMessage = creditMessage,
            attendanceLevel = attendanceLevel,
            attendanceMessage = attendanceMessage,
            graduationLevel = graduationLevel,
            graduationMessage = graduationMessage,
            subjectAlerts = subjectAlerts
        )
    }
}
