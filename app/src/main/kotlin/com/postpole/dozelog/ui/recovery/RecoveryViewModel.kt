package com.postpole.dozelog.ui.recovery

import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.BackupFileService
import com.postpole.dozelog.data.DatabaseHealth
import com.postpole.dozelog.data.Quarantine
import com.postpole.dozelog.data.RestoreResult
import com.postpole.dozelog.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class RecoveryProblem { STILL_UNREADABLE, RESTORE_FAILED, START_FRESH_FAILED }

data class RecoveryUiState(val busy: Boolean = false, val problem: RecoveryProblem? = null)

/** Actions of the recovery screen. Each ends with a new database check, which moves the app on when it passes. */
@HiltViewModel
class RecoveryViewModel @Inject constructor(
    private val health: DatabaseHealth,
    private val backup: BackupFileService,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RecoveryUiState())
    val state: StateFlow<RecoveryUiState> = _state.asStateFlow()

    fun tryAgain() = launchAction {
        if (!health.check()) RecoveryProblem.STILL_UNREADABLE else null
    }

    /** The unreadable file is set aside, the picked backup is restored into an empty database; a failure puts it back. */
    fun restoreFrom(uri: Uri?) {
        if (uri == null) return
        launchAction {
            val saved = settings.snapshot()
            val q = health.quarantine() ?: return@launchAction RecoveryProblem.RESTORE_FAILED
            val ok = try {
                backup.restore(uri) is RestoreResult.Success && health.check()
            } catch (e: Throwable) {
                undo(q, saved)
                throw e
            }
            if (ok) {
                null
            } else {
                undo(q, saved)
                RecoveryProblem.RESTORE_FAILED
            }
        }
    }

    /** Only called after the confirm dialog. The unreadable file is renamed, never deleted. */
    fun startFresh() = launchAction {
        val saved = settings.snapshot()
        val q = health.quarantine() ?: return@launchAction RecoveryProblem.START_FRESH_FAILED
        val ok = try {
            // Opens on Setup, as after "Delete all data".
            settings.clearBabyData()
            health.check()
        } catch (e: Throwable) {
            undo(q, saved)
            throw e
        }
        if (ok) {
            null
        } else {
            undo(q, saved)
            RecoveryProblem.START_FRESH_FAILED
        }
    }

    /** Puts the set-aside database files and the settings back as they were. Runs even if the action was cancelled. */
    private suspend fun undo(q: Quarantine, saved: Preferences) = withContext(NonCancellable) {
        health.rollback(q)
        runCatching { settings.restoreSnapshot(saved) }
    }

    private fun launchAction(block: suspend () -> RecoveryProblem?) {
        if (_state.value.busy) return
        _state.value = RecoveryUiState(busy = true)
        viewModelScope.launch {
            // One final assignment, so the message does not blink off and on.
            val problem = try {
                block()
            } catch (e: Throwable) {
                _state.value = RecoveryUiState()
                throw e
            }
            _state.value = RecoveryUiState(problem = problem)
        }
    }
}
