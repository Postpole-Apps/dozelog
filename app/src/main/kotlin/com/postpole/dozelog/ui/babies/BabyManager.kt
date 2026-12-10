package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.ads.ProPromptCoordinator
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

/** Active babies (not archived, not deleted) a free user may have. */
const val FREE_ACTIVE_BABIES = 2

/** What the edit sheet hands back. [id] is null for a new baby; [name] is already resolved. */
data class BabyDraft(
    val id: String?,
    val name: String,
    val birthDate: LocalDate?,
    val colorTag: Int,
    val archived: Boolean,
)

sealed interface SaveResult {
    data object Saved : SaveResult

    /** A free user would have a 3rd active baby: nothing was written; show the free-limit sheet. */
    data object LimitReached : SaveResult
}

/** The two things the Pro prompt coordinator is told about babies. */
interface BabyPromptHooks {
    suspend fun onBabyCountChanged(old: Int, new: Int)

    suspend fun onHardGateShown()
}

class CoordinatorHooks(private val coordinator: ProPromptCoordinator) : BabyPromptHooks {
    override suspend fun onBabyCountChanged(old: Int, new: Int) = coordinator.onBabyCountChanged(old, new)

    override suspend fun onHardGateShown() = coordinator.onHardGateShown()
}

/** Add, edit, archive and delete babies, with the free cap of [FREE_ACTIVE_BABIES] active babies. */
class BabyManager(
    private val babies: BabyRepository,
    private val isPro: () -> Boolean,
    private val telemetry: Telemetry,
    private val hooks: BabyPromptHooks,
    private val clock: Clock,
    private val random: Random,
) {
    suspend fun save(draft: BabyDraft): SaveResult {
        val all = babies.observeAll().first()
        val existing = draft.id?.let { id -> all.firstOrNull { it.id == id } }
        if (draft.id != null && existing == null) return SaveResult.Saved // Deleted meanwhile.
        val before = all.count { !it.archived }
        val becomesActive = !draft.archived && (existing == null || existing.archived)
        if (becomesActive && !isPro() && before >= FREE_ACTIVE_BABIES) {
            telemetry.log(AllowedEvent.FREE_LIMIT_HIT, mapOf(AllowedParam.LIMIT to LimitParam.BABIES))
            hooks.onHardGateShown()
            return SaveResult.LimitReached
        }
        if (existing == null) {
            babies.add(
                Baby(
                    id = newId(clock, random),
                    name = draft.name,
                    birthDate = draft.birthDate,
                    colorTag = draft.colorTag,
                    archived = draft.archived,
                    createdAt = clock.millis(),
                    updatedAt = 0,
                    deviceId = "",
                ),
            )
        } else {
            babies.update(
                existing.copy(
                    name = draft.name,
                    birthDate = draft.birthDate,
                    colorTag = draft.colorTag,
                    archived = draft.archived,
                ),
            )
        }
        val after = before + (if (becomesActive) 1 else 0) - (if (existing != null && !existing.archived && draft.archived) 1 else 0)
        notify(before, after)
        return SaveResult.Saved
    }

    /** Archives [archiveId] to make room, then retries [draft]. */
    suspend fun archiveAndRetry(archiveId: String, draft: BabyDraft): SaveResult {
        val all = babies.observeAll().first()
        val target = all.firstOrNull { it.id == archiveId && !it.archived }
        if (target != null) {
            val before = all.count { !it.archived }
            babies.archive(archiveId)
            notify(before, before - 1)
        }
        return save(draft)
    }

    /** Soft-deletes the baby with all their rows. Returns the baby, or null if there was nothing to delete. */
    suspend fun delete(id: String): Baby? {
        val all = babies.observeAll().first()
        val target = all.firstOrNull { it.id == id } ?: return null
        val before = all.count { !it.archived }
        babies.softDelete(id)
        if (!target.archived) notify(before, before - 1)
        return target
    }

    suspend fun undoDelete(id: String) = babies.undoDelete(id)

    private suspend fun notify(old: Int, new: Int) {
        if (old != new) hooks.onBabyCountChanged(old, new)
    }
}
