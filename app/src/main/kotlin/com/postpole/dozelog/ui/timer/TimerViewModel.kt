package com.postpole.dozelog.ui.timer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.PromptTriggers
import com.postpole.dozelog.data.PumpVolumes
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.StopDetails
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import com.postpole.dozelog.domain.timer.StartDecision
import com.postpole.dozelog.domain.timer.StopStep
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.today.SavedType
import com.postpole.dozelog.ui.today.TimeFormatProvider
import com.postpole.dozelog.ui.today.TodayEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** A sheet that opens in front of the timer. */
enum class TimerSheet { END_TIME, PUMP_VOLUME }

/** What the user asked to start while another feed or pump timer was running. */
sealed interface PendingStart {
    data class Breast(val side: Side) : PendingStart
    data class Pump(val mode: PumpMode) : PendingStart
}

/** The "Stop the running feed timer?" dialog: [running] is saved first, then [start] begins. */
data class ReplaceRequest(val running: TimerSnapshot, val start: PendingStart)

data class TimerUiState(
    val loaded: Boolean = false,
    val kind: TimerKind = TimerKind.BREAST,
    /** The running or paused timer of this kind for this baby, or null before Start. */
    val snapshot: TimerSnapshot? = null,
    /** Pump mode before Start; once started, the entry's own mode is used. */
    val pumpMode: PumpMode = PumpMode.BOTH,
    val sleepPlace: SleepPlace? = null,
    val sleepNote: String = "",
    val sheet: TimerSheet? = null,
    val replace: ReplaceRequest? = null,
    val confirmDiscard: Boolean = false,
    val volumeUnit: VolumeUnit = VolumeUnit.ML,
    /** Starts at the limit so nothing asks before the setting has loaded. */
    val notifDenialCount: Int = NotificationPermissionPolicy.MAX_DENIALS,
    val notifCardDismissedAt: Long? = null,
)

sealed interface TimerEvent {
    /** A timer just started: the first one asks for the notification permission. */
    data object Started : TimerEvent

    /** The timer was saved: buzz and leave. */
    data object Saved : TimerEvent

    data object Discarded : TimerEvent

    data object Failed : TimerEvent
}

private data class Local(
    val pumpMode: PumpMode = PumpMode.BOTH,
    val sleepPlace: SleepPlace? = null,
    val sleepNote: String = "",
    val sheet: TimerSheet? = null,
    val replace: ReplaceRequest? = null,
    val confirmDiscard: Boolean = false,
)

