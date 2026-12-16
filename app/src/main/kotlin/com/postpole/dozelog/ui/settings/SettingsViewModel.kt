package com.postpole.dozelog.ui.settings

import android.app.Activity
import android.net.Uri
import com.postpole.dozelog.data.BackupFileService
import com.postpole.dozelog.data.BackupOutcome
import com.postpole.dozelog.data.RestoreResult
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.domain.reminder.FeedReminderPolicy
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.LimitParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One-shot results shown as a snackbar. */
sealed interface SettingsEvent {
    data object RestoreChecked : SettingsEvent
    data object RestoreFailed : SettingsEvent
    data object FeedReminderDenied : SettingsEvent
    data object BackupDone : SettingsEvent
    data object BackupFailed : SettingsEvent
    data object BackupNoPicker : SettingsEvent
    data class RestoreBackupFinished(val result: RestoreResult) : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val backup: BackupFileService,
    private val billing: BillingRepository,
    private val settings: SettingsRepository,
    private val consent: ConsentManager,
    private val telemetry: Telemetry,
) : ViewModel() {
    /** A free user tapped "PDF report": count the hit (no baby data), the screen then opens the Pro sheet. */
    fun onPdfLocked() {
        telemetry.log(AllowedEvent.FREE_LIMIT_HIT, mapOf(AllowedParam.LIMIT to LimitParam.PDF))
    }

    val isPro: StateFlow<Boolean> = billing.isPro

    /** True only when UMP says a privacy options entry point is required. */
    val privacyOptionsRequired: StateFlow<Boolean> = consent.privacyOptionsRequired

    fun showPrivacyOptions(activity: Activity) = consent.showPrivacyOptions(activity)

    val themeMode: StateFlow<ThemeMode> = settings.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)
    val dynamicColor: StateFlow<Boolean> = settings.dynamicColor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val feedReminderEnabled: StateFlow<Boolean> = settings.feedReminderEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The interval in use: always 3 hours for free, the stored choice (default 3 hours) for Pro. */
    val feedReminderIntervalMin: StateFlow<Int> = combine(billing.isPro, settings.feedReminderIntervalMin) { pro, min ->
        FeedReminderPolicy.intervalMinutes(pro, min)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedReminderPolicy.FREE_INTERVAL_MIN)

    fun setFeedReminderEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setFeedReminderEnabled(enabled) }
    }

    /** Refusals of the system prompt so far. Starts at the limit so nothing asks before it has loaded. */
    val notifDenialCount: StateFlow<Int> = settings.notifDenialCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationPermissionPolicy.MAX_DENIALS)

    /** The person refused the system prompt: count it, then do what any other denial does. */
    fun onFeedReminderPromptDenied() {
        viewModelScope.launch { settings.recordNotifDenied() }
        onFeedReminderDenied()
    }

    /** The notification permission is not there: the switch stays off and a message says why. */
    fun onFeedReminderDenied() {
        viewModelScope.launch {
            settings.setFeedReminderEnabled(false)
            _events.trySend(SettingsEvent.FeedReminderDenied)
        }
    }

    fun setFeedReminderInterval(minutes: Int) {
        if (!billing.isPro.value || minutes !in FeedReminderPolicy.PRO_INTERVALS_MIN) return
        viewModelScope.launch { settings.setFeedReminderIntervalMin(minutes) }
    }

    private val _events =Channel<SettingsEvent>(Channel.BUFFERED)
    val events: Flow<SettingsEvent> = _events.receiveAsFlow()

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settings.setDynamicColor(enabled) }
    }

    /** Writes the backup to the file the user picked; a null [uri] is a cancelled picker and does nothing. Never throws. */
    fun backUpTo(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            when (backup.backUp(uri)) {
                BackupOutcome.DONE -> _events.trySend(SettingsEvent.BackupDone)
                BackupOutcome.FAILED -> _events.trySend(SettingsEvent.BackupFailed)
                BackupOutcome.CANCELLED -> Unit
            }
        }
    }

    /** Restores from the file the user picked; null is a cancelled picker. A bad or unreadable file changes nothing. */
    fun restoreBackupFrom(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            backup.restore(uri)?.let { _events.trySend(SettingsEvent.RestoreBackupFinished(it)) }
        }
    }

    /** The system file picker could not be opened. */
    fun onPickerUnavailable() {
        _events.trySend(SettingsEvent.BackupNoPicker)
    }

    fun restore() {
        viewModelScope.launch {
            _events.trySend(if (billing.restore()) SettingsEvent.RestoreChecked else SettingsEvent.RestoreFailed)
        }
    }
}
