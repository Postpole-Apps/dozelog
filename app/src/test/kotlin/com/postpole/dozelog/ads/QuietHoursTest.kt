package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

/** The 21:00 (inclusive) to 07:00 (exclusive) window, in the device-local zone. Pure JVM. */
class QuietHoursTest {
    private data class Case(val hour: Int, val minute: Int, val quiet: Boolean)

    private val cases = listOf(
        Case(20, 59, false),
        Case(21, 0, true),
        Case(6, 59, true),
        Case(7, 0, false),
        Case(23, 30, true),
        Case(3, 0, true),
        Case(12, 0, false),
    )

    private val zones: List<ZoneId> = listOf(BERLIN, NEW_YORK)

    @Test fun isQuietHours_boundariesAndMidpoints() {
        for (zone in zones) for (c in cases) {
            val policy = policyAt(zone, c.hour, c.minute)
            assertEquals("$zone ${c.hour}:${c.minute}", c.quiet, policy.isQuietHours(policy.now()))
        }
    }

    @Test fun lastAndFirstSecondOfTheWindow() {
        for (zone in zones) {
            val last = policyAt(zone, 6, 59, 59)
            assertEquals(true, last.isQuietHours(last.now()))
            val before = policyAt(zone, 20, 59, 59)
            assertEquals(false, before.isQuietHours(before.now()))
        }
    }

    @Test fun banner_boundaries() {
        for (zone in zones) {
            val expected = mapOf((20 to 59) to true, (21 to 0) to false, (6 to 59) to false, (7 to 0) to true)
            for ((time, allowed) in expected) {
                val policy = policyAt(zone, time.first, time.second)
                assertEquals(
                    "$zone ${time.first}:${time.second}",
                    allowed,
                    policy.bannerAllowed(BannerScreen.HISTORY, true, allowedState()),
                )
            }
        }
    }

    @Test fun interstitial_boundaries() {
        for (zone in zones) {
            val expected = mapOf((20 to 59) to true, (21 to 0) to false, (6 to 59) to false, (7 to 0) to true)
            for ((time, allowed) in expected) {
                val policy = policyAt(zone, time.first, time.second)
                assertEquals(
                    "$zone ${time.first}:${time.second}",
                    allowed,
                    policy.interstitialAllowed(allowedState()),
                )
            }
        }
    }

    @Test fun zoneIsReadAtEvaluationTime() {
        var zone = BERLIN
        val clock = clockAt(BERLIN, 12, 0) // 10:00 UTC
        val policy = AdsPolicy(clock) { zone }
        assertEquals(false, policy.isQuietHours(policy.now())) // 12:00 in Berlin
        zone = ZoneId.of("Asia/Tokyo") // 19:00 there
        assertEquals(false, policy.isQuietHours(policy.now()))
        zone = ZoneId.of("Pacific/Auckland") // 22:00 there
        assertEquals(true, policy.isQuietHours(policy.now()))
    }
}
