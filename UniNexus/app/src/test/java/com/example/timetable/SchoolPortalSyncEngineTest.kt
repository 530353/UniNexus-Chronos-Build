package com.example.timetable

import com.example.timetable.data.chronos.SchoolPortalSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolPortalSyncEngineTest {

    @Test
    fun classifyLeaveType_strictlySeparatesOfficialLeave() {
        val (officialType, isOfficial) = SchoolPortalSyncEngine.classifyLeaveType("115/12/23 第5-6節 公假 科展代表")
        assertEquals("official_leave", officialType)
        assertTrue(isOfficial)

        val (personalType, isPersonalOfficial) = SchoolPortalSyncEngine.classifyLeaveType("2026-12-24 第3節 事假 家中事務")
        assertEquals("personal_leave", personalType)
        assertFalse(isPersonalOfficial)

        val (sickType, isSickOfficial) = SchoolPortalSyncEngine.classifyLeaveType("2026-12-25 第1-2節 病假")
        assertEquals("sick_leave", sickType)
        assertFalse(isSickOfficial)
    }

    @Test
    fun parseRowsJson_parsesRocAndGregorianDatesAndFlagsOfficialLeave() {
        val sampleJson = """
            [
              {"cells": ["115/12/23", "第5-6節", "公假", "資訊競賽"]},
              {"cells": ["2026/12/24", "第3節", "事假", "家庭因素"]}
            ]
        """.trimIndent()

        val parsed = SchoolPortalSyncEngine.parseRowsJson(sampleJson, now = 1000L)
        assertEquals(2, parsed.size)

        assertEquals("2026-12-23", parsed[0].date)
        assertEquals("official_leave", parsed[0].leaveType)
        assertTrue(parsed[0].isOfficialLeave)

        assertEquals("2026-12-24", parsed[1].date)
        assertEquals("personal_leave", parsed[1].leaveType)
        assertFalse(parsed[1].isOfficialLeave)
    }

    @Test
    fun parseDualTablesJson_parsesRealSchUiSummaryAndDailyDetailTables() {
        val dualJson = """
            {
              "tables": [
                {
                  "headers": ["學年期", "公假", "病假", "喪假", "事假", "曠課", "早讀缺席", "升旗缺席", "降旗缺席", "午休缺席", "缺席", "遲到"],
                  "rows": [
                    ["一上", "1", "4", "0", "2", "0", "0", "0", "0", "0", "0", "1"]
                  ]
                },
                {
                  "headers": ["日期", "早讀", "升旗", "第一節", "第二節", "第三節", "第四節", "午休", "第五節", "第六節", "第七節"],
                  "rows": [
                    ["115/09/22\n(二)", "", "", "病", "病", "病", "病", "", "公", "", ""]
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = SchoolPortalSyncEngine.parseDualTablesJson(dualJson, now = 2000L)

        // Table 1: semester summary verification
        val summary = result.summary
        assertNotNull(summary)
        assertEquals("一上", summary!!.semester)
        assertEquals(1, summary.officialLeave)
        assertEquals(4, summary.sickLeave)
        assertEquals(2, summary.personalLeave)
        assertEquals(0, summary.truancy)
        assertEquals(1, summary.late)
        // Official leave MUST be excluded from counted leaves/absences
        assertEquals(6, summary.totalCountedExcludingOfficial)

        // Table 2: daily period-by-period verification
        assertEquals(5, result.records.size)
        assertTrue(result.records.all { it.date == "2026-09-22" })

        val sickRecords = result.records.filter { it.leaveType == "sick_leave" }
        assertEquals(4, sickRecords.size)
        assertTrue(sickRecords.all { !it.isOfficialLeave })

        val officialRecords = result.records.filter { it.leaveType == "official_leave" }
        assertEquals(1, officialRecords.size)
        assertEquals("第五節", officialRecords[0].periods)
        assertTrue(officialRecords[0].isOfficialLeave)
    }
}
