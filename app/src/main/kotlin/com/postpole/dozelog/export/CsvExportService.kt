package com.postpole.dozelog.export

import android.content.Context
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.export.CsvExport
import com.postpole.dozelog.domain.export.CsvFormat
import com.postpole.dozelog.domain.export.ExportLabels
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.domain.export.exportWindow
import com.postpole.dozelog.ui.today.TimeFormatProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Reads a baby's entries and writes one CSV into the cache. Nothing leaves the device until the user shares it. */
@Singleton
class CsvExportService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val babies: BabyRepository,
    private val entries: EntryRepository,
    private val settings: SettingsRepository,
    private val timeFormat: TimeFormatProvider,
    private val clock: Clock,
    private val zone: ZoneId,
) : CsvExporter {
    override suspend fun export(babyId: String, range: ExportRange): File? {
        val baby = babies.observeAll().first().firstOrNull { it.id == babyId }
            ?: throw NoSuchElementException("Baby not found")
        val today = clock.instant().atZone(zone).toLocalDate()
        val window = exportWindow(range, today, zone)
        val slice = entries.observeRange(baby.id, window?.start ?: Instant.EPOCH, window?.end ?: END_OF_TIME).first()
        val format = CsvFormat(zone, timeFormat.is24Hour(), Locale.getDefault(), settings.volumeUnit.first())
        val rows = CsvExport.rows(baby.name, slice.entries, slice.segments, window, format, labels())
        if (rows.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val file = newFile()
            try {
                file.bufferedWriter(Charsets.UTF_8).use { CsvExport.write(rows, it) }
            } catch (t: Throwable) {
                file.delete()
                throw t
            }
            file
        }
    }

    override suspend fun cleanup() {
        withContext(Dispatchers.IO) { File(context.cacheDir, DIR).deleteRecursively() }
    }

    private fun newFile(): File = File(context.cacheDir, DIR).apply { mkdirs() }.let { File(it, NAME) }

    private fun labels() = ExportLabels(
        type = { context.getString(typeRes(it)) },
        bottle = { context.getString(bottleRes(it)) },
        side = { context.getString(sideRes(it)) },
        pumpMode = {
            context.getString(
                when (it) {
                    PumpMode.LEFT -> R.string.side_left
                    PumpMode.RIGHT -> R.string.side_right
                    PumpMode.BOTH -> R.string.side_both
                },
            )
        },
        diaper = { context.getString(diaperRes(it)) },
        sleepPlace = { context.getString(sleepPlaceRes(it)) },
    )

    private fun typeRes(type: EntryType) = when (type) {
        EntryType.BREAST -> R.string.entry_type_breast
        EntryType.BOTTLE -> R.string.entry_type_bottle
        EntryType.PUMP -> R.string.entry_type_pump
        EntryType.SLEEP -> R.string.entry_type_sleep
        EntryType.DIAPER -> R.string.entry_type_diaper
        EntryType.SOLIDS -> R.string.entry_type_solids
        EntryType.NOTE -> R.string.entry_type_note
    }

    private fun bottleRes(content: BottleContent) = when (content) {
        BottleContent.FORMULA -> R.string.bottle_formula
        BottleContent.EXPRESSED -> R.string.bottle_expressed
        BottleContent.OTHER -> R.string.bottle_other
    }

    private fun sideRes(side: Side) = when (side) {
        Side.LEFT -> R.string.side_left
        Side.RIGHT -> R.string.side_right
    }

    private fun diaperRes(kind: DiaperKind) = when (kind) {
        DiaperKind.WET -> R.string.diaper_wet
        DiaperKind.DIRTY -> R.string.diaper_dirty
        DiaperKind.MIXED -> R.string.diaper_mixed
        DiaperKind.DRY -> R.string.diaper_dry
    }

    private fun sleepPlaceRes(place: SleepPlace) = when (place) {
        SleepPlace.CRIB -> R.string.sleep_place_crib
        SleepPlace.PRAM -> R.string.sleep_place_pram
        SleepPlace.CARRIER -> R.string.sleep_place_carrier
        SleepPlace.BED -> R.string.sleep_place_bed
        SleepPlace.OTHER -> R.string.sleep_place_other
    }

    companion object {
        private const val DIR = "exports"
        private const val NAME = "dozelog-export.csv"
        private val END_OF_TIME = Instant.ofEpochMilli(Long.MAX_VALUE)
        const val MIME_TYPE = "text/csv"
    }
}
