package com.example.timetable.data.chronos

import com.example.timetable.data.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Chronos Phase 1 MVP acceptance test matrix (T-01..T-08, non-SQLite portions).
 * SQLite MIGRATION_7_8 (T-01) is verified directly in MigrationTest.kt.
 */
class ChronosPhase1Test {
    private val zone = ZoneId.of("Asia/Taipei")
    private val wednesday = LocalDate.of(2026, 12, 23) // Wednesday
    private val saturday = LocalDate.of(2026, 12, 26)  // Saturday

    private fun baseSubjects() = listOf(
        Subject(id = 1, name = "數學Ⅰ", credits = 4, category = SubjectCategory.REQUIRED, teacher = "陳露虹", color = "#FFCC80", classroom = "本班教室"),
        Subject(id = 2, name = "班會", credits = 0, category = SubjectCategory.FIXED, teacher = null, color = "#BDBDBD", classroom = "本班教室"),
        Subject(id = 3, name = "社團", credits = 0, category = SubjectCategory.FIXED, teacher = null, color = "#BDBDBD", classroom = "本班教室"),
        Subject(id = 4, name = "國語文Ⅰ", credits = 4, category = SubjectCategory.REQUIRED, teacher = "陳芷綺", color = "#90CAF9", classroom = "本班教室")
    )

    private fun basePeriodsWithoutLunchOrMorning() = listOf(
        PeriodTime(1, "08:10", "09:00"),
        PeriodTime(2, "09:10", "10:00"),
        PeriodTime(3, "10:10", "11:00"),
        PeriodTime(4, "11:10", "12:00"),
        PeriodTime(5, "13:05", "13:55"),
        PeriodTime(6, "14:05", "14:55"),
        PeriodTime(7, "15:10", "16:00"),
        PeriodTime(8, "16:05", "16:55")
    )

    private fun baseTimetable() = listOf(
        TimetableEntry(id = 1, dayOfWeek = 3, period = 1, subjectId = 4),
        TimetableEntry(id = 2, dayOfWeek = 3, period = 4, subjectId = 1),
        TimetableEntry(id = 3, dayOfWeek = 3, period = 5, subjectId = 2, isCalendarDriven = true),
        TimetableEntry(id = 4, dayOfWeek = 3, period = 6, subjectId = 3, isCalendarDriven = true),
        TimetableEntry(id = 5, dayOfWeek = 3, period = 7, subjectId = 1)
    )

    @Test
    fun t02_lunchFallbackDerivedFromPeriod4And5_whenPeriod99Missing() {
        val projected = TimetableProjectionEngine.projectDay(
            date = wednesday,
            subjects = baseSubjects(),
            timetableEntries = baseTimetable(),
            periodTimesList = basePeriodsWithoutLunchOrMorning(),
            scheduleEvents = emptyList(),
            calendarRules = emptyList(),
            periodOverrides = emptyList(),
            zone = zone
        )
        val lunch = projected.first { it.period == TimetableProjectionEngine.PERIOD_LUNCH }
        assertEquals("12:00", lunch.startTime)
        assertEquals("13:05", lunch.endTime)
        assertTrue(lunch.isLocked)

        val morning = projected.first { it.period == TimetableProjectionEngine.PERIOD_MORNING }
        assertEquals("07:50", morning.startTime)
        assertEquals("08:10", morning.endTime)
    }

    @Test
    fun t03_personalLeaveReleaseVsRest_andOfficialLeaveMultiPeriodGroup() {
        val groupId = UuidV7.generate()
        val overrides = listOf(
            PeriodOverride(date = wednesday.toString(), period = 1, overrideType = "personal_leave", leaveSubtype = "事假", title = "事假", releaseToFreeSlot = true),
            PeriodOverride(date = wednesday.toString(), period = 4, overrideType = "official_leave", leaveSubtype = "公假", title = "科展集訓", location = "自然實驗室", releaseToFreeSlot = false, groupId = groupId),
            PeriodOverride(date = wednesday.toString(), period = 99, overrideType = "official_leave", leaveSubtype = "公假", title = "科展集訓", location = "自然實驗室", releaseToFreeSlot = false, groupId = groupId)
        )
        val projected = TimetableProjectionEngine.projectDay(
            date = wednesday,
            subjects = baseSubjects(),
            timetableEntries = baseTimetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = emptyList(),
            periodOverrides = overrides,
            zone = zone
        )
        val p1 = projected.first { it.period == 1 }
        assertFalse(p1.isLocked)
        assertTrue(p1.isFreeSlot)

        val p4 = projected.first { it.period == 4 }
        val pLunch = projected.first { it.period == 99 }
        assertTrue(p4.isLocked)
        assertTrue(pLunch.isLocked)
        assertEquals(groupId, p4.override?.groupId)
        assertEquals(groupId, pLunch.override?.groupId)
        assertTrue(p4.title.contains("科展集訓"))
    }

