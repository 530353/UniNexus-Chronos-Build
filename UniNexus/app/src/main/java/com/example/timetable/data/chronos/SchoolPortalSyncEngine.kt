package com.example.timetable.data.chronos

import org.json.JSONArray
import org.json.JSONObject

data class SemesterAttendanceSummary(
    val semester: String,
    val officialLeave: Int = 0,     // 公假（嚴格排除於扣考預警外）
    val sickLeave: Int = 0,         // 病假
    val bereavementLeave: Int = 0,  // 喪假
    val personalLeave: Int = 0,     // 事假
    val truancy: Int = 0,           // 曠課
    val morningAbsent: Int = 0,     // 早讀缺席
    val flagRaiseAbsent: Int = 0,   // 升旗缺席
    val flagLowerAbsent: Int = 0,   // 降旗缺席
    val napAbsent: Int = 0,         // 午休缺席
    val absent: Int = 0,            // 缺席
    val late: Int = 0               // 遲到
) {
    /** Total counted non-official absences/leaves (NEVER includes officialLeave!). */
    val totalCountedExcludingOfficial: Int
        get() = sickLeave + personalLeave + truancy + absent
}

data class PortalAttendanceParseResult(
    val summary: SemesterAttendanceSummary? = null,
    val summaries: List<SemesterAttendanceSummary> = emptyList(),
    val records: List<AttendanceRecord> = emptyList()
)

/**
 * Engine for syncing real leave & attendance tables from Pingzhen High School's
 * SCH_UI portal (https://content.pjhs.tyc.edu.tw/SCH_UI/ -> SIndex.aspx -> 出勤記錄).
 *
 * Security invariants:
 * - Credentials are ONLY read in-memory from SecureSchoolPortalStore (Android Keystore AES-256-GCM).
 * - Never logs passwords or writes credentials into backups/cloud.
 * - Any record/cell marked "公" or "公假" is flagged `official_leave` / `isOfficialLeave = true`
 *   so AcademicAlertEngine STRICTLY excludes it from detention/warning counts.
 */
object SchoolPortalSyncEngine {
    const val PORTAL_URL = "https://content.pjhs.tyc.edu.tw/SCH_UI/"

    /** Generates a safe JS snippet to fill username/password inputs on the SCH_UI login form. */
    fun buildAutoLoginScript(username: String, password: String): String {
        val u = JSONObject.quote(username)
        val p = JSONObject.quote(password)
        return """
            (function() {
              try {
                function tryFill(doc) {
                  var userEl = doc.querySelector('input[type="text"], input[name*="user" i], input[name*="acc" i], input[id*="acc" i], input[id*="user" i]');
                  var passEl = doc.querySelector('input[type="password"]');
                  if (userEl && passEl) {
                    userEl.value = $u;
                    userEl.dispatchEvent(new Event('input', { bubbles: true }));
                    userEl.dispatchEvent(new Event('change', { bubbles: true }));
                    passEl.value = $p;
                    passEl.dispatchEvent(new Event('input', { bubbles: true }));
                    passEl.dispatchEvent(new Event('change', { bubbles: true }));
                    var btn = doc.querySelector('button[type="submit"], input[type="submit"], button.login, .btn-login');
                    if (btn) { btn.click(); return 'SUBMITTED'; }
                    return 'FILLED';
                  }
                  var iframes = doc.querySelectorAll('iframe');
                  for (var i = 0; i < iframes.length; i++) {
                    try {
                      if (iframes[i].contentDocument) {
                        var res = tryFill(iframes[i].contentDocument);
                        if (res !== 'FORM_NOT_FOUND') return res;
                      }
                    } catch (e) {}
                  }
                  return 'FORM_NOT_FOUND';
                }
                return tryFill(document);
              } catch (e) {
                return 'ERROR:' + e.message;
              }
            })();
        """.trimIndent()
    }

