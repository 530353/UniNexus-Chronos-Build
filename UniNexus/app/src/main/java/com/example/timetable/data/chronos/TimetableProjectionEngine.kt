package com.example.timetable.data.chronos

import com.example.timetable.data.PeriodTime
import com.example.timetable.data.ScheduleEvent
import com.example.timetable.data.Subject
import com.example.timetable.data.TimetableEntry
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Dynamic daily timetable projection engine obeying the 4-layer priority order:
 * 1. period_overrides (highest)
 * 2. school_calendar_rules
 * 3. schedule_events (legacy UniNexus)
 * 4. timetable_entries + period_times (lowest)
 *
 * Also implements:
 * - Runbook #01 fallback for period 0 (早自習) and period 99 (午休 derived from p4.end..p5.start)
 * - Runbook #04 override_day_of_week (Saturday makeup day) & early_dismissal_time
 * - Wednesday periods 5-6 calendar-driven "待依行事曆確認" when no rule is registered
 */
object TimetableProjectionEngine {
    const val PERIOD_MORNING = 0
    const val PERIOD_LUNCH = 99
    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")

    enum class ProjectionSource {
        PERIOD_OVERRIDE,
        CALENDAR_RULE,
        SCHEDULE_EVENT,
        TIMETABLE,
        LUNCH_DEFAULT,
        MORNING_DEFAULT
    }

    data class ProjectedPeriod(
        val date: String,
        val period: Int,
        val label: String,
        val startTime: String,
        val endTime: String,
        val startAt: Long,
        val endAt: Long,
        val title: String,
        val location: String? = null,
        val colorHex: String? = null,
        val subjectId: Long? = null,
        val isLocked: Boolean,
        val isFreeSlot: Boolean = false,
        val isCalendarDriven: Boolean = false,
        val isPendingCalendarConfirmation: Boolean = false,
        val source: ProjectionSource,
        val override: PeriodOverride? = null,
        val calendarRule: SchoolCalendarRule? = null,
        val scheduleEvent: ScheduleEvent? = null
    ) {
        fun toTimeBlock(): TimeBlock = TimeBlock(
            id = "proj_${date}_p${period}",
            title = title,
            lane = "plan",
            startAt = startAt,
            endAt = endAt,
            tier = if (isLocked) 1 else 3,
            isLocked = isLocked,
            source = when (source) {
                ProjectionSource.PERIOD_OVERRIDE -> "period_override"
                ProjectionSource.CALENDAR_RULE -> "calendar_rule"
                else -> "timetable"
            },
            sourceRef = "${date}:p${period}",
            subjectId = subjectId,
            note = location,
            colorHex = colorHex
        )
    }

    /** Runbook #01 fallback: derive morning self-study (period 0) if missing. */
    fun resolveMorningRange(periodTimes: Map<Int, PeriodTime>): Pair<String, String> {
        val p0 = periodTimes[PERIOD_MORNING]
        if (p0 != null) return p0.startTime to p0.endTime
        return "07:50" to "08:10"
    }

    /** Runbook #01 fallback: derive lunch break (period 99) from period 4 end to period 5 start if missing. */
    fun resolveLunchRange(periodTimes: Map<Int, PeriodTime>): Pair<String, String> {
        val p99 = periodTimes[PERIOD_LUNCH]
        if (p99 != null) return p99.startTime to p99.endTime
        val p4 = periodTimes[4]
        val p5 = periodTimes[5]
        return if (p4 != null && p5 != null) {
            p4.endTime to p5.startTime
        } else {
            "12:00" to "13:05"
        }
    }

    fun periodLabel(period: Int): String = when (period) {
        PERIOD_MORNING -> "早自習"
        PERIOD_LUNCH -> "午休"
        else -> "第${period}節"
    }

