package com.postpole.dozelog.ads

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.Entitlements
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether any baby has a running or paused timer. A seam so `ads/` never imports `data/`: baby data
 * must not reach ads, and the only thing that crosses is this one Boolean.
 */
fun interface RunningTimerSource {
    fun observeAnyRunning(): Flow<Boolean>
}

/** Assembles [AdsState] from entitlements, consent, Remote Config, sessions, timers and interstitial history. */
@Singleton
class AdsController @Inject constructor(
    billing: BillingRepository,
    consent: ConsentManager,
    configSource: AdsConfigSource,
    private val sdk: AdsSdk,
    private val session: SessionTracker,
    timers: RunningTimerSource,
    history: InterstitialHistory,
    val policy: AdsPolicy,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val anyRunning = timers.observeAnyRunning().stateIn(scope, SharingStarted.Eagerly, false)
    private val interstitialTimes = history.timestamps.stateIn(scope, SharingStarted.Eagerly, emptyList())
    private val entitlements = billing.entitlements
    private val consentState = consent.state
    private val config = configSource.config

    /** Latest state, for observers such as the banner slot. Per-visit data is not part of it. */
    val state: StateFlow<AdsState> = combine(
        entitlements,
        config,
        consentState,
        session.sessionNumber,
        combine(anyRunning, interstitialTimes) { running, times -> running to times },
    ) { owned, cfg, consentNow, sessionNumber, (running, times) ->
        build(owned, cfg, consentNow, sessionNumber, running, times, exportVisit = null)
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        build(entitlements.value, config.value, consentState.value, 0, false, emptyList(), exportVisit = null),
    )

    /** Call once at app start: keeps the SDK's content rating in line with Remote Config after init. */
    fun start() {
        scope.launch {
            combine(config, consentState) { cfg, c -> cfg.maxContentRating to c.canRequestAds }
                .distinctUntilChanged()
                .collect { (rating, canRequest) -> if (canRequest) sdk.setMaxContentRating(rating) }
        }
    }

    /** A fresh state for a decision, with the live per-session, clock and foreground values. */
    fun snapshot(exportVisit: ExportVisit? = null): AdsState =
        build(
            owned = entitlements.value,
            cfg = config.value,
            consentNow = consentState.value,
            sessionNumber = session.sessionNumber.value,
            running = anyRunning.value,
            times = interstitialTimes.value,
            exportVisit = exportVisit,
        )

    private fun build(
        owned: Entitlements,
        cfg: AdsConfig,
        consentNow: ConsentState,
        sessionNumber: Int,
        running: Boolean,
        times: List<Instant>,
        exportVisit: ExportVisit?,
    ) = AdsState(
        config = cfg,
        entitlements = owned,
        consentResolved = consentNow.resolved,
        canRequestAds = consentNow.canRequestAds,
        sessionNumber = sessionNumber,
        installDay = session.installDay,
        interstitialShownThisSession = session.interstitialShownThisSession,
        proPromptShownThisSession = session.proPromptShownThisSession,
        anyTimerRunning = running,
        interstitialHistory = times,
        inForeground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
        exportVisit = exportVisit,
    )
}
