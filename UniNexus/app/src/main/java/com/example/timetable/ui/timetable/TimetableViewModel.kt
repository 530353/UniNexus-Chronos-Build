package com.example.timetable.ui.timetable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.timetable.data.AppContainer
import com.example.timetable.data.PeriodTime
import com.example.timetable.data.Subject
import com.example.timetable.data.TimetableEntry
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class TimetableUiState(
    val periodTimes: List<PeriodTime> = emptyList(),
    val subjects: Map<Long, Subject> = emptyMap(),
    val entries: Map<Pair<Int, Int>, TimetableEntry> = emptyMap(), // (day,period) -> entry
    val todayColumn: Int? = null, // 1..5 or null for weekend
    val hwDots: Set<Pair<Int, Int>> = emptySet(), // 有未完成作業的格子
    val examDots: Set<Pair<Int, Int>> = emptySet(), // 有考試的格子
    val eventDots: Set<Pair<Int, Int>> = emptySet(), // M4：有行程的格子（紫點）
    val lunchEvent: Boolean = false, // M4：午休有行程
    val morningEvent: Boolean = false, // M4：早自習有行程
    val showMorning: Boolean = true, // M4：是否顯示早自習列
    val countdownTitle: String = "第一次段考",
    val countdownDate: Long = 0L,
    val backupAt: Long = 0L, // 上次自動備份時間
    val subtitle: String = "", // 補課日 / 週末預覽說明
    val visiblePeriods: List<Int> = (1..8).toList()
)

class TimetableViewModel(container: AppContainer) : ViewModel() {
    private fun deviceDow(): Int? {
        val cal = java.util.Calendar.getInstance()
        return when (cal.get(java.util.Calendar.DAY_OF_WEEK)) {
            java.util.Calendar.MONDAY -> 1
            java.util.Calendar.TUESDAY -> 2
            java.util.Calendar.WEDNESDAY -> 3
            java.util.Calendar.THURSDAY -> 4
            java.util.Calendar.FRIDAY -> 5
            else -> null
        }
    }

    private val weekdayNames = listOf("", "週一", "週二", "週三", "週四", "週五")

    private val baseFlows = combine(
        container.periodTimeDao.observeAll(),
        container.subjectDao.observeAll(),
        container.timetableDao.observeAll()
    ) { periods, subjects, entries -> Triple(periods, subjects, entries) }

    private val extraFlows = combine(
        combine(
            container.homeworkDao.observeAllWithItems(),
            container.examDao.observeAll(),
            container.preferencesManager.settings
        ) { hws, exams, s -> Triple(hws, exams, s) },
        container.scheduleEventDao.observeAll()
    ) { triple, events -> triple to events }

    private fun dowOf(millis: Long): Int? {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = millis }
        return when (cal.get(java.util.Calendar.DAY_OF_WEEK)) {
            java.util.Calendar.MONDAY -> 1
            java.util.Calendar.TUESDAY -> 2
            java.util.Calendar.WEDNESDAY -> 3
            java.util.Calendar.THURSDAY -> 4
            java.util.Calendar.FRIDAY -> 5
            else -> null
        }
    }

    val uiState = combine(baseFlows, extraFlows) { base, extra ->
        val (periods, subjects, entries) = base
        val (triple, events) = extra
        val (hws, exams, s) = triple
        // M3：補課模式優先，否則裝置日期；週末不高亮並顯示下週預覽
        val device = deviceDow()
        val today = if (s.makeupDay in 1..5) s.makeupDay else device
        val subtitle = when {
            s.makeupDay in 1..5 -> "補課日・今天照${weekdayNames[s.makeupDay]}課表"
            device == null -> "週末・下週預覽"
            else -> ""
        }
        val visible = (1..s.visiblePeriods.coerceIn(1, 8)).filter { it != 8 || s.showPeriod8 }
        // M4：未來行程映射到星期＋節次（紫點）；午休=0、早自習=-1
        val dayStart = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val upcoming = events.filter { it.date >= dayStart }
        TimetableUiState(
            periodTimes = periods,
            subjects = subjects.associateBy { it.id },
            entries = entries.associateBy { it.dayOfWeek to it.period },
            todayColumn = today,
            hwDots = hws.filter { !it.homework.isDone && it.homework.classDay != null && it.homework.classPeriod != null }
                .map { it.homework.classDay!! to it.homework.classPeriod!! }.toSet(),
            examDots = exams.filter { !it.isDone && it.classDay != null && it.classPeriod != null }
                .map { it.classDay!! to it.classPeriod!! }.toSet(),
            eventDots = upcoming.mapNotNull { e ->
                val dow = dowOf(e.date) ?: return@mapNotNull null
                if (e.period in 1..8) dow to e.period else null
            }.toSet(),
            lunchEvent = upcoming.any { it.period == 0 },
            morningEvent = upcoming.any { it.period == -1 },
            showMorning = s.showMorningStudy,
            countdownTitle = s.countdownTitle,
            countdownDate = s.countdownDate,
            backupAt = s.lastBackupAt,
            subtitle = subtitle,
            visiblePeriods = visible
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TimetableUiState())
}
