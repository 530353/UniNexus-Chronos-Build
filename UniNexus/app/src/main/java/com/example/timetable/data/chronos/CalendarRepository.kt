package com.example.timetable.data.chronos

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.example.timetable.data.AppSettings
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

data class DeviceCalendarInfo(
    val id: String,
    val displayName: String,
    val accountName: String,
    val colorInt: Int
)

/**
 * Read-only Android CalendarContract repository.
 * Always uses CalendarContract.Instances to properly expand recurring events.
 */
object CalendarRepository {
    fun hasReadPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun listDeviceCalendars(context: Context): List<DeviceCalendarInfo> {
        if (!hasReadPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR
        )
        val out = mutableListOf<DeviceCalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val colIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
                while (cursor.moveToNext()) {
                    out.add(
                        DeviceCalendarInfo(
                            id = cursor.getLong(idIdx).toString(),
                            displayName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: "未命名日曆",
                            accountName = cursor.getString(accIdx) ?: "",
                            colorInt = cursor.getInt(colIdx)
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * Loads recurring-expanded CalendarContract.Instances merged with imported .ics events.
     * Queries with a ±1 day UTC buffer so ALL_DAY=1 events stored at UTC midnight are always included.
     */
    fun loadExternalEvents(
        context: Context,
        settings: AppSettings,
        fromDate: LocalDate,
        toDate: LocalDate,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE
    ): List<ExternalCalendarEvent> {
        val result = mutableListOf<ExternalCalendarEvent>()

        // 1. Imported offline .ics school calendar events
        if (settings.importedIcsEventsJson.isNotBlank()) {
            result.addAll(ExternalCalendarEvent.decodeList(settings.importedIcsEventsJson))
        }

        // 2. Device CalendarContract.Instances (if permitted and configured)
        val schoolIds = settings.schoolCalendarIds
        val personalIds = settings.personalCalendarIds
        if (!hasReadPermission(context) || (schoolIds.isEmpty() && personalIds.isEmpty())) {
            return result
        }

        val calNames = listDeviceCalendars(context).associate { it.id to it.displayName }
        val queryStart = fromDate.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val queryEnd = toDate.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, queryStart)
        ContentUris.appendId(uriBuilder, queryEnd)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY
        )

        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val evIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val locIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)

                while (cursor.moveToNext()) {
                    val calId = cursor.getLong(calIdIdx).toString()
                    val isSchool = calId in schoolIds
                    val isPersonal = calId in personalIds
                    if (!isSchool && !isPersonal) continue

                    val title = cursor.getString(titleIdx)?.takeIf { it.isNotBlank() } ?: continue
                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx).coerceAtLeast(begin)
                    val allDay = cursor.getInt(allDayIdx) == 1
                    val loc = cursor.getString(locIdx)?.takeIf { it.isNotBlank() }
                    val source = if (isSchool) CalendarSource.SCHOOL_CALENDAR else CalendarSource.PERSONAL_GOOGLE

                    result.add(
                        ExternalCalendarEvent(
                            id = "${cursor.getLong(evIdIdx)}_$begin",
                            calendarId = calId,
                            calendarName = calNames[calId] ?: if (isSchool) "學校行事曆" else "Google 日曆",
                            title = title,
                            location = loc,
                            startAt = begin,
                            endAt = end,
                            allDay = allDay,
                            source = source
                        )
                    )
                }
            }
        }
        return result
    }
}
