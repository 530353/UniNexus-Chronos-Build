package com.example.timetable.data

import android.content.Context

/**
 * 手動依賴注入容器（不使用 Hilt）
 */
class AppContainer(
    val appContext: Context,
    private val widgetRefresher: TodayWidgetRefresher = AndroidTodayWidgetRefresher
) {
    val database: AppDatabase = AppDatabase.getInstance(appContext)
    val preferencesManager: PreferencesManager = PreferencesManager(appContext)
    val subjectDao = database.subjectDao()
    val timetableDao = database.timetableDao()
    val periodTimeDao = database.periodTimeDao()
    val homeworkDao = database.homeworkDao()
    val homeworkItemDao = database.homeworkItemDao()
    val examDao = database.examDao()
    val gradeDao = database.gradeDao()
    val scheduleEventDao = database.scheduleEventDao()
    val selfStudyLogDao = database.selfStudyLogDao()
    val learningDao = database.learningDao()

    // Chronos Phase 1 DAOs
    val timeBlockDao = database.timeBlockDao()
    val periodOverrideDao = database.periodOverrideDao()
    val schoolCalendarRuleDao = database.schoolCalendarRuleDao()
    val proposalDao = database.proposalDao()
    val auditLogDao = database.auditLogDao()
    val agentConnectionDao = database.agentConnectionDao()
    val packingItemDao = database.packingItemDao()

    /** 在資料交易完成後呼叫；可由建構子注入 fake 以進行單元測試。 */
    fun refreshTodayWidget() {
        widgetRefresher.refresh(appContext)
    }
}
