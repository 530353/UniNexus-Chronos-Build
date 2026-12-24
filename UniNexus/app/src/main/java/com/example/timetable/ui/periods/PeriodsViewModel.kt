package com.example.timetable.ui.periods

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.timetable.data.AppContainer
import com.example.timetable.data.BackupManager
import com.example.timetable.data.PeriodTime
import com.example.timetable.data.SeedData
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PeriodsViewModel(private val container: AppContainer) : ViewModel() {
    val periodTimes = container.periodTimeDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun updatePeriod(period: Int, start: String, end: String) {
        viewModelScope.launch {
            container.periodTimeDao.upsert(PeriodTime(period, start, end))
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }

    fun resetToDefault() {
        viewModelScope.launch {
            SeedData.resetPeriodTimes(container.database)
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }
}
