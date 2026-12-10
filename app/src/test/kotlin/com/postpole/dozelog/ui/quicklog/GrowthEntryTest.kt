package com.postpole.dozelog.ui.quicklog

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.today.TodayTestEnv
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class GrowthEntryTest {
    @get:Rule val rule = createComposeRule()

    @get:Rule val tmp = TemporaryFolder()
    private var env: TodayTestEnv? = null
    private val today = LocalDate.of(2027, 1, 15)
    private val saved = CopyOnWriteArrayList<QuickLogRequest.Growth>()

    @After fun tearDown() {
        env?.close()
    }

    private fun showSheet(units: UnitPrefs) = rule.setContent {
        DozelogTheme(darkTheme = false) {
            GrowthEntrySheet(units, today, ZoneOffset.UTC, onSave = { saved += it }, onDismiss = {})
        }
    }

    private val lbOz = UnitPrefs(VolumeUnit.US_FL_OZ, WeightUnit.LB_OZ, LengthUnit.IN)
    private val metric = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)

    private fun type(label: String, text: String) {
        rule.onNodeWithText(label).performScrollTo().performTextInput(text)
    }

    @Test
    fun saveIsDisabledWithNothingEntered() {
        showSheet(metric)
        rule.onNodeWithText("Save").assertIsNotEnabled()
        rule.onNodeWithText("Add at least one measurement.").performScrollTo()
    }

    @Test
    fun nineLbNineOzIs4337Grams() {
        showSheet(lbOz)
        type("Weight (lb)", "9")
        type("oz", "9")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()

        val row = saved.single()
        assertEquals(4337.48, row.weightG!!, 0.01)
        assertNull(row.lengthMm)
        assertNull(row.headMm)
        assertEquals(today.atStartOfDay(ZoneOffset.UTC).toInstant(), row.measuredAt)
    }

    @Test
    fun fiftyFivePointFiveCmIs555Mm() {
        showSheet(metric)
        type("Length (cm)", "55.5")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()

        assertEquals(555.0, saved.single().lengthMm!!, 0.0001)
    }

    @Test
    fun aHeadOfFifteenInchesIs381Mm() {
        showSheet(lbOz)
        type("Head size (in)", "15.0")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()

        assertEquals(381.0, saved.single().headMm!!, 0.0001)
    }

    @Test
    fun kilogramsAreStoredAsGrams() {
        showSheet(metric)
        type("Weight (kg)", "4.25")
        rule.onNodeWithText("Save").assertIsEnabled().performClick()

        assertEquals(4250.0, saved.single().weightG!!, 0.0001)
    }

    @Test
    fun aHalfTypedMeasureBlocksSave() {
        showSheet(metric)
        type("Length (cm)", "55.5")
        type("Head size (cm)", "abc")
        rule.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun ouncesAbovePoundsRangeAreRejected() {
        assertNull(GrowthMath.weightGrams(WeightUnit.LB_OZ, "", "9", "16"))
        assertNotNull(GrowthMath.weightGrams(WeightUnit.LB_OZ, "", "9", "15.9"))
        assertNotNull(GrowthMath.weightGrams(WeightUnit.LB_OZ, "", "", "5"))
        assertNull(GrowthMath.weightGrams(WeightUnit.LB_OZ, "", "", ""))
    }

    @Test
    fun aFutureDateCannotBeSelected() {
        assertTrue(GrowthMath.isSelectable(today, today))
        assertTrue(GrowthMath.isSelectable(today.minusDays(1), today))
        assertFalse(GrowthMath.isSelectable(today.plusDays(1), today))
    }

    @Test
    fun savingAGrowthRowCallsOnGrowthSavedForToday() = runBlocking {
        val e = TodayTestEnv(tmp.root).also { env = it }
        e.seedBaby("a")
        e.prompts.reachSheetEligibility()
        e.prompts.stats.days = 14

        e.saver.save("a", QuickLogRequest.Growth(Instant.ofEpochMilli(T0), 4000.0, null, null, null))

        assertEquals(1, e.hooks.growthSaved.get())
        assertEquals(0, e.hooks.entrySaved.get())
        assertEquals(1, e.savedEvents().size)
        val pending = e.prompts.pending().single()
        assertEquals(ProTrigger.GROWTH_LOGGED, pending.trigger)
        assertEquals(PromptScreen.TODAY, pending.screen)
    }
}
