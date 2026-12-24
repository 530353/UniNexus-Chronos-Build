package com.example.timetable.data.chronos

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure org.json serialization helpers (works on both Android and JVM unit tests).
 * All formatted timestamps use RFC 3339 with explicit offset (Runbook #06).
 */
object ChronosJson {
    val TAIPEI_ZONE: ZoneId = ZoneId.of("Asia/Taipei")
    private val RFC3339_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    fun formatRfc3339(epochMs: Long, zone: ZoneId = TAIPEI_ZONE): String {
        return Instant.ofEpochMilli(epochMs).atZone(zone).format(RFC3339_FORMATTER)
    }

    fun timeBlockToJson(b: TimeBlock): JSONObject = JSONObject().apply {
        put("id", b.id)
        put("user_id", b.userId)
        put("title", b.title)
        put("lane", b.lane)
        put("start_at", b.startAt)
        put("end_at", b.endAt)
        put("tier", b.tier)
        put("is_locked", b.isLocked)
        put("source", b.source)
        put("source_ref", b.sourceRef ?: JSONObject.NULL)
        put("homework_id", b.homeworkId ?: JSONObject.NULL)
        put("exam_id", b.examId ?: JSONObject.NULL)
        put("subject_id", b.subjectId ?: JSONObject.NULL)
        put("focus_session_id", b.focusSessionId ?: JSONObject.NULL)
        put("note", b.note ?: JSONObject.NULL)
        put("color_hex", b.colorHex ?: JSONObject.NULL)
        put("sync_version", b.syncVersion)
        put("created_at", b.createdAt)
        put("updated_at", b.updatedAt)
        put("deleted_at", b.deletedAt ?: JSONObject.NULL)
    }

    fun timeBlockFromJson(o: JSONObject): TimeBlock = TimeBlock(
        id = o.optString("id").ifBlank { UuidV7.generate() },
        userId = o.optString("user_id", "local"),
        title = o.getString("title"),
        lane = o.optString("lane", "plan"),
        startAt = o.getLong("start_at"),
        endAt = o.getLong("end_at"),
        tier = o.optInt("tier", 2),
        isLocked = o.optBoolean("is_locked", false),
        source = o.optString("source", "proposal"),
        sourceRef = o.optStringOrNull("source_ref"),
        homeworkId = o.optLongOrNull("homework_id"),
        examId = o.optLongOrNull("exam_id"),
        subjectId = o.optLongOrNull("subject_id"),
        focusSessionId = o.optStringOrNull("focus_session_id"),
        note = o.optStringOrNull("note"),
        colorHex = o.optStringOrNull("color_hex"),
        syncVersion = o.optInt("sync_version", 1),
        createdAt = o.optLong("created_at", System.currentTimeMillis()),
        updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
        deletedAt = o.optLongOrNull("deleted_at")
    )

    data class AuditEntry(
        val blockId: String,
        val title: String,
        val operation: String,
        val beforeVersion: Int?,
        val afterVersion: Int?,
        val beforeJson: String?,
        val afterJson: String?
    )

    fun encodeAuditEntries(entries: List<AuditEntry>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().apply {
                put("block_id", e.blockId)
                put("title", e.title)
                put("operation", e.operation)
                put("before_version", e.beforeVersion ?: JSONObject.NULL)
                put("after_version", e.afterVersion ?: JSONObject.NULL)
                put("before_json", e.beforeJson ?: JSONObject.NULL)
                put("after_json", e.afterJson ?: JSONObject.NULL)
            })
        }
        return arr.toString()
    }

    fun decodeAuditEntries(json: String): List<AuditEntry> {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AuditEntry(
                blockId = o.getString("block_id"),
                title = o.optString("title", ""),
                operation = o.getString("operation"),
                beforeVersion = o.optIntOrNull("before_version"),
                afterVersion = o.optIntOrNull("after_version"),
                beforeJson = o.optStringOrNull("before_json"),
                afterJson = o.optStringOrNull("after_json")
            )
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)
}
