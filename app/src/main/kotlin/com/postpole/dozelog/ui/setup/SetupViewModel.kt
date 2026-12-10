package com.postpole.dozelog.ui.setup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.defaultUnitsFor
import com.postpole.dozelog.data.id.newId
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.VolumeUnitParam
import com.postpole.dozelog.telemetry.WeightUnitParam
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import kotlin.random.Random

const val MAX_NAME_LENGTH = 40

/** Everything on the Setup screen. Nothing is saved until Start logging. */
data class SetupUiState(
    val name: String = "",
    val birthDate: LocalDate? = null,
    val volume: VolumeUnit = VolumeUnit.ML,
    val weight: WeightUnit = WeightUnit.KG,
    val length: LengthUnit = LengthUnit.CM,
    val adultConfirmed: Boolean = false,
) {
    /** Start logging stays disabled until the 18+ row is checked. */
    val canStart: Boolean get() = adultConfirmed
}

@HiltViewModel
class SetupViewModel internal constructor(
    private val settings: SettingsRepository,
    private val babies: BabyRepository,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val random: Random,
    private val defaultName: String,
    locale: Locale,
) : ViewModel() {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        settings: SettingsRepository,
        babies: BabyRepository,
        telemetry: Telemetry,
        clock: Clock,
        random: Random,
    ) : this(settings, babies, telemetry, clock, random, context.getString(R.string.default_baby_name), Locale.getDefault())

    private val _state = MutableStateFlow(
        defaultUnitsFor(locale).let { SetupUiState(volume = it.volume, weight = it.weight, length = it.length) },
    )
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    private val _done = Channel<Unit>(Channel.CONFLATED)

    /** Emits once, after setup has been saved. */
    val done: Flow<Unit> = _done.receiveAsFlow()

    /** Today in the device's zone, the latest selectable birth date. */
    fun today(): LocalDate = LocalDate.now(clock.withZone(ZoneId.systemDefault()))

    fun onName(value: String) = _state.update { it.copy(name = value.take(MAX_NAME_LENGTH)) }

    fun onBirthDate(value: LocalDate?) = _state.update { it.copy(birthDate = value) }

    fun onVolume(value: VolumeUnit) = _state.update { it.copy(volume = value) }

    fun onWeight(value: WeightUnit) = _state.update { it.copy(weight = value) }

    fun onLength(value: LengthUnit) = _state.update { it.copy(length = value) }

    fun onAdultConfirmed(value: Boolean) = _state.update { it.copy(adultConfirmed = value) }

    fun start() {
        if (!_state.value.canStart) return
        viewModelScope.launch {
            startLogging()
            _done.trySend(Unit)
        }
    }

    /** Saves units and the first baby, sets both flags in one edit, logs `onboarding_complete`. */
    suspend fun startLogging() {
        val s = _state.value
        if (!s.canStart) return
        settings.setUnits(s.volume, s.weight, s.length)
        val now = clock.millis()
        babies.add(
            Baby(
                id = newId(clock, random),
                name = s.name.trim().ifBlank { defaultName },
                birthDate = s.birthDate,
                colorTag = 0,
                createdAt = now,
                updatedAt = now,
                deviceId = "",
            ),
        )
        settings.completeSetup()
        telemetry.log(
            AllowedEvent.ONBOARDING_COMPLETE,
            mapOf(
                AllowedParam.UNITS_VOLUME to s.volume.toParam(),
                AllowedParam.UNITS_WEIGHT to s.weight.toParam(),
            ),
        )
    }
}

private fun VolumeUnit.toParam(): VolumeUnitParam = when (this) {
    VolumeUnit.ML -> VolumeUnitParam.ML
    VolumeUnit.US_FL_OZ -> VolumeUnitParam.US_FL_OZ
    VolumeUnit.UK_FL_OZ -> VolumeUnitParam.UK_FL_OZ
}

private fun WeightUnit.toParam(): WeightUnitParam = when (this) {
    WeightUnit.LB_OZ -> WeightUnitParam.LB_OZ
    WeightUnit.KG, WeightUnit.G -> WeightUnitParam.KG
}
