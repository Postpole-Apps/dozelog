package com.postpole.dozelog.ui.today

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.BackupFileService
import com.postpole.dozelog.data.BackupOutcome
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.domain.backup.BackupNudgePolicy
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

/** When the app was first installed, in epoch ms. A seam so tests control it. */
fun interface InstallTimeSource {
    fun installedAtMs(): Long
}

/** Reads the install time from the package manager. If it cannot be read, the card stays hidden. */
class PackageInstallTimeSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : InstallTimeSource {
    override fun installedAtMs(): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    } catch (_: Exception) {
        Long.MAX_VALUE
    }
}

/** One-shot requests from the card to the screen. */
sealed interface BackupNudgeEvent {
    /** Open the system "save as" picker (the same one Settings uses). */
    data object OpenBackupPicker : BackupNudgeEvent

    data object BackupFailed : BackupNudgeEvent
}

/**
 * The "save a backup file" card on Today. Whether it shows is [BackupNudgePolicy]'s decision; this class feeds it
 * the entry count, the install time, the stored backup and dismissal times and the clock. It is hidden while any
 * timer runs. A successful backup (or restore) is recorded by [BackupFileService], which hides the card here.
 */
@HiltViewModel
class BackupNudgeViewModel @Inject constructor(
    private val backup: BackupFileService,
    private val settings: SettingsRepository,
    entries: EntryRepository,
    timers: TimerRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val installTime: InstallTimeSource,
) : ViewModel() {
    private val policyInputs: Flow<Boolean> = combine(
        entries.countAllActive(),
        settings.lastBackupAt,
        settings.backupNudgeDismissedAt,
    ) { count, lastBackup, dismissed ->
        BackupNudgePolicy.shouldShow(count, installTime.installedAtMs(), lastBackup, dismissed, clock.millis())
    }

    val visible: StateFlow<Boolean> = combine(policyInputs, timers.observeRunning().map { it.isNotEmpty() }) { due, timerRunning ->
        due && !timerRunning
    }
        .distinctUntilChanged()
        .catch { e ->
            report(e)
            emit(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    private val _events = Channel<BackupNudgeEvent>(Channel.BUFFERED)
    val events: Flow<BackupNudgeEvent> = _events.receiveAsFlow()

    /** "Back up now": hands over to the existing backup flow (the file picker, then [backUpTo]). */
    fun onBackUpNow() {
        _events.trySend(BackupNudgeEvent.OpenBackupPicker)
    }

    /** "Not now": hides the card for the dismissal window. */
    fun onNotNow() {
        viewModelScope.launch {
            try {
                settings.dismissBackupNudge(clock.millis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    /** The picker returned. A null [uri] is a cancelled picker and changes nothing. */
    fun backUpTo(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            if (backup.backUp(uri) == BackupOutcome.FAILED) _events.trySend(BackupNudgeEvent.BackupFailed)
        }
    }

    /** The system file picker could not be opened. */
    fun onPickerUnavailable() {
        _events.trySend(BackupNudgeEvent.BackupFailed)
    }

    private fun report(t: Throwable) {
        try {
            telemetry.recordNonFatal(t)
        } catch (_: Exception) {
            // Reporting must never be the thing that crashes.
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
