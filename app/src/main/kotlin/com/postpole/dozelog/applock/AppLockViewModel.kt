package com.postpole.dozelog.applock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One-shot messages for the Settings screen. */
sealed interface AppLockEvent {
    /** The device has no screen lock or biometrics: the switch stays off. */
    data object NoScreenLock : AppLockEvent
}

/** The lock screen and the "App lock" switch in Settings. Never blocks anything but the screens. */
@HiltViewModel
class AppLockViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val controller: AppLockController,
    private val authenticator: AppAuthenticator,
) : ViewModel() {
    private val _lockEnabled = MutableStateFlow<Boolean?>(null)

    /** The stored setting, or null until it has loaded. Drives the window flags that blank the recents thumbnail. */
    val lockEnabled: StateFlow<Boolean?> = _lockEnabled.asStateFlow()

    private val _gate = MutableStateFlow(LockGate.LOADING)

    /**
     * Updated by plain assignment on the main thread, never through an operator chain, so a lock decided in
     * [onForegrounded] is already in place before the next frame is drawn.
     */
    val gate: StateFlow<LockGate> = _gate.asStateFlow()

    init {
        viewModelScope.launch {
            settings.appLockEnabled.collect {
                _lockEnabled.value = it
                refreshGate()
            }
        }
        viewModelScope.launch { controller.unlocked.collect { refreshGate() } }
    }

    private fun refreshGate() {
        val enabled = _lockEnabled.value
        _gate.value = when {
            enabled == null -> LockGate.LOADING
            !enabled || controller.unlocked.value -> LockGate.OPEN
            else -> LockGate.LOCKED
        }
    }

    val enabled: StateFlow<Boolean> = settings.appLockEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _events = Channel<AppLockEvent>(Channel.BUFFERED)
    val events: Flow<AppLockEvent> = _events.receiveAsFlow()

    private var authenticating = false

    fun onForegrounded(nowMs: Long) {
        controller.onForegrounded(nowMs)
        refreshGate()
    }

    fun onBackgrounded(nowMs: Long) = controller.onBackgrounded(nowMs)

    /** "Unlock": success opens the app; cancel or failure keeps it locked and the button works again. */
    fun unlock() {
        if (authenticating) return
        authenticating = true
        viewModelScope.launch {
            try {
                if (authenticator.authenticate()) controller.unlock()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Stay locked; the person can tap Unlock again.
            } finally {
                authenticating = false
            }
        }
    }

    /**
     * Both directions need one successful authentication; until then the switch stays as it was. Turning on also
     * needs a device screen lock first.
     */
    fun setEnabled(on: Boolean) {
        if (authenticating) return
        if (on && !authenticator.canAuthenticate()) {
            _events.trySend(AppLockEvent.NoScreenLock)
            return
        }
        authenticating = true
        viewModelScope.launch {
            try {
                if (authenticator.authenticate()) {
                    // They just proved it is them: do not lock them out of the screen they are on. Unlock first
                    // so the gate never shows the lock screen between the write and the unlock.
                    if (on) controller.unlock()
                    settings.setAppLockEnabled(on)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The switch stays as it was.
            } finally {
                authenticating = false
            }
        }
    }
}
