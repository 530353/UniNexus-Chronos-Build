package com.example.timetable.data.chronos

import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import com.example.timetable.data.TimetableEntry

data class PackingSuggestion(
    val key: String,
    val label: String,
    /** "constant" | "textbook" | "pe" | "lab" | "custom" */
    val category: String,
    val reason: String
)

/**
 * Pure Kotlin packing checklist generator (Module 1).
 * Automatically derives textbooks, PE gear, and lab supplies from a given day's timetable
 * and merges them with daily constant essentials without duplicates.
 */
object PackingListEngine {
    val DEFAULT_CONSTANTS = listOf("學生證", "悠遊卡", "水壺", "雨傘")

    fun generateForDay(
        dayOfWeek: Int,
        subjects: List<Subject>,
        timetableEntries: List<TimetableEntry>,
        dailyConstants: List<String> = DEFAULT_CONSTANTS
    ): List<PackingSuggestion> {
        val result = LinkedHashMap<String, PackingSuggestion>()

        fun addItem(label: String, category: String, reason: String) {
            val clean = label.trim()
            if (clean.isEmpty()) return
            if (!result.containsKey(clean)) {
                result[clean] = PackingSuggestion(
                    key = clean,
                    label = clean,
                    category = category,
                    reason = reason
                )
            }
        }

        // 1. Daily constant essentials
        for (item in dailyConstants) {
            addItem(item, "constant", "每日必帶")
        }

        if (dayOfWeek !in 1..5) return result.values.toList()

        val subjectMap = subjects.associateBy { it.id }
        val daySubjects = timetableEntries
            .filter { it.dayOfWeek == dayOfWeek }
            .sortedBy { it.period }
            .mapNotNull { subjectMap[it.subjectId] }
            .distinctBy { it.id }

        // 2. Subject-derived textbooks & special gear
        for (subject in daySubjects) {
            if (subject.category == SubjectCategory.FIXED) continue
            val shortName = subject.name.replace("Ⅰ", "").replace("Ⅱ", "").trim()
            when {
                isPeSubject(subject.name) -> {
                    addItem("運動服", "pe", subject.name)
                    addItem("水壺", "pe", subject.name)
                }
                isLabSubject(subject.name) -> {
                    addItem("${shortName}課本／講義", "textbook", subject.name)
                    addItem("實驗紀錄本", "lab", subject.name)
                    addItem("實驗用品", "lab", subject.name)
                }
                else -> {
                    addItem("${shortName}課本／講義", "textbook", subject.name)
                }
            }
        }

        return result.values.toList()
    }

    private fun isPeSubject(name: String): Boolean =
        name.contains("體育") || name.contains("游泳") || name.contains("運動")

    private fun isLabSubject(name: String): Boolean =
        name.contains("實驗") || name.contains("動手做") ||
            name.contains("化學") || name.contains("物理") || name.contains("生物")
}
