package com.postpole.dozelog.ui.babies

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.random.Random

/** A baby was deleted; the screen offers Undo. */
data class BabyDeleted(val id: String, val name: String)

@HiltViewModel
class BabiesViewModel @Inject constructor(
    @ApplicationContext context: Context,
    babies: BabyRepository,
    private val billing: BillingRepository,
    coordinator: ProPromptCoordinator,
    telemetry: Telemetry,
    private val clock: Clock,
    random: Random,
) : ViewModel() {
    private val controller = BabiesController(
        babies = babies,
        hooks = coordinator,
        telemetry = telemetry,
        isPro = { billing.isPro.value },
        clock = clock,
        random = random,
        defaultName = context.getString(R.string.default_baby_name),
    )

    val all: StateFlow<List<Baby>> = babies.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val price: StateFlow<String?> = billing.price(ProductIds.PRO)

    private val _limitDraft = MutableStateFlow<BabyDraft?>(null)

    /** Non-null while the free-limit sheet is open; it is the save to retry. */
    val limitDraft: StateFlow<BabyDraft?> = _limitDraft.asStateFlow()

    private val _deleted = Channel<BabyDeleted>(Channel.BUFFERED)
    val deleted: Flow<BabyDeleted> = _deleted.receiveAsFlow()

    fun today(): LocalDate = LocalDate.now(clock.withZone(ZoneId.systemDefault()))

    /** Calls [onSaved] when the baby was saved; over the free cap it opens the free-limit sheet instead. */
    fun save(draft: BabyDraft, onSaved: () -> Unit) {
        viewModelScope.launch {
            when (controller.save(draft)) {
                SaveResult.SAVED -> onSaved()
                SaveResult.LIMIT_HIT -> _limitDraft.value = draft
            }
        }
    }

    fun dismissLimit() {
        _limitDraft.value = null
    }

    /** Archives [archiveId] and retries the save that hit the limit. */
    fun archiveAndRetry(archiveId: String, onSaved: () -> Unit) {
        val draft = _limitDraft.value ?: return
        viewModelScope.launch {
            when (controller.archiveThenSave(archiveId, draft)) {
                SaveResult.SAVED -> {
                    _limitDraft.value = null
                    onSaved()
                }
                SaveResult.LIMIT_HIT -> Unit
            }
        }
    }

    fun delete(baby: Baby, onDeleted: () -> Unit) {
        viewModelScope.launch {
            if (controller.delete(baby.id)) {
                _deleted.trySend(BabyDeleted(baby.id, baby.name))
                onDeleted()
            }
        }
    }

    fun undoDelete(id: String) {
        viewModelScope.launch { controller.undoDelete(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
