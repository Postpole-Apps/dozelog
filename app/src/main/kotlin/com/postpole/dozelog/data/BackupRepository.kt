package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.BackupDao
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/** Why a restore changed nothing. */
enum class RestoreFailure { UNREADABLE, TOO_LARGE, INVALID, WRONG_APP, NEWER_FORMAT, WRITE_FAILED }

/**
 * What restoring a file would add, from the same parse as the restore. Baby names are for the screen only:
 * never log or report them. [latestChangeAt] is the newest `updatedAt` in the file (the format has no save date).
 */
data class BackupPreview(
    val babyNames: List<String>,
    val entries: Int,
    val growth: Int,
    val firstEntryDay: LocalDate?,
    val lastEntryDay: LocalDate?,
    val latestChangeAt: Long?,
    val activeBabiesNow: Int,
    val activeBabiesAfter: Int,
)

sealed interface PreviewResult {
    data class Ready(val preview: BackupPreview) : PreviewResult
    data class Failed(val reason: RestoreFailure) : PreviewResult
}

sealed interface RestoreResult {
    /** [babies], [entries], [segments] and [growth] count the rows in the file (merged or skipped as older). */
    data class Success(val babies: Int, val entries: Int, val segments: Int, val growth: Int) : RestoreResult
    data class Failed(val reason: RestoreFailure) : RestoreResult
}

/**
 * Versioned JSON backup of babies, log entries, breast segments, growth entries (soft-deleted rows
 * included, so sync fields stay consistent) and the unit/theme settings. No Room schema change.
 *
 * Restore parses and validates the whole file before it writes anything, then merges by id inside one
 * transaction: the row with the newer `updatedAt` wins, and a tie keeps the row already on the device.
 */
