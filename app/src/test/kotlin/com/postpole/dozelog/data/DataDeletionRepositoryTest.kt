package com.postpole.dozelog.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.WipeDao
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DataDeletionRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val proKey = booleanPreferencesKey("is_pro")
    private val consentKey = booleanPreferencesKey("analytics_consent")

    /** Stands in for the entitlement and consent stores: nothing in the deletion may touch them. */
    private val otherStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "other.preferences_pb") }
    }

    @Before fun setUp() { env = DbEnv(tmp.newFolder("db")) }

    @After fun tearDown() {
        env.close()
        scope.cancel()
    }

    private fun repo(wipe: WipeDao = env.db.wipeDao()) =
        DataDeletionRepository(wipe, env.db.babyDao(), env.transactor, SettingsRepository(env.settingsStore))

    private suspend fun seed() {
        env.db.babyDao().insert(baby("b1"))
        env.db.babyDao().insert(baby("b2", archived = true))
        env.db.logEntryDao().insert(logEntry("e1", "b1", EntryType.BREAST, endAt = null))
        env.db.logEntryDao().insert(logEntry("e2", "b1", EntryType.BOTTLE, amountMl = 90.0))
        env.db.logEntryDao().insert(logEntry("e3", "b2", EntryType.DIAPER))
        env.db.logEntryDao().insert(logEntry("e4", "b2", EntryType.SLEEP, endAt = null, deleted = true))
        env.db.breastSegmentDao().insert(segment("s1", "e1", Side.LEFT, T0, null))
        env.db.growthDao().insert(growth("g1", "b1"))
        env.db.growthDao().insert(growth("g2", "b2"))
        SettingsRepository(env.settingsStore).apply {
            completeSetup()
            setCurrentBabyId("b1")
            setFeedReminderEnabled(true)
            setFeedReminderIntervalMin(120)
            setUnits(UnitPrefs(VolumeUnit.entries.last(), WeightUnit.LB_OZ, LengthUnit.IN))
            setThemeMode(ThemeMode.DARK)
            recordNotifDenied()
            setAppLockEnabled(true)
        }
        otherStore.edit {
            it[proKey] = true
            it[consentKey] = true
        }
    }

    @Test
    fun removesEveryRowAndTheBabyDataSettingsButNotProOrConsent() = runBlocking {
        seed()
        assertEquals(listOf("b1", "b2"), repo().babyIds().sorted())

        repo().deleteAll()

        val db = env.db.backupDao()
        assertTrue(db.allBabies().isEmpty())
        assertTrue(db.allEntries().isEmpty())
        assertTrue(db.allSegments().isEmpty())
        assertTrue(db.allGrowth().isEmpty())
        assertTrue(env.db.logEntryDao().runningAll().first().isEmpty())

        val settings = SettingsRepository(env.settingsStore)
        assertFalse(settings.setupComplete.first())
        assertNull(settings.currentBabyId.first())
        assertFalse(settings.feedReminderEnabled.first())
        assertNull(settings.feedReminderIntervalMin.first())
        assertFalse(settings.appLockEnabled.first())
        // Kept: the 18+ confirmation, units, theme, the notification prompt count.
        assertTrue(settings.adultConfirmed.first())
        assertEquals(VolumeUnit.entries.last(), settings.volumeUnit.first())
        assertEquals(ThemeMode.DARK, settings.themeMode.first())
        assertEquals(1, settings.notifDenialCount.first())
        // Entitlement and consent live in other stores and are never touched.
        val other = otherStore.data.first()
        assertEquals(true, other[proKey])
        assertEquals(true, other[consentKey])
    }

    @Test
    fun aFailureMidDeleteRollsEverythingBack() = runBlocking {
        seed()
        val real = env.db.wipeDao()
        val failing = object : WipeDao by real {
            override suspend fun deleteBabies(): Int = throw IllegalStateException("boom")
        }

        try {
            repo(failing).deleteAll()
            fail("expected the failure to propagate")
        } catch (_: IllegalStateException) {
            // expected
        }

        val db = env.db.backupDao()
        assertEquals(2, db.allBabies().size)
        assertEquals(4, db.allEntries().size)
        assertEquals(1, db.allSegments().size)
        assertEquals(2, db.allGrowth().size)
        val settings = SettingsRepository(env.settingsStore)
        assertTrue(settings.setupComplete.first())
        assertEquals("b1", settings.currentBabyId.first())
        assertTrue(settings.feedReminderEnabled.first())
    }

    @Test
    fun aFreshInstallDeletesCleanly() = runBlocking {
        repo().deleteAll()
        assertTrue(env.db.backupDao().allBabies().isEmpty())
        assertFalse(SettingsRepository(env.settingsStore).setupComplete.first())
    }
}
