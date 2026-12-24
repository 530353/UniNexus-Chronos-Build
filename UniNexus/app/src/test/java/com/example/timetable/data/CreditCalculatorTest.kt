package com.example.timetable.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CreditCalculatorTest {

    private val rules = CreditRules(
        totalCredits = 20,
        requiredCredits = 12,
        electiveCredits = 8,
        passScore = 60.0
    )

    @Test
    fun calculatesEarnedCreditsByCategoryAndProgress() {
        val result = CreditCalculator.calculate(
            rules,
            listOf(
                course(1, SubjectCategory.REQUIRED, 4, 60.0),
                course(2, SubjectCategory.REQUIRED, 4, 59.9),
                course(3, SubjectCategory.ELECTIVE, 2, 80.0),
                course(4, SubjectCategory.FIXED, 99, 100.0)
            )
        )

        assertEquals(6, result.earnedTotal)
        assertEquals(4, result.earnedRequired)
        assertEquals(2, result.earnedElective)
        assertEquals(14, result.missingTotal)
        assertEquals(30, result.totalProgressPercent)
        assertEquals(CreditStatus.EARNED, result.statusByCourseId[1L])
        assertEquals(CreditStatus.NOT_EARNED, result.statusByCourseId[2L])
        assertEquals(CreditStatus.EARNED, result.statusByCourseId[3L])
        assertEquals(CreditStatus.EARNED, result.statusByCourseId[4L])
    }

    @Test
    fun missingScoreIsInProgressAndDoesNotCountAsEarnedOrWeighted() {
        val result = CreditCalculator.calculate(
            rules,
            listOf(course(1, SubjectCategory.REQUIRED, 4, null))
        )

        assertEquals(0, result.earnedTotal)
        assertEquals(CreditStatus.IN_PROGRESS, result.statusByCourseId[1L])
        assertNull(result.weightedAverage)
    }

    @Test
    fun weightedAverageUsesEachCourseCreditsOnlyOnce() {
        val result = CreditCalculator.calculate(
            rules,
            listOf(
                course(1, SubjectCategory.REQUIRED, 4, 80.0),
                course(2, SubjectCategory.ELECTIVE, 2, 50.0),
                course(3, SubjectCategory.REQUIRED, null, 100.0)
            )
        )

        assertEquals(70.0, result.weightedAverage!!, 0.0001)
    }

    @Test
    fun progressIsClampedAndInvalidTargetDoesNotDivideByZero() {
        val overTarget = CreditCalculator.calculate(
            rules.copy(totalCredits = 4),
            listOf(course(1, SubjectCategory.REQUIRED, 8, 100.0))
        )
        val invalidTarget = CreditCalculator.calculate(
            rules.copy(totalCredits = 0),
            listOf(course(1, SubjectCategory.REQUIRED, 4, 100.0))
        )

        assertEquals(100, overTarget.totalProgressPercent)
        assertEquals(0, invalidTarget.totalProgressPercent)
    }

    private fun course(
        id: Long,
        category: SubjectCategory,
        credits: Int?,
        score: Double?
    ) = CreditCourse(id, "科目$id", category, credits, score)
}