    fun projectDay(
        date: LocalDate,
        subjects: List<Subject>,
        timetableEntries: List<TimetableEntry>,
        periodTimesList: List<PeriodTime>,
        scheduleEvents: List<ScheduleEvent>,
        calendarRules: List<SchoolCalendarRule>,
        periodOverrides: List<PeriodOverride>,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE
    ): List<ProjectedPeriod> {
        val dateStr = date.toString()
        val periodTimes = periodTimesList.associateBy { it.period }
        val subjectsById = subjects.associateBy { it.id }

        val dayRules = calendarRules.filter { it.date == dateStr && it.deletedAt == null }
        val dayLevelRule = dayRules.firstOrNull { it.period == null }
        val periodRules = dayRules.filter { it.period != null }.associateBy { it.period!! }

        // Runbook #04: check override_day_of_week (e.g. Saturday makeup day using Wednesday=3 timetable)
        val effectiveDayOfWeek: Int = dayLevelRule?.overrideDayOfWeek
            ?: date.dayOfWeek.value // 1=Mon..7=Sun

        // Runbook #04: early dismissal cutoff
        val earlyDismissalTime: LocalTime? = dayLevelRule?.earlyDismissalTime
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalTime.parse(it, TIME_FMT) }.getOrNull() }

        val dayOverrides = periodOverrides
            .filter { it.date == dateStr && it.deletedAt == null }
            .associateBy { it.period }

        val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayLegacyEvents = scheduleEvents
            .filter { it.deletedAt == null && it.date in dayStartMs until dayEndMs }
            .associateBy { normalizeLegacyPeriod(it.period) }

        val dayEntries = if (effectiveDayOfWeek in 1..5) {
            timetableEntries.filter { it.dayOfWeek == effectiveDayOfWeek }.associateBy { it.period }
        } else {
            emptyMap()
        }

        // Ordered slots: 早自習(0), 1..4, 午休(99), 5..8
        val orderedPeriods = listOf(PERIOD_MORNING, 1, 2, 3, 4, PERIOD_LUNCH, 5, 6, 7, 8)
        val results = mutableListOf<ProjectedPeriod>()

        for (period in orderedPeriods) {
            val (startStr, endStr) = when (period) {
                PERIOD_MORNING -> resolveMorningRange(periodTimes)
                PERIOD_LUNCH -> resolveLunchRange(periodTimes)
                else -> {
                    val pt = periodTimes[period] ?: continue
                    pt.startTime to pt.endTime
                }
            }
            val startLocal = LocalTime.parse(startStr, TIME_FMT)
            val endLocal = LocalTime.parse(endStr, TIME_FMT)

            // Runbook #04: suppress slots starting at/after early dismissal time (unless explicitly overridden)
            val override = dayOverrides[period]
            if (earlyDismissalTime != null && !startLocal.isBefore(earlyDismissalTime) && override == null) {
                continue
            }

            val startAt = date.atTime(startLocal).atZone(zone).toInstant().toEpochMilli()
            val endAt = date.atTime(endLocal).atZone(zone).toInstant().toEpochMilli()
            val rule = periodRules[period]
            val legacyEvent = dayLegacyEvents[period]
            val entry = dayEntries[period]
            val subject = entry?.let { subjectsById[it.subjectId] }

            // Only emit morning/lunch if weekday (or makeup day) OR there is an override/rule/event
            val isSchoolDay = effectiveDayOfWeek in 1..5
            if (!isSchoolDay && override == null && rule == null && legacyEvent == null) {
                continue
            }

            // 4-Layer Priority: period_overrides > school_calendar_rules > schedule_events > timetable_entries
            val projected: ProjectedPeriod? = when {
                override != null -> {
                    val isOfficial = override.overrideType == "official_leave"
                    val isPersonal = override.overrideType == "personal_leave"
                    val displayTitle = when {
                        isOfficial -> "公假抽離：${override.title}"
                        isPersonal -> {
                            val sub = override.leaveSubtype?.takeIf { it.isNotBlank() } ?: "請假"
                            if (override.releaseToFreeSlot) "$sub（已釋出空檔）" else "休息（$sub）"
                        }
                        else -> override.title
                    }
                    ProjectedPeriod(
                        date = dateStr,
                        period = period,
                        label = periodLabel(period),
                        startTime = startStr,
                        endTime = endStr,
                        startAt = startAt,
                        endAt = endAt,
                        title = displayTitle,
                        location = override.location,
                        colorHex = if (override.releaseToFreeSlot) "#8A9B90" else if (isOfficial) "#8C5A2B" else "#6B7C73",
                        subjectId = subject?.id,
                        isLocked = !override.releaseToFreeSlot,
                        isFreeSlot = override.releaseToFreeSlot,
                        isCalendarDriven = entry?.isCalendarDriven ?: false,
                        source = ProjectionSource.PERIOD_OVERRIDE,
                        override = override
                    )
                }

                rule != null -> {
                    ProjectedPeriod(
                        date = dateStr,
                        period = period,
                        label = periodLabel(period),
                        startTime = startStr,
                        endTime = endStr,
                        startAt = startAt,
                        endAt = endAt,
                        title = rule.title,
                        location = rule.location,
                        colorHex = "#2F5D46",
                        subjectId = subject?.id,
                        isLocked = true,
                        isCalendarDriven = entry?.isCalendarDriven ?: false,
                        isPendingCalendarConfirmation = false,
                        source = ProjectionSource.CALENDAR_RULE,
                        calendarRule = rule
                    )
                }

                legacyEvent != null -> {
                    ProjectedPeriod(
                        date = dateStr,
                        period = period,
                        label = periodLabel(period),
                        startTime = startStr,
                        endTime = endStr,
                        startAt = startAt,
                        endAt = endAt,
                        title = legacyEvent.title,
                        location = legacyEvent.note,
                        colorHex = "#7A6A4F",
                        subjectId = subject?.id,
                        isLocked = true,
                        source = ProjectionSource.SCHEDULE_EVENT,
                        scheduleEvent = legacyEvent
                    )
                }

                period == PERIOD_MORNING && isSchoolDay -> {
                    ProjectedPeriod(
                        date = dateStr,
                        period = PERIOD_MORNING,
                        label = periodLabel(PERIOD_MORNING),
                        startTime = startStr,
                        endTime = endStr,
                        startAt = startAt,
                        endAt = endAt,
                        title = "早自習",
                        colorHex = "#DCE3DE",
                        isLocked = true,
                        source = ProjectionSource.MORNING_DEFAULT
                    )
                }

                period == PERIOD_LUNCH && isSchoolDay -> {
                    ProjectedPeriod(
                        date = dateStr,
                        period = PERIOD_LUNCH,
                        label = periodLabel(PERIOD_LUNCH),
                        startTime = startStr,
                        endTime = endStr,
                        startAt = startAt,
                        endAt = endAt,
                        title = "午休",
                        colorHex = "#E6E4DC",
                        isLocked = true,
                        source = ProjectionSource.LUNCH_DEFAULT
                    )
                }

                entry != null && subject != null -> {
                    val isCalDriven = entry.isCalendarDriven || (effectiveDayOfWeek == 3 && period in 5..6)
                    val title = if (isCalDriven) {
                        "待依行事曆確認"
                    } else if (entry.isTutoring) {
                        "${subject.name}（輔導）"
                    } else {
                        subject.name
                    }
                    ProjectedPeriod(
                        date = dateStr,
                        period = period,
                        label = periodLabel(period),
                        startTime = startStr,
                        endTime = endStr,
                        startAt = startAt,
                        endAt = endAt,
                        title = title,
                        location = subject.classroom,
                        colorHex = subject.color,
                        subjectId = subject.id,
                        isLocked = !isCalDriven,
                        isCalendarDriven = isCalDriven,
                        isPendingCalendarConfirmation = isCalDriven,
                        source = ProjectionSource.TIMETABLE
                    )
                }

                else -> null
            }

            if (projected != null) results.add(projected)
        }

        return results
    }

    /** Legacy ScheduleEvent stored lunch as 0 and morning as -1; normalize to 99 / 0. */
    private fun normalizeLegacyPeriod(legacyPeriod: Int): Int = when (legacyPeriod) {
        -1 -> PERIOD_MORNING
        0 -> PERIOD_LUNCH
        else -> legacyPeriod
    }
}