    /** Auto-locate and click the 「出勤記錄」 menu link/button (recursively inside same-origin iframes). */
    fun buildOpenAttendanceMenuScript(): String = """
        (function() {
          function tryClick(doc) {
            var candidates = doc.querySelectorAll('a, button, li, span, div[role="button"]');
            for (var i = 0; i < candidates.length; i++) {
              var el = candidates[i];
              var txt = (el.innerText || el.textContent || '').replace(/\s+/g, '');
              if (txt === '出勤記錄' || txt === '出勤紀錄' || (txt.length <= 8 && (txt.indexOf('出勤') >= 0 || txt.indexOf('缺勤') >= 0))) {
                el.click();
                return 'CLICKED:' + txt;
              }
            }
            var iframes = doc.querySelectorAll('iframe');
            for (var j = 0; j < iframes.length; j++) {
              try {
                if (iframes[j].contentDocument) {
                  var r = tryClick(iframes[j].contentDocument);
                  if (r.indexOf('CLICKED:') === 0) return r;
                }
              } catch (e) {}
            }
            return 'MENU_NOT_FOUND';
          }
          return tryClick(document);
        })();
    """.trimIndent()

    /**
     * Recursively scans main `document` and ALL same-origin `iframe.contentDocument`
     * to extract structured `{ tables: [ { headers: [...], rows: [[...], ...] } ] }` JSON.
     */
    fun buildDomExtractScript(): String = """
        (function() {
          var tablesOut = [];
          function norm(s) { return (s || '').replace(/\r/g, '').trim(); }
          function scanDoc(doc) {
            if (!doc) return;
            try {
              var tables = doc.querySelectorAll('table');
              for (var t = 0; t < tables.length; t++) {
                var trs = tables[t].querySelectorAll('tr');
                if (trs.length < 2) continue;
                var allRows = [];
                for (var r = 0; r < trs.length; r++) {
                  var cells = Array.from(trs[r].querySelectorAll('th, td')).map(function(c) {
                    return norm(c.innerText || c.textContent || '');
                  });
                  if (cells.length >= 2) allRows.push(cells);
                }
                if (allRows.length >= 2) {
                  tablesOut.push({ headers: allRows[0], rows: allRows.slice(1) });
                }
              }
            } catch (e) {}
            var iframes = [];
            try { iframes = doc.querySelectorAll('iframe'); } catch (e) {}
            for (var i = 0; i < iframes.length; i++) {
              try {
                if (iframes[i].contentDocument) scanDoc(iframes[i].contentDocument);
              } catch (e) {}
            }
          }
          scanDoc(document);
          return JSON.stringify({ tables: tablesOut });
        })();
    """.trimIndent()