@Singleton
class BackupRepository @Inject constructor(
    private val backupDao: BackupDao,
    private val babyDao: BabyDao,
    private val entryDao: LogEntryDao,
    private val segmentDao: BreastSegmentDao,
    private val growthDao: GrowthDao,
    private val transactor: Transactor,
    private val settings: SettingsRepository,
) {
    /** Writes the backup to [out]. The caller closes it. */
    suspend fun export(out: OutputStream) {
        val (babies, entries, segments, growth) = transactor.inTransaction {
            Snapshot(backupDao.allBabies(), backupDao.allEntries(), backupDao.allSegments(), backupDao.allGrowth())
        }
        // Same document and key order as before, written row by row instead of as one big string.
        val w = out.bufferedWriter(Charsets.UTF_8)
        w.write("{\"formatVersion\":$FORMAT_VERSION,\"appId\":${JSONObject.quote(APP_ID)},\"settings\":")
        w.write(settingsJson().toString())
        writeArray(w, "babies", babies) { it.toJson() }
        writeArray(w, "entries", entries) { it.toJson() }
        writeArray(w, "segments", segments) { it.toJson() }
        writeArray(w, "growth", growth) { it.toJson() }
        w.write("}")
        w.flush()
    }

    private fun <T> writeArray(w: java.io.Writer, key: String, rows: List<T>, json: (T) -> JSONObject) {
        w.write(",\"$key\":[")
        rows.forEachIndexed { i, row ->
            if (i > 0) w.write(",")
            w.write(json(row).toString())
        }
        w.write("]")
    }

    /**
     * Validates [input] completely, then merges it. A failure changes nothing. Unexpected failures are passed to
     * [onError] (the caller reports them without free text); expected rejections of a bad file are not.
     */
    suspend fun restore(input: InputStream, onError: (Throwable) -> Unit = {}): RestoreResult {
        val parsed = when (val read = read(input, onError)) {
            is Read.Bad -> return RestoreResult.Failed(read.reason)
            is Read.Ok -> read.parsed
        }

        try {
            transactor.inTransaction { merge(parsed) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The transaction rolled back; nothing was written. No message: it could carry user data.
            onError(e)
            return RestoreResult.Failed(RestoreFailure.WRITE_FAILED)
        }
        try {
            applySettings(parsed.settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The data is merged; only the unit/theme preferences could not be saved.
            onError(e)
        }
        return RestoreResult.Success(parsed.babies.size, parsed.entries.size, parsed.segments.size, parsed.growth.size)
    }

    /**
     * Reads and validates [input] exactly as [restore] does, but writes nothing. The result says what a restore
     * of this file would add. Rows marked deleted are not counted.
     */
    suspend fun preview(input: InputStream, onError: (Throwable) -> Unit = {}): PreviewResult {
        val parsed = when (val read = read(input, onError)) {
            is Read.Bad -> return PreviewResult.Failed(read.reason)
            is Read.Ok -> read.parsed
        }
        val local = backupDao.allBabies()
        val localById = local.associateBy { it.id }
        val after = HashMap(localById)
        for (row in parsed.babies) {
            val mine = localById[row.id]
            if (mine == null || row.updatedAt > mine.updatedAt) after[row.id] = row
        }
        val entries = parsed.entries.filter { !it.deleted }
        val days = entries.map { it.localDay() }
        val latest = (
            parsed.babies.map { it.updatedAt } + parsed.entries.map { it.updatedAt } +
                parsed.segments.map { it.updatedAt } + parsed.growth.map { it.updatedAt }
            ).maxOrNull()
        return PreviewResult.Ready(
            BackupPreview(
                babyNames = parsed.babies.filter { !it.deleted }.map { it.name },
                entries = entries.size,
                growth = parsed.growth.count { !it.deleted },
                firstEntryDay = days.minOrNull(),
                lastEntryDay = days.maxOrNull(),
                latestChangeAt = latest,
                activeBabiesNow = local.count { !it.archived && !it.deleted },
                activeBabiesAfter = after.values.count { !it.archived && !it.deleted },
            ),
        )
    }

    private fun LogEntry.localDay(): LocalDate {
        val offset = ZoneOffset.ofTotalSeconds(zoneOffsetMin.coerceIn(-MAX_OFFSET_MIN, MAX_OFFSET_MIN) * 60)
        return Instant.ofEpochMilli(startAt).atOffset(offset).toLocalDate()
    }

    private sealed interface Read {
        class Ok(val parsed: Parsed) : Read
        class Bad(val reason: RestoreFailure) : Read
    }

    /** The one reader behind both [restore] and [preview]: size limit, UTF-8 text, parse and validate. */
    private fun read(input: InputStream, onError: (Throwable) -> Unit): Read {
        // The text is read once (no separate byte array), so a large valid file is not held twice.
        val text = try {
            readLimited(input)
        } catch (e: IOException) {
            onError(e)
            return Read.Bad(RestoreFailure.UNREADABLE)
        } catch (e: SecurityException) {
            onError(e)
            return Read.Bad(RestoreFailure.UNREADABLE)
        } catch (e: OutOfMemoryError) {
            onError(e)
            return Read.Bad(RestoreFailure.TOO_LARGE)
        } ?: return Read.Bad(RestoreFailure.TOO_LARGE)

        return try {
            Read.Ok(parse(text))
        } catch (e: BackupRejected) {
            Read.Bad(e.reason)
        } catch (_: JSONException) {
            Read.Bad(RestoreFailure.INVALID)
        } catch (e: OutOfMemoryError) {
            onError(e)
            Read.Bad(RestoreFailure.TOO_LARGE)
        }
    }

    private suspend fun merge(b: Parsed) {
        for (row in b.babies) {
            val local = babyDao.getById(row.id)
            if (local == null) babyDao.insert(row) else if (row.updatedAt > local.updatedAt) babyDao.update(row)
        }
        for (row in b.entries) {
            val local = entryDao.getById(row.id)
            if (local == null) entryDao.insert(row) else if (row.updatedAt > local.updatedAt) entryDao.update(row)
        }
        for (row in b.segments) {
            val local = segmentDao.getById(row.id)
            if (local == null) segmentDao.insert(row) else if (row.updatedAt > local.updatedAt) segmentDao.update(row)
        }
        for (row in b.growth) {
            val local = growthDao.getById(row.id)
            if (local == null) growthDao.insert(row) else if (row.updatedAt > local.updatedAt) growthDao.update(row)
        }
    }

    private suspend fun settingsJson(): JSONObject = JSONObject()
        .put("volumeUnit", settings.volumeUnit.first().name)
        .put("weightUnit", settings.weightUnit.first().name)
        .put("lengthUnit", settings.lengthUnit.first().name)
        .put("themeMode", settings.themeMode.first().name)
        .put("dynamicColor", settings.dynamicColor.first())
        .put("defaultCurrency", settings.defaultCurrency.first())

    private suspend fun applySettings(s: ParsedSettings) {
        if (s.volume != null || s.weight != null || s.length != null) {
            settings.setUnits(
                UnitPrefs(
                    volume = s.volume ?: settings.volumeUnit.first(),
                    weight = s.weight ?: settings.weightUnit.first(),
                    length = s.length ?: settings.lengthUnit.first(),
                ),
            )
        }
        s.theme?.let { settings.setThemeMode(it) }
        s.dynamicColor?.let { settings.setDynamicColor(it) }
        s.currency?.let { settings.setDefaultCurrency(it) }
    }

    // ---- reading ----

    /** The UTF-8 text of [input], or null when it holds more than [MAX_BYTES] bytes. */
    private fun readLimited(input: InputStream): String? {
        val counted = LimitedInputStream(input, MAX_BYTES)
        val text = StringBuilder()
        val reader = counted.reader(Charsets.UTF_8)
        val buf = CharArray(32 * 1024)
        try {
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                text.append(buf, 0, n)
            }
        } catch (_: TooLarge) {
            return null
        }
        return text.toString()
    }

    private class TooLarge : RuntimeException()

    /** Fails with [TooLarge] as soon as more than [limit] bytes have been read. */
    private class LimitedInputStream(private val source: InputStream, private val limit: Long) : InputStream() {
        private var total = 0L

        override fun read(): Int {
            val b = source.read()
            if (b >= 0) count(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = source.read(b, off, len)
            if (n > 0) count(n)
            return n
        }

        private fun count(n: Int) {
            total += n
            if (total > limit) throw TooLarge()
        }
    }

    private class BackupRejected(val reason: RestoreFailure) : Exception()

    private class ParsedSettings(
        val volume: VolumeUnit?,
        val weight: WeightUnit?,
        val length: LengthUnit?,
        val theme: ThemeMode?,
        val dynamicColor: Boolean?,
        val currency: String?,
    )

    private class Parsed(
        val babies: List<Baby>,
        val entries: List<LogEntry>,
        val segments: List<BreastSegment>,
        val growth: List<GrowthEntry>,
        val settings: ParsedSettings,
    )

    private data class Snapshot(
        val babies: List<Baby>,
        val entries: List<LogEntry>,
        val segments: List<BreastSegment>,
        val growth: List<GrowthEntry>,
    )

    private fun invalid(): Nothing = throw BackupRejected(RestoreFailure.INVALID)

    private fun parse(text: String): Parsed {
        val root = JSONObject(text)
        if (root.opt("appId") != APP_ID) throw BackupRejected(RestoreFailure.WRONG_APP)
        val version = (root.opt("formatVersion") as? Number)?.toLong() ?: invalid()
        if (version > FORMAT_VERSION) throw BackupRejected(RestoreFailure.NEWER_FORMAT)
        if (version < 1) invalid()

        val babies = objects(root, "babies").map(::babyFrom)
        val entries = objects(root, "entries").map(::entryFrom)
        val segments = objects(root, "segments").map(::segmentFrom)
        val growth = objects(root, "growth").map(::growthFrom)

        // Ids are unique per table, and every child names a parent that is in the file.
        listOf(babies.map { it.id }, entries.map { it.id }, segments.map { it.id }, growth.map { it.id })
            .forEach { ids -> if (ids.toSet().size != ids.size) invalid() }
        val babyIds = babies.mapTo(HashSet()) { it.id }
        val entryIds = entries.mapTo(HashSet()) { it.id }
        if (entries.any { it.babyId !in babyIds }) invalid()
        if (growth.any { it.babyId !in babyIds }) invalid()
        if (segments.any { it.entryId !in entryIds }) invalid()

        return Parsed(babies, entries, segments, growth, settingsFrom(root.opt("settings")))
    }

    private fun objects(root: JSONObject, key: String): List<JSONObject> {
        val array = root.opt(key) as? JSONArray ?: invalid()
        return List(array.length()) { array.opt(it) as? JSONObject ?: invalid() }
    }

    private fun settingsFrom(value: Any?): ParsedSettings {
        val o = value as? JSONObject ?: invalid()
        return ParsedSettings(
            volume = enumOrNull<VolumeUnit>(o, "volumeUnit"),
            weight = enumOrNull<WeightUnit>(o, "weightUnit"),
            length = enumOrNull<LengthUnit>(o, "lengthUnit"),
            theme = enumOrNull<ThemeMode>(o, "themeMode"),
            dynamicColor = if (o.has("dynamicColor")) o.opt("dynamicColor") as? Boolean ?: invalid() else null,
            currency = optString(o, "defaultCurrency")?.also { if (!CURRENCY.matches(it)) invalid() },
        )
    }

    private fun babyFrom(o: JSONObject) = Baby(
        id = string(o, "id"),
        name = string(o, "name"),
        birthDate = optString(o, "birthDate")?.let {
            try {
                LocalDate.parse(it)
            } catch (_: DateTimeParseException) {
                invalid()
            }
        },
        colorTag = int(o, "colorTag"),
        archived = bool(o, "archived"),
        createdAt = long(o, "createdAt"),
        updatedAt = long(o, "updatedAt"),
        deviceId = string(o, "deviceId"),
        deleted = bool(o, "deleted"),
    )

    private fun entryFrom(o: JSONObject) = LogEntry(
        id = string(o, "id"),
        babyId = string(o, "babyId"),
        type = enumReq<EntryType>(o, "type"),
        startAt = long(o, "startAt"),
        endAt = optLong(o, "endAt"),
        zoneOffsetMin = int(o, "zoneOffsetMin"),
        bottleContent = enumOrNull<BottleContent>(o, "bottleContent"),
        amountMl = optDouble(o, "amountMl"),
        pumpLeftMl = optDouble(o, "pumpLeftMl"),
        pumpRightMl = optDouble(o, "pumpRightMl"),
        pumpMode = enumOrNull<PumpMode>(o, "pumpMode"),
        diaperKind = enumOrNull<DiaperKind>(o, "diaperKind"),
        sleepPlace = enumOrNull<SleepPlace>(o, "sleepPlace"),
        solidsText = optString(o, "solidsText"),
        solidsAmount = optDouble(o, "solidsAmount"),
        solidsUnit = optString(o, "solidsUnit"),
        note = optString(o, "note"),
        pausedMs = long(o, "pausedMs"),
        createdAt = long(o, "createdAt"),
        updatedAt = long(o, "updatedAt"),
        deviceId = string(o, "deviceId"),
        deleted = bool(o, "deleted"),
    )

    private fun segmentFrom(o: JSONObject) = BreastSegment(
        id = string(o, "id"),
        entryId = string(o, "entryId"),
        side = enumReq<Side>(o, "side"),
        startAt = long(o, "startAt"),
        endAt = optLong(o, "endAt"),
        createdAt = long(o, "createdAt"),
        updatedAt = long(o, "updatedAt"),
        deviceId = string(o, "deviceId"),
        deleted = bool(o, "deleted"),
    )

    private fun growthFrom(o: JSONObject) = GrowthEntry(
        id = string(o, "id"),
        babyId = string(o, "babyId"),
        measuredAt = long(o, "measuredAt"),
        weightG = optDouble(o, "weightG"),
        lengthMm = optDouble(o, "lengthMm"),
        headMm = optDouble(o, "headMm"),
        note = optString(o, "note"),
        createdAt = long(o, "createdAt"),
        updatedAt = long(o, "updatedAt"),
        deviceId = string(o, "deviceId"),
        deleted = bool(o, "deleted"),
    )

    // A missing or JSON-null key reads as "absent"; a present key of the wrong type is invalid.
    private fun present(o: JSONObject, key: String): Any? = o.opt(key)?.takeIf { it != JSONObject.NULL }

    private fun string(o: JSONObject, key: String): String =
        (present(o, key) as? String)?.takeIf { it.isNotEmpty() } ?: invalid()

    private fun optString(o: JSONObject, key: String): String? =
        present(o, key)?.let { it as? String ?: invalid() }

    private fun long(o: JSONObject, key: String): Long = optLong(o, key) ?: invalid()

    private fun optLong(o: JSONObject, key: String): Long? = present(o, key)?.let {
        val n = it as? Number ?: invalid()
        if (n is Double || n is Float) invalid()
        n.toLong()
    }

    private fun int(o: JSONObject, key: String): Int {
        val v = long(o, key)
        if (v < Int.MIN_VALUE || v > Int.MAX_VALUE) invalid()
        return v.toInt()
    }

    private fun optDouble(o: JSONObject, key: String): Double? = present(o, key)?.let {
        val n = it as? Number ?: invalid()
        n.toDouble().also { d -> if (d.isNaN() || d.isInfinite()) invalid() }
    }

    private fun bool(o: JSONObject, key: String): Boolean =
        if (o.has(key)) present(o, key) as? Boolean ?: invalid() else false

    private inline fun <reified E : Enum<E>> enumOrNull(o: JSONObject, key: String): E? =
        optString(o, key)?.let { name -> enumValues<E>().firstOrNull { it.name == name } ?: invalid() }

    private inline fun <reified E : Enum<E>> enumReq(o: JSONObject, key: String): E =
        enumOrNull<E>(o, key) ?: invalid()

    // ---- writing ----

    private fun JSONObject.putOpt2(key: String, value: Any?): JSONObject = apply { if (value != null) put(key, value) }

    private fun Baby.toJson() = JSONObject()
        .put("id", id).put("name", name).putOpt2("birthDate", birthDate?.toString())
        .put("colorTag", colorTag).put("archived", archived)
        .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId).put("deleted", deleted)

    private fun LogEntry.toJson() = JSONObject()
        .put("id", id).put("babyId", babyId).put("type", type.name)
        .put("startAt", startAt).putOpt2("endAt", endAt).put("zoneOffsetMin", zoneOffsetMin)
        .putOpt2("bottleContent", bottleContent?.name).putOpt2("amountMl", amountMl)
        .putOpt2("pumpLeftMl", pumpLeftMl).putOpt2("pumpRightMl", pumpRightMl).putOpt2("pumpMode", pumpMode?.name)
        .putOpt2("diaperKind", diaperKind?.name).putOpt2("sleepPlace", sleepPlace?.name)
        .putOpt2("solidsText", solidsText).putOpt2("solidsAmount", solidsAmount).putOpt2("solidsUnit", solidsUnit)
        .putOpt2("note", note).put("pausedMs", pausedMs)
        .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId).put("deleted", deleted)

    private fun BreastSegment.toJson() = JSONObject()
        .put("id", id).put("entryId", entryId).put("side", side.name)
        .put("startAt", startAt).putOpt2("endAt", endAt)
        .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId).put("deleted", deleted)

    private fun GrowthEntry.toJson() = JSONObject()
        .put("id", id).put("babyId", babyId).put("measuredAt", measuredAt)
        .putOpt2("weightG", weightG).putOpt2("lengthMm", lengthMm).putOpt2("headMm", headMm).putOpt2("note", note)
        .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId).put("deleted", deleted)

    companion object {
        const val FORMAT_VERSION = 1
        const val APP_ID = "com.postpole.dozelog"
        const val MAX_BYTES = 20L * 1024 * 1024
        private const val MAX_OFFSET_MIN = 18 * 60
        const val MIME_TYPE = "application/json"
        private val CURRENCY = Regex("[A-Z]{3}")
    }
}
