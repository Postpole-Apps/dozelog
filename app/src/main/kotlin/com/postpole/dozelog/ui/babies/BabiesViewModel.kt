package com.postpole.dozelog.ui.babies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.random.Random

/** One-shot result shown as a snackbar with Undo. */
data class BabyDeleted(val id: String, val name: String)

@HiltViewModel
class BabiesViewModel @Inject constructor(
    babies: BabyRepository,
    private val billing: BillingRepository,
    telemetry: Telemetry,
    coordinator: ProPromptCoordinator,
    private val clock: Clock,
    private val zone: ZoneId,
    random: Random,
) : ViewModel() {
    private val manager = BabyManager(
        babies = babies,
        isPro = { billing.isPro.value },
        telemetry = telemetry,
        hooks = CoordinatorHooks(coordinator),
        clock = clock,
        random = random,
    )

    val all: StateFlow<List<Baby>?> = babies.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val price: StateFlow<String?> = billing.price(ProductIds.PRO)

    val today: LocalDate get() = LocalDate.now(clock.withZone(zone))

    private val _limitDraft = MutableStateFlow<BabyDraft?>(null)

    /** Non-null while the free-limit sheet is up; it holds the add or un-archive to retry. */
    val limitDraft: StateFlow<BabyDraft?> = _limitDraft

    private val _deleted = Channel<BabyDeleted>(Channel.BUFFERED)
    val deleted: Flow<BabyDeleted> = _deleted.receiveAsFlow()

    /** [onResult] runs on the main thread once the write (or the cap check) is done. */
    fun save(draft: BabyDraft, onResult: (SaveResult) -> Unit = {}) {
        viewModelScope.launch {
            val result = manager.save(draft)
            if (result == SaveResult.LimitReached) _limitDraft.value = draft
            onResult(result)
        }
    }

    fun archiveAndRetry(archiveId: String) {
        val draft = _limitDraft.value ?: return
        viewModelScope.launch {
            if (manager.archiveAndRetry(archiveId, draft) == SaveResult.Saved) _limitDraft.value = null
        }
    }

    fun dismissLimit() {
        _limitDraft.value = null
    }

    fun delete(id: String) {
        viewModelScope.launch {
            manager.delete(id)?.let { _deleted.trySend(BabyDeleted(it.id, it.name)) }
        }
    }

    fun undoDelete(id: String) {
        viewModelScope.launch { manager.undoDelete(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
