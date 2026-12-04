package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class ProPromptQuietHoursTest {
    private val day = LocalDate.of(2026, 6, 15)

    /** The decision at local [time] in [zone]; the rest of the state allows a prompt. */
    private fun decisionAt(time: LocalTime, zone: ZoneId, trigger: ProTrigger = ProTrigger.GROWTH_LOGGED): PromptDecision {
        val now = day.atTime(time).atZone(zone).toInstant()
        val policy = ProPromptPolicy(java.time.Clock.fixed(now, zone)) { zone }
        val state = stateWith(pendingOf(trigger, firedAt = now.minus(Duration.ofHours(1))))
        return policy.decide(trigger, state = state, now = now)
    }

    private val zones = listOf("UTC", "Europe/Berlin", "Asia/Kolkata", "America/Los_Angeles").map(ZoneId::of)

    @Test fun restPointAt2059_shows() = zones.forEach {
        assertEquals(it.id, PromptDecision.SHOW, decisionAt(LocalTime.of(20, 59), it))
    }

    @Test fun restPointAt2100_defers() = zones.forEach {
        assertEquals(it.id, PromptDecision.DEFER, decisionAt(LocalTime.of(21, 0), it))
    }

    @Test fun restPointAt0659_defers() = zones.forEach {
        assertEquals(it.id, PromptDecision.DEFER, decisionAt(LocalTime.of(6, 59), it))
    }

    @Test fun restPointAt0700_shows() = zones.forEach {
        assertEquals(it.id, PromptDecision.SHOW, decisionAt(LocalTime.of(7, 0), it))
    }

    @Test fun midnightAndMiddleOfTheNight_defer_noonShows() {
        val zone = ZoneId.of("UTC")
        assertEquals(PromptDecision.DEFER, decisionAt(LocalTime.MIDNIGHT, zone))
        assertEquals(PromptDecision.DEFER, decisionAt(LocalTime.of(3, 30), zone))
        assertEquals(PromptDecision.SHOW, decisionAt(LocalTime.NOON, zone))
    }

    @Test fun theSheetFollowsTheSameBoundaries() {
        val zone = ZoneId.of("Europe/Berlin")
        val sheet = ProTrigger.ENTRIES_MILESTONE
        assertEquals(PromptDecision.SHOW, decisionAt(LocalTime.of(20, 59), zone, sheet))
        assertEquals(PromptDecision.DEFER, decisionAt(LocalTime.of(21, 0), zone, sheet))
        assertEquals(PromptDecision.DEFER, decisionAt(LocalTime.of(6, 59), zone, sheet))
        assertEquals(PromptDecision.SHOW, decisionAt(LocalTime.of(7, 0), zone, sheet))
    }

    @Test fun quietHours_areTheAdsPolicyRule() {
        // One implementation: the prompt policy agrees with AdsPolicy at every boundary minute.
        val zone = ZoneId.of("UTC")
        val ads = policyAt(zone, 12, 0)
        listOf(LocalTime.of(20, 59), LocalTime.of(21, 0), LocalTime.of(6, 59), LocalTime.of(7, 0)).forEach {
            val quiet = ads.isQuietHours(day.atTime(it).atZone(zone))
            val expected = if (quiet) PromptDecision.DEFER else PromptDecision.SHOW
            assertEquals(it.toString(), expected, decisionAt(it, zone))
        }
    }
}
