package com.postpole.dozelog.ui.quicklog

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class StartedEarlierTest {
    private val zone = ZoneOffset.UTC

    private fun at(hour: Int, minute: Int, day: Int = 15): Instant =
        LocalDateTime.of(2027, 1, day, hour, minute).toInstant(zone)

    @Test
    fun nowIsNow() {
        val now = at(8, 0)
        assertEquals(now, TimeChoice().resolve(now, zone))
    }

    @Test
    fun minusTenStartsTenMinutesBeforeNow() {
        val now = at(8, 0)
        assertEquals(now.minusSeconds(10 * 60), TimeChoice(minusMinutes = 10).resolve(now, zone))
        assertEquals(now.minusSeconds(5 * 60), TimeChoice(minusMinutes = 5).resolve(now, zone))
        assertEquals(now.minusSeconds(15 * 60), TimeChoice(minusMinutes = 15).resolve(now, zone))
    }

    @Test
    fun customTimeAfterMidnightMeansYesterday() {
        val now = at(0, 5)
        val custom = TimeChoice(customMinuteOfDay = 23 * 60 + 50)
        assertEquals(at(23, 50, day = 14), custom.resolve(now, zone))
    }

    @Test
    fun customTimeEarlierTodayStaysToday() {
        val now = at(8, 0)
        assertEquals(at(7, 30), TimeChoice(customMinuteOfDay = 7 * 60 + 30).resolve(now, zone))
        assertEquals(at(8, 0), TimeChoice(customMinuteOfDay = 8 * 60).resolve(now, zone)) // exactly now is today
        assertEquals(at(8, 1, day = 14), TimeChoice(customMinuteOfDay = 8 * 60 + 1).resolve(now, zone)) // a minute ahead is yesterday
    }

    @Test
    fun aCustomTimeNeverLandsAfterNow() {
        val now = at(13, 7)
        for (minuteOfDay in 0 until 24 * 60 step 17) {
            val start = TimeChoice(customMinuteOfDay = minuteOfDay).resolve(now, zone)
            assert(!start.isAfter(now)) { "$minuteOfDay resolved to $start" }
        }
    }
}
