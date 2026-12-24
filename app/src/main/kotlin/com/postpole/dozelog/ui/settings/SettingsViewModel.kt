package com.postpole.dozelog.ui.settings

import android.app.Activity
import android.net.Uri
import com.postpole.dozelog.autobackup.AutoBackupManager
import com.postpole.dozelog.data.BackupFileService
import com.postpole.dozelog.data.BackupOutcome
import com.postpole.dozelog.data.PreviewResult
import com.postpole.dozelog.data.RestoreResult
import com.postpole.dozelog.ui.babies.FREE_ACTIVE_BABIES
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
import com.postpole.dozelog.data.DataEraser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The word typed to confirm "Delete all data". Not localized: it is shown to the user inside the prompt. */
object DeleteConfirmation {
    const val WORD = "DELETE"
    fun matches(typed: String) = typed.trim().equals(WORD, ignoreCase = true)
}

/** The open restore preview. [overFreeLimit]: a non-Pro restore would leave more active babies than the free plan has. */
data class RestorePreviewState(val result: PreviewResult, val overFreeLimit: Boolean)

/** What a tap on "Automatic backup (Pro)" does. */
enum class AutoBackupTap { PRO_CARD, CHOOSE_FOLDER }

/** One-shot results shown as a snackbar. */
sealed interface SettingsEvent {
    data object RestoreChecked : SettingsEvent
    data object RestoreFailed : SettingsEvent
    data object FeedReminderDenied : SettingsEvent
    data object BackupDone : SettingsEvent
    data object BackupFailed : SettingsEvent
    data object BackupNoPicker : SettingsEvent
    data object AutoBackupFolderRefused : SettingsEvent
    data object DataDeleted : SettingsEvent
    data object DataDeleteFailed : SettingsEvent
    data class RestoreBackupFinished(val result: RestoreResult) : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val backup: BackupFileService,
    private val billing: BillingRepository,
    private val settings: SettingsRepository,
    private val consent: ConsentManager,
    private val telemetry: Telemetry,
    private val eraser: DataEraser,
    private val autoBackup: AutoBackupManager,
) : ViewModel() {
    private val _deleteDialog = MutableStateFlow(false)

    /** True while the "Delete all data" confirmation is open. */
    val deleteDialogOpen: StateFlow<Boolean> = _deleteDialog

    private var deleting = false

    fun requestDeleteAll() {
        _deleteDialog.value = true
    }

    /** Closing the dialog changes nothing. */
    fun cancelDeleteAll() {
        _deleteDialog.value = false
    }

    /**
     * Deletes everything, but only if [typed] is the confirmation word. A wrong word, or a second tap while
     * a delete runs, does nothing. Never throws: a failure leaves the data as it was and shows a message.
     */
    fun confirmDeleteAll(typed: String) {
        if (!DeleteConfirmation.matches(typed) || !_deleteDialog.value || deleting) return
        deleting = true
        viewModelScope.launch {
            try {
                eraser.eraseAll()
                _deleteDialog.value = false
                telemetry.log(AllowedEvent.DATA_DELETED)
                _events.trySend(SettingsEvent.DataDeleted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _deleteDialog.value = false
                try {
                    telemetry.recordNonFatal(e)
                } catch (_: Exception) {
                    // Reporting must never be the thing that crashes.
                }
                _events.trySend(SettingsEvent.DataDeleteFailed)
            } finally {
                deleting = false
            }
        }
    }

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

    /** Epoch ms of the last successful backup or restore, or null if there never was one. */
    val lastBackupAt: StateFlow<Long?> = settings.lastBackupAt
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True while the weekly automatic backup has a folder. */
    val autoBackupOn: StateFlow<Boolean> = settings.autoBackupFolder.map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** True after an automatic backup failed: Settings asks the person to choose the folder again. */
    val autoBackupNeedsAttention: StateFlow<Boolean> = settings.autoBackupNeedsAttention
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Free users get the Pro card; Pro users get the system folder picker. */
    fun onAutoBackupTapped(): AutoBackupTap =
        if (billing.isPro.value) AutoBackupTap.CHOOSE_FOLDER else AutoBackupTap.PRO_CARD

    /** The folder the user picked; null is a cancelled picker. Ignored without Pro. Never throws. */
    fun onAutoBackupFolderPicked(uri: Uri?) {
        if (uri == null || !billing.isPro.value) return
        viewModelScope.launch {
            if (!autoBackup.enable(uri)) _events.trySend(SettingsEvent.AutoBackupFolderRefused)
        }
    }

    /** Cancels the job and releases the folder permission. */
    fun turnOffAutoBackup() {
        viewModelScope.launch { autoBackup.disable() }
    }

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

    private val _restorePreview = MutableStateFlow<RestorePreviewState?>(null)

    /** What the picked backup file holds, shown in a dialog before anything is merged. Null when no dialog is open. */
    val restorePreview: StateFlow<RestorePreviewState?> = _restorePreview

    private var pendingRestore: Uri? = null
    private var restoring = false

    /** Reads the file the user picked and opens the preview; null is a cancelled picker. Writes nothing. */
    fun previewRestoreFrom(uri: Uri?) {
        if (uri == null || restoring) return
        viewModelScope.launch {
            val result = backup.preview(uri) ?: return@launch
            pendingRestore = uri.takeIf { result is PreviewResult.Ready }
            _restorePreview.value = RestorePreviewState(
                result = result,
                overFreeLimit = result is PreviewResult.Ready && !billing.isPro.value &&
                    result.preview.activeBabiesAfter > FREE_ACTIVE_BABIES &&
                    result.preview.activeBabiesAfter > result.preview.activeBabiesNow,
            )
        }
    }

    /** Closes the preview. The database and settings are untouched. */
    fun cancelRestore() {
        pendingRestore = null
        _restorePreview.value = null
    }

    /** Runs the restore on the previewed file and reports the usual result. A second tap does nothing. */
    fun confirmRestore() {
        val uri = pendingRestore ?: return
        if (restoring) return
        restoring = true
        pendingRestore = null
        _restorePreview.value = null
        viewModelScope.launch {
            try {
                backup.restore(uri)?.let { _events.trySend(SettingsEvent.RestoreBackupFinished(it)) }
            } finally {
                restoring = false
            }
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
