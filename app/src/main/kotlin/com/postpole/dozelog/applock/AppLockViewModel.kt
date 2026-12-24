package com.postpole.dozelog.applock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
    val gate: StateFlow<LockGate> = controller.gate
        .stateIn(viewModelScope, SharingStarted.Eagerly, LockGate.LOADING)

    val enabled: StateFlow<Boolean> = settings.appLockEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _events = Channel<AppLockEvent>(Channel.BUFFERED)
    val events: Flow<AppLockEvent> = _events.receiveAsFlow()

    private var authenticating = false

    fun onForegrounded(nowMs: Long) = controller.onForegrounded(nowMs)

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
     * Turning off needs nothing. Turning on needs a device screen lock, then one successful authentication; until
     * then the switch stays off.
     */
    fun setEnabled(on: Boolean) {
        if (!on) {
            viewModelScope.launch { settings.setAppLockEnabled(false) }
            return
        }
        if (authenticating) return
        if (!authenticator.canAuthenticate()) {
            _events.trySend(AppLockEvent.NoScreenLock)
            return
        }
        authenticating = true
        viewModelScope.launch {
            try {
                if (authenticator.authenticate()) {
                    settings.setAppLockEnabled(true)
                    // They just proved it is them: do not lock them out of the screen they are on.
                    controller.unlock()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The switch stays off.
            } finally {
                authenticating = false
            }
        }
    }
}
