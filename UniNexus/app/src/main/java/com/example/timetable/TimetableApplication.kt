package com.example.timetable

import android.app.Application
import com.example.timetable.data.AppContainer
import com.example.timetable.data.SeedData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TimetableApplication : Application() {
    lateinit var container: AppContainer
        private set
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // M3：當機本機記錄（設定頁可匯出）
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { com.example.timetable.data.ErrorLog.log(this, "Crash", "App 閃退了，幫你記下來了", e) } catch (_: Exception) {}
            prevHandler?.uncaughtException(t, e)
        }
        // 首次啟動匯入種子資料（DataStore seeded 旗標判斷，只匯入一次）
        appScope.launch {
            SeedData.seedIfNeeded(container.database, container.preferencesManager)
            // M3：啟動時檢查提醒排程，遺失自動重排（自我修復）
            try { com.example.timetable.notification.AlarmScheduler.rescheduleAll(this@TimetableApplication) } catch (_: Exception) {}
        }
    }
}
