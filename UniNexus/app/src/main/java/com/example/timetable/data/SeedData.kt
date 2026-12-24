package com.example.timetable.data

import kotlinx.coroutines.flow.first

/**
 * 種子資料：110 班課表、科目主檔、節次時間
 */
object SeedData {

    // 早自習 (0)、正課 1-8 節、午休 (99) 預設時間
    val defaultPeriodTimes = listOf(
        PeriodTime(0, "07:50", "08:10"),
        PeriodTime(1, "08:10", "09:00"),
        PeriodTime(2, "09:10", "10:00"),
        PeriodTime(3, "10:10", "11:00"),
        PeriodTime(4, "11:10", "12:00"),
        PeriodTime(99, "12:00", "13:05"),
        PeriodTime(5, "13:05", "13:55"),
        PeriodTime(6, "14:05", "14:55"),
        PeriodTime(7, "15:10", "16:00"),
        PeriodTime(8, "16:05", "16:55")
    )

    // 8 色柔和色碼（對應科目用）
    private val palette = listOf(
        "#90CAF9", // 藍
        "#A5D6A7", // 綠
        "#FFCC80", // 橘
        "#CE93D8", // 紫
        "#80CBC4", // 青
        "#F48FB1", // 粉
        "#FFF59D", // 黃
        "#B0BEC5"  // 灰
    )

    data class SubjectSeed(
        val name: String,
        val credits: Int?,
        val category: SubjectCategory,
        val teacher: String?,
        val color: String
    )

    // 依規格建立科目主檔種子
    val subjects = listOf(
        SubjectSeed("國語文Ⅰ", 4, SubjectCategory.REQUIRED, "陳芷綺", palette[0]),
        SubjectSeed("英語文Ⅰ", 4, SubjectCategory.REQUIRED, "呂麗淑", palette[1]),
        SubjectSeed("數學Ⅰ", 4, SubjectCategory.REQUIRED, "陳露虹", palette[2]),
        SubjectSeed("歷史Ⅰ", 2, SubjectCategory.REQUIRED, "韓錦勤", palette[3]),
        SubjectSeed("地理Ⅰ", 2, SubjectCategory.REQUIRED, "廖依俐", palette[4]),
        SubjectSeed("公民與社會", 2, SubjectCategory.REQUIRED, "古珮琳", palette[5]),
        SubjectSeed("化學", 2, SubjectCategory.REQUIRED, "張英傑", palette[0]),
        SubjectSeed("地球科學", 2, SubjectCategory.REQUIRED, "郭信嘉", palette[1]),
        SubjectSeed("美術Ⅰ", 2, SubjectCategory.REQUIRED, "曾淑芬", palette[2]),
        SubjectSeed("資訊科技", 2, SubjectCategory.REQUIRED, "吳岱融", palette[3]),
        SubjectSeed("體育Ⅰ", 2, SubjectCategory.REQUIRED, "楊憲儒", palette[4]),
        SubjectSeed("生命教育", 1, SubjectCategory.REQUIRED, "吳瑞玲", palette[5]),
        SubjectSeed("動手做科學", 1, SubjectCategory.ELECTIVE, "蔣佑明", palette[6]),
        SubjectSeed("英語會話", null, SubjectCategory.REQUIRED, null, palette[7]),
        // 固定項目
        SubjectSeed("班會", 0, SubjectCategory.FIXED, null, "#BDBDBD"),
        SubjectSeed("社團", 0, SubjectCategory.FIXED, null, "#BDBDBD"),
        SubjectSeed("彈性時間_自主學習", 0, SubjectCategory.FIXED, null, "#BDBDBD"),
        SubjectSeed("午休", 0, SubjectCategory.FIXED, null, "#BDBDBD")
    )

    // 課表：day(1-5) -> period -> subjectName + isTutoring
    // null 表示空堂
    data class EntrySeed(val day: Int, val period: Int, val subjectName: String?, val isTutoring: Boolean = false)

