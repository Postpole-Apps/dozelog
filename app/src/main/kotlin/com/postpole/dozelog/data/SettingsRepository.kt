package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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

    /** How many times the system notification prompt was refused. At two we stop asking (see NotificationPermissionPolicy). */
    val notifDenialCount: Flow<Int> = dataStore.data.map { it[NOTIF_DENIAL_COUNT] ?: 0 }

    suspend fun recordNotifDenied() {
        dataStore.edit { it[NOTIF_DENIAL_COUNT] = (it[NOTIF_DENIAL_COUNT] ?: 0) + 1 }
    }

    /** Epoch ms when the "notifications are off" card was dismissed, or null if it never was. */
    val notifDeniedDismissedAt: Flow<Long?> = dataStore.data.map { it[NOTIF_DENIED_DISMISSED_AT] }

    suspend fun dismissNotifDeniedCard(nowMs: Long) {
        dataStore.edit { it[NOTIF_DENIED_DISMISSED_AT] = nowMs }
    }

    /** Epoch ms of the last successful backup or restore, or null if there never was one. Not in the backup file. */
    val lastBackupAt: Flow<Long?> = dataStore.data.map { it[LAST_BACKUP_AT] }

    suspend fun recordBackup(nowMs: Long) {
        dataStore.edit { it[LAST_BACKUP_AT] = nowMs }
    }

    /** Epoch ms when the "save a backup" card was dismissed, or null if it never was. Not in the backup file. */
    val backupNudgeDismissedAt: Flow<Long?> = dataStore.data.map { it[BACKUP_NUDGE_DISMISSED_AT] }

    suspend fun dismissBackupNudge(nowMs: Long) {
        dataStore.edit { it[BACKUP_NUDGE_DISMISSED_AT] = nowMs }
    }

    /** The optional feed reminder. Off by default. */
    val feedReminderEnabled: Flow<Boolean> = dataStore.data.map { it[FEED_REMINDER_ENABLED] ?: false }

    /** Pro's chosen interval in minutes, or null (free users, and Pro until they choose, get 3 hours). */
    val feedReminderIntervalMin: Flow<Int?> = dataStore.data.map { it[FEED_REMINDER_INTERVAL_MIN] }

    suspend fun setFeedReminderEnabled(enabled: Boolean) {
        dataStore.edit { it[FEED_REMINDER_ENABLED] = enabled }
    }

    suspend fun setFeedReminderIntervalMin(minutes: Int) {
        dataStore.edit { it[FEED_REMINDER_INTERVAL_MIN] = minutes }
    }

    suspend fun setCurrentBabyId(id: String) {
        dataStore.edit { it[CURRENT_BABY_ID] = id }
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

    /**
     * Forgets what belongs to the baby data: the current baby, the setup flag (so the app opens on Setup) and the
     * feed reminder choices. Units, theme, currency, the 18+ confirmation and the notification prompt count stay.
     */
    suspend fun clearBabyData() {
        dataStore.edit {
            it.remove(CURRENT_BABY_ID)
            it.remove(SETUP_COMPLETE)
            it.remove(FEED_REMINDER_ENABLED)
            it.remove(FEED_REMINDER_INTERVAL_MIN)
        }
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
        val NOTIF_DENIAL_COUNT = intPreferencesKey("notif_denial_count")
        val FEED_REMINDER_ENABLED = booleanPreferencesKey("feed_reminder_enabled")
        val FEED_REMINDER_INTERVAL_MIN = intPreferencesKey("feed_reminder_interval_min")
        val NOTIF_DENIED_DISMISSED_AT = longPreferencesKey("notif_denied_dismissed_at")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val BACKUP_NUDGE_DISMISSED_AT = longPreferencesKey("backup_nudge_dismissed_at")
    }
}
