package com.example.timetable.data

import android.content.Context
import com.example.timetable.widget.TodayScheduleWidget

/**
 * 將桌面小工具更新與資料寫入分離，讓 ViewModel 與匯入流程可注入假的實作測試。
 * refresh() 本身不阻塞呼叫端；實際更新在 TodayScheduleWidget 的 IO coroutine 執行。
 */
fun interface TodayWidgetRefresher {
    fun refresh(context: Context)
}

object AndroidTodayWidgetRefresher : TodayWidgetRefresher {
    override fun refresh(context: Context) {
        TodayScheduleWidget.updateAllAsync(context.applicationContext)
    }
}
