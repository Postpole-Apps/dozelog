package com.postpole.dozelog.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.babyName
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.VolumeUnitParam
import com.postpole.dozelog.telemetry.WeightUnitParam
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import kotlin.random.Random

/** Everything on the Setup screen. Nothing is saved until Start logging. */
data class SetupUiState(
    val name: String = "",
    val birthDate: LocalDate? = null,
    val units: UnitPrefs,
    val adultConfirmed: Boolean = false,
) {
    /** The adult confirmation is the only thing that blocks Start logging. */
    val canStart: Boolean get() = adultConfirmed
}

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val babies: BabyRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
    private val random: Random,
    locale: Locale,
) : ViewModel() {
    private val _state = MutableStateFlow(SetupUiState(units = UnitPrefs.forLocale(locale)))
    val state: StateFlow<SetupUiState> = _state

    private val _done = MutableStateFlow(false)

    /** True once Start logging has finished writing; the screen then opens Today. */
    val done: StateFlow<Boolean> = _done

    private var starting = false

    val today: LocalDate get() = LocalDate.now(clock.withZone(zone))

    fun setName(value: String) = _state.update { it.copy(name = value) }

    fun setBirthDate(value: LocalDate?) = _state.update { it.copy(birthDate = value) }

    fun setVolume(value: VolumeUnit) = _state.update { it.copy(units = it.units.copy(volume = value)) }

    fun setWeight(value: WeightUnit) = _state.update { it.copy(units = it.units.copy(weight = value)) }

    fun setLength(value: LengthUnit) = _state.update { it.copy(units = it.units.copy(length = value)) }

    fun setAdultConfirmed(value: Boolean) = _state.update { it.copy(adultConfirmed = value) }

    /** Ignored until the adult row is checked, and while a start is already running. */
    fun start(defaultName: String) {
        if (starting || !_state.value.canStart) return
        starting = true
        viewModelScope.launch {
            try {
                submit(defaultName)
                _done.value = true
            } finally {
                starting = false
            }
        }
    }

    suspend fun submit(defaultName: String) {
        val s = _state.value
        if (!s.canStart) return
        settings.setUnits(s.units)
        babies.add(
            Baby(
                id = newId(clock, random),
                name = babyName(s.name, defaultName),
                birthDate = s.birthDate,
                colorTag = 0,
                createdAt = clock.millis(),
                updatedAt = 0,
                deviceId = "",
            ),
        )
        settings.completeSetup()
        telemetry.log(
            AllowedEvent.ONBOARDING_COMPLETE,
            mapOf(
                AllowedParam.UNITS_VOLUME to s.units.volume.param(),
                AllowedParam.UNITS_WEIGHT to s.units.weight.param(),
            ),
        )
    }

    private fun VolumeUnit.param() = when (this) {
        VolumeUnit.ML -> VolumeUnitParam.ML
        VolumeUnit.US_FL_OZ -> VolumeUnitParam.US_FL_OZ
        VolumeUnit.UK_FL_OZ -> VolumeUnitParam.UK_FL_OZ
    }

    private fun WeightUnit.param() = when (this) {
        WeightUnit.LB_OZ -> WeightUnitParam.LB_OZ
        WeightUnit.KG, WeightUnit.G -> WeightUnitParam.KG
    }
}
