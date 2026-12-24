package com.example.timetable.ui.navigation

sealed class Screen(val route: String, val label: String) {
    data object Today : Screen("today", "今日")
    data object More : Screen("more", "更多")
    data object Proposals : Screen("proposals", "提案緩衝")
    data object Audit : Screen("audit", "變更日誌")
    data object CalendarSources : Screen("calendar_sources", "日曆來源")
    data object PackingList : Screen("packing_list", "書包清單")
    data object AiAssistant : Screen("ai_assistant", "AI 助理")
    data object CommuteHome : Screen("commute_home", "回家路線")
    data object SchoolPortalSync : Screen("school_portal_sync", "校務出缺勤同步")
    data object Lunch : Screen("lunch", "午餐菜單與評分")
    data object SchoolInfo : Screen("school_info", "平鎮高中校務")
    data object Focus : Screen("focus", "專注計時")
    data class Learning(val kind: com.example.timetable.data.LearningKind) : Screen("learning/${kind.name}", kind.label)
    data object Features : Screen("features", "功能")
    data object Homework : Screen("homework", "作業")
    data object Timetable : Screen("timetable", "課表")
    data object Grades : Screen("grades", "成績")
    data object Subjects : Screen("subjects", "科目")
    data object Settings : Screen("settings", "設定")
    data object Periods : Screen("periods", "節次時間")
    data object SelfStudy : Screen("selfstudy", "自主學習")
    data object HomeworkEdit : Screen("homework_edit/{id}", "編輯作業") {
        fun route(id: Long) = "homework_edit/$id"
    }
    data object HomeworkAdd : Screen("homework_add", "新增作業")
}