    val timetable = listOf(
        // 週一
        EntrySeed(1, 1, "國語文Ⅰ"),
        EntrySeed(1, 2, "地理Ⅰ"),
        EntrySeed(1, 3, "美術Ⅰ"),
        EntrySeed(1, 4, "美術Ⅰ"),
        EntrySeed(1, 5, "數學Ⅰ"),
        EntrySeed(1, 6, "公民與社會"),
        EntrySeed(1, 7, "英語文Ⅰ"),
        // 1-8 無第8節
        // 週二
        EntrySeed(2, 1, "歷史Ⅰ"),
        EntrySeed(2, 2, "國語文Ⅰ"),
        EntrySeed(2, 3, "公民與社會"),
        EntrySeed(2, 4, "英語文Ⅰ"),
        EntrySeed(2, 5, "化學"),
        EntrySeed(2, 6, "地球科學"),
        EntrySeed(2, 7, "英語會話"),
        EntrySeed(2, 8, "數學Ⅰ", isTutoring = true),
        // 週三
        EntrySeed(3, 1, "英語文Ⅰ"),
        EntrySeed(3, 2, "歷史Ⅰ"),
        EntrySeed(3, 3, "體育Ⅰ"),
        EntrySeed(3, 4, "數學Ⅰ"),
        EntrySeed(3, 5, "班會"),
        EntrySeed(3, 6, "社團"),
        EntrySeed(3, 7, "動手做科學"),
        EntrySeed(3, 8, "國語文Ⅰ", isTutoring = true),
        // 週四
        EntrySeed(4, 1, "生命教育"),
        EntrySeed(4, 2, "數學Ⅰ"),
        EntrySeed(4, 3, "國語文Ⅰ"),
        EntrySeed(4, 4, "地理Ⅰ"),
        EntrySeed(4, 5, "資訊科技"),
        EntrySeed(4, 6, "資訊科技"),
        EntrySeed(4, 7, "英語文Ⅰ"),
        EntrySeed(4, 8, "英語文Ⅰ", isTutoring = true),
        // 週五
        EntrySeed(5, 1, "國語文Ⅰ"),
        EntrySeed(5, 2, "地球科學"),
        EntrySeed(5, 3, "體育Ⅰ"),
        EntrySeed(5, 4, "數學Ⅰ"),
        EntrySeed(5, 5, "彈性時間_自主學習"),
        EntrySeed(5, 6, "彈性時間_自主學習"),
        EntrySeed(5, 7, "化學")
        // 5-8 無第8節
    )

    suspend fun seedIfNeeded(db: AppDatabase, prefs: PreferencesManager) {
        val already = prefs.isSeeded.first()
        if (already) return
        // 避免重複：檢查已有資料
        val existingSubjects = db.subjectDao().getAll()
        if (existingSubjects.isNotEmpty()) {
            prefs.setSeeded(true)
            return
        }
        // 1. 節次時間
        db.periodTimeDao().insertAll(defaultPeriodTimes)
        // 2. 科目
        val subjectIds = mutableMapOf<String, Long>()
        for (s in subjects) {
            val room = when (s.name) {
                "資訊科技" -> "圖書館電腦教室B"
                "化學" -> "科學館實驗室"
                "地球科學" -> "科學館"
                "動手做科學" -> "科學館實驗室"
                "體育Ⅰ" -> "活動中心／操場"
                "美術Ⅰ" -> "美術教室"
                else -> "本班教室"
            }
            val id = db.subjectDao().insert(
                Subject(name = s.name, credits = s.credits, category = s.category, teacher = s.teacher, color = s.color, classroom = room)
            )
            subjectIds[s.name] = id
        }
        // 3. 課表
        val entries = timetable.mapNotNull { e ->
            val sid = subjectIds[e.subjectName] ?: return@mapNotNull null
            TimetableEntry(
                dayOfWeek = e.day,
                period = e.period,
                subjectId = sid,
                isTutoring = e.isTutoring,
                isCalendarDriven = (e.day == 3 && e.period in 5..6)
            )
        }
        db.timetableDao().insertAll(entries)
        prefs.setSeeded(true)
    }

    suspend fun resetPeriodTimes(db: AppDatabase) {
        db.periodTimeDao().insertAll(defaultPeriodTimes)
    }

    /** M3：重新匯入預設課表（只動課表，科目/作業/考試保留，依名稱配對） */
    suspend fun reseedTimetable(db: AppDatabase) {
        db.timetableDao().clearAll()
        val byName = db.subjectDao().getAll().associateBy { it.name }
        val entries = timetable.mapNotNull { e ->
            val sid = byName[e.subjectName]?.id ?: return@mapNotNull null
            TimetableEntry(
                dayOfWeek = e.day,
                period = e.period,
                subjectId = sid,
                isTutoring = e.isTutoring,
                isCalendarDriven = (e.day == 3 && e.period in 5..6)
            )
        }
        db.timetableDao().insertAll(entries)
    }
}
