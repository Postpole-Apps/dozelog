package com.postpole.dozelog.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BabyNameTest {
    @Test fun blankOrSpacesBecomesTheDefault() {
        assertEquals("Baby", babyName("", "Baby"))
        assertEquals("Baby", babyName("   ", "Baby"))
    }

    @Test fun nameIsTrimmedAndCappedAtForty() {
        assertEquals("Mia", babyName("  Mia ", "Baby"))
        assertEquals(40, babyName("x".repeat(60), "Baby").length)
    }

    @Test fun initialIsTheFirstGraphemeUpperCased() {
        assertEquals("M", initialOf("mia"))
        assertEquals("😀", initialOf("😀 Smile"))
        assertEquals("É", initialOf("élise"))
        assertEquals("", initialOf("  "))
    }
}
