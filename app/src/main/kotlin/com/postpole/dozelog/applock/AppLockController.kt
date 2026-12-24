package com.postpole.dozelog.applock

import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.applock.AppLockPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
    private val settings: SettingsRepository,
) {
    private val unlocked = MutableStateFlow(false)
    private var backgroundedAtMs: Long? = null

    val gate: Flow<LockGate> = combine(settings.appLockEnabled, unlocked) { enabled, open ->
        if (!enabled || open) LockGate.OPEN else LockGate.LOCKED
    }

    fun onBackgrounded(nowMs: Long) {
        backgroundedAtMs = nowMs
    }

    /**
     * Decided at once, before the first frame, so no data shows while it is read. The setting is applied by
     * [gate]: with the lock off nothing shows, whatever this decides.
     */
    fun onForegrounded(nowMs: Long) {
        if (AppLockPolicy.shouldLock(enabled = true, backgroundedAtMs = backgroundedAtMs, nowMs = nowMs)) {
            unlocked.value = false
        }
        backgroundedAtMs = null
    }

    fun unlock() {
        unlocked.value = true
    }
}
