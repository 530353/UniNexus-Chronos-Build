package com.example.timetable.data.chronos

import com.example.timetable.data.PeriodTime
import com.example.timetable.data.ScheduleEvent
import com.example.timetable.data.Subject
import com.example.timetable.data.TimetableEntry
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

enum class CalendarSource {
    SCHOOL_CALENDAR,
    SCHOOL_ICS,
    PERSONAL_GOOGLE
}

data class ExternalCalendarEvent(
    val id: String,
    val calendarId: String,
    val calendarName: String,
    val title: String,
    val location: String? = null,
    val startAt: Long,
    val endAt: Long,
    val allDay: Boolean = false,
    val source: CalendarSource
) {
    fun isSchoolSource(): Boolean =
        source == CalendarSource.SCHOOL_CALENDAR || source == CalendarSource.SCHOOL_ICS

    /**
     * Runbook/Module A UTC safeguard:
     * Android CalendarContract ALL_DAY=1 timestamps are stored at UTC midnight.
     * Extracting LocalDate via ZoneOffset.UTC prevents +08:00 from shifting dates.
     */
    fun occursOnDate(date: LocalDate, zone: ZoneId = ChronosJson.TAIPEI_ZONE): Boolean {
        return if (allDay) {
            val startDate = Instant.ofEpochMilli(startAt).atZone(ZoneOffset.UTC).toLocalDate()
            val rawEndDate = Instant.ofEpochMilli(endAt).atZone(ZoneOffset.UTC).toLocalDate()
            val exclusiveEnd = if (rawEndDate.isAfter(startDate)) rawEndDate else startDate.plusDays(1)
            !date.isBefore(startDate) && date.isBefore(exclusiveEnd)
        } else {
            val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            startAt < dayEnd && endAt > dayStart
        }
    }

    fun isHolidayTitle(): Boolean =
        title.contains("放假") || title.contains("停課") ||
            title.contains("國定假日") || title.contains("補假")

    companion object {
        fun encodeList(events: List<ExternalCalendarEvent>): String {
            val arr = JSONArray()
            for (e in events) {
                arr.put(JSONObject().apply {
                    put("id", e.id)
                    put("calendarId", e.calendarId)
                    put("calendarName", e.calendarName)
                    put("title", e.title)
                    put("location", e.location ?: JSONObject.NULL)
                    put("startAt", e.startAt)
                    put("endAt", e.endAt)
                    put("allDay", e.allDay)
                    put("source", e.source.name)
                })
            }
            return arr.toString()
        }

        fun decodeList(json: String): List<ExternalCalendarEvent> {
            if (json.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    ExternalCalendarEvent(
                        id = o.optString("id"),
                        calendarId = o.optString("calendarId", "ics_import"),
                        calendarName = o.optString("calendarName", "匯入行事曆"),
                        title = o.getString("title"),
                        location = if (!o.has("location") || o.isNull("location")) null else o.optString("location"),
                        startAt = o.getLong("startAt"),
                        endAt = o.getLong("endAt"),
                        allDay = o.optBoolean("allDay", false),
                        source = runCatching { CalendarSource.valueOf(o.optString("source")) }
                            .getOrDefault(CalendarSource.SCHOOL_ICS)
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}

data class AlignedPeriod(
    val base: TimetableProjectionEngine.ProjectedPeriod,
    val originalSubjectName: String? = null,
    val schoolCalendarEvent: ExternalCalendarEvent? = null,
    val personalOverlapEvent: ExternalCalendarEvent? = null
) {
    val isSchoolOverridden: Boolean get() = schoolCalendarEvent != null
    val hasPersonalOverlap: Boolean get() = personalOverlapEvent != null
    val displayTitle: String
        get() = when {
            base.source == TimetableProjectionEngine.ProjectionSource.PERIOD_OVERRIDE -> base.title
            schoolCalendarEvent != null -> schoolCalendarEvent.title
            else -> base.title
        }
    val displayLocation: String?
        get() = when {
            base.source == TimetableProjectionEngine.ProjectionSource.PERIOD_OVERRIDE -> base.location
            schoolCalendarEvent != null -> schoolCalendarEvent.location ?: base.location
            else -> base.location
        }
    val isLocked: Boolean
        get() = if (base.source == TimetableProjectionEngine.ProjectionSource.PERIOD_OVERRIDE) {
            base.isLocked
        } else if (schoolCalendarEvent != null) {
            true
        } else {
            base.isLocked
        }
}

data class DailyCalendarAlignment(
    val date: LocalDate,
    val allDaySchoolEvents: List<ExternalCalendarEvent>,
    val allDayPersonalEvents: List<ExternalCalendarEvent>,
    val isSchoolHoliday: Boolean,
    val periods: List<AlignedPeriod>,
    /** Personal calendar events that fall outside locked periods (free slots / after school). */
    val timelinePersonalBlocks: List<TimeBlock>
)

/**
 * Pure Kotlin CalendarPeriodAligner (Module A).
 * Aligns Android CalendarContract / imported .ics events against daily period_times
 * without ever mutating fixed timetable_entries.
 *
 * Rules:
 * - Overlap threshold: >= 15 minutes
 * - All-day events extracted in ZoneOffset.UTC
 * - Priority: period_overrides > school calendar events > school_calendar_rules > schedule_events > timetable_entries
 * - Personal timed events overlapping classes >= 15m attach conflict badge; otherwise project as Google Calendar TimeBlocks.
 */
object CalendarPeriodAligner {
    const val MIN_OVERLAP_MINUTES = 15L
    private const val MIN_OVERLAP_MS = MIN_OVERLAP_MINUTES * 60_000L

    fun overlapMillis(startA: Long, endA: Long, startB: Long, endB: Long): Long {
        val s = maxOf(startA, startB)
        val e = minOf(endA, endB)
        return (e - s).coerceAtLeast(0L)
    }

    fun alignDay(
        date: LocalDate,
        subjects: List<Subject>,
        timetableEntries: List<TimetableEntry>,
        periodTimesList: List<PeriodTime>,
        scheduleEvents: List<ScheduleEvent>,
        calendarRules: List<SchoolCalendarRule>,
        periodOverrides: List<PeriodOverride>,
        externalEvents: List<ExternalCalendarEvent>,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE
    ): DailyCalendarAlignment {
        val dayEvents = externalEvents.filter { it.occursOnDate(date, zone) }
        val allDaySchool = dayEvents.filter { it.allDay && it.isSchoolSource() }
        val allDayPersonal = dayEvents.filter { it.allDay && !it.isSchoolSource() }
        val isHoliday = allDaySchool.any { it.isHolidayTitle() }

        val timedSchool = dayEvents.filter { !it.allDay && it.isSchoolSource() }
        val timedPersonal = dayEvents.filter { !it.allDay && !it.isSchoolSource() }

        val baseProjected = TimetableProjectionEngine.projectDay(
            date = date,
            subjects = subjects,
            timetableEntries = timetableEntries,
            periodTimesList = periodTimesList,
            scheduleEvents = scheduleEvents,
            calendarRules = calendarRules,
            periodOverrides = periodOverrides,
            zone = zone
        )

        val alignedPeriods = baseProjected.map { p ->
            val hasManualOverride = p.source == TimetableProjectionEngine.ProjectionSource.PERIOD_OVERRIDE
            val matchedSchool = if (hasManualOverride) null else timedSchool
                .map { ev -> ev to overlapMillis(p.startAt, p.endAt, ev.startAt, ev.endAt) }
                .filter { (_, ov) -> ov >= MIN_OVERLAP_MS }
                .maxByOrNull { (_, ov) -> ov }
                ?.first

            val matchedPersonal = timedPersonal
                .map { ev -> ev to overlapMillis(p.startAt, p.endAt, ev.startAt, ev.endAt) }
                .filter { (_, ov) -> ov >= MIN_OVERLAP_MS }
                .maxByOrNull { (_, ov) -> ov }
                ?.first

            val originalName = if (matchedSchool != null && !p.isPendingCalendarConfirmation) p.title else null
            AlignedPeriod(
                base = if (matchedSchool != null) p.copy(
                    title = matchedSchool.title,
                    location = matchedSchool.location ?: p.location,
                    isLocked = true,
                    isPendingCalendarConfirmation = false
                ) else p,
                originalSubjectName = originalName,
                schoolCalendarEvent = matchedSchool,
                personalOverlapEvent = matchedPersonal
            )
        }

        // Personal events NOT overlapping any period (locked or pending Wed 5-6) >= 15m project onto today's timeline
        val overlappedIds = alignedPeriods.mapNotNull { it.personalOverlapEvent?.id }.toSet()
        val lockedRanges = alignedPeriods
            .filter { it.isLocked }
            .map { it.base.startAt to it.base.endAt }

        val timelinePersonalBlocks = timedPersonal
            .filter { ev ->
                ev.id !in overlappedIds &&
                    lockedRanges.none { (ls, le) -> overlapMillis(ev.startAt, ev.endAt, ls, le) >= MIN_OVERLAP_MS }
            }
            .map { ev ->
                TimeBlock(
                    id = "gcal_${ev.calendarId}_${ev.id}_${date}",
                    title = ev.title,
                    lane = "plan",
                    startAt = ev.startAt,
                    endAt = ev.endAt,
                    tier = 2,
                    isLocked = true,
                    source = "google_calendar",
                    sourceRef = ev.calendarName,
                    note = ev.location,
                    colorHex = "#476978"
                )
            }

        return DailyCalendarAlignment(
            date = date,
            allDaySchoolEvents = allDaySchool,
            allDayPersonalEvents = allDayPersonal,
            isSchoolHoliday = isHoliday,
            periods = alignedPeriods,
            timelinePersonalBlocks = timelinePersonalBlocks
        )
    }
}
