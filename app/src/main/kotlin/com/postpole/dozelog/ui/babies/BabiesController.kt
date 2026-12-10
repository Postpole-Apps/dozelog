package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.ads.BabyPromptHooks
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.LimitParam
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate
import kotlin.random.Random

/** Free plan: this many active (not archived, not deleted) babies. */
const val FREE_ACTIVE_BABIES = 2

/** What the edit sheet hands back. [id] is null for a new baby. */
data class BabyDraft(
    val id: String?,
    val name: String,
    val birthDate: LocalDate?,
    val colorTag: Int,
    val archived: Boolean,
)

enum class SaveResult { SAVED, LIMIT_HIT }

/** Delete is enabled only when the trimmed input equals the name, ignoring case. */
fun deleteConfirmed(name: String, typed: String): Boolean = typed.trim().equals(name.trim(), ignoreCase = true)

/**
 * The Babies rules: the free cap, the hard-gate signals and the baby-count hooks. Pro status comes
 * from [isPro] at the moment of each save.
 */
class BabiesController(
    private val babies: BabyRepository,
    private val hooks: BabyPromptHooks,
    private val telemetry: Telemetry,
    private val isPro: () -> Boolean,
    private val clock: Clock,
    private val random: Random,
    private val defaultName: String,
) {
    /** Adds or updates. Over the free cap it saves nothing and returns [SaveResult.LIMIT_HIT]. */
    suspend fun save(draft: BabyDraft): SaveResult {
        val before = babies.observeActive().first().size
        val existing = draft.id?.let { id -> babies.observeAll().first().firstOrNull { it.id == id } }
        val becomesActive = !draft.archived && (existing == null || existing.archived)
        if (becomesActive && !isPro() && before >= FREE_ACTIVE_BABIES) {
            telemetry.log(AllowedEvent.FREE_LIMIT_HIT, mapOf(AllowedParam.LIMIT to LimitParam.BABIES))
            hooks.onHardGateShown()
            return SaveResult.LIMIT_HIT
        }
        val name = draft.name.trim().ifBlank { defaultName }
        if (existing == null) {
            val now = clock.millis()
            babies.add(
                Baby(
                    id = newId(clock, random),
                    name = name,
                    birthDate = draft.birthDate,
                    colorTag = draft.colorTag,
                    archived = draft.archived,
                    createdAt = now,
                    updatedAt = now,
                    deviceId = "",
                ),
            )
        } else {
            babies.update(
                existing.copy(
                    name = name,
                    birthDate = draft.birthDate,
                    colorTag = draft.colorTag,
                    archived = draft.archived,
                ),
            )
        }
        notifyCount(before)
        return SaveResult.SAVED
    }

    /** Archives [archiveId] to make room, then retries [draft]. */
    suspend fun archiveThenSave(archiveId: String, draft: BabyDraft): SaveResult {
        val before = babies.observeActive().first().size
        babies.archive(archiveId)
        notifyCount(before)
        return save(draft)
    }

    /** Soft-deletes the baby and its rows. Returns false if there is no such baby. */
    suspend fun delete(id: String): Boolean {
        val target = babies.observeAll().first().firstOrNull { it.id == id } ?: return false
        val before = babies.observeActive().first().size
        babies.softDelete(target.id)
        notifyCount(before)
        return true
    }

    suspend fun undoDelete(id: String) {
        val before = babies.observeActive().first().size
        babies.undoDelete(id)
        notifyCount(before)
    }

    private suspend fun notifyCount(before: Int) {
        val after = babies.observeActive().first().size
        if (after != before) hooks.onBabyCountChanged(before, after)
    }
}
