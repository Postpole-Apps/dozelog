package com.postpole.dozelog.report

import android.content.Context
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.AgeUnit
import com.postpole.dozelog.domain.ageLabel
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.domain.report.buildReport
import com.postpole.dozelog.domain.report.reportWindow
import com.postpole.dozelog.domain.units.UnitPrefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Reads a baby's data, builds the report and writes the PDF into the cache. Nothing leaves the device. */
@Singleton
class ReportService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val babies: BabyRepository,
    private val entries: EntryRepository,
    private val growth: GrowthRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /** Writes the PDF and returns the file, or throws; the caller shows a generic failure message. */
    suspend fun generate(babyId: String, range: ReportRange): File {
        val baby = babies.observeAll().first().firstOrNull { it.id == babyId }
            ?: throw NoSuchElementException("Baby not found")
        val today = clock.instant().atZone(zone).toLocalDate()
        val window = reportWindow(range, today, zone)
        val slice = entries.observeRange(baby.id, window.start, window.end).first()
        val data = buildReport(
            baby = baby,
            entries = slice.entries,
            segments = slice.segments,
            growth = growth.observe(baby.id).first(),
            range = range,
            today = today,
            zone = zone,
        )
        val units = UnitPrefs(settings.volumeUnit.first(), settings.weightUnit.first(), settings.lengthUnit.first())
        val locale = Locale.getDefault()
        val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        val age = ageLabel(baby.birthDate, today)?.let { ageText(it.unit, it.count) }
        val labels = ReportLabels(
            title = context.getString(R.string.report_title),
            subtitle = if (age != null) context.getString(R.string.report_subtitle_age, baby.name, age) else baby.name,
            period = context.getString(
                R.string.report_period,
                data.days.first().date.format(dateFmt),
                data.days.last().date.format(dateFmt),
            ),
            generated = context.getString(R.string.report_generated, today.format(dateFmt)),
            dayTable = context.getString(R.string.report_table_days),
            date = context.getString(R.string.growth_date),
            feeds = context.getString(R.string.report_col_feeds),
            sleep = context.getString(R.string.report_col_sleep),
            bottle = context.getString(R.string.report_col_bottle),
            pump = context.getString(R.string.report_col_pump),
            diapers = context.getString(R.string.report_col_diapers),
            growthTable = context.getString(R.string.report_table_growth),
            weight = context.getString(R.string.growth_weight),
            length = context.getString(R.string.growth_length),
            head = context.getString(R.string.growth_head),
            noGrowth = context.getString(R.string.report_no_growth),
            none = context.getString(R.string.report_none),
            footer = context.getString(R.string.report_footer),
            page = { context.getString(R.string.report_page, it) },
        )
        return withContext(Dispatchers.IO) {
            val file = ReportSharer.newReportFile(context)
            try {
                file.outputStream().use { PdfReportWriter.write(data, labels, units, it, locale) }
            } catch (t: Throwable) {
                file.delete()
                throw t
            }
            file
        }
    }

    private fun ageText(unit: AgeUnit, count: Int): String {
        val plural = when (unit) {
            AgeUnit.DAYS -> R.plurals.age_days
            AgeUnit.WEEKS -> R.plurals.age_weeks
            AgeUnit.MONTHS -> R.plurals.age_months
            AgeUnit.YEARS -> R.plurals.age_years
        }
        return context.resources.getQuantityString(plural, count, count)
    }
}
