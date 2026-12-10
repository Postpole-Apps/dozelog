package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Currency
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Currency for [locale] (India -> INR), or USD if the locale has no country/currency. */
fun defaultCurrencyFor(locale: Locale): String =
    try {
        Currency.getInstance(locale).currencyCode
    } catch (_: IllegalArgumentException) {
        "USD"
    } catch (_: NullPointerException) {
        "USD"
    }

/** The three display units. */
data class UnitChoices(val volume: VolumeUnit, val weight: WeightUnit, val length: LengthUnit)

/** US fl oz, lb oz and in for country US; ml, kg and cm everywhere else. UK fl oz is never a default. */
fun defaultUnitsFor(locale: Locale): UnitChoices =
    if (locale.country == "US") {
        UnitChoices(VolumeUnit.US_FL_OZ, WeightUnit.LB_OZ, LengthUnit.IN)
    } else {
        UnitChoices(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)
    }

/** Route names for the start-destination gate. */
object StartGate {
    const val SETUP = "setup"
    const val TODAY = "today"

    /** `today` only when setup is complete and the adult confirmation was given. */
    fun startDestination(setupComplete: Boolean, adultConfirmed: Boolean): String =
        if (setupComplete && adultConfirmed) TODAY else SETUP
}

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    /** Whether to use Material You dynamic colours (Android 12+). */
    val dynamicColor: Flow<Boolean> = dataStore.data.map { it[DYNAMIC_COLOR] ?: false }

    val themeMode: Flow<ThemeMode> = dataStore.data.map { prefs ->
        prefs[THEME_MODE]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM
    }

    /** User's choice, or the device-locale currency until they pick one. */
    val defaultCurrency: Flow<String> = dataStore.data.map {
        it[DEFAULT_CURRENCY] ?: defaultCurrencyFor(Locale.getDefault())
    }

    val volumeUnit: Flow<VolumeUnit> = dataStore.data.map { prefs ->
        VolumeUnit.entries.firstOrNull { it.name == prefs[VOLUME_UNIT] } ?: defaultUnitsFor(Locale.getDefault()).volume
    }

    val weightUnit: Flow<WeightUnit> = dataStore.data.map { prefs ->
        WeightUnit.entries.firstOrNull { it.name == prefs[WEIGHT_UNIT] } ?: defaultUnitsFor(Locale.getDefault()).weight
    }

    val lengthUnit: Flow<LengthUnit> = dataStore.data.map { prefs ->
        LengthUnit.entries.firstOrNull { it.name == prefs[LENGTH_UNIT] } ?: defaultUnitsFor(Locale.getDefault()).length
    }

    val setupComplete: Flow<Boolean> = dataStore.data.map { it[SETUP_COMPLETE] ?: false }

    val adultConfirmed: Flow<Boolean> = dataStore.data.map { it[ADULT_CONFIRMED] ?: false }

    suspend fun setUnits(volume: VolumeUnit, weight: WeightUnit, length: LengthUnit) {
        dataStore.edit {
            it[VOLUME_UNIT] = volume.name
            it[WEIGHT_UNIT] = weight.name
            it[LENGTH_UNIT] = length.name
        }
    }

    /** Marks first-run setup as done and the 18+ confirmation as given, in one edit. */
    suspend fun completeSetup() {
        dataStore.edit {
            it[ADULT_CONFIRMED] = true
            it[SETUP_COMPLETE] = true
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[DYNAMIC_COLOR] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_MODE] = mode.name }
    }

    suspend fun setDefaultCurrency(code: String) {
        dataStore.edit { it[DEFAULT_CURRENCY] = code }
    }

    private companion object {
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_CURRENCY = stringPreferencesKey("default_currency")
        val VOLUME_UNIT = stringPreferencesKey("volume_unit")
        val WEIGHT_UNIT = stringPreferencesKey("weight_unit")
        val LENGTH_UNIT = stringPreferencesKey("length_unit")
        val SETUP_COMPLETE = booleanPreferencesKey("setup_complete")
        val ADULT_CONFIRMED = booleanPreferencesKey("adult_confirmed")
    }
}
