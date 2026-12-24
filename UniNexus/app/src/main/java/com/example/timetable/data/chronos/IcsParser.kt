package com.example.timetable.data.chronos

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Pure Kotlin iCalendar (.ics) VEVENT parser for importing school calendars
 * (e.g. Pingzhen Senior High School public calendar) offline via SAF.
 */
object IcsParser {
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun parse(
        icsContent: String,
        source: CalendarSource = CalendarSource.SCHOOL_ICS,
        defaultZone: ZoneId = ChronosJson.TAIPEI_ZONE
    ): List<ExternalCalendarEvent> {
        val unfolded = unfoldLines(icsContent)
        val events = mutableListOf<ExternalCalendarEvent>()

        var inEvent = false
        var uid = ""
        var summary = ""
        var location: String? = null
        var startMs: Long? = null
        var endMs: Long? = null
        var allDay = false

        for (rawLine in unfolded) {
            val line = rawLine.trim()
            when {
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    inEvent = true
                    uid = ""
                    summary = ""
                    location = null
                    startMs = null
                    endMs = null
                    allDay = false
                }
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    if (inEvent && summary.isNotBlank() && startMs != null) {
                        val safeEnd = endMs ?: if (allDay) startMs!! + 86_400_000L else startMs!! + 3_600_000L
                        events.add(
                            ExternalCalendarEvent(
                                id = uid.ifBlank { "ics_${startMs}_${summary.hashCode()}" },
                                calendarId = "ics_import",
                                calendarName = "匯入行事曆 (.ics)",
                                title = unescapeIcsText(summary),
                                location = location?.let(::unescapeIcsText)?.takeIf { it.isNotBlank() },
                                startAt = startMs!!,
                                endAt = safeEnd.coerceAtLeast(startMs!!),
                                allDay = allDay,
                                source = source
                            )
                        )
                    }
                    inEvent = false
                }
                inEvent -> {
                    val colonIdx = line.indexOf(':')
                    if (colonIdx <= 0) continue
                    val keyPart = line.substring(0, colonIdx).uppercase()
                    val value = line.substring(colonIdx + 1)
                    val propName = keyPart.substringBefore(';')

                    when (propName) {
                        "UID" -> uid = value.trim()
                        "SUMMARY" -> summary = value.trim()
                        "LOCATION" -> location = value.trim()
                        "DTSTART" -> {
                            val parsed = parseDateOrDateTime(keyPart, value.trim(), defaultZone)
                            if (parsed != null) {
                                startMs = parsed.first
                                allDay = parsed.second
                            }
                        }
                        "DTEND" -> {
                            val parsed = parseDateOrDateTime(keyPart, value.trim(), defaultZone)
                            if (parsed != null) {
                                endMs = parsed.first
                            }
                        }
                    }
                }
            }
        }
        return events.sortedBy { it.startAt }
    }

    private fun unfoldLines(content: String): List<String> {
        val rawLines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val out = mutableListOf<String>()
        for (line in rawLines) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + line.substring(1)
            } else {
                out.add(line)
            }
        }
        return out
    }

    /** Returns Pair(epochMs, isAllDay). All-day events are stored as UTC midnight to match Android CalendarContract. */
    private fun parseDateOrDateTime(keyPart: String, value: String, defaultZone: ZoneId): Pair<Long, Boolean>? {
        return runCatching {
            val isDateValue = keyPart.contains("VALUE=DATE") || (value.length == 8 && value.all { it.isDigit() })
            if (isDateValue) {
                val date = LocalDate.parse(value.take(8), DATE_FMT)
                date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() to true
            } else if (value.endsWith("Z")) {
                val dt = LocalDateTime.parse(value.removeSuffix("Z"), DATE_TIME_FMT)
                dt.toInstant(ZoneOffset.UTC).toEpochMilli() to false
            } else {
                val tzid = Regex("TZID=([^;:]+)").find(keyPart)?.groupValues?.getOrNull(1)
                val zone = tzid?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: defaultZone
                val normalized = if (value.length == 13 && value.contains("T")) "${value}00" else value
                val dt = LocalDateTime.parse(normalized.take(15), DATE_TIME_FMT)
                dt.atZone(zone).toInstant().toEpochMilli() to false
            }
        }.getOrNull()
    }

    private fun unescapeIcsText(s: String): String = s
        .replace("\\n", "\n")
        .replace("\\N", "\n")
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")
}
