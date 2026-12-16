package com.postpole.dozelog.export

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.export.CSV_HEADER
import com.postpole.dozelog.domain.export.CsvFormat
import com.postpole.dozelog.domain.export.CsvWriter
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.domain.export.buildExportRows
import com.postpole.dozelog.domain.export.exportWindow
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.ui.today.TimeFormatProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.time.Clock
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** What an export produced. */
sealed interface ExportOutcome {
    /** Nothing in the range: no file was created. */
    data object Empty : ExportOutcome
    data class Ready(val file: File, val range: ExportRange) : ExportOutcome
}

/** The one thing the view model needs from the exporter; lets tests prove a free user never reaches it. */
interface CsvExporter {
    suspend fun export(babyId: String, range: ExportRange): ExportOutcome
    fun clearOldExports()
}

/** Reads a baby's entries and writes one CSV into the app cache. Nothing leaves the device. */
@Singleton
class ExportService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val babies: BabyRepository,
    private val entries: EntryRepository,
    private val settings: SettingsRepository,
    private val timeFormat: TimeFormatProvider,
    private val clock: Clock,
    private val zone: ZoneId,
) : CsvExporter {
    override suspend fun export(babyId: String, range: ExportRange): ExportOutcome {
        val baby = babies.observeAll().first().firstOrNull { it.id == babyId }
            ?: throw NoSuchElementException("Baby not found")
        val today = clock.instant().atZone(zone).toLocalDate()
        val window = exportWindow(range, today, zone)
        val slice = entries.observeRange(baby.id, window.start, window.end).first()
        val format = CsvFormat(
            locale = Locale.getDefault(),
            zone = zone,
            is24Hour = timeFormat.is24Hour(),
            units = UnitPrefs(settings.volumeUnit.first(), settings.weightUnit.first(), settings.lengthUnit.first()),
        )
        val rows = buildExportRows(baby.name, slice.entries, slice.segments, window, format)
        if (rows.isEmpty()) return ExportOutcome.Empty
        return withContext(Dispatchers.IO) {
            clearOldExports()
            val file = File(dir(), NAME)
            writeCsvFile(file, rows)
            ExportOutcome.Ready(file, range)
        }
    }

    /** Deletes any export left in the cache by an earlier run. */
    override fun clearOldExports() {
        dir().listFiles()?.forEach { it.delete() }
    }

    private fun dir(): File = File(context.cacheDir, DIR).apply { mkdirs() }

    private companion object {
        const val DIR = "exports"
        const val NAME = "dozelog-export.csv"
    }
}

private val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

/**
 * Streams [rows] into [file] row by row. On any failure (I/O, `SecurityException`, out of memory, cancellation)
 * the partial file is deleted and the failure is rethrown.
 */
internal fun writeCsvFile(
    file: File,
    rows: List<List<String>>,
    open: (File) -> OutputStream = { it.outputStream() },
) {
    try {
        open(file).buffered().use { out ->
            // A BOM so spreadsheets read non-ASCII names and notes as UTF-8.
            out.write(BOM)
            val writer = out.writer(Charsets.UTF_8)
            CsvWriter.writeTo(writer, CSV_HEADER, rows)
            writer.flush()
        }
    } catch (t: Throwable) {
        runCatching { file.delete() }
        throw t
    }
}

/** Shares the CSV through the system share sheet with a FileProvider URI. */
object ExportSharer {
    /** Returns false when no app can take the file; never throws for that. */
    fun share(context: Context, file: File, chooserTitle: String): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
