package com.postpole.dozelog.ui.quicklog

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.postpole.dozelog.domain.quicklog.BottleAmounts
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.ui.theme.DozelogTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class BottleAmountTest {
    @get:Rule val rule = createComposeRule()

    private val env = QuickLogEnv(true, LocalTime.NOON, LocalDate.of(2027, 1, 15))

    @Test
    fun mlStepperMovesByTenAndStopsAtZero() {
        assertEquals(130.0, BottleAmounts.step(120.0, VolumeUnit.ML, +1), 1e-9)
        assertEquals(110.0, BottleAmounts.step(120.0, VolumeUnit.ML, -1), 1e-9)
        assertEquals(0.0, BottleAmounts.step(10.0, VolumeUnit.ML, -1), 1e-9)
        assertEquals(0.0, BottleAmounts.step(0.0, VolumeUnit.ML, -1), 1e-9)
        assertEquals(0.0, BottleAmounts.step(5.0, VolumeUnit.ML, -1), 1e-9)
    }

    @Test
    fun usFlOzStepperMovesByHalfAnOunce() {
        val four = VolumeUnit.US_FL_OZ.toMl(4.0)
        assertEquals(4.5, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.step(four, VolumeUnit.US_FL_OZ, +1)), 1e-9)
        assertEquals(3.5, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.step(four, VolumeUnit.US_FL_OZ, -1)), 1e-9)
        assertEquals(0.0, BottleAmounts.step(VolumeUnit.US_FL_OZ.toMl(0.25), VolumeUnit.US_FL_OZ, -1), 1e-9)
    }

    @Test
    fun typedUsAmountIsStoredAsMl() {
        assertEquals(125.6875, BottleAmounts.parseTyped("4.25", VolumeUnit.US_FL_OZ)!!, 0.001)
    }

    @Test
    fun typed4Point3RoundsToAQuarter() {
        val ml = BottleAmounts.parseTyped("4.3", VolumeUnit.US_FL_OZ)!!
        assertEquals(4.25, VolumeUnit.US_FL_OZ.fromMl(ml), 1e-9)
        assertEquals(125.6875, ml, 0.001)
    }

    @Test
    fun typedUkAmount() {
        assertEquals(113.65225, BottleAmounts.parseTyped("4.0", VolumeUnit.UK_FL_OZ)!!, 1e-9)
    }

    @Test
    fun typedLimits() {
        assertEquals(999.0, BottleAmounts.parseTyped("999", VolumeUnit.ML)!!, 0.0)
        assertNull(BottleAmounts.parseTyped("1000", VolumeUnit.ML))
        assertNull(BottleAmounts.parseTyped("12.5", VolumeUnit.ML))
        assertNull(BottleAmounts.parseTyped("", VolumeUnit.ML))
        assertNull(BottleAmounts.parseTyped("34", VolumeUnit.US_FL_OZ))
        assertEquals(33.75, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.parseTyped("33.75", VolumeUnit.US_FL_OZ)!!), 1e-9)
        assertEquals(4.25, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.parseTyped("4,3", VolumeUnit.US_FL_OZ)!!), 1e-9)
    }

    @Test
    fun mlTypedZeroDisablesSave() {
        val ml = BottleAmounts.parseTyped("0", VolumeUnit.ML)!!
        assertFalse(BottleAmounts.canSave(ml))
        assertTrue(BottleAmounts.canSave(BottleAmounts.parseTyped("1", VolumeUnit.ML)!!))
    }

    @Test
    fun defaultIsTheLastAmountElse120MlOrFourFlOz() {
        assertEquals(95.0, BottleAmounts.defaultMl(VolumeUnit.ML, 95.0), 0.0)
        assertEquals(120.0, BottleAmounts.defaultMl(VolumeUnit.ML, null), 0.0)
        assertEquals(4.0, VolumeUnit.US_FL_OZ.fromMl(BottleAmounts.defaultMl(VolumeUnit.US_FL_OZ, null)), 1e-9)
        assertEquals(95.0, BottleAmounts.defaultMl(VolumeUnit.US_FL_OZ, 95.0), 0.0)
    }

    @Test
    fun sheetStartsAtTheDefaultAndSaveIsDisabledAtZero() {
        var saved: Double? = null
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                BottleSheet(env, VolumeUnit.ML, lastBottleMl = null, onDismiss = {}, onSave = { _, ml, _, _ -> saved = ml })
            }
        }
        rule.onNodeWithText("120").assertExists()
        rule.onNodeWithText("Save").assertIsEnabled()
        repeat(12) { rule.onNodeWithContentDescription("Less").performClick() }
        rule.onNodeWithText("0").assertExists()
        rule.onNodeWithText("Save").assertIsNotEnabled()
        repeat(2) { rule.onNodeWithContentDescription("More").performClick() }
        rule.onNodeWithText("Save").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(20.0, saved!!, 1e-9)
    }

    @Test
    fun sheetStartsAtTheLastAmount() {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                BottleSheet(env, VolumeUnit.US_FL_OZ, VolumeUnit.US_FL_OZ.toMl(4.25), onDismiss = {}, onSave = { _, _, _, _ -> })
            }
        }
        rule.onNodeWithText("4.25").assertExists()
    }
}
