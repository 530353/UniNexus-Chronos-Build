package com.example.timetable.data.chronos

import com.example.timetable.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Module A unit tests for CalendarPeriodAligner and IcsParser.
 */
class CalendarPeriodAlignerTest {
    private val zone = ZoneId.of("Asia/Taipei")
    private val wednesday = LocalDate.of(2026, 12, 23) // Wednesday

    private fun subjects() = listOf(
        Subject(id = 1, name = "班會", credits = 0, category = SubjectCategory.FIXED, teacher = null, color = "#BDBDBD", classroom = "本班教室"),
        Subject(id = 2, name = "社團", credits = 0, category = SubjectCategory.FIXED, teacher = null, color = "#BDBDBD", classroom = "活動中心"),
        Subject(id = 3, name = "數學Ⅰ", credits = 4, category = SubjectCategory.REQUIRED, teacher = "陳露虹", color = "#FFCC80", classroom = "本班教室")
    )

    private fun timetable() = listOf(
        TimetableEntry(id = 1, dayOfWeek = 3, period = 5, subjectId = 1, isCalendarDriven = true),
        TimetableEntry(id = 2, dayOfWeek = 3, period = 6, subjectId = 2, isCalendarDriven = true),
        TimetableEntry(id = 3, dayOfWeek = 3, period = 7, subjectId = 3)
    )

    @Test
    fun schoolEvent_1305to1455_overridesPeriods5and6_andUnder15MinDoesNotOverride() {
        val clubStart = wednesday.atTime(13, 5).atZone(zone).toInstant().toEpochMilli()
        val clubEnd = wednesday.atTime(14, 55).atZone(zone).toInstant().toEpochMilli()
        // Only overlaps period 7 (15:10–16:00) by 10 minutes -> must NOT override period 7
        val shortStart = wednesday.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        val shortEnd = wednesday.atTime(15, 20).atZone(zone).toInstant().toEpochMilli()

        val events = listOf(
            ExternalCalendarEvent(
                id = "ev_club",
                calendarId = "pzhs",
                calendarName = "平鎮高中行事曆",
                title = "社團課",
                location = "活動中心",
                startAt = clubStart,
                endAt = clubEnd,
                allDay = false,
                source = CalendarSource.SCHOOL_CALENDAR
            ),
            ExternalCalendarEvent(
                id = "ev_short",
                calendarId = "pzhs",
                calendarName = "平鎮高中行事曆",
                title = "短暫廣播",
                startAt = shortStart,
                endAt = shortEnd,
                allDay = false,
                source = CalendarSource.SCHOOL_CALENDAR
            )
        )

        val aligned = CalendarPeriodAligner.alignDay(
            date = wednesday,
            subjects = subjects(),
            timetableEntries = timetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = emptyList(),
            periodOverrides = emptyList(),
            externalEvents = events,
            zone = zone
        )

        val p5 = aligned.periods.first { it.base.period == 5 }
        val p6 = aligned.periods.first { it.base.period == 6 }
        val p7 = aligned.periods.first { it.base.period == 7 }

        assertTrue(p5.isSchoolOverridden)
        assertEquals("社團課", p5.displayTitle)
        assertTrue(p6.isSchoolOverridden)
        assertEquals("社團課", p6.displayTitle)
        assertFalse("10-min overlap must not override period 7", p7.isSchoolOverridden)
        assertEquals("數學Ⅰ", p7.displayTitle)
    }

    @Test
    fun allDayEvent_utcMidnight_doesNotShiftAcrossTaipeiDate() {
        val utcStart = wednesday.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val utcEnd = wednesday.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        val holiday = ExternalCalendarEvent(
            id = "ev_holiday",
            calendarId = "pzhs",
            calendarName = "平鎮高中行事曆",
            title = "校慶補假放假一天",
            startAt = utcStart,
            endAt = utcEnd,
            allDay = true,
            source = CalendarSource.SCHOOL_CALENDAR
        )

        assertTrue(holiday.occursOnDate(wednesday, zone))
        assertFalse(holiday.occursOnDate(wednesday.minusDays(1), zone))
        assertFalse(holiday.occursOnDate(wednesday.plusDays(1), zone))

        val alignedWed = CalendarPeriodAligner.alignDay(
            date = wednesday,
            subjects = subjects(),
            timetableEntries = timetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = emptyList(),
            periodOverrides = emptyList(),
            externalEvents = listOf(holiday),
            zone = zone
        )
        assertEquals(1, alignedWed.allDaySchoolEvents.size)
        assertTrue(alignedWed.isSchoolHoliday)
    }

