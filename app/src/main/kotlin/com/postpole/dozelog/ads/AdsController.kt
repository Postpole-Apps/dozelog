package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.postpole.dozelog.billing.BillingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock

/** Whether any baby has a timer running. Implemented over the entry repository, which `ads/` must not import. */
fun interface TimerActivitySource {
    fun observeAnyRunning(): Flow<Boolean>
}

/** Timestamps of past interstitials, kept in the `settings` DataStore (newest [MAX_KEPT] only). */
class InterstitialHistory(private val dataStore: DataStore<Preferences>) {
    val timestampsMs: Flow<List<Long>> = dataStore.data.map { prefs ->
        prefs[KEY]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty().sorted()
    }

    suspend fun record(epochMs: Long) {
        dataStore.edit { prefs ->
            val all = prefs[KEY]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty() + epochMs
            prefs[KEY] = all.sorted().takeLast(MAX_KEPT).joinToString(",")
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("interstitial_history_ms")
        const val MAX_KEPT = 10
    }
}

/**
 * Assembles [AdsState] from entitlements, consent, Remote Config, the session, running timers, the
 * interstitial history and the clock, and answers the policy's questions about it.
 */
class AdsController(
    billing: BillingRepository,
    private val consent: ConsentManager,
    private val configSource: AdsConfigSource,
    private val session: SessionTracker,
    timers: TimerActivitySource,
    private val history: InterstitialHistory,
    val policy: AdsPolicy,
    private val clock: Clock,
    scope: CoroutineScope,
) {
    private val entitlements = billing.entitlements
    private val anyRunning = timers.observeAnyRunning().stateIn(scope, SharingStarted.Eagerly, false)
    private val historyMs = history.timestampsMs.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Re-emits whenever an input changes. Time-based fields are re-read each time. */
    val state: StateFlow<AdsState> = combine(
        listOf(
            entitlements, consent.resolved, consent.canRequestAds, configSource.config,
            session.sessionNumber, anyRunning, historyMs,
        ),
    ) { snapshot() }.stateIn(scope, SharingStarted.Eagerly, snapshot())

    /** The state right now, with [exportVisit] attached for the post-export placement. */
    fun snapshot(exportVisit: ExportVisit? = null) = AdsState(
        config = configSource.config.value,
        entitlements = entitlements.value,
        consentResolved = consent.resolved.value,
        canRequestAds = consent.canRequestAds.value,
        sessionNumber = session.sessionNumber.value,
        installDay = session.installDay,
        interstitialShownThisSession = session.interstitialShownThisSession,
        proPromptShownThisSession = session.proPromptShownThisSession,
        interstitialHistoryMs = historyMs.value,
        anyTimerRunning = anyRunning.value,
        inForeground = session.isForeground,
        exportVisit = exportVisit,
    )

    fun bannerAllowed(screen: BannerScreen, hasContent: Boolean, now: java.time.ZonedDateTime = policy.now()) =
        policy.bannerAllowed(screen, hasContent, snapshot(), now)

    /** Marks an interstitial as shown now: for this session and in the persisted history. */
    suspend fun recordInterstitialShown() {
        session.interstitialShownThisSession = true
        history.record(clock.millis())
    }
}
