package com.postpole.dozelog.data

import com.postpole.dozelog.data.db.Baby
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/** The active babies and the one Today shows. [current] is null only when there is no active baby. */
data class BabySelection(val active: List<Baby>, val current: Baby?)

/** The stored `current_baby_id` if it is still an active baby, else the first active baby. */
fun resolveCurrentBaby(active: List<Baby>, storedId: String?): Baby? =
    active.firstOrNull { it.id == storedId } ?: active.firstOrNull()

@Singleton
class CurrentBabySource @Inject constructor(
    babies: BabyRepository,
    private val settings: SettingsRepository,
) {
    val selection: Flow<BabySelection> =
        combine(babies.observeActive(), settings.currentBabyId) { active, stored ->
            BabySelection(active, resolveCurrentBaby(active, stored))
        }.distinctUntilChanged()

    suspend fun select(id: String) = settings.setCurrentBabyId(id)
}
