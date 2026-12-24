package com.example.timetable.ui.selfstudy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.timetable.data.AppContainer
import com.example.timetable.data.BackupManager
import com.example.timetable.data.SelfStudyLog
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * M5：自主學習週記（`self_study_logs`）的資料層能力接上使用者操作頁面。
 * 所有異動比照其他 ViewModel：寫入資料庫後觸發備份與小工具刷新。
 */
class SelfStudyViewModel(private val container: AppContainer) : ViewModel() {
    val logs = container.selfStudyLogDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addLog(date: String, period: Int, content: String, reflection: String?) {
        viewModelScope.launch {
            container.selfStudyLogDao.insert(
                SelfStudyLog(date = date, period = period, content = content, reflection = reflection)
            )
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }

    fun updateLog(log: SelfStudyLog) {
        viewModelScope.launch {
            container.selfStudyLogDao.update(log)
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }

    fun deleteLog(id: Long) {
        viewModelScope.launch {
            container.selfStudyLogDao.deleteById(id)
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }
}