    @Test
    fun personalEvent_overlapsPeriod6_marksConflict_andAfterSchoolProjectsToTimeline() {
        // Period 6 is 14:05–14:55
        val overlapStart = wednesday.atTime(14, 10).atZone(zone).toInstant().toEpochMilli()
        val overlapEnd = wednesday.atTime(14, 50).atZone(zone).toInstant().toEpochMilli()
        val afterStart = wednesday.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val afterEnd = wednesday.atTime(19, 30).atZone(zone).toInstant().toEpochMilli()

        val events = listOf(
            ExternalCalendarEvent(
                id = "ev_dentist",
                calendarId = "g_personal",
                calendarName = "個人 Google 日曆",
                title = "看牙醫",
                startAt = overlapStart,
                endAt = overlapEnd,
                allDay = false,
                source = CalendarSource.PERSONAL_GOOGLE
            ),
            ExternalCalendarEvent(
                id = "ev_tutor",
                calendarId = "g_personal",
                calendarName = "個人 Google 日曆",
                title = "英文補習班",
                location = "中壢",
                startAt = afterStart,
                endAt = afterEnd,
                allDay = false,
                source = CalendarSource.PERSONAL_GOOGLE
            )
        )

        val aligned = CalendarPeriodAligner.alignDay(
            date = wednesday,
            subjects = subjects(),
            timetableEntries = timetable(),
            periodTimesList = SeedData.defaultPeriodTimes,
            scheduleEvents = emptyList(),
            calendarRules = emptyList(),
            periodOverrides = emptyList(),
            externalEvents = events,
            zone = zone
        )

        val p6 = aligned.periods.first { it.base.period == 6 }
        assertTrue(p6.hasPersonalOverlap)
        assertEquals("看牙醫", p6.personalOverlapEvent?.title)

        // After-school event should be projected to timelinePersonalBlocks
        assertEquals(1, aligned.timelinePersonalBlocks.size)
        val block = aligned.timelinePersonalBlocks.first()
        assertEquals("英文補習班", block.title)
        assertEquals("google_calendar", block.source)
        assertTrue(block.isLocked)
    }

    @Test
    fun icsParser_parsesAllDayAndTimedVEvents() {
        val sampleIcs = """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//PingzhenHS//Calendar//ZH
            BEGIN:VEVENT
            UID:pzhs-001
            SUMMARY:第二次定期評量
            DTSTART;VALUE=DATE:20261224
            DTEND;VALUE=DATE:20261226
            LOCATION:平鎮高中
            END:VEVENT
            BEGIN:VEVENT
            UID:pzhs-002
            SUMMARY:社團成果發表
            DTSTART;TZID=Asia/Taipei:20261223T130500
            DTEND;TZID=Asia/Taipei:20261223T145500
            LOCATION:活動中心
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val parsed = IcsParser.parse(sampleIcs)
        assertEquals(2, parsed.size)

        val timed = parsed.first { it.id == "pzhs-002" }
        assertFalse(timed.allDay)
        assertEquals("社團成果發表", timed.title)
        assertEquals("活動中心", timed.location)
        assertEquals("13:05", RescheduleEngine.formatHm(timed.startAt, zone))
        assertEquals("14:55", RescheduleEngine.formatHm(timed.endAt, zone))

        val allDay = parsed.first { it.id == "pzhs-001" }
        assertTrue(allDay.allDay)
        assertEquals("第二次定期評量", allDay.title)
        assertTrue(allDay.occursOnDate(LocalDate.of(2026, 12, 24), zone))
        assertTrue(allDay.occursOnDate(LocalDate.of(2026, 12, 25), zone))
        assertFalse(allDay.occursOnDate(LocalDate.of(2026, 12, 23), zone))
        assertFalse(allDay.occursOnDate(LocalDate.of(2026, 12, 26), zone))
    }
}
