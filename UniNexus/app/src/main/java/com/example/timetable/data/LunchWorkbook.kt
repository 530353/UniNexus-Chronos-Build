package com.example.timetable.data

import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

data class LunchDay(val date: LocalDate, val dishes: List<Pair<String, String>>)
data class LunchSheet(val name: String, val days: List<LunchDay>)

/**
 * 依欄位名稱解析學校官方 Excel (.xlsx) 菜單。
 * 修正重點：
 * 1. 移除所有空白字元（含換行 `\n`、`\r`、全形空白 `\u3000`）再比對表頭（解決平鎮高中「日\n期」表頭辨識失敗問題）。
 * 2. 支援合併儲存格的「副菜」延伸欄位（例如 E3="副菜", F3="", G3="", H3=""），完整保留所有配菜。
 * 3. 支援 Excel 序號日期、ISO 日期與民國年日期（如 115/12/24）。
 */
object LunchWorkbook {
    private val wsRegex = Regex("\\s+")
    private val dishHeaders = listOf("主食", "主菜", "副菜", "青菜", "蔬菜", "湯品", "湯", "附餐", "水果")

    private fun normalizeHeader(raw: String): String =
        raw.replace('\u3000', ' ').replace(wsRegex, "").trim()

    private fun xml(bytes: ByteArray): org.w3c.dom.Document {
        require(listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE).none {
            String(bytes, it).contains("<!DOCTYPE", ignoreCase = true)
        }) { "XML doctype is not supported" }
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val builder = f.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> throw org.xml.sax.SAXException("External entities are not supported") }
        return builder.parse(ByteArrayInputStream(bytes))
    }

    private fun elements(e: org.w3c.dom.Node, tag: String): List<Element> {
        val list = when (e) {
            is org.w3c.dom.Document -> e.getElementsByTagName(tag)
            is Element -> e.getElementsByTagName(tag)
            else -> return emptyList()
        }
        return (0 until list.length).map { list.item(it) as Element }
    }

    private fun column(ref: String): Int {
        val letters = ref.takeWhile { it.isLetter() }.uppercase()
        require(letters.isNotEmpty())
        return letters.fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1
    }

    private fun parseDate(raw: String): LocalDate? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        // 1. Excel serial date
        s.toDoubleOrNull()?.takeIf { it in 30000.0..100000.0 }?.let {
            return LocalDate.of(1899, 12, 30).plusDays(it.toLong())
        }
        // 2. ISO YYYY-MM-DD / YYYY/MM/DD
        Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})""").find(s)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
        }
        // 3. ROC date e.g. 115/12/24
        Regex("""^(\d{2,3})[-/.](\d{1,2})[-/.](\d{1,2})""").find(s)?.let { m ->
            val y = (m.groupValues[1].toIntOrNull() ?: return@let) + 1911
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
        }
        return runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
    }

    fun parse(bytes: ByteArray): List<LunchSheet> {
        val files = mutableMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val normName = entry.name.replace('\\', '/')
                if (normName.matches(Regex("xl/(workbook\\.xml|_rels/workbook\\.xml\\.rels|sharedStrings\\.xml|worksheets/sheet[0-9]+\\.xml)"))) {
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= 24_000_000)
                        out.write(buffer, 0, n)
                    }
                    files[normName] = out.toByteArray()
                }
                zip.closeEntry()
            }
        }
        val shared = files["xl/sharedStrings.xml"]?.let { data ->
            elements(xml(data), "si").map { si -> elements(si, "t").joinToString("") { it.textContent } }
        } ?: emptyList()
        val workbook = xml(requireNotNull(files["xl/workbook.xml"]) { "找不到 Excel workbook.xml" })
        val rels = files["xl/_rels/workbook.xml.rels"]?.let { data ->
            elements(xml(data), "Relationship").associate {
                val rawTarget = it.getAttribute("Target")
                    .removePrefix("/")
                    .removePrefix("./")
                    .removePrefix("xl/")
                it.getAttribute("Id") to rawTarget
            }
        } ?: emptyMap()

        return elements(workbook, "sheet").mapNotNull { sheet ->
            val target = rels[sheet.getAttribute("r:id")] ?: "worksheets/sheet${sheet.getAttribute("sheetId")}.xml"
            if (!target.matches(Regex("worksheets/sheet[0-9]+\\.xml"))) return@mapNotNull null
            val data = files["xl/$target"] ?: return@mapNotNull null
            val rows = elements(xml(data), "row").map { row ->
                elements(row, "c").associate { c ->
                    val value = when (c.getAttribute("t")) {
                        "s" -> elements(c, "v").firstOrNull()?.textContent?.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                        "inlineStr" -> elements(c, "t").joinToString("") { it.textContent }
                        else -> elements(c, "v").firstOrNull()?.textContent.orEmpty()
                    }
                    column(c.getAttribute("r")) to value.trim()
                }
            }
            val headerIndex = rows.indexOfFirst { r ->
                val norms = r.values.map(::normalizeHeader)
                norms.any { it.contains("日期") } &&
                    (norms.any { it.contains("主菜") } || norms.any { it.contains("主食") })
            }
            if (headerIndex < 0) return@mapNotNull null

            val headerRow = rows[headerIndex]
            val maxCol = headerRow.keys.maxOrNull() ?: return@mapNotNull null
            val dateCol = headerRow.entries.first { normalizeHeader(it.value).contains("日期") }.key

            // Expand merged header cells for "副菜" / "青菜" / "主菜" across trailing blank columns
            // until the next non-blank column header (such as "附餐" or "熱量").
            val cols = mutableListOf<Pair<Int, String>>()
            var activeLabel: String? = null
            for (col in 0..maxCol) {
                val norm = normalizeHeader(headerRow[col].orEmpty())
                if (norm.isNotEmpty()) {
                    val matched = dishHeaders.firstOrNull { norm == it || norm.startsWith(it) }
                    activeLabel = if (matched != null) {
                        matched
                    } else {
                        null // hit non-dish column like 星期/熱量/乳品類/全榖雜糧
                    }
                    if (matched != null) {
                        cols.add(col to matched)
                    }
                } else if (activeLabel == "副菜" || activeLabel == "蔬菜" || activeLabel == "青菜") {
                    cols.add(col to activeLabel)
                }
            }

            val days = rows.drop(headerIndex + 1).mapNotNull { row ->
                val rawDate = row[dateCol].orEmpty()
                val date = parseDate(rawDate) ?: return@mapNotNull null
                val dishes = cols.mapNotNull { (col, name) ->
                    row[col]?.trim()?.takeIf { it.isNotBlank() && it != "-" }?.let { name to it }
                }
                if (dishes.isEmpty()) null else LunchDay(date, dishes)
            }
            if (days.isEmpty()) null else LunchSheet(sheet.getAttribute("name"), days)
        }
    }
}
