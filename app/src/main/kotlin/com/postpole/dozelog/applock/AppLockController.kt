package com.postpole.dozelog.applock

import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.applock.AppLockPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** What the activity shows: nothing yet, the lock screen, or the app. */
enum class LockGate { LOADING, LOCKED, OPEN }

/**
 * Process-wide lock state. A new process starts locked (a cold start). Times are `elapsedRealtime` values
 * passed in by the activity. Timers, tiles and receivers never read this: they run without the UI.
 */
@Singleton
class AppLockController @Inject constructor(
    @Suppress("unused") private val settings: SettingsRepository,
) {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()
    private var backgroundedAtMs: Long? = null

    fun onBackgrounded(nowMs: Long) {
        backgroundedAtMs = nowMs
    }

    /**
     * Decided at once, before the first frame, so no data shows while it is read. The setting is applied by the
     * ViewModel's gate: with the lock off nothing shows, whatever this decides.
     */
    fun onForegrounded(nowMs: Long) {
        if (AppLockPolicy.shouldLock(enabled = true, backgroundedAtMs = backgroundedAtMs, nowMs = nowMs)) {
            _unlocked.value = false
        }
        backgroundedAtMs = null
    }

    fun unlock() {
        _unlocked.value = true
    }
}
