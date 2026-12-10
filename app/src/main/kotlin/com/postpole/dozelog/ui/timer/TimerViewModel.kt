package com.postpole.dozelog.ui.timer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.PromptTriggers
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.StartResult
import com.postpole.dozelog.data.StopDetails
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.timer.RunningTimer
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.timers.NotificationPermissionPolicy
import com.postpole.dozelog.ui.quicklog.QuickLogEnv
import com.postpole.dozelog.ui.today.SavedEvents
import com.postpole.dozelog.ui.today.SavedType
import com.postpole.dozelog.ui.today.TimeFormatProvider
import com.postpole.dozelog.ui.today.TodayEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** A start that is waiting for the answer to "Stop the running feed timer?". */
data class PendingStart(val side: Side?, val mode: PumpMode?)

/** The sheet Stop & save opens first. A forgotten timer asks for its end time, then a pump for volumes. */
sealed interface StopSheet {
    data object EndTime : StopSheet

    data class PumpVolume(val endAt: Long?) : StopSheet
}

data class TimerScreenState(
    val loaded: Boolean = false,
    /** The running or paused timer of this screen's type, or null before the first start. */
    val timer: RunningTimer? = null,
    /** Pump: the mode chosen before the timer starts; once it runs, the stored one. */
    val pumpMode: PumpMode = PumpMode.BOTH,
    val sleepPlace: SleepPlace? = null,
    val sleepNote: String = "",
    val replace: PendingStart? = null,
    val sheet: StopSheet? = null,
    /** "Notifications are off" card. */
    val notificationCard: Boolean = false,
    val volumeUnit: VolumeUnit = VolumeUnit.ML,
)

sealed interface TimerEvent {
    /** A save finished: haptic, then back to Today, which shows "<type> saved" with Undo. */
    data object Saved : TimerEvent

    /** Ask for POST_NOTIFICATIONS now (the first timer start, once). */
    data object RequestNotificationPermission : TimerEvent

    data object Closed : TimerEvent
}

private data class Local(
    val pumpMode: PumpMode = PumpMode.BOTH,
    val sleepPlace: SleepPlace? = null,
    val sleepNote: String = "",
    val replace: PendingStart? = null,
    val sheet: StopSheet? = null,
    val notificationsEnabled: Boolean = true,
)

