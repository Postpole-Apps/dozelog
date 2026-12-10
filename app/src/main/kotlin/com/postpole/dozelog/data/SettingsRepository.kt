package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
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
        prefs[VOLUME_UNIT]?.let { name -> VolumeUnit.entries.firstOrNull { it.name == name } }
            ?: UnitPrefs.forLocale(Locale.getDefault()).volume
    }

    val weightUnit: Flow<WeightUnit> = dataStore.data.map { prefs ->
        prefs[WEIGHT_UNIT]?.let { name -> WeightUnit.entries.firstOrNull { it.name == name } }
            ?: UnitPrefs.forLocale(Locale.getDefault()).weight
    }

    val lengthUnit: Flow<LengthUnit> = dataStore.data.map { prefs ->
        prefs[LENGTH_UNIT]?.let { name -> LengthUnit.entries.firstOrNull { it.name == name } }
            ?: UnitPrefs.forLocale(Locale.getDefault()).length
    }

    val setupComplete: Flow<Boolean> = dataStore.data.map { it[SETUP_COMPLETE] ?: false }

    val adultConfirmed: Flow<Boolean> = dataStore.data.map { it[ADULT_CONFIRMED] ?: false }

    /** The baby Today shows. It may name an archived or deleted baby; callers fall back (see CurrentBabySource). */
    val currentBabyId: Flow<String?> = dataStore.data.map { it[CURRENT_BABY_ID] }

    suspend fun setCurrentBabyId(id: String) {
        dataStore.edit { it[CURRENT_BABY_ID] = id }
    }

    /** Paused pumps: entry id -> when the pause began (epoch ms), from the `pump_paused_at:<entryId>` keys. */
    val pumpPausedAt: Flow<Map<String, Long>> = dataStore.data.map { prefs ->
        prefs.asMap().entries.mapNotNull { (key, value) ->
            if (key.name.startsWith(PUMP_PAUSED_PREFIX) && value is Long) key.name.removePrefix(PUMP_PAUSED_PREFIX) to value else null
        }.toMap()
    }

    suspend fun setPumpPausedAt(entryId: String, at: Long) {
        dataStore.edit { it[longPreferencesKey(PUMP_PAUSED_PREFIX + entryId)] = at }
    }

    suspend fun clearPumpPausedAt(entryId: String) {
        dataStore.edit { it.remove(longPreferencesKey(PUMP_PAUSED_PREFIX + entryId)) }
    }

    /** True once the notification permission was asked for, so it is asked only once. */
    val notifPermissionAsked: Flow<Boolean> = dataStore.data.map { it[NOTIF_PERMISSION_ASKED] ?: false }

    suspend fun markNotifPermissionAsked() {
        dataStore.edit { it[NOTIF_PERMISSION_ASKED] = true }
    }

    /** When the "notifications are off" card was dismissed (epoch ms), or null. */
    val notifCardDismissedAt: Flow<Long?> = dataStore.data.map { it[NOTIF_CARD_DISMISSED_AT] }

    suspend fun setNotifCardDismissedAt(at: Long) {
        dataStore.edit { it[NOTIF_CARD_DISMISSED_AT] = at }
    }

    suspend fun setUnits(prefs: UnitPrefs) {
        dataStore.edit {
            it[VOLUME_UNIT] = prefs.volume.name
            it[WEIGHT_UNIT] = prefs.weight.name
            it[LENGTH_UNIT] = prefs.length.name
        }
    }

    /** Both flags in one write, so the gate is never half open. */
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
        val CURRENT_BABY_ID = stringPreferencesKey("current_baby_id")
        val SETUP_COMPLETE = booleanPreferencesKey("setup_complete")
        val ADULT_CONFIRMED = booleanPreferencesKey("adult_confirmed")
        const val PUMP_PAUSED_PREFIX = "pump_paused_at:"
        val NOTIF_PERMISSION_ASKED = booleanPreferencesKey("notif_permission_asked")
        val NOTIF_CARD_DISMISSED_AT = longPreferencesKey("notif_card_dismissed_at")
    }
}
