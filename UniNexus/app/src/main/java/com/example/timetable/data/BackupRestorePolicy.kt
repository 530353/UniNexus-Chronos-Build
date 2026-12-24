package com.example.timetable.data

import org.json.JSONArray
import org.json.JSONObject

/** 舊 JSON 沒有穩定主鍵：只合併可唯一辨認的考試，不猜測 ID。 */
internal object BackupRestorePolicy {
    fun matchExam(incoming: Exam, existing: List<Exam>): Exam? {
        val matches = existing.filter {
            it.subjectId == incoming.subjectId && it.title == incoming.title &&
                it.type == incoming.type && it.examAt == incoming.examAt &&
                it.createdAt == incoming.createdAt
        }
        require(matches.size <= 1) { "Ambiguous exam identity; restore cancelled" }
        return matches.singleOrNull()
    }

    fun isLegacyBackup(root: JSONObject): Boolean {
        return !root.has("backupSchemaVersion") || root.optInt("backupSchemaVersion", 1) < 2
    }

    fun validate(root: JSONObject) {
        require(root.opt("version") is Number && root.getInt("version") in 1..8 &&
            root.getDouble("version") == root.getInt("version").toDouble()) { "Unsupported backup version" }
        if (root.has("backupSchemaVersion")) {
            require(root.opt("backupSchemaVersion") is Number && root.getInt("backupSchemaVersion") in 1..2) {
                "Unsupported backupSchemaVersion"
            }
        }
        if (root.getInt("version") >= 6) {
            require(root.opt("learningItems") is JSONArray && root.opt("focusSessions") is JSONArray)
        }
        val sections = listOf("homeworks", "exams", "periodTimes", "selfStudyLogs")
        require(sections.any { root.has(it) }) { "No supported backup sections" }
        for (section in sections.filter { root.has(it) }) {
            require(root.get(section) is JSONArray) { "Invalid section: $section" }
            val rows = root.getJSONArray(section)
            for (i in 0 until rows.length()) rows.getJSONObject(i)
        }
        if (root.getInt("version") >= 5) {
            require(sections.all { root.has(it) }) { "Incomplete version 5 backup" }
            val exams = root.getJSONArray("exams")
            for (i in 0 until exams.length()) {
                val e = exams.getJSONObject(i)
                require(e.has("grade") && e.has("remindDaysBefore")) { "Incomplete exam backup" }
                require(e.getInt("remindDaysBefore") in 0..30)
                if (!e.isNull("grade")) {
                    val g = e.getJSONObject("grade")
                    require(g.getDouble("score").isFinite() && g.getDouble("fullScore").isFinite())
                    require(g.getDouble("fullScore") > 0)
                    g.getLong("createdAt")
                }
            }
        }
        // Runbook #03: Validate optional Chronos arrays when present in backupSchemaVersion >= 2
        if (!isLegacyBackup(root)) {
            for (cSection in listOf("timeBlocks", "periodOverrides", "schoolCalendarRules")) {
                if (root.has(cSection)) {
                    require(root.get(cSection) is JSONArray) { "Invalid Chronos section: $cSection" }
                }
            }
        }
    }
}
