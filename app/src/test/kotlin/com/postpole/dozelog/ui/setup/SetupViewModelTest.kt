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
import java.time.ZoneOffset
import java.util.Locale
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class SetupViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private val sink = RecordingSink()

    @Before fun setUp() {
        env = DbEnv(tmp.root)
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() = env.close()

    private fun vm(locale: Locale = Locale.US) = SetupViewModel(
        settings, env.babies, GuardedTelemetry(sink, debug = true), env.clock, ZoneOffset.UTC, Random(7), locale,
    )

    @Test
    fun enUsPrefillsUsUnits() {
        val units = vm(Locale("en", "US")).state.value.units
        assertEquals(VolumeUnit.US_FL_OZ, units.volume)
        assertEquals(WeightUnit.LB_OZ, units.weight)
        assertEquals(LengthUnit.IN, units.length)
    }

    @Test
    fun enGbAndDeDePrefillMetricUnitsNeverUkFlOz() {
        for (locale in listOf(Locale("en", "GB"), Locale("de", "DE"))) {
            val units = vm(locale).state.value.units
            assertEquals(VolumeUnit.ML, units.volume)
            assertEquals(WeightUnit.KG, units.weight)
            assertEquals(LengthUnit.CM, units.length)
        }
    }

    @Test
    fun canStartOnlyAfterTheAdultConfirmation() {
        val vm = vm()
        assertFalse(vm.state.value.canStart)
        vm.setAdultConfirmed(true)
        assertTrue(vm.state.value.canStart)
        vm.setAdultConfirmed(false)
        assertFalse(vm.state.value.canStart)
    }

    @Test
    fun submitWithoutTheAdultConfirmationWritesNothing() = runBlocking {
        vm().submit("Baby")
        assertFalse(settings.setupComplete.first())
        assertFalse(settings.adultConfirmed.first())
        assertTrue(env.babies.observeAll().first().isEmpty())
        assertTrue(sink.events.isEmpty())
    }

    @Test
    fun startWithoutTheAdultConfirmationCannotContinue() = runBlocking {
        val vm = vm()
        vm.setName("Mia") // an optional name alone is not enough
        vm.start("Baby")
        assertFalse(vm.done.value)
        assertFalse(settings.setupComplete.first())
        assertTrue(env.babies.observeAll().first().isEmpty())
    }

    @Test
    fun blankNameSavesTheDefaultName() = runBlocking {
        val vm = vm()
        vm.setName("   ")
        vm.setAdultConfirmed(true)
        vm.submit("Baby")
        assertEquals(listOf("Baby"), env.babies.observeAll().first().map { it.name })
    }

    @Test
    fun startWritesBothFlagsOneBabyAndTheUnits() = runBlocking {
        val vm = vm(Locale("en", "US"))
        vm.setName("Mia")
        vm.setLength(LengthUnit.CM)
        vm.setAdultConfirmed(true)

        vm.submit("Baby")

        assertTrue(settings.setupComplete.first())
        assertTrue(settings.adultConfirmed.first())
        val babies = env.babies.observeAll().first()
        assertEquals(1, babies.size)
        assertEquals("Mia", babies.single().name)
        assertEquals(0, babies.single().colorTag)
        assertEquals(VolumeUnit.US_FL_OZ, settings.volumeUnit.first())
        assertEquals(WeightUnit.LB_OZ, settings.weightUnit.first())
        assertEquals(LengthUnit.CM, settings.lengthUnit.first())
    }

    @Test
    fun startLogsOnboardingCompleteWithExactlyTheTwoUnitParams() = runBlocking {
        val vm = vm(Locale("de", "DE"))
        vm.setName("Mia")
        vm.setAdultConfirmed(true)

        vm.submit("Baby")

        val events = sink.events.toList()
        assertEquals(1, events.size)
        assertEquals("onboarding_complete", events.single().first)
        assertEquals(mapOf<String, Any>("units_volume" to "ml", "units_weight" to "kg"), events.single().second)
    }
}
