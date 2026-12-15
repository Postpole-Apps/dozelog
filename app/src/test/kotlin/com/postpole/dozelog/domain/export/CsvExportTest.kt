package com.postpole.dozelog.domain.export

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.domain.units.ML_PER_US_FL_OZ
import com.postpole.dozelog.domain.units.VolumeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class CsvExportTest {
    private val utc = ZoneId.of("UTC")
    private val labels = ExportLabels(
        type = { it.name.lowercase() },
        bottle = { it.name.lowercase() },
        side = { it.name.lowercase() },
        pumpMode = { it.name.lowercase() },
        diaper = { it.name.lowercase() },
        sleepPlace = { it.name.lowercase() },
    )

    private fun at(local: String): Long = LocalDateTime.parse(local).atZone(utc).toInstant().toEpochMilli()

    private fun format(
        is24Hour: Boolean = true,
        locale: Locale = Locale.US,
        volume: VolumeUnit = VolumeUnit.ML,
    ) = CsvFormat(utc, is24Hour, locale, volume)

    private fun rows(
        entries: List<LogEntry>,
        format: CsvFormat = format(),
        window: com.postpole.dozelog.domain.totals.TimeRange? = null,
        segments: List<com.postpole.dozelog.data.db.BreastSegment> = emptyList(),
    ) = CsvExport.rows("Robin", entries, segments, window, format, labels)

    private fun csv(rows: List<List<String>>): String = StringBuilder().also { CsvExport.write(rows, it) }.toString()

    private fun bottle(id: String, local: String, ml: Double?, note: String? = null) =
        logEntry(id, type = EntryType.BOTTLE, startAt = at(local), endAt = at(local), amountMl = ml)
            .copy(bottleContent = BottleContent.FORMULA, note = note)

    @Test
    fun headerAndOneRowPerEntryWithTheEightColumns() {
        val text = csv(rows(listOf(bottle("b", "2026-06-09T08:05", 120.0, note = "ok"))))
        assertEquals(
            0xFEFF.toChar() + "date,time,baby,type,detail,amount,unit,note\r\n6/9/26,08:05,Robin,bottle,formula,120,ml,ok\r\n",
            text,
        )
    }

    @Test
    fun fieldsWithCommasQuotesAndNewlinesAreQuoted() {
        val text = csv(rows(listOf(bottle("b", "2026-06-09T08:05", 90.0, note = "said \"hi\", then\nslept\r\nwell"))))
        assertTrue(text, text.endsWith(",\"said \"\"hi\"\", then\nslept\r\nwell\"\r\n"))
    }

    @Test
    fun quoteLeavesPlainFieldsAlone() {
        assertEquals("plain text", CsvExport.quote("plain text"))
        assertEquals("\"a,b\"", CsvExport.quote("a,b"))
    }

    @Test
    fun formulaStartsGetAnApostropheOnEveryTextColumn() {
        listOf("=1+1", "+1", "-1", "@SUM(A1)").forEach { bad ->
            assertEquals("'$bad", CsvExport.safe(bad))
        }
        assertEquals("safe=ok", CsvExport.safe("safe=ok"))
        assertEquals("", CsvExport.safe(""))
        val entry = bottle("b", "2026-06-09T08:05", 90.0, note = "=HYPERLINK(\"http://x\")")
        val row = CsvExport.rows("@Robin", listOf(entry), emptyList(), null, format(), labels).single()
        val text = csv(listOf(row))
        assertTrue(text, text.contains(",'@Robin,"))
        assertTrue(text, text.contains(",\"'=HYPERLINK(\"\"http://x\"\")\"\r\n"))
    }

    @Test
    fun amountsUseThePreferredVolumeUnit() {
        val entry = bottle("b", "2026-06-09T08:05", ML_PER_US_FL_OZ * 4.5)
        val ml = rows(listOf(entry), format(volume = VolumeUnit.ML)).single()
        val oz = rows(listOf(entry), format(volume = VolumeUnit.US_FL_OZ)).single()
        assertEquals(listOf("133.08", "ml"), ml.subList(5, 7))
        assertEquals(listOf("4.5", "fl oz (US)"), oz.subList(5, 7))
    }

    @Test
    fun amountsUseTheLocaleDecimalSeparator() {
        val entry = bottle("b", "2026-06-09T08:05", 120.5)
        assertEquals("120,5", rows(listOf(entry), format(locale = Locale.GERMANY)).single()[5])
    }

    @Test
    fun timesFollowThe12Or24HourSetting() {
        val entry = bottle("b", "2026-06-09T20:07", 100.0)
        assertEquals("20:07", rows(listOf(entry), format(is24Hour = true)).single()[1])
        assertEquals("8:07 PM", rows(listOf(entry), format(is24Hour = false)).single()[1])
    }

    @Test
    fun datesFollowTheDeviceLocale() {
        val entry = bottle("b", "2026-06-09T08:00", 100.0)
        assertEquals("6/9/26", rows(listOf(entry), format(locale = Locale.US)).single()[0])
        assertEquals("09.06.26", rows(listOf(entry), format(locale = Locale.GERMANY)).single()[0])
    }

    @Test
    fun softDeletedEntriesAreNeverExported() {
        val kept = bottle("kept", "2026-06-09T08:00", 100.0)
        val gone = bottle("gone", "2026-06-09T09:00", 100.0).copy(deleted = true)
        val result = rows(listOf(gone, kept))
        assertEquals(1, result.size)
        assertEquals("08:00", result.single()[1])
    }

    @Test
    fun softDeletedBreastSegmentsAreLeftOut() {
        val feed = logEntry("f", type = EntryType.BREAST, startAt = at("2026-06-09T08:00"), endAt = at("2026-06-09T08:15"))
        val segments = listOf(
            segment("s1", "f", Side.LEFT, at("2026-06-09T08:00"), at("2026-06-09T08:10")),
            segment("s2", "f", Side.RIGHT, at("2026-06-09T08:10"), at("2026-06-09T08:15"), deleted = true),
        )
        assertEquals("left 10m", rows(listOf(feed), segments = segments).single()[4])
    }

    @Test
    fun onlyEntriesStartingInsideTheWindowAreExported() {
        val today = LocalDate.parse("2026-06-10")
        val window = exportWindow(ExportRange.D7, today, utc)
        val entries = listOf(
            bottle("old", "2026-06-03T23:59", 50.0),
            bottle("first", "2026-06-04T00:00", 60.0),
            bottle("last", "2026-06-10T23:59", 70.0),
            bottle("future", "2026-06-11T00:00", 80.0),
        )
        assertEquals(listOf("60", "70"), rows(entries, window = window).map { it[5] })
        assertEquals(4, rows(entries, window = exportWindow(ExportRange.ALL, today, utc)).size)
    }

    @Test
    fun emptyInputGivesNoRows() {
        assertTrue(rows(emptyList()).isEmpty())
        assertTrue(rows(listOf(bottle("gone", "2026-06-09T08:00", 100.0).copy(deleted = true))).isEmpty())
    }

    @Test
    fun sleepShowsPlaceAndDurationWithoutAnAmount() {
        val sleep = logEntry("s", type = EntryType.SLEEP, startAt = at("2026-06-09T13:00"), endAt = at("2026-06-09T13:00") + 150 * MIN)
            .copy(sleepPlace = com.postpole.dozelog.data.db.SleepPlace.CRIB)
        val row = rows(listOf(sleep)).single()
        assertEquals(listOf("sleep", "crib; 2h 30m", "", ""), row.subList(3, 7))
    }
}
