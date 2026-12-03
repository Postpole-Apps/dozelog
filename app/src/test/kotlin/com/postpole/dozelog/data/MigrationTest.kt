package com.postpole.dozelog.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Baseline: v1 is created from the exported schema and opens with the real [AppDatabase] builder. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun v1CreatedFromTheExportedSchemaOpensWithTheRealBuilder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-baseline.db"
        context.deleteDatabase(name)
        helper.createDatabase(name, 1).close()

        val db = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
        try {
            val sqlite = db.openHelper.writableDatabase // runs Room's identity-hash validation
            assertEquals(1, sqlite.version)
            val tables = sqlite.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'android_%' AND name NOT LIKE 'sqlite_%' AND name <> 'room_master_table'")
                .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
            assertEquals(setOf("baby", "log_entry", "breast_segment", "growth_entry", "custom_type"), tables)
        } finally {
            db.close()
        }
    }
}
