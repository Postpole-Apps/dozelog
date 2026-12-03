package com.postpole.dozelog.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Reads the exported `1.json` and checks every table is sync-ready. */
@RunWith(RobolectricTestRunner::class)
class SyncReadySchemaTest {
    private val database: JSONObject = run {
        val file = File("schemas/com.postpole.dozelog.data.AppDatabase/1.json")
        JSONObject(file.readText()).getJSONObject("database")
    }
    private val tables: List<JSONObject> = database.getJSONArray("entities").objects()

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    private fun JSONObject.field(name: String): JSONObject =
        getJSONArray("fields").objects().single { it.getString("columnName") == name }

    @Test
    fun hasExactlyTheFiveTables() {
        assertEquals(
            setOf("baby", "log_entry", "breast_segment", "growth_entry", "custom_type"),
            tables.map { it.getString("tableName") }.toSet(),
        )
        assertEquals(1, database.getInt("version"))
    }

    @Test
    fun idIsATextPrimaryKeyWithoutAutoGenerate() {
        tables.forEach { table ->
            val name = table.getString("tableName")
            assertEquals(name, "TEXT", table.field("id").getString("affinity"))
            val pk = table.getJSONObject("primaryKey")
            assertEquals(name, listOf("id"), List(pk.getJSONArray("columnNames").length()) { pk.getJSONArray("columnNames").getString(it) })
            assertFalse(name, pk.getBoolean("autoGenerate"))
        }
    }

    @Test
    fun updatedAtIsIntegerNotNull() {
        tables.forEach { table ->
            val f = table.field("updatedAt")
            assertEquals(table.getString("tableName"), "INTEGER", f.getString("affinity"))
            assertTrue(table.getString("tableName"), f.getBoolean("notNull"))
        }
    }

    @Test
    fun deviceIdIsTextNotNull() {
        tables.forEach { table ->
            val f = table.field("deviceId")
            assertEquals(table.getString("tableName"), "TEXT", f.getString("affinity"))
            assertTrue(table.getString("tableName"), f.getBoolean("notNull"))
        }
    }

    @Test
    fun deletedIsIntegerNotNullDefaultZero() {
        tables.forEach { table ->
            val f = table.field("deleted")
            val name = table.getString("tableName")
            assertEquals(name, "INTEGER", f.getString("affinity"))
            assertTrue(name, f.getBoolean("notNull"))
            assertEquals(name, "0", f.getString("defaultValue"))
        }
    }

    @Test
    fun everyForeignKeyColumnIsText() {
        var seen = 0
        tables.forEach { table ->
            val fks = if (table.has("foreignKeys")) table.getJSONArray("foreignKeys").objects() else emptyList()
            fks.forEach { fk ->
                val cols = fk.getJSONArray("columns")
                for (i in 0 until cols.length()) {
                    assertEquals("TEXT", table.field(cols.getString(i)).getString("affinity"))
                    seen++
                }
            }
        }
        assertEquals("log_entry.babyId, breast_segment.entryId, growth_entry.babyId", 3, seen)
    }
}