/**
 * One view model for the three timer screens. The route gives it the baby; [bind] gives it the type.
 * The elapsed time is never held here: the screen computes it from [TimerScreenState.timer] and the clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TimerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val timers: TimerRepository,
    settings: SettingsRepository,
    private val permission: NotificationPermissionPolicy,
    private val triggers: PromptTriggers,
    private val savedEvents: SavedEvents,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val timeFormat: TimeFormatProvider,
) : ViewModel() {
    val babyId: String = checkNotNull(savedState.get<String>(BABY_ARG)) { "Timer route needs a baby id" }

    private val type = MutableStateFlow<EntryType?>(null)
    private val local = MutableStateFlow(Local())

    private val running: Flow<RunningTimer?> = type.filterNotNull().flatMapLatest { t ->
        timers.observeRunning(babyId).map { list -> list.firstOrNull { it.entry.type == t } }
    }

    private val card: Flow<Boolean> = local.map { it.notificationsEnabled }.flatMapLatest(permission::cardVisible)

    val state: StateFlow<TimerScreenState> = combine(
        running, local, card, settings.volumeUnit,
    ) { timer, l, cardVisible, unit ->
        TimerScreenState(
            loaded = true,
            timer = timer,
            pumpMode = timer?.entry?.pumpMode ?: l.pumpMode,
            sleepPlace = l.sleepPlace,
            sleepNote = l.sleepNote,
            replace = l.replace,
            sheet = l.sheet,
            notificationCard = cardVisible,
            volumeUnit = unit,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TimerScreenState())

    private val _events = Channel<TimerEvent>(Channel.BUFFERED)
    val events: Flow<TimerEvent> = _events.receiveAsFlow()

    fun bind(entryType: EntryType) {
        type.value = entryType
    }

    fun nowMs(): Long = clock.millis()

    fun env(): QuickLogEnv {
        val local = clock.instant().atZone(zone)
        return QuickLogEnv(timeFormat.is24Hour(), local.toLocalTime().withSecond(0).withNano(0), local.toLocalDate())
    }

    fun zone(): ZoneId = zone

    /** The phone's notification state, checked each time the screen resumes. */
    fun onNotificationsEnabled(enabled: Boolean) = local.update { it.copy(notificationsEnabled = enabled) }

    fun dismissNotificationCard() {
        viewModelScope.launch { permission.dismissCard() }
    }

    /** Breastfeed: Left or Right. Starts the timer, or switches to that side. */
    fun tapSide(side: Side) {
        val current = state.value.timer
        launch {
            if (current != null) timers.tapSide(current.entry.id, side) else begin(side = side, mode = null)
        }
    }

    /** Pump and sleep: Start. */
    fun start() {
        val t = type.value ?: return
        launch { begin(side = null, mode = if (t == EntryType.PUMP) state.value.pumpMode else null) }
    }

    private suspend fun begin(side: Side?, mode: PumpMode?) {
        val t = type.value ?: return
        when (timers.start(babyId, t, side, mode)) {
            is StartResult.Started -> onStarted()
            is StartResult.Conflict -> local.update { it.copy(replace = PendingStart(side, mode)) }
            is StartResult.AlreadyRunning -> Unit
        }
    }

    fun confirmReplace() {
        val pending = local.value.replace ?: return
        val t = type.value ?: return
        local.update { it.copy(replace = null) }
        launch {
            if (timers.replaceAndStart(babyId, t, pending.side, pending.mode) is StartResult.Started) onStarted()
        }
    }

    fun cancelReplace() = local.update { it.copy(replace = null) }

    private suspend fun onStarted() {
        if (permission.shouldRequestOnTimerStart(granted = local.value.notificationsEnabled)) {
            _events.send(TimerEvent.RequestNotificationPermission)
        }
    }

    fun pauseResume() {
        val timer = state.value.timer ?: return
        launch { if (TimerEngine.snapshot(timer, clock.millis()).paused) timers.resume(timer.entry.id) else timers.pause(timer.entry.id) }
    }

    fun setPumpMode(mode: PumpMode) {
        val timer = state.value.timer
        local.update { it.copy(pumpMode = mode) }
        if (timer != null) launch { timers.setPumpMode(timer.entry.id, mode) }
    }

    fun setSleepPlace(place: SleepPlace?) = local.update { it.copy(sleepPlace = place) }

    fun setSleepNote(note: String) = local.update { it.copy(sleepNote = note.take(MAX_NOTE)) }

    /** Stop & save. A forgotten timer asks for its end time first; a pump then asks for volumes. */
    fun requestStop() {
        val timer = state.value.timer ?: return
        val hint = TimerEngine.snapshot(timer, clock.millis()).hint
        when {
            hint -> local.update { it.copy(sheet = StopSheet.EndTime) }
            timer.entry.type == EntryType.PUMP -> local.update { it.copy(sheet = StopSheet.PumpVolume(null)) }
            else -> save(StopDetails(sleepPlace = state.value.sleepPlace, note = state.value.sleepNote))
        }
    }

    fun confirmEndTime(endAt: Long) {
        val timer = state.value.timer ?: return
        if (timer.entry.type == EntryType.PUMP) {
            local.update { it.copy(sheet = StopSheet.PumpVolume(endAt)) }
        } else {
            local.update { it.copy(sheet = null) }
            save(StopDetails(endAt = endAt, sleepPlace = state.value.sleepPlace, note = state.value.sleepNote))
        }
    }

    /** The volume sheet's Save. Every volume is optional; [totalMl] is the "Total" toggle's one field. */
    fun savePump(endAt: Long?, leftMl: Double?, rightMl: Double?, totalMl: Double?) {
        local.update { it.copy(sheet = null) }
        save(StopDetails(endAt = endAt, pumpLeftMl = leftMl, pumpRightMl = rightMl, pumpTotalMl = totalMl))
    }

    fun dismissSheet() = local.update { it.copy(sheet = null) }

    private fun save(details: StopDetails) {
        val timer = state.value.timer ?: return
        launch {
            if (!timers.stop(timer.entry.id, details)) {
                _events.send(TimerEvent.Closed)
                return@launch
            }
            val saved = when (timer.entry.type) {
                EntryType.BREAST -> SavedType.BREAST
                EntryType.PUMP -> SavedType.PUMP
                else -> SavedType.SLEEP
            }
            savedEvents.post(TodayEvent.Saved(timer.entry.id, saved))
            _events.send(TimerEvent.Saved)
            try {
                triggers.onEntrySaved() // The Pro prompt shows later, at Today's rest point; never here.
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    /** Discard: soft-deletes the running entry and its segments, then closes the screen. */
    fun discard() {
        val timer = state.value.timer ?: return
        launch {
            timers.discard(timer.entry.id)
            _events.send(TimerEvent.Closed)
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.recordNonFatal(e)
            }
        }
    }

    companion object {
        const val BABY_ARG = "babyId"
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val MAX_NOTE = 500
    }
}
