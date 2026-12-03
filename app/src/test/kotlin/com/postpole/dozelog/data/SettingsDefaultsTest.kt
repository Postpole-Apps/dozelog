package com.postpole.dozelog.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsDefaultsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun dynamicColorIsOffOnAFreshStore() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            File(tmp.root, "settings.preferences_pb")
        }
        val settings = SettingsRepository(store)
        assertFalse(settings.dynamicColor.first())
        assertEquals(ThemeMode.SYSTEM, settings.themeMode.first())
    }
}