    @Test
    fun t04_wednesdayCalendarRule_saturdayMakeup_andEarlyDismissal() {
        // Without rule: Wed periods 5 & 6 show 待依行事曆確認
        val unconfirmed = TimetableProjectionEngine.projectDay(
            date = wednesday,
            subjects = baseSubjects(),
            timetableEntries = baseTimetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = emptyList(),
            periodOverrides = emptyList(),
            zone = zone
        )
        val p5 = unconfirmed.first { it.period == 5 }
        assertTrue(p5.isPendingCalendarConfirmation)
        assertEquals("待依行事曆確認", p5.title)

        // With rule: switches to 社團課
        val confirmed = TimetableProjectionEngine.projectDay(
            date = wednesday,
            subjects = baseSubjects(),
            timetableEntries = baseTimetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = listOf(
                SchoolCalendarRule(date = wednesday.toString(), period = 5, ruleType = "club", title = "資訊社團課")
            ),
            periodOverrides = emptyList(),
            zone = zone
        )
        val p5Confirmed = confirmed.first { it.period == 5 }
        assertFalse(p5Confirmed.isPendingCalendarConfirmation)
        assertEquals("資訊社團課", p5Confirmed.title)

        // Saturday makeup day using Wednesday (3) timetable + early dismissal at 12:00
        val makeupRules = listOf(
            SchoolCalendarRule(
                date = saturday.toString(),
                period = null,
                ruleType = "makeup_day",
                title = "補上週三課表",
                overrideDayOfWeek = 3,
                earlyDismissalTime = "12:00"
            )
        )
        val satProjected = TimetableProjectionEngine.projectDay(
            date = saturday,
            subjects = baseSubjects(),
            timetableEntries = baseTimetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = makeupRules,
            periodOverrides = emptyList(),
            zone = zone
        )
        assertTrue(satProjected.any { it.period == 1 && it.title == "國語文Ⅰ" })
        assertTrue(satProjected.any { it.period == 4 && it.title == "數學Ⅰ" })
        assertTrue(satProjected.none { it.period == 5 || it.period == 6 || it.period == 7 || it.period == 99 })
    }

    @Test
    fun t05_canonicalDelayScenario_proposes1000to1045And1045to1100() {
        val proposal = RescheduleEngine.buildCanonicalDelayScenario(wednesday, zone)
        assertEquals("pending", proposal.batch.status)
        assertEquals("11:00", RescheduleEngine.formatHm(proposal.batch.expiresAt, zone))

        val creates = proposal.items.filter { it.operation == "create" }
        assertEquals(2, creates.size)

        val algo = ChronosJson.timeBlockFromJson(JSONObject(creates[0].afterJson!!))
        assertEquals("演算法練習", algo.title)
        assertEquals("10:00", RescheduleEngine.formatHm(algo.startAt, zone))
        assertEquals("10:45", RescheduleEngine.formatHm(algo.endAt, zone))

        val rest = ChronosJson.timeBlockFromJson(JSONObject(creates[1].afterJson!!))
        assertEquals("預留休息", rest.title)
        assertEquals("10:45", RescheduleEngine.formatHm(rest.startAt, zone))
        assertEquals("11:00", RescheduleEngine.formatHm(rest.endAt, zone))
    }

    @Test
    fun t06_overflowAndSleepZoneForbidden() {
        val lateStart = wednesday.atTime(22, 45).atZone(zone).toInstant().toEpochMilli()
        val expiresAt = wednesday.atTime(23, 30).atZone(zone).toInstant().toEpochMilli()
        val proposal = RescheduleEngine.generateRescheduleProposal(
            date = wednesday,
            reason = "晚間空檔不足",
            earliestStartMs = lateStart,
            lockedBlocks = emptyList(),
            existingFlexibleBlocks = emptyList(),
            tasks = listOf(
                RescheduleEngine.TaskToSchedule(title = "數學訂正", durationMinutes = 45, tier = 2),
                RescheduleEngine.TaskToSchedule(title = "整理書桌", durationMinutes = 30, tier = 4)
            ),
            expiresAt = expiresAt,
            zone = zone
        )
        assertEquals("defer_to_tomorrow", proposal.items.first { it.summary.contains("數學訂正") }.operation)
        assertEquals("skip_today", proposal.items.first { it.summary.contains("整理書桌") }.operation)
        assertTrue(RescheduleEngine.overlapsSleepZone(
            wednesday.atTime(23, 0).atZone(zone).toInstant().toEpochMilli(),
            wednesday.atTime(23, 30).atZone(zone).toInstant().toEpochMilli(),
            zone
        ))
        assertTrue(RescheduleEngine.overlapsSleepZone(
            wednesday.atTime(6, 30).atZone(zone).toInstant().toEpochMilli(),
            wednesday.atTime(7, 15).atZone(zone).toInstant().toEpochMilli(),
            zone
        ))
    }

    @Test
    fun t07_rfc3339OffsetAndSnapMinutes() {
        val ms = wednesday.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val formatted = ChronosJson.formatRfc3339(ms, zone)
        assertTrue("Expected +08:00 offset, got $formatted", formatted.endsWith("+08:00"))
        assertEquals(15, RescheduleEngine.snapMinutes(13, 5))
        assertEquals(10, RescheduleEngine.snapMinutes(12, 5))
        assertEquals(20, RescheduleEngine.snapMinutes(16, 10))
    }

    @Test
    fun t08_backupPolicySupportsV2AndLegacyV7() {
        val legacyV7 = JSONObject()
            .put("version", 7)
            .put("homeworks", JSONArray())
            .put("exams", JSONArray())
            .put("periodTimes", JSONArray())
            .put("selfStudyLogs", JSONArray())
            .put("learningItems", JSONArray())
            .put("focusSessions", JSONArray())
        BackupRestorePolicy.validate(legacyV7)
        assertTrue(BackupRestorePolicy.isLegacyBackup(legacyV7))

        val v2 = JSONObject(legacyV7.toString())
            .put("version", 8)
            .put("backupSchemaVersion", 2)
            .put("timeBlocks", JSONArray())
            .put("periodOverrides", JSONArray())
            .put("schoolCalendarRules", JSONArray())
        BackupRestorePolicy.validate(v2)
        assertFalse(BackupRestorePolicy.isLegacyBackup(v2))
    }
}
