package com.example.timetable.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** M3：全部使用者設定（存 DataStore，改動立即生效） */
data class AppSettings(
    val themeMode: String = "system", // system / light / dark
    val themeColor: String = "#2F5D46", // 6 色可選
    val fontSize: String = "standard", // standard / large
    val navBarLiftDp: Int = 32, // 底部導覽列抬升高度：0 / 32 / 48 dp
    val dayBeforeEnabled: Boolean = true,
    val dayBeforeTime: String = "20:00",
    val onDayEnabled: Boolean = true,
    val onDayTime: String = "07:00",
    val examAdvanceDays: Int = 3,
    val hapticEnabled: Boolean = true,
    val visiblePeriods: Int = 8, // 每天顯示節數 1..8
    val showPeriod8: Boolean = false, // 參加第 8 節輔導課總開關（預設關閉）
    val weekStart: Int = 1, // 1=週一 .. 7=週日（本週完成率分界用）
    val makeupDay: Int = 0, // 補課模式：0=關閉，1..5=今天照週幾課表
    val showMorningStudy: Boolean = true, // M4：是否顯示早自習列
    val studentName: String = "",
    val studentClass: String = "",
    val studentNumber: String = "",
    val schoolName: String = "桃園市立平鎮高級中等學校",
    val semesterName: String = "114學年度 第一學期",
    val certificateCodeEnabled: Boolean = true,
    val countdownTitle: String = "第一次段考",
    val countdownDate: Long = 0L,
    val lastBackupAt: Long = 0L,
    // Module A: CalendarContract & .ics import persistence
    val schoolCalendarIds: Set<String> = emptySet(),
    val personalCalendarIds: Set<String> = emptySet(),
    val importedIcsEventsJson: String = "",
    val importedIcsName: String = "",
    // P2+P3 Batch 1 (non-secret; BYOK API key lives exclusively in AndroidKeyStore SecureAiKeyStore)
    val leaveSystemUrl: String = "https://www.pjhs.tyc.edu.tw/",
    val workerUrl: String = "",
    val syncToken: String = "",
    val busRouteKeyword: String = "",
    val busRoutes: String = "L217,5035,5032,5039,L218",
    val favoriteHomeStop: String = "pjhs",
    val lastSyncAt: Long = 0L,
    val dailyPackingConstants: List<String> = listOf("學生證", "悠遊卡", "水壺", "雨傘")
)

class PreferencesManager(private val context: Context) {
    private val seededKey = booleanPreferencesKey("seeded")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val themeColorKey = stringPreferencesKey("theme_color")
    private val fontSizeKey = stringPreferencesKey("font_size")
    private val navBarLiftDpKey = intPreferencesKey("nav_bar_lift_dp")
    private val dayBeforeEnabledKey = booleanPreferencesKey("day_before_enabled")
    private val dayBeforeTimeKey = stringPreferencesKey("day_before_time")
    private val onDayEnabledKey = booleanPreferencesKey("on_day_enabled")
    private val onDayTimeKey = stringPreferencesKey("on_day_time")
    private val examAdvanceDaysKey = intPreferencesKey("exam_advance_days")
    private val hapticKey = booleanPreferencesKey("haptic")
    private val visiblePeriodsKey = intPreferencesKey("visible_periods")
    private val showPeriod8Key = booleanPreferencesKey("show_period8")
    private val weekStartKey = intPreferencesKey("week_start")
    private val makeupDayKey = intPreferencesKey("makeup_day")
    private val showMorningKey = booleanPreferencesKey("show_morning")
    private val studentNameKey = stringPreferencesKey("student_name")
    private val studentClassKey = stringPreferencesKey("student_class")
    private val studentNumberKey = stringPreferencesKey("student_number")
    private val schoolNameKey = stringPreferencesKey("school_name")
    private val semesterNameKey = stringPreferencesKey("semester_name")
    private val certificateCodeKey = booleanPreferencesKey("certificate_code_enabled")
    private val countdownTitleKey = stringPreferencesKey("countdown_title")
    private val countdownDateKey = longPreferencesKey("countdown_date")
    private val lastBackupKey = longPreferencesKey("last_backup_at")
    private val schoolCalendarIdsKey = stringPreferencesKey("school_calendar_ids")
    private val personalCalendarIdsKey = stringPreferencesKey("personal_calendar_ids")
    private val importedIcsEventsKey = stringPreferencesKey("imported_ics_events_json")
    private val importedIcsNameKey = stringPreferencesKey("imported_ics_name")
    private val leaveSystemUrlKey = stringPreferencesKey("leave_system_url")
    private val workerUrlKey = stringPreferencesKey("worker_url")
    private val syncTokenKey = stringPreferencesKey("sync_token")
    private val busRouteKeywordKey = stringPreferencesKey("bus_route_keyword")
    private val busRoutesKey = stringPreferencesKey("bus_routes")
    private val favoriteHomeStopKey = stringPreferencesKey("favorite_home_stop")
    private val lastSyncAtKey = longPreferencesKey("last_sync_at")
    private val dailyPackingConstantsKey = stringPreferencesKey("daily_packing_constants")