    /** Unwrap WebView evaluateJavascript quoted JSON string. */
    private fun unwrapJsJson(rawJson: String): String {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return runCatching { JSONObject("{\"v\":$trimmed}").getString("v") }.getOrDefault(trimmed)
        }
        return trimmed
    }

    private fun normHeader(raw: String): String =
        raw.replace('\u3000', ' ').replace(Regex("\\s+"), "").trim()

    /** Parses ROC date possibly containing newline + weekday, e.g. `115/09/22\n(二)` -> `2026-09-22`. */
    fun parsePortalDate(raw: String): String? {
        val m = Regex("""(\d{3,4})[-/](\d{1,2})[-/](\d{1,2})""").find(raw) ?: return null
        val rawYear = m.groupValues[1].toIntOrNull() ?: return null
        val year = if (rawYear < 1911) rawYear + 1911 else rawYear
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        return "%04d-%02d-%02d".format(year, month, day)
    }

    /**
     * Strictly maps single-char or full leave codes to (leaveType, isOfficialLeave).
     * Returns null when the cell is empty / normal attendance.
     */
    fun classifySingleCellCode(raw: String): Pair<String, Boolean>? {
        val s = normHeader(raw)
        if (s.isEmpty() || s == "-" || s == "—" || s == "正常" || s == "v" || s == "V") return null
        return when {
            s == "公" || s.contains("公假") || s.equals("official_leave", true) -> "official_leave" to true
            s == "病" || s.contains("病假") -> "sick_leave" to false
            s == "事" || s.contains("事假") -> "personal_leave" to false
            s == "喪" || s.contains("喪假") -> "bereavement_leave" to false
            s == "曠" || s.contains("曠課") -> "truancy" to false
            s == "遲" || s.contains("遲到") -> "late" to false
            s == "缺" || s.contains("缺席") -> "absent" to false
            else -> null
        }
    }

    /** Full-text classifier kept backward compatible with existing v2.0 unit tests. */
    fun classifyLeaveType(text: String): Pair<String, Boolean> {
        return when {
            text.contains("公假") || text.contains("official_leave", ignoreCase = true) || text.trim() == "公" -> "official_leave" to true
            text.contains("喪假") || text.trim() == "喪" -> "bereavement_leave" to false
            text.contains("事假") || text.trim() == "事" -> "personal_leave" to false
            text.contains("病假") || text.trim() == "病" -> "sick_leave" to false
            text.contains("曠課") || text.trim() == "曠" -> "truancy" to false
            text.contains("缺席") || text.trim() == "缺" -> "absent" to false
            text.contains("遲到") || text.trim() == "遲" -> "late" to false
            else -> "other" to false
        }
    }

    /**
     * Parses BOTH real SCH_UI tables:
     * - Table 1 (學期出勤總計表): headers contain `學年期` and leave types (`公假`, `病假`, `喪假`, `事假`, `曠課`...).
     * - Table 2 (`【本學期】出勤紀錄` 逐日逐節明細表): headers contain `日期` and period names (`早讀`, `升旗`, `第一節`..`第八節`, `午休`, `降旗`).
     */
    fun parseDualTablesJson(rawJson: String, now: Long = System.currentTimeMillis()): PortalAttendanceParseResult {
        val cleaned = unwrapJsJson(rawJson)
        val root = runCatching { JSONObject(cleaned) }.getOrNull() ?: return PortalAttendanceParseResult()
        val tables = root.optJSONArray("tables") ?: return PortalAttendanceParseResult()

        val summaries = mutableListOf<SemesterAttendanceSummary>()
        val records = mutableListOf<AttendanceRecord>()
        val dedupKeys = mutableSetOf<String>()

        for (t in 0 until tables.length()) {
            val tbl = tables.optJSONObject(t) ?: continue
            val headersArr = tbl.optJSONArray("headers") ?: continue
            val rowsArr = tbl.optJSONArray("rows") ?: continue
            val headers = (0 until headersArr.length()).map { normHeader(headersArr.optString(it, "")) }

            // === Table 1: 學期出勤總計表 ===
            val isSummaryTable = headers.any { it.contains("學年期") } &&
                headers.any { it.contains("公假") || it.contains("病假") || it.contains("事假") || it.contains("曠課") }
            if (isSummaryTable) {
                fun colIndex(vararg names: String): Int = headers.indexOfFirst { h -> names.any { h == it || h.contains(it) } }
                val semCol = colIndex("學年期")
                val offCol = colIndex("公假")
                val sickCol = colIndex("病假")
                val berCol = colIndex("喪假")
                val perCol = colIndex("事假")
                val truCol = colIndex("曠課")
                val mornCol = colIndex("早讀缺席")
                val flagRCol = colIndex("升旗缺席")
                val flagLCol = colIndex("降旗缺席")
                val napCol = colIndex("午休缺席")
                val absCol = headers.indexOfFirst { it == "缺席" }
                val lateCol = colIndex("遲到")

                fun cellInt(cells: List<String>, idx: Int): Int =
                    if (idx in cells.indices) Regex("\\d+").find(cells[idx])?.value?.toIntOrNull() ?: 0 else 0

                for (r in 0 until rowsArr.length()) {
                    val rowArr = rowsArr.optJSONArray(r) ?: continue
                    val cells = (0 until rowArr.length()).map { rowArr.optString(it, "").trim() }
                    val sem = cells.getOrNull(semCol).orEmpty().trim()
                    if (sem.isEmpty() || sem.contains("學年期")) continue
                    summaries.add(
                        SemesterAttendanceSummary(
                            semester = sem,
                            officialLeave = cellInt(cells, offCol),
                            sickLeave = cellInt(cells, sickCol),
                            bereavementLeave = cellInt(cells, berCol),
                            personalLeave = cellInt(cells, perCol),
                            truancy = cellInt(cells, truCol),
                            morningAbsent = cellInt(cells, mornCol),
                            flagRaiseAbsent = cellInt(cells, flagRCol),
                            flagLowerAbsent = cellInt(cells, flagLCol),
                            napAbsent = cellInt(cells, napCol),
                            absent = cellInt(cells, absCol),
                            late = cellInt(cells, lateCol)
                        )
                    )
                }
                continue
            }

            // === Table 2: 【本學期】出勤紀錄 (逐日逐節明細表) ===
            val dateCol = headers.indexOfFirst { it.contains("日期") }
            val isDailyTable = dateCol >= 0 && headers.any {
                it.contains("早讀") || it.contains("升旗") || it.contains("第一節") || it.contains("第1節") || it.contains("午休")
            }
            if (isDailyTable) {
                for (r in 0 until rowsArr.length()) {
                    val rowArr = rowsArr.optJSONArray(r) ?: continue
                    val cells = (0 until rowArr.length()).map { rowArr.optString(it, "").trim() }
                    val isoDate = parsePortalDate(cells.getOrNull(dateCol).orEmpty()) ?: continue

                    for (c in headers.indices) {
                        if (c == dateCol) continue
                        val periodLabel = headers[c]
                        if (periodLabel.isEmpty()) continue
                        val codeCell = cells.getOrNull(c).orEmpty()
                        val (leaveType, isOfficial) = classifySingleCellCode(codeCell) ?: continue
                        val key = "$isoDate|$periodLabel|$leaveType"
                        if (!dedupKeys.add(key)) continue
                        records.add(
                            AttendanceRecord(
                                id = "pjhs_${isoDate}_${periodLabel}_$leaveType",
                                date = isoDate,
                                periods = periodLabel,
                                leaveType = leaveType,
                                isOfficialLeave = isOfficial,
                                reason = "SCH_UI：$periodLabel ($codeCell)",
                                source = "pjhs_portal",
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                }
            }
        }

        return PortalAttendanceParseResult(
            summary = summaries.lastOrNull(),
            summaries = summaries,
            records = records
        )
    }

    /** Legacy row-array parser kept for backward compatibility. */
    fun parseRowsJson(rawJson: String, now: Long = System.currentTimeMillis()): List<AttendanceRecord> {
        val cleaned = unwrapJsJson(rawJson)
        if (cleaned.startsWith("{")) {
            return parseDualTablesJson(cleaned, now).records
        }
        val arr = runCatching { JSONArray(cleaned) }.getOrNull() ?: return emptyList()
        val result = mutableListOf<AttendanceRecord>()
        for (i in 0 until arr.length()) {
            val rowObj = arr.optJSONObject(i) ?: continue
            val cellsArr = rowObj.optJSONArray("cells") ?: continue
            val cells = (0 until cellsArr.length()).map { cellsArr.optString(it, "").trim() }
            val line = cells.joinToString(" ")
            val isoDate = parsePortalDate(line) ?: continue
            val (leaveType, isOfficial) = classifyLeaveType(line)
            val periods = Regex("""第?\s*([0-9,\-~～\s]+)\s*節""").find(line)?.groupValues?.get(1)?.trim()
                ?: cells.getOrNull(1).orEmpty()
            result.add(
                AttendanceRecord(
                    id = UuidV7.generate(now + i),
                    date = isoDate,
                    periods = periods,
                    leaveType = leaveType,
                    isOfficialLeave = isOfficial,
                    reason = cells.lastOrNull().orEmpty(),
                    source = "pjhs_portal",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        return result
    }
}
