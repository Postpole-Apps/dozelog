package com.postpole.dozelog.domain.export

import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** T0 is 2027-01-15 08:00 UTC. */
class CsvExportTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2027, 1, 15)

    private fun format(
        volume: VolumeUnit = VolumeUnit.ML,
        is24Hour: Boolean = true,
        locale: Locale = Locale.US,
    ) = CsvFormat(locale, zone, is24Hour, UnitPrefs(volume, WeightUnit.KG, LengthUnit.CM))

    private fun rows(
        entries: List<com.postpole.dozelog.data.db.LogEntry>,
        range: ExportRange = ExportRange.ALL,
        format: CsvFormat = format(),
        segments: List<com.postpole.dozelog.data.db.BreastSegment> = emptyList(),
    ) = buildExportRows("Mia", entries, segments, exportWindow(range, today, zone), format)

    @Test fun quotesCommasQuotesAndNewlines() {
        assertEquals("plain", CsvWriter.cell("plain"))
        assertEquals("\"a,b\"", CsvWriter.cell("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", CsvWriter.cell("say \"hi\""))
        assertEquals("\"line1\nline2\"", CsvWriter.cell("line1\nline2"))
        assertEquals("\"a\r\nb\"", CsvWriter.cell("a\r\nb"))
    }

    @Test fun aNoteWithEverythingStaysOneCsvRecord() {
        val text = CsvWriter.write(listOf("note"), listOf(listOf("a, \"b\"\nc")))
        assertEquals("note\r\n\"a, \"\"b\"\"\nc\"\r\n", text)
    }

    @Test fun valuesThatLookLikeFormulasGetAQuotePrefix() {
        listOf("=SUM(A1)", "+1", "-1", "@cmd").forEach {
            assertEquals("'$it", CsvWriter.cell(it))
        }
        assertEquals("a=b", CsvWriter.cell("a=b"))
        assertEquals("", CsvWriter.cell(""))
        // A formula start that also needs quoting gets both.
        assertEquals("\"'=1,2\"", CsvWriter.cell("=1,2"))
    }

    @Test fun notesAndNamesInTheRowsAreGuarded() {
        val entry = logEntry("n1", type = EntryType.NOTE).copy(note = "=HYPERLINK(\"x\")")
        val text = CsvWriter.write(CSV_HEADER, rows(listOf(entry)))
        assertTrue(text, text.contains("\"'=HYPERLINK(\"\"x\"\")\""))
    }

    @Test fun bottleAmountUsesThePreferredUnit() {
        val entry = logEntry("b1", amountMl = 120.0).copy(bottleContent = BottleContent.FORMULA)
        val ml = rows(listOf(entry), format = format(VolumeUnit.ML)).single()
        assertEquals(listOf("Formula", "120", "ml"), ml.subList(4, 7))
        val oz = rows(listOf(entry), format = format(VolumeUnit.US_FL_OZ)).single()
        assertEquals(listOf("Formula", "4.06", "fl oz (US)"), oz.subList(4, 7))
    }

    @Test fun timeFollowsTheTwelveOrTwentyFourHourSetting() {
        val entry = logEntry("b1", amountMl = 10.0)
        assertEquals("08:00", rows(listOf(entry), format = format(is24Hour = true)).single()[1])
        assertEquals("8:00 AM", rows(listOf(entry), format = format(is24Hour = false)).single()[1])
    }

    @Test fun dateUsesTheDeviceLocale() {
        val entry = logEntry("b1", amountMl = 10.0)
        val expected = { l: Locale ->
            today.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(l))
        }
        assertEquals(expected(Locale.US), rows(listOf(entry), format = format(locale = Locale.US)).single()[0])
        assertEquals(expected(Locale.GERMANY), rows(listOf(entry), format = format(locale = Locale.GERMANY)).single()[0])
    }

    @Test fun decimalSeparatorFollowsTheLocale() {
        val entry = logEntry("b1", amountMl = 120.5)
        assertEquals("120,5", rows(listOf(entry), format = format(locale = Locale.GERMANY)).single()[5])
    }

    @Test fun softDeletedEntriesAreNeverExported() {
        val live = logEntry("live", amountMl = 50.0)
        val gone = logEntry("gone", amountMl = 60.0, deleted = true)
        val out = rows(listOf(live, gone))
        assertEquals(1, out.size)
        assertEquals("50", out.single()[5])
    }

    @Test fun deletedBreastSegmentsDoNotShowTheirSide() {
        val e = logEntry("br", type = EntryType.BREAST, startAt = T0, endAt = T0 + 10 * 60_000)
        val segs = listOf(
            segment("s1", "br", Side.LEFT, T0, T0 + 5 * 60_000),
            segment("s2", "br", Side.RIGHT, T0 + 5 * 60_000, T0 + 10 * 60_000, deleted = true),
        )
        val row = rows(listOf(e), segments = segs).single()
        assertEquals(listOf("Left", "10", "min"), row.subList(4, 7))
    }

    @Test fun rangeKeepsOnlyEntriesInsideIt() {
        val today1 = logEntry("t", startAt = T0, amountMl = 1.0)
        val sixDays = logEntry("d6", startAt = T0 - 6 * DAY, amountMl = 2.0)
        val tenDays = logEntry("d10", startAt = T0 - 10 * DAY, amountMl = 3.0)
        val all = listOf(today1, sixDays, tenDays)
        assertEquals(2, rows(all, ExportRange.D7).size)
        assertEquals(3, rows(all, ExportRange.D30).size)
        assertEquals(3, rows(all, ExportRange.ALL).size)
    }

    @Test fun anEmptyRangeHasNoRows() {
        assertTrue(rows(emptyList()).isEmpty())
        assertTrue(rows(listOf(logEntry("old", startAt = T0 - 40 * DAY)), ExportRange.D30).isEmpty())
        assertTrue(rows(listOf(logEntry("gone", deleted = true))).isEmpty())
    }

    @Test fun rowsAreOldestFirstWithTheEightColumns() {
        val a = logEntry("a", startAt = T0 - 1000, amountMl = 1.0)
        val b = logEntry("b", startAt = T0, amountMl = 2.0)
        val out = rows(listOf(b, a))
        assertEquals(listOf("1", "2"), out.map { it[5] })
        assertTrue(out.all { it.size == CSV_HEADER.size })
        assertEquals(listOf("date", "time", "baby", "type", "detail", "amount", "unit", "note"), CSV_HEADER)
        assertEquals("Mia", out.first()[2])
        assertEquals("Bottle", out.first()[3])
    }
}
