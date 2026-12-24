package com.example.timetable.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PlanTask(val id: String = UUID.randomUUID().toString(), val text: String, val done: Boolean = false)

object PlanChecklist {
    fun decode(raw: String): List<PlanTask> {
        require(raw.length <= 100000)
        val array = JSONArray(raw)
        require(array.length() <= 100)
        val ids = mutableSetOf<String>()
        return (0 until array.length()).map { n ->
            val row = array.getJSONObject(n)
            PlanTask(row.getString("id"), row.getString("text"), row.getBoolean("done")).also {
                require(it.id.isNotBlank() && ids.add(it.id) && it.text.isNotBlank() && it.text.length <= 1000)
            }
        }
    }

    fun encode(tasks: List<PlanTask>): String = JSONArray().apply {
        tasks.forEach { put(JSONObject().put("id", it.id).put("text", it.text).put("done", it.done)) }
    }.toString()

    fun reconcile(raw: String, lines: String): String {
        val old = decode(raw).toMutableList()
        val tasks = lines.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { text ->
            val index = old.indexOfFirst { it.text == text }
            if (index >= 0) old.removeAt(index) else PlanTask(text = text)
        }
        return encode(tasks).also { decode(it) }
    }

    fun toggle(raw: String, id: String, done: Boolean): String = encode(decode(raw).map {
        if (it.id == id) it.copy(done = done) else it
    })

    fun completed(raw: String): Boolean = decode(raw).let { it.isNotEmpty() && it.all { task -> task.done } }
}
