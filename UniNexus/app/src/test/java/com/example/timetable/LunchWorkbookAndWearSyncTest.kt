package com.example.timetable

import com.example.timetable.data.LunchWorkbook
import com.example.timetable.data.chronos.WearSyncBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LunchWorkbookAndWearSyncTest {

    @Test
    fun lunchWorkbook_parsesNewlineDateHeaderAndMergedSideDishColumns() {
        val xlsxBytes = buildMinimalXlsxWithNewlineHeader()
        val sheets = LunchWorkbook.parse(xlsxBytes)
        assertEquals(1, sheets.size)
        val day = sheets[0].days.first()
        assertEquals(LocalDate.of(2026, 12, 1), day.date)
        val dishNames = day.dishes.map { it.second }
        assertTrue("Expected 主菜 BBQ雞排 in $dishNames", dishNames.contains("BBQ雞排"))
        assertTrue("Expected 副菜 番茄炒蛋 in $dishNames", dishNames.contains("番茄炒蛋"))
        assertTrue("Expected merged 副菜 蘿蔔佃煮 in $dishNames", dishNames.contains("蘿蔔佃煮"))
        assertTrue("Expected merged 副菜 有機蔬菜 in $dishNames", dishNames.contains("有機蔬菜"))
    }

    @Test
    fun wearSyncBridge_parseQuickEntry_extractsAllFieldsAndRejectsBlankContent() {
        val json = """
            {"type":"exam","subject":"數學","content":"單元考","period":3,"timestamp":1766540000000}
        """.trimIndent()
        val parsed = WearSyncBridge.parseQuickEntry(json)
        assertNotNull(parsed)
        assertEquals("exam", parsed!!.type)
        assertEquals("數學", parsed.subject)
        assertEquals("單元考", parsed.content)
        assertEquals(3, parsed.period)
        assertEquals(1766540000000L, parsed.timestamp)

        // Blank content must be rejected so watch never creates empty homework/exam rows
        assertNull(WearSyncBridge.parseQuickEntry("""{"type":"homework","subject":"英文","content":"   "}"""))
    }

    private fun buildMinimalXlsxWithNewlineHeader(): ByteArray {
        val sharedStrings = """
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>日__NL__期</t></si>
              <si><t>星期</t></si>
              <si><t>主食</t></si>
              <si><t>主菜</t></si>
              <si><t>副菜</t></si>
              <si><t>白飯</t></si>
              <si><t>BBQ雞排</t></si>
              <si><t>番茄炒蛋</t></si>
              <si><t>蘿蔔佃煮</t></si>
              <si><t>有機蔬菜</t></si>
            </sst>
        """.trimIndent().replace("__NL__", "\n")

        val workbook = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets><sheet name="萬興達葷食" sheetId="1" r:id="rId1"/></sheets>
            </workbook>
        """.trimIndent()

        val rels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
            </Relationships>
        """.trimIndent()

        val sheet1 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="3">
                  <c r="A3" t="s"><v>0</v></c>
                  <c r="B3" t="s"><v>1</v></c>
                  <c r="C3" t="s"><v>2</v></c>
                  <c r="D3" t="s"><v>3</v></c>
                  <c r="E3" t="s"><v>4</v></c>
                  <c r="F3"><v></v></c>
                  <c r="G3"><v></v></c>
                </row>
                <row r="4">
                  <c r="A4"><v>46357</v></c>
                  <c r="C4" t="s"><v>5</v></c>
                  <c r="D4" t="s"><v>6</v></c>
                  <c r="E4" t="s"><v>7</v></c>
                  <c r="F4" t="s"><v>8</v></c>
                  <c r="G4" t="s"><v>9</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, content: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(content.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put("xl/sharedStrings.xml", sharedStrings)
            put("xl/workbook.xml", workbook)
            put("xl/_rels/workbook.xml.rels", rels)
            put("xl/worksheets/sheet1.xml", sheet1)
        }
        return out.toByteArray()
    }
}