    val isSeeded: Flow<Boolean> = context.dataStore.data.map { it[seededKey] ?: false }

    suspend fun setSeeded(value: Boolean) {
        context.dataStore.edit { it[seededKey] = value }
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val rawConst = p[dailyPackingConstantsKey]
        val constants = if (rawConst.isNullOrBlank()) {
            listOf("學生證", "悠遊卡", "水壺", "雨傘")
        } else {
            rawConst.lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
        AppSettings(
            themeMode = p[themeModeKey] ?: "system",
            themeColor = p[themeColorKey] ?: "#2F5D46",
            fontSize = p[fontSizeKey] ?: "standard",
            navBarLiftDp = p[navBarLiftDpKey] ?: 32,
            dayBeforeEnabled = p[dayBeforeEnabledKey] ?: true,
            dayBeforeTime = p[dayBeforeTimeKey] ?: "20:00",
            onDayEnabled = p[onDayEnabledKey] ?: true,
            onDayTime = p[onDayTimeKey] ?: "07:00",
            examAdvanceDays = p[examAdvanceDaysKey] ?: 3,
            hapticEnabled = p[hapticKey] ?: true,
            visiblePeriods = p[visiblePeriodsKey] ?: 8,
            showPeriod8 = p[showPeriod8Key] ?: false,
            weekStart = p[weekStartKey] ?: 1,
            makeupDay = p[makeupDayKey] ?: 0,
            showMorningStudy = p[showMorningKey] ?: true,
            studentName = p[studentNameKey] ?: "",
            studentClass = p[studentClassKey] ?: "",
            studentNumber = p[studentNumberKey] ?: "",
            schoolName = p[schoolNameKey] ?: "",
            semesterName = p[semesterNameKey] ?: "",
            certificateCodeEnabled = p[certificateCodeKey] ?: true,
            countdownTitle = p[countdownTitleKey] ?: "第一次段考",
            countdownDate = p[countdownDateKey] ?: 0L,
            lastBackupAt = p[lastBackupKey] ?: 0L,
            schoolCalendarIds = decodeIdSet(p[schoolCalendarIdsKey]),
            personalCalendarIds = decodeIdSet(p[personalCalendarIdsKey]),
            importedIcsEventsJson = p[importedIcsEventsKey] ?: "",
            importedIcsName = p[importedIcsNameKey] ?: "",
            leaveSystemUrl = p[leaveSystemUrlKey]?.takeIf { it.isNotBlank() } ?: "https://www.pjhs.tyc.edu.tw/",
            workerUrl = p[workerUrlKey] ?: "",
            syncToken = p[syncTokenKey] ?: "",
            busRouteKeyword = p[busRouteKeywordKey] ?: "",
            busRoutes = p[busRoutesKey]?.takeIf { it.isNotBlank() } ?: "L217,5035,5032,5039,L218",
            favoriteHomeStop = p[favoriteHomeStopKey]?.takeIf { it.isNotBlank() } ?: "pjhs",
            lastSyncAt = p[lastSyncAtKey] ?: 0L,
            dailyPackingConstants = constants
        )
    }

    suspend fun update(transform: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(transform)
    }

    suspend fun setThemeMode(v: String) = update { it[themeModeKey] = v }
    suspend fun setThemeColor(v: String) = update { it[themeColorKey] = v }
    suspend fun setFontSize(v: String) = update { it[fontSizeKey] = v }
    suspend fun setNavBarLiftDp(v: Int) = update { it[navBarLiftDpKey] = v.coerceIn(0, 64) }
    suspend fun setDayBeforeEnabled(v: Boolean) = update { it[dayBeforeEnabledKey] = v }
    suspend fun setDayBeforeTime(v: String) = update { it[dayBeforeTimeKey] = v }
    suspend fun setOnDayEnabled(v: Boolean) = update { it[onDayEnabledKey] = v }
    suspend fun setOnDayTime(v: String) = update { it[onDayTimeKey] = v }
    suspend fun setExamAdvanceDays(v: Int) = update { it[examAdvanceDaysKey] = v }
    suspend fun setHaptic(v: Boolean) = update { it[hapticKey] = v }
    suspend fun setVisiblePeriods(v: Int) = update { it[visiblePeriodsKey] = v.coerceIn(1, 8) }
    suspend fun setShowPeriod8(v: Boolean) = update { it[showPeriod8Key] = v }
    suspend fun setWeekStart(v: Int) = update { it[weekStartKey] = v.coerceIn(1, 7) }
    suspend fun setMakeupDay(v: Int) = update { it[makeupDayKey] = v.coerceIn(0, 5) }
    suspend fun setShowMorningStudy(v: Boolean) = update { it[showMorningKey] = v }
    suspend fun setStudentName(v: String) = update { it[studentNameKey] = v }
    suspend fun setStudentClass(v: String) = update { it[studentClassKey] = v }
    suspend fun setStudentNumber(v: String) = update { it[studentNumberKey] = v }
    suspend fun setSchoolName(v: String) = update { it[schoolNameKey] = v }
    suspend fun setSemesterName(v: String) = update { it[semesterNameKey] = v }
    suspend fun setCertificateCodeEnabled(v: Boolean) = update { it[certificateCodeKey] = v }
    suspend fun setCountdownTitle(v: String) = update { it[countdownTitleKey] = v }
    suspend fun setCountdownDate(v: Long) = update { it[countdownDateKey] = v }
    suspend fun setLastBackupAt(v: Long) = update { it[lastBackupKey] = v }
    suspend fun setSchoolCalendarIds(ids: Set<String>) = update { it[schoolCalendarIdsKey] = encodeIdSet(ids) }
    suspend fun setPersonalCalendarIds(ids: Set<String>) = update { it[personalCalendarIdsKey] = encodeIdSet(ids) }
    suspend fun setImportedIcs(name: String, json: String) = update {
        it[importedIcsNameKey] = name
        it[importedIcsEventsKey] = json
    }
    suspend fun clearImportedIcs() = update {
        it[importedIcsNameKey] = ""
        it[importedIcsEventsKey] = ""
    }
    suspend fun setLeaveSystemUrl(v: String) = update { it[leaveSystemUrlKey] = v.trim() }
    suspend fun setWorkerUrl(v: String) = update { it[workerUrlKey] = v.trim() }
    suspend fun setSyncToken(v: String) = update { it[syncTokenKey] = v.trim() }
    suspend fun setBusRouteKeyword(v: String) = update { it[busRouteKeywordKey] = v.trim() }
    suspend fun setBusRoutes(v: String) = update { it[busRoutesKey] = v.trim() }
    suspend fun setFavoriteHomeStop(v: String) = update { it[favoriteHomeStopKey] = v.trim() }
    suspend fun setLastSyncAt(v: Long) = update { it[lastSyncAtKey] = v }
    suspend fun setDailyPackingConstants(items: List<String>) = update {
        it[dailyPackingConstantsKey] = items.map { s -> s.trim() }.filter { s -> s.isNotEmpty() }.joinToString("\n")
    }

    private fun encodeIdSet(ids: Set<String>): String = ids.filter { it.isNotBlank() }.sorted().joinToString(",")
    private fun decodeIdSet(raw: String?): Set<String> =
        if (raw.isNullOrBlank()) emptySet() else raw.split(",").filter { it.isNotBlank() }.toSet()

    fun fontScaleOf(s: AppSettings): Float = if (s.fontSize == "large") 1.15f else 1.0f
}
