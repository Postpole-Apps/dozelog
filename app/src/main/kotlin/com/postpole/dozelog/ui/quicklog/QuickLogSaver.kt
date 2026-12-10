package com.postpole.dozelog.ui.quicklog

import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.GrowthEntry
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.Telemetry
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

const val MAX_NOTE_LENGTH = 500
const val MAX_FOOD_LENGTH = 60

/** What the Pro prompt coordinator is told after a save. */
interface QuickLogPromptHooks {
    suspend fun onEntrySaved()

    suspend fun onGrowthSaved()
}

class CoordinatorQuickLogHooks(private val coordinator: ProPromptCoordinator) : QuickLogPromptHooks {
    override suspend fun onEntrySaved() = coordinator.onEntrySaved()

    override suspend fun onGrowthSaved() = coordinator.onGrowthSaved(PromptScreen.TODAY)
}

enum class QuickLogKind { BOTTLE, DIAPER, SOLIDS, NOTE, GROWTH }

/** What a sheet hands back. Notes are raw here; the saver trims and caps them. */
sealed interface QuickLogRequest {
    val kind: QuickLogKind

    data class Diaper(val diaperKind: DiaperKind, val at: Instant, val note: String?) : QuickLogRequest {
        override val kind get() = QuickLogKind.DIAPER
    }

    data class Bottle(val content: BottleContent, val amountMl: Double, val at: Instant, val note: String?) :
        QuickLogRequest {
        override val kind get() = QuickLogKind.BOTTLE
    }

    data class Solids(
        val food: String,
        val amount: Double?,
        val unit: String?,
        val at: Instant,
        val note: String?,
    ) : QuickLogRequest {
        override val kind get() = QuickLogKind.SOLIDS
    }

    data class Note(val text: String, val at: Instant) : QuickLogRequest {
        override val kind get() = QuickLogKind.NOTE
    }

    data class Growth(
        val measuredAt: Instant,
        val weightG: Double?,
        val lengthMm: Double?,
        val headMm: Double?,
        val note: String?,
    ) : QuickLogRequest {
        override val kind get() = QuickLogKind.GROWTH
    }
}

/** The row a save created, so Undo can soft-delete it. */
data class SavedRow(val id: String, val kind: QuickLogKind)

/**
 * Writes quick-log rows through the repositories (which stamp `updatedAt` and `deviceId`), then logs
 * `entry_saved` with no params and tells the Pro prompt coordinator.
 */
class QuickLogSaver(
    private val entries: EntryRepository,
    private val growth: GrowthRepository,
    private val telemetry: Telemetry,
    private val hooks: QuickLogPromptHooks,
    private val clock: Clock,
    private val zone: ZoneId,
    private val random: Random,
) {
    suspend fun save(babyId: String, request: QuickLogRequest): SavedRow {
        val id = newId(clock, random)
        when (request) {
            is QuickLogRequest.Growth -> {
                growth.insert(growthRow(id, babyId, request))
                telemetry.log(AllowedEvent.ENTRY_SAVED)
                hooks.onGrowthSaved()
            }
            else -> {
                entries.insert(entryRow(id, babyId, request))
                telemetry.log(AllowedEvent.ENTRY_SAVED)
                hooks.onEntrySaved()
            }
        }
        return SavedRow(id, request.kind)
    }

    /** Soft-deletes the row: `deleted = 1` and a bumped `updatedAt`. */
    suspend fun undo(row: SavedRow) {
        if (row.kind == QuickLogKind.GROWTH) growth.softDelete(row.id) else entries.softDelete(row.id)
    }

    private fun entryRow(id: String, babyId: String, request: QuickLogRequest): LogEntry {
        val at = when (request) {
            is QuickLogRequest.Diaper -> request.at
            is QuickLogRequest.Bottle -> request.at
            is QuickLogRequest.Solids -> request.at
            is QuickLogRequest.Note -> request.at
            is QuickLogRequest.Growth -> error("Growth is not a log entry")
        }
        val base = LogEntry(
            id = id,
            babyId = babyId,
            type = EntryType.NOTE,
            startAt = at.toEpochMilli(),
            endAt = at.toEpochMilli(),
            zoneOffsetMin = zone.rules.getOffset(at).totalSeconds / SECONDS_PER_MINUTE,
            bottleContent = null,
            amountMl = null,
            pumpLeftMl = null,
            pumpRightMl = null,
            pumpMode = null,
            diaperKind = null,
            sleepPlace = null,
            solidsText = null,
            solidsAmount = null,
            solidsUnit = null,
            note = null,
            createdAt = clock.millis(),
            updatedAt = 0,
            deviceId = "",
        )
        return when (request) {
            is QuickLogRequest.Diaper ->
                base.copy(type = EntryType.DIAPER, diaperKind = request.diaperKind, note = cleanNote(request.note))
            is QuickLogRequest.Bottle -> base.copy(
                type = EntryType.BOTTLE,
                bottleContent = request.content,
                amountMl = request.amountMl,
                note = cleanNote(request.note),
            )
            is QuickLogRequest.Solids -> base.copy(
                type = EntryType.SOLIDS,
                solidsText = request.food.trim().take(MAX_FOOD_LENGTH),
                solidsAmount = request.amount,
                solidsUnit = request.unit.takeIf { request.amount != null },
                note = cleanNote(request.note),
            )
            is QuickLogRequest.Note -> base.copy(type = EntryType.NOTE, note = cleanNote(request.text))
            is QuickLogRequest.Growth -> error("Growth is not a log entry")
        }
    }

    private fun growthRow(id: String, babyId: String, request: QuickLogRequest.Growth) = GrowthEntry(
        id = id,
        babyId = babyId,
        measuredAt = request.measuredAt.toEpochMilli(),
        weightG = request.weightG,
        lengthMm = request.lengthMm,
        headMm = request.headMm,
        note = cleanNote(request.note),
        createdAt = clock.millis(),
        updatedAt = 0,
        deviceId = "",
    )

    private fun cleanNote(text: String?): String? = text?.trim()?.take(MAX_NOTE_LENGTH)?.takeIf { it.isNotEmpty() }

    private companion object {
        const val SECONDS_PER_MINUTE = 60
    }
}
