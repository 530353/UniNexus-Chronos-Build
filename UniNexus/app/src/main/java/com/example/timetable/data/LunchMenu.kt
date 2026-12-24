package com.example.timetable.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset

data class LunchLink(val title: String, val url: String)

object LunchMenu {
    const val BASE = "https://dept.pjhs.tyc.edu.tw/DEPT/lunch/"
    const val INDEX = BASE + "index.aspx?FL_Num=F011&FNI_id=0&FN_id=5489"
    private val anchor = Regex("<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val row = Regex("<tr\\b[^>]*>(.*?)(?=<tr\\b|</table)", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val label = Regex("<font\\b[^>]*class\\s*=\\s*[\"']FFFword6[\"'][^>]*>(.*?)</font>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun clean(s: String) = s.replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ", true).replace("&amp;", "&", true)
        .replace("&#39;", "'").replace("&quot;", "\"").replace(Regex("\\s+"), " ").trim()

    fun officialUrl(href: String): String? = try {
        val url = URL(URL(BASE), href.replace("&amp;", "&"))
        if (url.protocol == "https" && url.host.equals("dept.pjhs.tyc.edu.tw", true) && url.userInfo == null &&
            (url.port == -1 || url.port == 443) && url.path.startsWith("/DEPT/", true)) url.toExternalForm() else null
    } catch (_: Exception) { null }

    fun announcements(html: String): List<LunchLink> = anchor.findAll(html).mapNotNull { m ->
        val href = m.groupValues[1]
        val title = clean(m.groupValues[2])
        if (!href.contains("FFF_id=", true) || !href.contains("F011_1", true) || title.isBlank()) null
        else officialUrl(href)?.let { LunchLink(title, it) }
    }.distinctBy { it.url }.toList()

    fun attachments(html: String): List<LunchLink> = row.findAll(html).mapNotNull { r ->
        val body = r.groupValues[1]
        val title = label.find(body)?.groupValues?.get(1)?.let(::clean).orEmpty()
        val link = anchor.findAll(body).map { it.groupValues[1] }.firstOrNull {
            it.contains("FFF_files/", true) && Regex("\\.(pdf|xlsx|xls|docx|doc)(?:\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(it)
        }
        if (title.isEmpty() || link == null) null else officialUrl(link)?.let { LunchLink(title, it) }
    }.distinctBy { it.url }.toList()

    suspend fun fetch(url: String): String {
        val (bytes, charsetName) = fetchWithCharset(url, 2_000_000)
        val cs = runCatching { Charset.forName(charsetName) }.getOrElse { Charset.forName("Big5") }
        return String(bytes, cs)
    }

    suspend fun fetchBytes(url: String, maxBytes: Int = 12_000_000): ByteArray =
        fetchWithCharset(url, maxBytes).first

    private suspend fun fetchWithCharset(url: String, maxBytes: Int): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        var current = url
        repeat(4) {
            require(officialUrl(current) == current) { "不支援的來源：$current" }
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", "UniNexus/2.1")
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location") ?: error("轉址缺少 Location (HTTP $code)")
                    current = officialUrl(loc) ?: error("不允許轉址至外部網址：$loc")
                    return@repeat
                }
                check(code == 200) { "學校網站回應 HTTP $code" }
                val contentType = conn.contentType.orEmpty()
                val charset = Regex("charset\\s*=\\s*([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
                    .find(contentType)?.groupValues?.get(1) ?: "Big5"
                val bytes = conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        check(out.size() + n <= maxBytes) { "檔案過大（超過 ${maxBytes / 1_000_000}MB）" }
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                return@withContext bytes to charset
            } finally {
                conn.disconnect()
            }
        }
        error("轉址次數過多")
    }
}
