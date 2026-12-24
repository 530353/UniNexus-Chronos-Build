package com.example.timetable.data.chronos

import com.example.timetable.data.AppDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exports and restores Chronos Phase 1 core tables inside BackupManager JSON v2.
 * Strictly obeys Runbook #03: legacy v7 backups (without backupSchemaVersion >= 2)
 * never overwrite or wipe time_blocks, period_overrides, or school_calendar_rules.
 */
object ChronosBackup {
    suspend fun export(db: AppDatabase, root: JSONObject) {
        val tbArr = JSONArray()
        for (b in db.timeBlockDao().getAllActive()) {
            tbArr.put(ChronosJson.timeBlockToJson(b))
        }
        root.put("timeBlocks", tbArr)

        val poArr = JSONArray()
        for (p in db.periodOverrideDao().getAllActive()) {
            poArr.put(JSONObject().apply {
                put("id", p.id)
                put("date", p.date)
                put("period", p.period)
                put("override_type", p.overrideType)
                put("leave_subtype", p.leaveSubtype ?: JSONObject.NULL)
                put("title", p.title)
                put("location", p.location ?: JSONObject.NULL)
                put("note", p.note ?: JSONObject.NULL)
                put("release_to_free_slot", p.releaseToFreeSlot)
                put("group_id", p.groupId ?: JSONObject.NULL)
                put("school_leave_submitted", p.schoolLeaveSubmitted)
                put("sync_version", p.syncVersion)
                put("created_at", p.createdAt)
                put("updated_at", p.updatedAt)
            })
        }
        root.put("periodOverrides", poArr)

        val crArr = JSONArray()
        for (r in db.schoolCalendarRuleDao().getAllActive()) {
            crArr.put(JSONObject().apply {
                put("id", r.id)
                put("date", r.date)
                put("period", r.period ?: JSONObject.NULL)
                put("rule_type", r.ruleType)
                put("title", r.title)
                put("location", r.location ?: JSONObject.NULL)
                put("note", r.note ?: JSONObject.NULL)
                put("override_day_of_week", r.overrideDayOfWeek ?: JSONObject.NULL)
                put("early_dismissal_time", r.earlyDismissalTime ?: JSONObject.NULL)
                put("sync_version", r.syncVersion)
                put("created_at", r.createdAt)
                put("updated_at", r.updatedAt)
            })
        }
        root.put("schoolCalendarRules", crArr)
    }

    suspend fun restoreIfPresent(db: AppDatabase, root: JSONObject) {
        if (root.has("timeBlocks")) {
            val arr = root.getJSONArray("timeBlocks")
            val blocks = (0 until arr.length()).map { ChronosJson.timeBlockFromJson(arr.getJSONObject(it)) }
            db.timeBlockDao().upsertAll(blocks)
        }
        if (root.has("periodOverrides")) {
            val arr = root.getJSONArray("periodOverrides")
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PeriodOverride(
                    id = o.optString("id").ifBlank { UuidV7.generate() },
                    date = o.getString("date"),
                    period = o.getInt("period"),
                    overrideType = o.getString("override_type"),
                    leaveSubtype = if (o.isNull("leave_subtype")) null else o.optString("leave_subtype").ifBlank { null },
                    title = o.getString("title"),
                    location = if (o.isNull("location")) null else o.optString("location").ifBlank { null },
                    note = if (o.isNull("note")) null else o.optString("note").ifBlank { null },
                    releaseToFreeSlot = o.optBoolean("release_to_free_slot", false),
                    groupId = if (o.isNull("group_id")) null else o.optString("group_id").ifBlank { null },
                    schoolLeaveSubmitted = o.optBoolean("school_leave_submitted", false),
                    syncVersion = o.optInt("sync_version", 1),
                    createdAt = o.optLong("created_at", System.currentTimeMillis()),
                    updatedAt = o.optLong("updated_at", System.currentTimeMillis())
                )
            }
            db.periodOverrideDao().upsertAll(list)
        }
        if (root.has("schoolCalendarRules")) {
            val arr = root.getJSONArray("schoolCalendarRules")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                db.schoolCalendarRuleDao().upsert(
                    SchoolCalendarRule(
                        id = o.optString("id").ifBlank { UuidV7.generate() },
                        date = o.getString("date"),
                        period = if (!o.has("period") || o.isNull("period")) null else o.optInt("period"),
                        ruleType = o.getString("rule_type"),
                        title = o.getString("title"),
                        location = if (o.isNull("location")) null else o.optString("location").ifBlank { null },
                        note = if (o.isNull("note")) null else o.optString("note").ifBlank { null },
                        overrideDayOfWeek = if (!o.has("override_day_of_week") || o.isNull("override_day_of_week")) null else o.optInt("override_day_of_week"),
                        earlyDismissalTime = if (!o.has("early_dismissal_time") || o.isNull("early_dismissal_time")) null else o.optString("early_dismissal_time").ifBlank { null },
                        syncVersion = o.optInt("sync_version", 1),
                        createdAt = o.optLong("created_at", System.currentTimeMillis()),
                        updatedAt = o.optLong("updated_at", System.currentTimeMillis())
                    )
                )
            }
        }
    }
}