@HiltViewModel
class TimerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val timers: TimerRepository,
    private val settings: SettingsRepository,
    private val triggers: PromptTriggers,
    private val savedBus: TimerSavedBus,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val timeFormat: TimeFormatProvider,
) : ViewModel() {
    val babyId: String = checkNotNull(savedState.get<String>(ARG_BABY_ID)) { "babyId" }
    val kind: TimerKind = TimerKind.fromWire(savedState.get<String>(ARG_KIND)) ?: TimerKind.BREAST

    private val local = MutableStateFlow(Local())

    private val snapshot: Flow<TimerSnapshot?> =
        timers.observeRunning(babyId).map { all -> all.firstOrNull { it.kind == kind } }

    val state: StateFlow<TimerUiState> = combine(
        snapshot,
        local,
        settings.volumeUnit,
        settings.notifDenialCount,
        settings.notifDeniedDismissedAt,
    ) { snap, l, unit, denials, dismissedAt ->
        TimerUiState(
            loaded = true, kind = kind, snapshot = snap, pumpMode = l.pumpMode, sleepPlace = l.sleepPlace,
            sleepNote = l.sleepNote, sheet = l.sheet, replace = l.replace, confirmDiscard = l.confirmDiscard,
            volumeUnit = unit, notifDenialCount = denials,notifCardDismissedAt = dismissedAt,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TimerUiState(kind = kind))

    private val _events = Channel<TimerEvent>(Channel.BUFFERED)
    val events: Flow<TimerEvent> = _events.receiveAsFlow()

    /** The phone's clock format and the current local time and date, for the end-time sheet. */
    fun env(): QuickLogEnv {
        val local = clock.instant().atZone(zone)
        return QuickLogEnv(timeFormat.is24Hour(), local.toLocalTime().withSecond(0).withNano(0), local.toLocalDate())
    }

    fun zone(): ZoneId = zone

    fun nowMs(): Long = clock.millis()

    // ---- start -------------------------------------------------------------------------------

    /** Breastfeed: Left or Right. Starts the timer, switches side, or does nothing on the running side. */
    fun onSide(side: Side) {
        val snap = state.value.snapshot
        if (snap != null) {
            launchSafely { timers.tapSide(snap.id, side) }
        } else {
            launchSafely { begin(PendingStart.Breast(side)) }
        }
    }

    fun startPump() {
        val mode = local.value.pumpMode
        launchSafely { begin(PendingStart.Pump(mode)) }
    }

    fun startSleep() {
        launchSafely {
            when (TimerEngine.startDecision(TimerKind.SLEEP, timers.running(babyId))) {
                StartDecision.Start -> {
                    timers.startSleep(babyId)
                    _events.send(TimerEvent.Started)
                }
                else -> Unit
            }
        }
    }

    private suspend fun begin(start: PendingStart) {
        val wanted = if (start is PendingStart.Breast) TimerKind.BREAST else TimerKind.PUMP
        when (val decision = TimerEngine.startDecision(wanted, timers.running(babyId))) {
            StartDecision.Start -> doStart(start)
            is StartDecision.AskReplace -> local.update { it.copy(replace = ReplaceRequest(decision.running, start)) }
            is StartDecision.AlreadyRunning -> Unit
        }
    }

    private suspend fun doStart(start: PendingStart) {
        when (start) {
            is PendingStart.Breast -> timers.startBreast(babyId, start.side)
            is PendingStart.Pump -> timers.startPump(babyId, start.mode)
        }
        _events.send(TimerEvent.Started)
    }

    /** Stop & save the running feed or pump timer, then start the one the user asked for. */
    fun confirmReplace() {
        val request = local.value.replace ?: return
        local.update { it.copy(replace = null) }
        launchSafely {
            timers.stop(request.running.id)?.let { afterSave(it, leave = false) }
            doStart(request.start)
        }
    }

    fun cancelReplace() = local.update { it.copy(replace = null) }

    // ---- while running -----------------------------------------------------------------------

    fun togglePause() {
        val snap = state.value.snapshot ?: return
        launchSafely { timers.togglePause(snap.id) }
    }

    fun setPumpMode(mode: PumpMode) {
        local.update { it.copy(pumpMode = mode) }
        val snap = state.value.snapshot
        if (snap != null) launchSafely { timers.setPumpMode(snap.id, mode) }
    }

    fun setSleepPlace(place: SleepPlace?) = local.update { it.copy(sleepPlace = place) }

    fun setSleepNote(note: String) = local.update { it.copy(sleepNote = note) }

    // ---- stop and discard --------------------------------------------------------------------

    /** Stop & save: saves now, or opens the end-time sheet (forgotten timer) or the pump volume sheet first. */
    fun onStop() {
        val snap = state.value.snapshot ?: return
        when (TimerEngine.stopStep(snap, clock.millis())) {
            StopStep.SAVE_NOW -> save(snap, StopDetails(sleepPlace = sleepPlace(), note = sleepNote()))
            StopStep.END_TIME_SHEET -> local.update { it.copy(sheet = TimerSheet.END_TIME) }
            StopStep.PUMP_VOLUME_SHEET -> local.update { it.copy(sheet = TimerSheet.PUMP_VOLUME) }
        }
    }

    /** The end-time sheet's answer. A value outside `start..now` is refused. */
    fun saveWithEnd(endAt: Long): Boolean {
        val snap = state.value.snapshot ?: return false
        if (!TimerEngine.isValidEnd(snap.entry.startAt, endAt, clock.millis())) return false
        local.update { it.copy(sheet = null) }
        save(snap, StopDetails(endAt = endAt, sleepPlace = sleepPlace(), note = sleepNote()))
        return true
    }

    fun savePump(volumes: PumpVolumes) {
        val snap = state.value.snapshot ?: return
        local.update { it.copy(sheet = null) }
        save(snap, StopDetails(pump = volumes))
    }

    fun dismissSheet() = local.update { it.copy(sheet = null) }

    fun requestDiscard() = local.update { it.copy(confirmDiscard = true) }

    fun cancelDiscard() = local.update { it.copy(confirmDiscard = false) }

    fun confirmDiscard() {
        local.update { it.copy(confirmDiscard = false) }
        val snap = state.value.snapshot ?: return
        launchSafely {
            timers.discard(snap.id)
            _events.send(TimerEvent.Discarded)
        }
    }

    private fun sleepPlace() = local.value.sleepPlace.takeIf { kind == TimerKind.SLEEP }

    private fun sleepNote() = local.value.sleepNote.takeIf { kind == TimerKind.SLEEP }

    private fun save(snap: TimerSnapshot, details: StopDetails) {
        launchSafely { timers.stop(snap.id, details)?.let { afterSave(it, leave = true) } }
    }

    /** Hands "<type> saved" with Undo to Today, tells the prompt coordinator, and (when [leave]) closes the screen. */
    private suspend fun afterSave(entry: LogEntry, leave: Boolean) {
        val type = when (TimerKind.of(entry.type)) {
            TimerKind.PUMP -> SavedType.PUMP
            TimerKind.SLEEP -> SavedType.SLEEP
            else -> SavedType.BREAST
        }
        savedBus.post(TodayEvent.Saved(entry.id, type))
        try {
            triggers.onEntrySaved()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            telemetry.recordNonFatal(e)
        }
        if (leave) _events.send(TimerEvent.Saved)
    }

    // ---- notification permission -------------------------------------------------------------

    /** The system prompt was refused. The timer keeps running; the "Notifications are off" card shows. */
    fun onNotifDenied() {
        viewModelScope.launch { settings.recordNotifDenied() }
    }

    fun dismissNotifCard() {
        viewModelScope.launch { settings.dismissNotifDeniedCard(clock.millis()) }
    }

    /** True when the card for "notifications are off" should show. */
    fun showNotifCard(notificationsEnabled: Boolean): Boolean =
        NotificationPermissionPolicy.shouldShowDeniedCard(notificationsEnabled, state.value.notifCardDismissedAt, clock.millis())

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
                _events.send(TimerEvent.Failed)
            }
        }
    }

    companion object {
        const val ARG_BABY_ID = "babyId"
        const val ARG_KIND = "kind"
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}
