package com.postpole.dozelog.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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

    /** The folder (a tree Uri string) for the weekly automatic backup, or null while it is off. Not in the backup file. */
    val autoBackupFolder: Flow<String?> = dataStore.data.map { it[AUTO_BACKUP_FOLDER] }

    /** True after an automatic backup failed, until it works again or the folder is chosen again. */
    val autoBackupNeedsAttention: Flow<Boolean> = dataStore.data.map { it[AUTO_BACKUP_ATTENTION] ?: false }

    /** Turns the automatic backup on for [folder] and clears any earlier failure. */
    suspend fun setAutoBackupFolder(folder: String) {
        dataStore.edit {
            it[AUTO_BACKUP_FOLDER] = folder
            it.remove(AUTO_BACKUP_ATTENTION)
        }
    }

    suspend fun setAutoBackupNeedsAttention(value: Boolean) {
        dataStore.edit { if (value) it[AUTO_BACKUP_ATTENTION] = true else it.remove(AUTO_BACKUP_ATTENTION) }
    }

    /** Turns the automatic backup off. Keeps the last backup time. */
    suspend fun clearAutoBackup() {
        dataStore.edit {
            it.remove(AUTO_BACKUP_FOLDER)
            it.remove(AUTO_BACKUP_ATTENTION)
        }
    }

    /** Epoch ms when the "save a backup" card was dismissed, or null if it never was. Not in the backup file. */
    val backupNudgeDismissedAt: Flow<Long?> = dataStore.data.map { it[BACKUP_NUDGE_DISMISSED_AT] }

    suspend fun dismissBackupNudge(nowMs: Long) {
        dataStore.edit { it[BACKUP_NUDGE_DISMISSED_AT] = nowMs }
    }

    /** The optional app lock. Off by default. Not in the backup file; "Delete all data" turns it off. */
    val appLockEnabled: Flow<Boolean> = dataStore.data.map { it[APP_LOCK_ENABLED] ?: false }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { if (enabled) it[APP_LOCK_ENABLED] = true else it.remove(APP_LOCK_ENABLED) }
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

    /** Epoch ms when the Getting started window began, or null before it did. Not in the backup file. */
    val checklistStartedAt: Flow<Long?> = dataStore.data.map { it[CHECKLIST_STARTED_AT] }

    /** Names of the Getting started steps that were ticked. A step never un-ticks. */
    val checklistDone: Flow<Set<String>> = dataStore.data.map { it[CHECKLIST_DONE] ?: emptySet() }

    val checklistHidden: Flow<Boolean> = dataStore.data.map { it[CHECKLIST_HIDDEN] ?: false }

    /** Starts the window at [nowMs] unless it already started. */
    suspend fun startChecklistIfNeeded(nowMs: Long) {
        dataStore.edit { if (it[CHECKLIST_STARTED_AT] == null) it[CHECKLIST_STARTED_AT] = nowMs }
    }

    suspend fun markChecklistDone(names: Set<String>) {
        dataStore.edit { it[CHECKLIST_DONE] = (it[CHECKLIST_DONE] ?: emptySet()) + names }
    }

    suspend fun hideChecklist() {
        dataStore.edit { it[CHECKLIST_HIDDEN] = true }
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

    /** All preferences as they are now, for [restoreSnapshot]. Used by the database recovery screen. */
    suspend fun snapshot(): Preferences = dataStore.data.first()

    /** Puts every preference back to what [snapshot] returned. */
    suspend fun restoreSnapshot(snapshot: Preferences) {
        dataStore.edit {
            it.clear()
            it += snapshot
        }
    }

    /**
     * Forgets what belongs to the baby data: the current baby, the setup flag (so the app opens on Setup) and the
     * feed reminder choices and the app lock. Units, theme, currency, the 18+ confirmation and the notification prompt count stay.
     */
    suspend fun clearBabyData() {
        dataStore.edit {
            it.remove(CURRENT_BABY_ID)
            it.remove(SETUP_COMPLETE)
            it.remove(FEED_REMINDER_ENABLED)
            it.remove(FEED_REMINDER_INTERVAL_MIN)
            it.remove(CHECKLIST_STARTED_AT)
            it.remove(CHECKLIST_DONE)
            it.remove(CHECKLIST_HIDDEN)
            it.remove(APP_LOCK_ENABLED)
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
        val AUTO_BACKUP_FOLDER = stringPreferencesKey("auto_backup_folder")
        val AUTO_BACKUP_ATTENTION = booleanPreferencesKey("auto_backup_attention")
        val BACKUP_NUDGE_DISMISSED_AT =longPreferencesKey("backup_nudge_dismissed_at")
        val CHECKLIST_STARTED_AT = longPreferencesKey("checklist_started_at")
        val CHECKLIST_DONE = stringSetPreferencesKey("checklist_done")
        val CHECKLIST_HIDDEN = booleanPreferencesKey("checklist_hidden")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
    }
}
