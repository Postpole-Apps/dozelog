package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Counts sessions. A session starts on a cold start, or on returning to the foreground after at
 * least [SESSION_GAP_MS] in the background. Shared with the Pro prompts.
 *
 * Call [onForeground] / [onBackground] from `ProcessLifecycleOwner`.
 */
class SessionTracker(
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val _sessionNumber = MutableStateFlow(1)

    /** The persisted session counter; 1 on first launch. Stays 1 until the first session has started. */
    val sessionNumber: StateFlow<Int> = _sessionNumber.asStateFlow()

    @Volatile
    private var firstLaunchMs: Long? = null

    /** Whole local days since first launch; day 0 is the install day. */
    val installDay: Int
        get() {
            val first = firstLaunchMs ?: return 0
            val tz = zone()
            val installed = Instant.ofEpochMilli(first).atZone(tz).toLocalDate()
            val today = clock.instant().atZone(tz).toLocalDate()
            return ChronoUnit.DAYS.between(installed, today).toInt().coerceAtLeast(0)
        }

    @Volatile
    var interstitialShownThisSession: Boolean = false

    @Volatile
    var proPromptShownThisSession: Boolean = false

    /** True between [onForeground] and [onBackground]. */
    @Volatile
    var isForeground: Boolean = false
        private set

    @Volatile
    private var backgroundedAtMs: Long? = null

    @Volatile
    private var everForegrounded = false

    private val lock = Mutex()

    fun onForeground() {
        isForeground = true
        scope.launch {
            lock.withLock {
                val now = clock.millis()
                val away = backgroundedAtMs?.let { now - it }
                backgroundedAtMs = null
                val newSession = !everForegrounded || (away != null && away >= SESSION_GAP_MS)
                everForegrounded = true
                if (newSession) startSession(now)
            }
        }
    }

    fun onBackground() {
        isForeground = false
        backgroundedAtMs = clock.millis()
    }

    private suspend fun startSession(now: Long) {
        interstitialShownThisSession = false
        proPromptShownThisSession = false
        var number = 1
        dataStore.edit {
            number = (it[SESSION_COUNT] ?: 0) + 1
            it[SESSION_COUNT] = number
            val first = it[FIRST_LAUNCH_MS] ?: now
            it[FIRST_LAUNCH_MS] = first
            firstLaunchMs = first
        }
        _sessionNumber.value = number
    }

    companion object {
        const val SESSION_GAP_MS = 30 * 60 * 1000L
        private val SESSION_COUNT = intPreferencesKey("session_count")
        private val FIRST_LAUNCH_MS = longPreferencesKey("first_launch_ms")
    }
}
