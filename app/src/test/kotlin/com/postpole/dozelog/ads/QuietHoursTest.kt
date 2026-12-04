package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** 21:00 to 07:00 device-local, start inclusive and end exclusive, in more than one zone. */
class QuietHoursTest {
    private val zones = listOf(ZoneId.of("Europe/Berlin"), ZoneId.of("America/New_York"))

    private fun forEachZone(check: (ZoneId) -> Unit) = zones.forEach(check)

    private fun quiet(zone: ZoneId, hour: Int, minute: Int): Boolean {
        val policy = policyAt(zone, hour, minute)
        val now = ZonedDateTime.now(clockAt(zone, hour, minute))
        assertEquals("policy clock reads the injected time", now.toLocalTime(), policy.now().toLocalTime())
        return policy.isQuietHours(now)
    }

    @Test fun boundaries() = forEachZone { zone ->
        assertEquals("$zone 20:59", false, quiet(zone, 20, 59))
        assertEquals("$zone 21:00", true, quiet(zone, 21, 0))
        assertEquals("$zone 06:59", true, quiet(zone, 6, 59))
        assertEquals("$zone 07:00", false, quiet(zone, 7, 0))
    }

    @Test fun otherTimes() = forEachZone { zone ->
        assertEquals("$zone 23:30", true, quiet(zone, 23, 30))
        assertEquals("$zone 03:00", true, quiet(zone, 3, 0))
        assertEquals("$zone 12:00", false, quiet(zone, 12, 0))
        assertEquals("$zone 00:00", true, quiet(zone, 0, 0))
    }

    @Test fun banner_followsTheSameBoundaries() = forEachZone { zone ->
        fun allowed(h: Int, m: Int) = policyAt(zone, h, m).bannerAllowed(BannerScreen.HISTORY, true, openState())
        assertEquals("$zone 20:59", true, allowed(20, 59))
        assertEquals("$zone 21:00", false, allowed(21, 0))
        assertEquals("$zone 06:59", false, allowed(6, 59))
        assertEquals("$zone 07:00", true, allowed(7, 0))
    }

    @Test fun interstitial_followsTheSameBoundaries() = forEachZone { zone ->
        fun allowed(h: Int, m: Int) = policyAt(zone, h, m).interstitialAllowed(openState())
        assertEquals("$zone 20:59", true, allowed(20, 59))
        assertEquals("$zone 21:00", false, allowed(21, 0))
        assertEquals("$zone 06:59", false, allowed(6, 59))
        assertEquals("$zone 07:00", true, allowed(7, 0))
    }

    @Test fun zoneChange_usesTheCurrentZoneAtEvaluation() {
        // One instant: 12:00 in Berlin is 06:00 in New York, which is quiet there.
        val instant = TEST_DAY.atTime(12, 0).atZone(ZoneId.of("Europe/Berlin")).toInstant()
        var zone = ZoneId.of("Europe/Berlin")
        val policy = AdsPolicy(java.time.Clock.fixed(instant, ZoneId.of("UTC"))) { zone }
        assertEquals(false, policy.isQuietNow())
        zone = ZoneId.of("America/New_York")
        assertEquals(true, policy.isQuietNow())
    }
}
