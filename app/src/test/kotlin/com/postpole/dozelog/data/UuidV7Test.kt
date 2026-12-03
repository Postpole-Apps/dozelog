package com.postpole.dozelog.data

import com.postpole.dozelog.data.id.newId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class UuidV7Test {
    private val shape = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun hundredThousandIdsAreUniqueLowercaseAndWellFormed() {
        val clock = MutableClock(1_700_000_000_000L)
        val random = Random(42)
        val ids = List(100_000) { newId(clock, random).also { clock.millis += 1 } }

        assertEquals(100_000, ids.toSet().size)
        ids.forEach { id ->
            assertEquals(36, id.length)
            assertEquals(id.lowercase(), id)
            assertTrue(id, shape.matches(id))
            assertEquals('7', id[14])
            assertTrue("variant 10xx: $id", id[19] in "89ab")
        }
    }

    @Test
    fun sortsInCreationOrderForAnAdvancingClock() {
        val clock = MutableClock(1_700_000_000_000L)
        val random = Random(7)
        val ids = List(100_000) { newId(clock, random).also { clock.millis += 1 } }
        assertEquals(ids, ids.sorted())
    }

    @Test
    fun timestampIsTheFirst48Bits() {
        val id = newId(MutableClock(0x0123_4567_89ABL), Random(1))
        assertEquals("01234567-89ab", id.substring(0, 13))
    }
}
