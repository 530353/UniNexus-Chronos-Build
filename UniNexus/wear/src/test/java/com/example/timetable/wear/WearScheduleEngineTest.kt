package com.example.timetable.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class WearScheduleEngineTest {

    @Test
    fun resolve_allEightTimeSlots_behaveCorrectly() {
        val morning = WearScheduleEngine.resolve(LocalTime.of(6, 50), includePeriod8 = false)
        assertEquals(WearSlotMode.MORNING, morning.mode)
        assertEquals(13, morning.minutesRemaining)
        assertFalse(morning.silent)

        val p2 = WearScheduleEngine.resolve(LocalTime.of(9, 35), includePeriod8 = false)
        assertEquals(WearSlotMode.PERIOD_1_3, p2.mode)
        assertEquals(2, p2.periodNumber)
        assertTrue(p2.silent)
        assertEquals(50, p2.progressPercent)

        val p4 = WearScheduleEngine.resolve(LocalTime.of(11, 35), includePeriod8 = false)
        assertEquals(WearSlotMode.PERIOD_4, p4.mode)
        assertEquals(4, p4.periodNumber)
        assertTrue(p4.silent)

        val lunch = WearScheduleEngine.resolve(LocalTime.of(12, 15), includePeriod8 = false)
        assertEquals(WearSlotMode.LUNCH, lunch.mode)
        assertFalse(lunch.silent)

        val nap = WearScheduleEngine.resolve(LocalTime.of(12, 45), includePeriod8 = false)
        assertEquals(WearSlotMode.NAP, nap.mode)
        assertTrue(nap.silent)

        val p6 = WearScheduleEngine.resolve(LocalTime.of(14, 30), includePeriod8 = false)
        assertEquals(WearSlotMode.PERIOD_5_7, p6.mode)
        assertEquals(6, p6.periodNumber)
        assertTrue(p6.silent)

        val afterNoP8 = WearScheduleEngine.resolve(LocalTime.of(16, 15), includePeriod8 = false)
        assertEquals(WearSlotMode.AFTER_SCHOOL, afterNoP8.mode)

        val p8 = WearScheduleEngine.resolve(LocalTime.of(16, 15), includePeriod8 = true)
        assertEquals(WearSlotMode.PERIOD_8, p8.mode)
        assertEquals(8, p8.periodNumber)
        assertTrue(p8.silent)

        val afterWithP8 = WearScheduleEngine.resolve(LocalTime.of(17, 5), includePeriod8 = true)
        assertEquals(WearSlotMode.AFTER_SCHOOL, afterWithP8.mode)
    }

    @Test
    fun formatLunchText_neverShowsFakeDeliciousLunch() {
        assertEquals(
            "尚未查詢今日菜單",
            WearScheduleEngine.formatLunchText("", "2026-12-24", "", "")
        )
        assertEquals(
            "尚未查詢今日菜單",
            WearScheduleEngine.formatLunchText("2026-12-23", "2026-12-24", "昨日雞排", "青菜")
        )
        assertEquals(
            "BBQ雞排｜番茄炒蛋、有機蔬菜",
            WearScheduleEngine.formatLunchText("2026-12-24", "2026-12-24", "BBQ雞排", "番茄炒蛋、有機蔬菜")
        )
    }
}
