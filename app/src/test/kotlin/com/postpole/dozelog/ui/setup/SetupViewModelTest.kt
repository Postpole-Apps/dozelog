package com.postpole.dozelog.ui.setup

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class SetupViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private val sink = RecordingSink()

    @Before fun setUp() {
        env = DbEnv(tmp.newFolder())
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() = env.close()

    private fun viewModel(locale: Locale = Locale.US) = SetupViewModel(
        settings, env.babies, GuardedTelemetry(sink, debug = true), env.clock, Random(1), "Baby", locale,
    )

    @Test fun prefillForUnitedStatesIsUsUnits() {
        val s = viewModel(Locale.forLanguageTag("en-US")).state.value
        assertEquals(VolumeUnit.US_FL_OZ, s.volume)
        assertEquals(WeightUnit.LB_OZ, s.weight)
        assertEquals(LengthUnit.IN, s.length)
    }

    @Test fun prefillForBritainAndGermanyIsMetric() {
        for (locale in listOf(Locale.forLanguageTag("en-GB"), Locale.forLanguageTag("de-DE"))) {
            val s = viewModel(locale).state.value
            assertEquals(VolumeUnit.ML, s.volume)
            assertEquals(WeightUnit.KG, s.weight)
            assertEquals(LengthUnit.CM, s.length)
        }
    }

    @Test fun canStartOnlyOnceAdultIsConfirmed() {
        val vm = viewModel()
        assertFalse(vm.state.value.canStart)
        vm.onAdultConfirmed(true)
        assertTrue(vm.state.value.canStart)
        vm.onAdultConfirmed(false)
        assertFalse(vm.state.value.canStart)
    }

    @Test fun startDoesNothingWithoutTheAdultConfirmation() = runBlocking {
        val vm = viewModel()
        vm.startLogging()
        assertTrue(env.babies.observeAll().first().isEmpty())
        assertFalse(settings.setupComplete.first())
        assertTrue(sink.events.isEmpty())
    }

    @Test fun blankNameSavesTheDefaultName() = runBlocking {
        val vm = viewModel()
        vm.onName("   ")
        vm.onAdultConfirmed(true)
        vm.startLogging()
        assertEquals(listOf("Baby"), env.babies.observeAll().first().map { it.name })
    }

    @Test fun nameIsCappedAtFortyCharacters() {
        val vm = viewModel()
        vm.onName("x".repeat(MAX_NAME_LENGTH + 5))
        assertEquals(MAX_NAME_LENGTH, vm.state.value.name.length)
    }

    @Test fun startWritesFlagsUnitsOneBabyAndTheEvent() = runBlocking {
        val vm = viewModel(Locale.US)
        val birth = LocalDate.of(2026, 1, 2)
        vm.onName("  Robin ")
        vm.onBirthDate(birth)
        vm.onAdultConfirmed(true)
        vm.startLogging()

        assertTrue(settings.setupComplete.first())
        assertTrue(settings.adultConfirmed.first())
        assertEquals(VolumeUnit.US_FL_OZ, settings.volumeUnit.first())
        assertEquals(WeightUnit.LB_OZ, settings.weightUnit.first())
        assertEquals(LengthUnit.IN, settings.lengthUnit.first())

        val babies = env.babies.observeAll().first()
        assertEquals(1, babies.size)
        assertEquals("Robin", babies[0].name)
        assertEquals(birth, babies[0].birthDate)
        assertEquals(0, babies[0].colorTag)

        assertEquals(1, sink.events.size)
        val (name, params) = sink.events[0]
        assertEquals("onboarding_complete", name)
        assertEquals(mapOf<String, Any>("units_volume" to "us_fl_oz", "units_weight" to "lb_oz"), params)
    }
}
