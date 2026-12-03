package com.postpole.dozelog.data.id

import com.postpole.dozelog.data.MutableClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class UuidV7Test {
    private val shape = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun hundredThousandIdsAreUniqueLowercaseAndWellFormed() {
        val clock = MutableClock(1_800_000_000_000L)
        val random = Random(42)
        val ids = List(100_000) { clock.nowMs += 1; newId(clock, random) }
        assertEquals(100_000, ids.toSet().size)
        ids.forEach { id ->
            assertEquals(36, id.length)
            assertEquals(id.lowercase(), id)
            assertTrue(id, shape.matches(id)) // version nibble 7, variant 10xx
            assertEquals('7', id[14])
            assertTrue(id[19] in "89ab")
        }
    }

    @Test
    fun sortsInCreationOrderWhenTheClockAdvances() {
        val clock = MutableClock(1_800_000_000_000L)
        val random = Random(7)
        val ids = List(100_000) { clock.nowMs += 1; newId(clock, random) }
        assertEquals(ids, ids.sorted())
    }

    @Test
    fun encodesTheMillisecondTimestampInTheFirst48Bits() {
        val ms = 1_800_000_123_456L
        val id = newId(MutableClock(ms), Random(1))
        assertEquals(ms, (id.substring(0, 8) + id.substring(9, 13)).toLong(16))
    }
}
