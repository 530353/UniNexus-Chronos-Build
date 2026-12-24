package com.example.timetable.data

import org.json.JSONArray
import org.json.JSONObject

internal object LearningBackup {
    suspend fun export(dao: LearningDao, root: JSONObject) {
        val items = JSONArray()
        dao.getItems().forEach { i -> items.put(JSONObject().put("id", i.id).put("kind", i.kind)
            .put("title", i.title).put("detail", i.detail).put("subject", i.subject)
            .put("targetDate", i.targetDate).put("total", i.total).put("progress", i.progress)
            .put("done", i.done).put("checkedDates", i.checkedDates).put("createdAt", i.createdAt)
            .put("tasks", i.tasks).put("photoBase64", i.photoBase64)) }
        root.put("learningItems", items)
        val sessions = JSONArray()
        dao.getSessions().forEach { s -> sessions.put(JSONObject().put("id", s.id).put("title", s.title)
            .put("durationMs", s.durationMs).put("remainingMs", s.remainingMs).put("startedAt", s.startedAt)
            .put("state", s.state).put("createdAt", s.createdAt).put("planId", s.planId)) }
        root.put("focusSessions", sessions)
    }

    /** UUID 合併；舊版缺少新區段時完全不動新資料。由呼叫端的 Room transaction 保護。 */
    suspend fun restore(dao: LearningDao, root: JSONObject) {
        if (root.has("learningItems")) {
            val rows = root.getJSONArray("learningItems")
            val seen = mutableSetOf<String>()
            val existingItems = dao.getItems().associateBy { it.id }
            for (n in 0 until rows.length()) {
                val o = rows.getJSONObject(n)
                val existing = existingItems[o.getString("id")]
                if (root.getInt("version") >= 7) require(o.has("tasks") && o.has("photoBase64"))
                var item = LearningItem(o.getString("id"), o.getString("kind"), o.getString("title"),
                    o.getString("detail"), o.getString("subject"), o.getString("targetDate"),
                    o.getInt("total"), o.getInt("progress"), o.getBoolean("done"),
                    o.getString("checkedDates"), o.getLong("createdAt"),
                    o.optString("tasks", existing?.tasks ?: "[]"), o.optString("photoBase64", existing?.photoBase64 ?: ""))
                require(seen.add(item.id))
                LearningProgress.validate(item)
                // 舊備份可能只有單一完成旗標；保留的新子任務才是實際完成進度。
                if (item.kind == LearningKind.PLAN.name && PlanChecklist.decode(item.tasks).isNotEmpty())
                    item = item.copy(done = PlanChecklist.completed(item.tasks))
                dao.save(item)
            }
        }
        if (root.has("focusSessions")) {
            val rows = root.getJSONArray("focusSessions")
            val seen = mutableSetOf<String>()
            for (n in 0 until rows.length()) {
                val o = rows.getJSONObject(n)
                if (root.getInt("version") >= 7) require(o.has("planId"))
                val previous = dao.getSessions().firstOrNull { it.id == o.getString("id") }
                var session = FocusSession(o.getString("id"), o.getString("title"), o.getLong("durationMs"),
                    o.getLong("remainingMs"), o.getLong("startedAt"), o.getString("state"), o.getLong("createdAt"),
                    o.optString("planId", previous?.planId ?: ""))
                require(session.id.isNotBlank() && seen.add(session.id))
                require(session.durationMs in 60000L..10800000L && session.remainingMs in 0..session.durationMs)
                require(session.state in listOf("RUNNING", "PAUSED", "COMPLETED", "CANCELLED"))
                val existing = dao.getSessions()
                // 不用歷史快照覆蓋目前正在進行的同一計時。
                if (existing.any { it.id == session.id && it.state in listOf("RUNNING", "PAUSED") }) continue
                if (session.state in listOf("RUNNING", "PAUSED")) {
                    require(existing.none { it.state in listOf("RUNNING", "PAUSED") }) { "請先結束目前計時再還原" }
                    val remaining = session.remaining(root.getLong("exportedAt"))
                    session = session.copy(state = if (remaining == 0L) "COMPLETED" else "PAUSED", remainingMs = remaining)
                }
                dao.restoreSession(session)
            }
        }
    }
}
