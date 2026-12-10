package com.postpole.dozelog.ui.quicklog

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.until
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.domain.quicklog.GrowthInput
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.today.TodayHarness
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class GrowthEntryTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()

    private var harness: TodayHarness? = null

    @After fun tearDown() = harness?.close() ?: Unit

    private val today = LocalDate.of(2027, 1, 15)
    private val env = QuickLogEnv(true, LocalTime.NOON, today)

    @Test
    fun saveIsDisabledWithNothingEnteredAndEnabledWithOneMeasure() {
        rule.setContent {
            DozelogTheme(darkTheme = false) {
                GrowthEntrySheet(env, UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM), {}) { _, _, _, _, _ -> }
            }
        }
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithText("Add at least one measurement.").assertExists()
        rule.onNodeWithText("Length (cm)").performTextInput("55.5")
        rule.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun nineLbNineOzIs4337Grams() {
        assertEquals(4337.48, GrowthInput.weightGramsFromLbOz("9", "9")!!, 0.01)
    }

    @Test
    fun lbOzFieldsAreValidated() {
        assertNull(GrowthInput.weightGramsFromLbOz("", ""))
        assertNull(GrowthInput.weightGramsFromLbOz("9", "16"))
        assertNotNull(GrowthInput.weightGramsFromLbOz("9", "15.9"))
        assertNotNull(GrowthInput.weightGramsFromLbOz("", "5"))
    }

    @Test
    fun kgIsRoundedToTwoDecimals() {
        assertEquals(3460.0, GrowthInput.weightGramsFromKg("3.456")!!, 0.001)
        assertEquals(3450.0, GrowthInput.weightGramsFromKg("3,45")!!, 0.001)
        assertNull(GrowthInput.weightGramsFromKg("0"))
    }

    @Test
    fun fiftyFivePointFiveCmIs555Mm() {
        assertEquals(555.0, GrowthInput.lengthMm("55.5", LengthUnit.CM)!!, 1e-9)
    }

    @Test
    fun aHeadOf15InchesIs381Mm() {
        assertEquals(381.0, GrowthInput.lengthMm("15.0", LengthUnit.IN)!!, 0.001)
    }

    @Test
    fun aFutureDateCannotBeSelected() {
        val todayMillis = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertTrue(GrowthInput.isSelectableDate(todayMillis, today))
        assertTrue(GrowthInput.isSelectableDate(todayMillis - 86_400_000L, today))
        assertFalse(GrowthInput.isSelectableDate(todayMillis + 86_400_000L, today))
    }

    @Test
    fun savingGrowthCallsOnGrowthSavedWithToday() {
        val h = TodayHarness(tmp.newFolder()).also { harness = it }
        h.addBaby()
        runBlocking { until { h.vm.state.value.baby != null } }
        h.vm.saveGrowth(h.vm.today(), 4337.48, 555.0, null, null)
        runBlocking { until { h.triggers.growthScreens.isNotEmpty() } }
        assertEquals(listOf(PromptScreen.TODAY), h.triggers.growthScreens.toList())
        assertEquals(0, h.triggers.entrySaves.get())
        runBlocking { until { h.sink.events.any { it.first == "entry_saved" } } }
        assertEquals(emptyMap<String, Any>(), h.sink.events.first { it.first == "entry_saved" }.second)
        val rows = runBlocking { h.env.growthRepo.observe("baby-1").first() }
        assertEquals(1, rows.size)
        assertEquals(4337.48, rows.single().weightG!!, 0.001)
        assertEquals(555.0, rows.single().lengthMm!!, 0.001)
        assertEquals(T0, rows.single().measuredAt)
    }
}
