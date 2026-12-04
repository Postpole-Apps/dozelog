package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * App sessions, shared by the ads policy and the Pro prompts. A session starts on cold start, or
 * on returning to the foreground after at least [SESSION_GAP] in the background.
 *
 * The process lifecycle observer calls [startSession], [onBackgrounded] and [onForegrounded].
 */
class SessionTracker(
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock,
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val lock = Mutex()

    private val _sessionNumber = MutableStateFlow(0)

    /** 1 on the first launch; 0 only before [startSession] has finished. */
    val sessionNumber: StateFlow<Int> = _sessionNumber.asStateFlow()

    @Volatile private var firstLaunch: Instant? = null

    @Volatile private var backgroundedAt: Instant? = null

    @Volatile var interstitialShownThisSession: Boolean = false
        private set

    @Volatile var proPromptShownThisSession: Boolean = false
        private set

    /** Whole local days since first launch; day 0 is the install day. */
    val installDay: Int
        get() {
            val first = firstLaunch ?: return 0
            val zone = zoneProvider()
            val days = ChronoUnit.DAYS.between(
                first.atZone(zone).toLocalDate(),
                clock.instant().atZone(zone).toLocalDate(),
            )
            return days.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        }

    fun markInterstitialShown() {
        interstitialShownThisSession = true
    }

    fun markProPromptShown() {
        proPromptShownThisSession = true
    }

    /** Cold start: begins the next persisted session. */
    suspend fun startSession() = beginSession()

    fun onBackgrounded() {
        backgroundedAt = clock.instant()
    }

    /** Begins a new session if the app was in the background for at least [SESSION_GAP]. */
    suspend fun onForegrounded() {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        if (Duration.between(since, clock.instant()) >= SESSION_GAP) beginSession()
    }

    private suspend fun beginSession() = lock.withLock {
        var number = 0
        var first = 0L
        dataStore.edit {
            number = (it[SESSION_NUMBER] ?: 0) + 1
            it[SESSION_NUMBER] = number
            first = it[FIRST_LAUNCH_MS] ?: clock.millis().also { now -> it[FIRST_LAUNCH_MS] = now }
        }
        firstLaunch = Instant.ofEpochMilli(first)
        interstitialShownThisSession = false
        proPromptShownThisSession = false
        _sessionNumber.value = number
    }

    companion object {
        val SESSION_GAP: Duration = Duration.ofMinutes(30)
        private val SESSION_NUMBER = intPreferencesKey("session_number")
        private val FIRST_LAUNCH_MS = longPreferencesKey("first_launch_ms")
    }
}
