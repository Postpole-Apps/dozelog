package com.postpole.dozelog.ads

import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.CrashKey
import com.postpole.dozelog.telemetry.EntitlementParam
import com.postpole.dozelog.telemetry.ScreenName
import com.postpole.dozelog.telemetry.Telemetry
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

/** A date with no DST change in either zone. */
val TEST_DAY: LocalDate = LocalDate.of(2026, 6, 10)

/** A fixed clock reading [hour]:[minute] (and [second]) local time in [zone] on [TEST_DAY]. */
fun clockAt(zone: ZoneId, hour: Int, minute: Int, second: Int = 0): Clock =
    Clock.fixed(TEST_DAY.atTime(hour, minute, second).atZone(zone).toInstant(), zone)

fun policyAt(zone: ZoneId, hour: Int, minute: Int, second: Int = 0): AdsPolicy =
    AdsPolicy(clockAt(zone, hour, minute, second)) { zone }

fun succeededVisit() = ExportVisit().apply { succeeded = true }

/** A state in which every rule is satisfied for both placements. */
fun allowedState(visit: ExportVisit? = succeededVisit()) = AdsState(
    config = AdsConfig(),
    consentResolved = true,
    canRequestAds = true,
    sessionNumber = 2,
    installDay = 3,
    interstitialShownThisSession = false,
    proPromptShownThisSession = false,
    interstitialHistoryMs = emptyList(),
    anyTimerRunning = false,
    inForeground = true,
    exportVisit = visit,
)

/** Thread-safe recording [Telemetry]. */
class FakeTelemetry : Telemetry {
    val events = CopyOnWriteArrayList<Pair<AllowedEvent, Map<AllowedParam, Any>>>()
    val entitlements = CopyOnWriteArrayList<EntitlementParam>()
    override fun log(event: AllowedEvent, params: Map<AllowedParam, Any>) { events += event to params }
    override fun screen(screen: ScreenName) = Unit
    override fun setEntitlement(value: EntitlementParam) { entitlements += value }
    override fun crashKey(key: CrashKey, value: Any) = Unit
    override fun breadcrumb(b: Breadcrumb) = Unit
    override fun recordNonFatal(t: Throwable) = Unit
}
