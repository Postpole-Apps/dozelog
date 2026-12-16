package com.postpole.dozelog.ui.common

import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.formatVolume
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class RowSemanticsTest {
    @Test
    fun joinsTitleAndSummaryPartsWithCommas() {
        assertEquals("Bottle, 08:00, 120 ml", rowDescription("Bottle", "08:00 · 120 ml"))
    }

    @Test
    fun aTitleAloneIsKept() {
        assertEquals("Note", rowDescription("Note", ""))
    }

    @Test
    fun amountsFollowTheUsersUnits() {
        val ml = formatVolume(120.0, VolumeUnit.ML, Locale.US)
        val oz = formatVolume(120.0, VolumeUnit.US_FL_OZ, Locale.US)
        assertEquals("Bottle, 08:00, $ml", rowDescription("Bottle", "08:00 · $ml"))
        assertEquals("Bottle, 08:00, $oz", rowDescription("Bottle", "08:00 · $oz"))
    }
}
