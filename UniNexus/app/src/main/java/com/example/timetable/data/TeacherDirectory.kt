package com.example.timetable.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class TeacherGroup(val parent: String, val subject: String, val names: List<String>, val source: String)
data class TeacherSnapshot(val groups: List<TeacherGroup>, val fetchedAt: String)

object TeacherDirectory {
    private val subjects = listOf("國文科", "英文科", "數學科", "自然科", "社會科", "藝能科")
    private val ul = Regex("<ul\\b([^>]*class=[\"']teacher-tags[\"'][^>]*)>(.*?)</ul>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val label = Regex("aria-label=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val name = Regex("<li[^>]*class=[\"']teacher-tag[\"'][^>]*>(.*?)</li>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private fun clean(s: String) = s.replace(Regex("<[^>]*>"), "").replace("&nbsp;", " ", true).replace("&amp;", "&", true).trim()

    fun parseSchoolPage(parent: String, source: String, html: String): List<TeacherGroup> {
        val groups = ul.findAll(html).map { block ->
            val subject = clean(label.find(block.groupValues[1])?.groupValues?.get(1).orEmpty()).removeSuffix("教師名單").trim()
            val names = name.findAll(block.groupValues[2]).map { clean(it.groupValues[1]) }.toList()
            require(subject.isNotBlank() && subject.length <= 30 && names.isNotEmpty() && names.size <= 150)
            require(names.all { it.length in 2..20 && it.none(Char::isISOControl) })
            TeacherGroup(parent, subject, names, source)
        }.toList()
        require(groups.isNotEmpty() && groups.size <= 30)
        require(groups.map { it.subject }.distinct().size == groups.size)
        return groups
    }

    fun readJson(json: String): List<TeacherGroup> {
        val root = JSONObject(json)
        return subjects.flatMap { parent ->
            val x = root.getJSONObject(parent); val source = x.getString("url"); val groups = x.getJSONArray("groups")
            require(groups.length() in 1..30)
            (0 until groups.length()).map { i ->
                val g = groups.getJSONObject(i); val names = g.getJSONArray("names")
                require(names.length() in 1..150)
                TeacherGroup(parent, g.getString("subject"), (0 until names.length()).map { names.getString(it) }, source)
            }
        }
    }

    suspend fun load(context: Context): TeacherSnapshot = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("school_teacher_directory", Context.MODE_PRIVATE)
        val raw = prefs.getString("data", null)
        if (raw != null) runCatching { TeacherSnapshot(readJson(raw), prefs.getString("date", "") ?: "") }.getOrNull()?.let { return@withContext it }
        val bundled = context.assets.open("school_teachers.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        TeacherSnapshot(readJson(bundled), "2026-11-12（內建資料）")
    }

    suspend fun refresh(context: Context): TeacherSnapshot = coroutineScope {
        val bundled = withContext(Dispatchers.IO) { JSONObject(context.assets.open("school_teachers.json").bufferedReader(Charsets.UTF_8).use { it.readText() }) }
        val updated = subjects.map { parent -> async(Dispatchers.IO) {
            val source = bundled.getJSONObject(parent).getString("url")
            val url = URL(source)
            require(url.protocol == "https" && url.host.equals("www.pjhs.tyc.edu.tw", true) && url.userInfo == null && (url.port == -1 || url.port == 443))
            val conn = url.openConnection() as HttpURLConnection
            val html = try {
                conn.connectTimeout = 12000; conn.readTimeout = 15000; conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 UniNexus")
                check(conn.responseCode == 200)
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val out = StringBuilder(); val buf = CharArray(4096)
                    while (true) { val n = reader.read(buf); if (n < 0) break; check(out.length + n <= 1_000_000); out.append(buf, 0, n) }
                    out.toString()
                }
            } finally { conn.disconnect() }
            parent to parseSchoolPage(parent, source, html)
        } }.awaitAll()
        val root = JSONObject()
        updated.forEach { (parent, groups) ->
            val arr = JSONArray()
            groups.forEach { g -> arr.put(JSONObject().put("subject", g.subject).put("names", JSONArray(g.names))) }
            root.put(parent, JSONObject().put("url", groups.first().source).put("groups", arr))
        }
        val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        withContext(Dispatchers.IO) {
            check(context.getSharedPreferences("school_teacher_directory", Context.MODE_PRIVATE).edit().putString("data", root.toString()).putString("date", date).commit())
        }
        TeacherSnapshot(updated.flatMap { it.second }, date)
    }
}
