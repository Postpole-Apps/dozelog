package com.postpole.dozelog.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SyncReadySchemaTest {
    private val schema = JSONObject(File("schemas/com.postpole.dozelog.data.AppDatabase/1.json").readText())
    private val entities: JSONArray = schema.getJSONObject("database").getJSONArray("entities")

    private fun tables(): List<JSONObject> = (0 until entities.length()).map { entities.getJSONObject(it) }

    private fun JSONObject.field(name: String): JSONObject =
        getJSONArray("fields").let { f -> (0 until f.length()).map { f.getJSONObject(it) }.first { it.getString("columnName") == name } }

    @Test
    fun hasExactlyTheFiveTables() {
        assertEquals(
            setOf("baby", "log_entry", "breast_segment", "growth_entry", "custom_type"),
            tables().map { it.getString("tableName") }.toSet(),
        )
        assertEquals(1, schema.getJSONObject("database").getInt("version"))
    }

    @Test
    fun everyTableIsSyncReady() {
        tables().forEach { table ->
            val name = table.getString("tableName")
            val id = table.field("id")
            assertEquals("$name.id", "TEXT", id.getString("affinity"))
            val pk = table.getJSONObject("primaryKey")
            assertFalse("$name autoGenerate", pk.getBoolean("autoGenerate"))
            assertEquals("$name pk", listOf("id"), (0 until pk.getJSONArray("columnNames").length()).map { pk.getJSONArray("columnNames").getString(it) })

            table.field("updatedAt").let {
                assertEquals("$name.updatedAt", "INTEGER", it.getString("affinity"))
                assertEquals("$name.updatedAt notNull", true, it.getBoolean("notNull"))
            }
            table.field("deviceId").let {
                assertEquals("$name.deviceId", "TEXT", it.getString("affinity"))
                assertEquals("$name.deviceId notNull", true, it.getBoolean("notNull"))
            }
            table.field("deleted").let {
                assertEquals("$name.deleted", "INTEGER", it.getString("affinity"))
                assertEquals("$name.deleted notNull", true, it.getBoolean("notNull"))
                assertEquals("$name.deleted default", "0", it.getString("defaultValue"))
            }

            val fks = table.optJSONArray("foreignKeys")
            if (fks != null) {
                for (i in 0 until fks.length()) {
                    val cols = fks.getJSONObject(i).getJSONArray("columns")
                    for (j in 0 until cols.length()) {
                        assertEquals("$name FK ${cols.getString(j)}", "TEXT", table.field(cols.getString(j)).getString("affinity"))
                    }
                }
            }
        }
    }

    @Test
    fun foreignKeysArePresentWhereExpected() {
        val fkCount = tables().associate { it.getString("tableName") to (it.optJSONArray("foreignKeys")?.length() ?: 0) }
        assertEquals(mapOf("baby" to 0, "log_entry" to 1, "breast_segment" to 1, "growth_entry" to 1, "custom_type" to 0), fkCount)
    }
}
