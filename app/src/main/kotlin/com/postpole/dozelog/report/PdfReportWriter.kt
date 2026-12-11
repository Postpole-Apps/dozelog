package com.postpole.dozelog.report

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.report.ReportData
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.formatLength
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.domain.units.formatWeight
import java.io.OutputStream
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Localized text for the PDF, resolved by the caller from string resources. */
data class ReportLabels(
    val title: String,
    /** "Name · 3 mo", or just the name without a birth date. */
    val subtitle: String,
    val period: String,
    val generated: String,
    val dayTable: String,
    val date: String,
    val feeds: String,
    val sleep: String,
    val bottle: String,
    val pump: String,
    val diapers: String,
    val growthTable: String,
    val weight: String,
    val length: String,
    val head: String,
    val noGrowth: String,
    val none: String,
    val footer: String,
    val page: (Int) -> String,
)

/** Draws a [ReportData] with `android.graphics.pdf.PdfDocument`: A4, one table row per day, then growth. */
object PdfReportWriter {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 40f
    private const val ROW_H = 18f

    fun write(
        data: ReportData,
        labels: ReportLabels,
        units: UnitPrefs,
        out: OutputStream,
        locale: Locale = Locale.getDefault(),
    ) {
        val doc = PdfDocument()
        try {
            Layout(doc, labels).render(data, units, locale)
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    private class Layout(private val doc: PdfDocument, private val labels: ReportLabels) {
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF000000.toInt() }
        private val bold = Paint(text).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        private val heading = Paint(bold).apply { textSize = 13f }
        private val title = Paint(bold).apply { textSize = 20f }
        private val muted = Paint(text).apply { color = 0xFF555555.toInt(); textSize = 9f }
        private val rule = Paint().apply { color = 0xFFBBBBBB.toInt(); strokeWidth = 0.5f }

        private var pageNumber = 0
        private var page: PdfDocument.Page? = null
        private var y = 0f

        private val canvas get() = page!!.canvas

        fun render(data: ReportData, units: UnitPrefs, locale: Locale) {
            val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            fun LocalDate.fmt(): String = format(dateFmt)

            newPage()
            canvas.drawText(labels.title, MARGIN, y + 16f, title)
            y += 30f
            canvas.drawText(labels.subtitle, MARGIN, y + 12f, heading)
            y += 20f
            canvas.drawText(labels.period, MARGIN, y + 10f, text)
            y += 14f
            canvas.drawText(labels.generated, MARGIN, y + 10f, muted)
            y += 26f

            val dayCols = columns(0.22f, 0.12f, 0.16f, 0.18f, 0.18f, 0.14f)
            table(
                heading = labels.dayTable,
                header = listOf(labels.date, labels.feeds, labels.sleep, labels.bottle, labels.pump, labels.diapers),
                cols = dayCols,
                rows = data.days.asReversed().map { d ->
                    listOf(
                        d.date.fmt(),
                        d.feeds.toString(),
                        formatDuration(Duration.ofMillis(d.sleepMs)),
                        d.bottleMl.volume(units, labels.none, locale),
                        d.pumpMl.volume(units, labels.none, locale),
                        d.diapers.toString(),
                    )
                },
            )

            y += 14f
            val growthCols = columns(0.28f, 0.24f, 0.24f, 0.24f)
            if (data.growth.isEmpty()) {
                ensureSpace(ROW_H * 2)
                canvas.drawText(labels.growthTable, MARGIN, y + 12f, heading)
                y += 20f
                canvas.drawText(labels.noGrowth, MARGIN, y + 10f, text)
                y += ROW_H
            } else {
                table(
                    heading = labels.growthTable,
                    header = listOf(labels.date, labels.weight, labels.length, labels.head),
                    cols = growthCols,
                    rows = data.growth.map { g ->
                        listOf(
                            g.date.fmt(),
                            g.weightG?.let { formatWeight(it, units.weight, locale) } ?: labels.none,
                            g.lengthMm?.let { formatLength(it, units.length, locale) } ?: labels.none,
                            g.headMm?.let { formatLength(it, units.length, locale) } ?: labels.none,
                        )
                    },
                )
            }
            finishPage()
        }

        /** Newest day first reads best to a doctor; the header row repeats on every page. */
        private fun table(heading: String, header: List<String>, cols: List<Float>, rows: List<List<String>>) {
            ensureSpace(ROW_H * 3)
            canvas.drawText(heading, MARGIN, y + 12f, this.heading)
            y += 20f
            headerRow(header, cols)
            rows.forEach { row ->
                if (y + ROW_H > PAGE_H - MARGIN - 20f) {
                    newPage()
                    headerRow(header, cols)
                }
                drawRow(row, cols, text)
            }
        }

        private fun headerRow(header: List<String>, cols: List<Float>) {
            drawRow(header, cols, bold)
            canvas.drawLine(MARGIN, y - 4f, PAGE_W - MARGIN, y - 4f, rule)
        }

        private fun drawRow(cells: List<String>, cols: List<Float>, paint: Paint) {
            cells.forEachIndexed { i, cell ->
                canvas.drawText(ellipsize(cell, paint, cols[i + 1] - cols[i] - 6f), cols[i], y + 12f, paint)
            }
            y += ROW_H
        }

        private fun ellipsize(s: String, paint: Paint, width: Float): String {
            if (paint.measureText(s) <= width) return s
            var n = s.length
            while (n > 1 && paint.measureText(s, 0, n) + paint.measureText("…") > width) n--
            return s.substring(0, n) + "…"
        }

        private fun ensureSpace(height: Float) {
            if (y + height > PAGE_H - MARGIN - 20f) newPage()
        }

        /** Column x positions (with a final right edge) from relative widths. */
        private fun columns(vararg weights: Float): List<Float> {
            val width = PAGE_W - 2 * MARGIN
            val total = weights.sum()
            var x = MARGIN
            return buildList {
                weights.forEach { add(x); x += width * it / total }
                add(PAGE_W - MARGIN)
            }
        }

        private fun newPage() {
            finishPage()
            pageNumber++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create())
            y = MARGIN
        }

        private fun finishPage() {
            val p = page ?: return
            val c = p.canvas
            c.drawText(labels.footer, MARGIN, PAGE_H - MARGIN + 6f, muted)
            val number = labels.page(pageNumber)
            c.drawText(number, PAGE_W - MARGIN - muted.measureText(number), PAGE_H - MARGIN + 6f, muted)
            doc.finishPage(p)
            page = null
        }
    }
}

private fun Double.volume(units: UnitPrefs, none: String, locale: Locale): String =
    if (this <= 0.0) none else formatVolume(this, units.volume, locale)
