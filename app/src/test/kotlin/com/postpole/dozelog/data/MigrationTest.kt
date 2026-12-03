package com.postpole.dozelog.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Baseline: v1 is created from the exported schema and opens with the real [AppDatabase] builder. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun v1CreatesFromTheExportedSchemaAndOpensWithTheRealBuilder() = runBlocking {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO baby (id, name, birthDate, colorTag, archived, createdAt, updatedAt, deviceId) " +
                    "VALUES ('b1', 'Test', '2026-01-31', 2, 0, 1, 2, 'd')",
            )
            close()
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
        try {
            val baby = db.babyDao().getById("b1")!!
            assertEquals("2026-01-31", baby.birthDate.toString())
            assertEquals(false, baby.deleted) // DEFAULT 0 from the schema
        } finally {
            db.close()
        }
    }
}
