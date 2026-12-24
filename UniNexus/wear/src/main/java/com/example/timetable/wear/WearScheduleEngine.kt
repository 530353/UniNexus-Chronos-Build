package com.example.timetable.wear

import java.time.LocalTime

enum class WearSlotMode {
    MORNING,      // Before 08:10 (07:03 shuttle countdown + dual weather + packing + summary)
    PERIOD_1_3,   // Periods 1-3 (silent, progress ring %, countdown, encouragement, quick add)
    PERIOD_4,     // Period 4 (silent, progress ring %, real lunch preview, encouragement, quick add)
    LUNCH,        // 12:00-12:35 (real lunch display + encouragement + 1-5 star lunch rating)
    NAP,          // 12:35-13:05 (silent low-brightness eye-care + official leave reminder)
    PERIOD_5_7,   // Periods 5-7 (silent, progress ring %, countdown, encouragement, quick add)
    PERIOD_8,     // Period 8 (only when includePeriod8 == true)
    AFTER_SCHOOL  // After Period 7 (16:10) when !includePeriod8, or after 17:00 when includePeriod8
}

data class WearSlotState(
    val mode: WearSlotMode,
    val label: String,
    val periodNumber: Int?, // 1..8 when in class, else null
    val silent: Boolean,
    val progressPercent: Int,
    val minutesRemaining: Int,
    val encouragement: String
)

/**
 * Pure Kotlin state machine deciding which screen mode Xiaomi Watch 2 Pro displays
 * for any local Taipei time and `includePeriod8` toggle.
 * Contains ZERO hardcoded fake menu text.
 */
object WearScheduleEngine {
    const val NO_LUNCH_TEXT = "尚未查詢今日菜單"

    val QUICK_SUBJECTS = listOf(
        "國文", "英文", "數學", "化學", "物理", "歷史", "地理", "公民", "地科", "生物", "其他"
    )
    val HOMEWORK_TEMPLATES = listOf("習作", "學習單", "訂正考卷", "帶材料")
    val EXAM_TEMPLATES = listOf("小考", "背誦/默寫", "單元考", "補考")

    private data class SlotWindow(
        val mode: WearSlotMode,
        val label: String,
        val periodNumber: Int?,
        val startMin: Int,
        val endMin: Int,
        val silent: Boolean,
        val encouragement: String
    )

    private val MORNING_BUS_MIN = 7 * 60 + 3 // 07:03

    private val WINDOWS = listOf(
        SlotWindow(WearSlotMode.PERIOD_1_3, "第 1 節", 1, 8 * 60 + 10, 9 * 60, true, "早安，先專心拿下第一節！"),
        SlotWindow(WearSlotMode.PERIOD_1_3, "第 2 節", 2, 9 * 60 + 10, 10 * 60, true, "節奏很穩，繼續保持。"),
        SlotWindow(WearSlotMode.PERIOD_1_3, "第 3 節", 3, 10 * 60 + 10, 11 * 60, true, "上午快一半了，加油！"),
        SlotWindow(WearSlotMode.PERIOD_4, "第 4 節", 4, 11 * 60 + 10, 12 * 60, true, "快吃午餐囉，再撐一下！"),
        SlotWindow(WearSlotMode.LUNCH, "午餐時間", null, 12 * 60, 12 * 60 + 35, false, "好好吃飯，補充能量！"),
        SlotWindow(WearSlotMode.NAP, "午休時間", null, 12 * 60 + 35, 13 * 60 + 5, true, "安心小睡一下，下午更有精神。"),
        SlotWindow(WearSlotMode.PERIOD_5_7, "第 5 節", 5, 13 * 60 + 5, 13 * 60 + 55, true, "下午第一節，深呼吸開機。"),
        SlotWindow(WearSlotMode.PERIOD_5_7, "第 6 節", 6, 14 * 60 + 5, 14 * 60 + 55, true, "一步一步來，你做得到！"),
        SlotWindow(WearSlotMode.PERIOD_5_7, "第 7 節", 7, 15 * 60 + 10, 16 * 60, true, "最後一節正課，撐住就放學！"),
        SlotWindow(WearSlotMode.PERIOD_8, "第 8 節輔導", 8, 16 * 60 + 10, 17 * 60, true, "輔導課結束就能回家休息囉！")
    )

    /** Returns formatted real lunch text ONLY if synced for today; never fabricates placeholder food names. */
    fun formatLunchText(lunchDate: String, todayIso: String, mainDish: String, sideDishes: String, fallbackPreview: String = ""): String {
        if (lunchDate.isNotBlank() && lunchDate != todayIso) return NO_LUNCH_TEXT
        val main = mainDish.trim()
        val sides = sideDishes.trim()
        if (main.isNotEmpty()) {
            return if (sides.isNotEmpty()) "$main｜$sides" else main
        }
        val fb = fallbackPreview.trim()
        return if (fb.isNotEmpty()) fb else NO_LUNCH_TEXT
    }

    fun resolve(time: LocalTime, includePeriod8: Boolean): WearSlotState {
        val nowMin = time.hour * 60 + time.minute

        if (nowMin < 8 * 60 + 10) {
            val remaining = (MORNING_BUS_MIN - nowMin).coerceAtLeast(0)
            val pct = if (nowMin >= 6 * 60) {
                (((nowMin - 6 * 60).toFloat() / 63f) * 100f).toInt().coerceIn(0, 100)
            } else 0
            return WearSlotState(
                mode = WearSlotMode.MORNING,
                label = "上學前",
                periodNumber = null,
                silent = false,
                progressPercent = pct,
                minutesRemaining = remaining,
                encouragement = if (remaining > 0) "記得帶學生證與水壺" else "已過 07:03 專車時間"
            )
        }

        val period7End = 16 * 60 + 10
        val period8End = 17 * 60
        if ((!includePeriod8 && nowMin >= period7End) || (includePeriod8 && nowMin >= period8End)) {
            return WearSlotState(
                mode = WearSlotMode.AFTER_SCHOOL,
                label = "放學後",
                periodNumber = null,
                silent = false,
                progressPercent = 100,
                minutesRemaining = 0,
                encouragement = "今天辛苦了，準備回家囉！"
            )
        }

        for (w in WINDOWS) {
            if (w.mode == WearSlotMode.PERIOD_8 && !includePeriod8) continue
            if (nowMin in w.startMin until w.endMin) {
                val total = (w.endMin - w.startMin).coerceAtLeast(1)
                val elapsed = (nowMin - w.startMin).coerceIn(0, total)
                val pct = ((elapsed.toFloat() / total.toFloat()) * 100f).toInt().coerceIn(0, 100)
                return WearSlotState(
                    mode = w.mode,
                    label = w.label,
                    periodNumber = w.periodNumber,
                    silent = w.silent,
                    progressPercent = pct,
                    minutesRemaining = (w.endMin - nowMin).coerceAtLeast(0),
                    encouragement = w.encouragement
                )
            }
        }

        return WearSlotState(
            mode = if (nowMin >= period7End) WearSlotMode.AFTER_SCHOOL else WearSlotMode.PERIOD_1_3,
            label = "下課休息",
            periodNumber = null,
            silent = false,
            progressPercent = 100,
            minutesRemaining = 0,
            encouragement = "起來伸展一下，喝口水吧！"
        )
    }
}
