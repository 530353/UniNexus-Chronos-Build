package com.example.timetable.ui.homework

import com.example.timetable.data.HomeworkType
import androidx.compose.ui.graphics.Color

fun typeIcon(t: HomeworkType): String = when(t){
    HomeworkType.ASSIGNMENT -> "📖"
    HomeworkType.BRING_ITEM -> "📷"
    HomeworkType.SIGNATURE -> "✍️"
    HomeworkType.SELF_STUDY -> "📝"
}
fun typeColor(t: HomeworkType): Color = when(t){
    HomeworkType.ASSIGNMENT -> Color(0xFF1976D2) // 藍
    HomeworkType.BRING_ITEM -> Color(0xFFFB8C00) // 橘
    HomeworkType.SIGNATURE -> Color(0xFF388E3C) // 綠
    HomeworkType.SELF_STUDY -> Color(0xFF757575) // 灰
}
fun typeLabel(t: HomeworkType)= when(t){
    HomeworkType.ASSIGNMENT -> "繳交作業"
    HomeworkType.BRING_ITEM -> "帶物品"
    HomeworkType.SIGNATURE -> "簽名回條"
    HomeworkType.SELF_STUDY -> "自習進度"
}

data class Section(val title: String, val items: List<com.example.timetable.data.HomeworkWithItems>)

fun groupHomework(list: List<com.example.timetable.data.HomeworkWithItems>): List<Section> {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE,0); cal.set(java.util.Calendar.SECOND,0); cal.set(java.util.Calendar.MILLISECOND,0)
    val todayStart = cal.timeInMillis
    val tomorrowStart = todayStart + 86400000
    val dayAfter = todayStart + 2*86400000
    val weekEnd = todayStart + 7*86400000
    val overdue = mutableListOf<com.example.timetable.data.HomeworkWithItems>()
    val today = mutableListOf<com.example.timetable.data.HomeworkWithItems>()
    val tomorrow = mutableListOf<com.example.timetable.data.HomeworkWithItems>()
    val thisWeek = mutableListOf<com.example.timetable.data.HomeworkWithItems>()
    val later = mutableListOf<com.example.timetable.data.HomeworkWithItems>()
    for (hw in list.filter { !it.homework.isDone }.sortedBy { it.homework.dueAt }) {
        val d = hw.homework.dueAt
        when {
            d < todayStart -> overdue.add(hw)
            d < tomorrowStart -> today.add(hw)
            d < dayAfter -> tomorrow.add(hw)
            d < weekEnd -> thisWeek.add(hw)
            else -> later.add(hw)
        }
    }
    return listOf(
        Section("逾期", overdue),
        Section("今天要交", today),
        Section("明天", tomorrow),
        Section("本週", thisWeek),
        Section("之後", later)
    ).filter { it.items.isNotEmpty() }
}
