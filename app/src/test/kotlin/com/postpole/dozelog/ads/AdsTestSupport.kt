package com.postpole.dozelog.ads

import com.postpole.dozelog.billing.Entitlements
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A fixed day, so "today" is the same everywhere in these tests. */
val TEST_DAY: LocalDate = LocalDate.of(2026, 6, 15)

fun clockAt(zone: ZoneId, hour: Int, minute: Int, second: Int = 0): Clock =
    Clock.fixed(TEST_DAY.atTime(hour, minute, second).atZone(zone).toInstant(), zone)

fun policyAt(zone: ZoneId, hour: Int, minute: Int, second: Int = 0) =
    AdsPolicy(clockAt(zone, hour, minute, second)) { zone }

/** A visit whose export succeeded and has not shown anything yet. */
fun succeededVisit() = ExportVisit().apply { succeeded = true }

/** A state in which every rule is satisfied, so a test changes exactly one thing. */
fun openState(
    visit: ExportVisit? = succeededVisit(),
    history: List<Instant> = emptyList(),
) = AdsState(
    config = AdsConfig.DEFAULTS,
    entitlements = Entitlements(),
    consentResolved = true,
    canRequestAds = true,
    sessionNumber = 2,
    installDay = 3,
    interstitialShownThisSession = false,
    proPromptShownThisSession = false,
    anyTimerRunning = false,
    interstitialHistory = history,
    inForeground = true,
    exportVisit = visit,
)
