package com.example.timetable.data

/**
 * 學分計算的純資料模型。UI、Room 與匯出功能都不應自行重複實作這些規則。
 */
data class CreditCourse(
    val id: Long,
    val name: String,
    val category: SubjectCategory,
    val credits: Int?,
    /** 已正規化為百分比（0..100）的科目平均；null 表示尚未有成績。 */
    val scorePercent: Double?
)

data class CreditRules(
    val totalCredits: Int = 150,
    val requiredCredits: Int = 120,
    val electiveCredits: Int = 30,
    val passScore: Double = 60.0
)

enum class CreditStatus {
    IN_PROGRESS,
    EARNED,
    NOT_EARNED
}

data class CreditCalculation(
    val statusByCourseId: Map<Long, CreditStatus>,
    val earnedTotal: Int,
    val earnedRequired: Int,
    val earnedElective: Int,
    val missingTotal: Int,
    val totalProgressPercent: Int,
    val weightedAverage: Double?
)

object CreditCalculator {

    fun calculate(
        rules: CreditRules,
        courses: List<CreditCourse>
    ): CreditCalculation {
        val statusByCourseId = courses.associate { course ->
            course.id to status(course, rules.passScore)
        }

        val earnedCourses = courses.filter {
            statusByCourseId[it.id] == CreditStatus.EARNED && it.category != SubjectCategory.FIXED
        }
        val earnedTotal = earnedCourses.sumOf { it.credits.orZero() }
        val earnedRequired = earnedCourses
            .filter { it.category == SubjectCategory.REQUIRED }
            .sumOf { it.credits.orZero() }
        val earnedElective = earnedCourses
            .filter { it.category == SubjectCategory.ELECTIVE }
            .sumOf { it.credits.orZero() }

        val weightedCourses = courses.filter {
            it.category != SubjectCategory.FIXED &&
                it.credits.orZero() > 0 &&
                it.scorePercent != null
        }
        val weight = weightedCourses.sumOf { it.credits.orZero() }.toDouble()
        val weightedAverage = if (weight == 0.0) {
            null
        } else {
            weightedCourses.sumOf { it.scorePercent!! * it.credits.orZero() } / weight
        }

        return CreditCalculation(
            statusByCourseId = statusByCourseId,
            earnedTotal = earnedTotal,
            earnedRequired = earnedRequired,
            earnedElective = earnedElective,
            missingTotal = (rules.totalCredits - earnedTotal).coerceAtLeast(0),
            totalProgressPercent = progressPercent(earnedTotal, rules.totalCredits),
            weightedAverage = weightedAverage
        )
    }

    fun status(course: CreditCourse, passScore: Double): CreditStatus {
        val score = course.scorePercent ?: return CreditStatus.IN_PROGRESS
        return if (score >= passScore) CreditStatus.EARNED else CreditStatus.NOT_EARNED
    }

    private fun progressPercent(earned: Int, target: Int): Int {
        if (target <= 0) return 0
        return ((earned.toDouble() / target) * 100.0)
            .toInt()
            .coerceIn(0, 100)
    }

    private fun Int?.orZero(): Int = (this ?: 0).coerceAtLeast(0)
}
