package com.postpole.dozelog.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TreeMap

/** Fails whenever the enums change without `telemetry-allowlist.json` changing in the same PR. */
class TelemetryAllowlistTest {

    private fun quote(items: Collection<String>) = items.sorted().joinToString(",", "[", "]") { "\"$it\"" }

    private fun actualAllowlist(): String {
        val top = TreeMap<String, String>()
        AllowedEvent.entries.forEach { e -> top[e.wire] = quote(e.params.map { it.wire }) }
        val params = TreeMap<String, String>()
        AllowedParam.entries.forEach { p ->
            params[p.wire] = quote(if (p.allowsBoolean) listOf("boolean") else p.values.map { it.wire })
        }
        top["params"] = params.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
        top["user_properties"] = quote(listOf("entitlement"))
        top["crash_keys"] = quote(CrashKey.entries.map { it.wire })
        return top.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
    }

    private fun golden(): String {
        val text = javaClass.classLoader!!.getResourceAsStream("telemetry-allowlist.json")!!
            .readBytes().toString(Charsets.UTF_8)
        return text.filterNot { it.isWhitespace() }
    }

    @Test fun enumsMatchGoldenAllowlist() {
        assertEquals(golden(), actualAllowlist())
    }

    @Test fun entrySavedBackupAndRestoreAllowNoParams() {
        listOf(AllowedEvent.ENTRY_SAVED, AllowedEvent.BACKUP_CREATED, AllowedEvent.RESTORE_COMPLETED).forEach {
            assertTrue("${it.wire} must allow no params", it.params.isEmpty())
        }
    }

    @Test fun noAllowedValueIsStringNumberOrCollection() {
        AllowedParam.entries.forEach { p ->
            p.values.forEach { v ->
                assertTrue("${p.wire} value must be an enum", v is Enum<*>)
                assertFalse(v is CharSequence || v is Number || v is Collection<*>)
            }
            assertTrue("${p.wire} needs enum values or Boolean", p.values.isNotEmpty() || p.allowsBoolean)
        }
    }

    @Test fun noParamNameCanCarryBabyData() {
        val forbidden = listOf("id", "name", "count", "ml", "amount", "age", "date", "note")
        AllowedParam.entries.forEach { p ->
            forbidden.forEach { f -> assertFalse("${p.wire} contains $f", p.wire.contains(f)) }
        }
    }

    @Test fun onlyUserPropertyIsEntitlement() {
        val sink = RecordingSink()
        val t = GuardedTelemetry(sink, debug = true)
        EntitlementParam.entries.forEach { t.setEntitlement(it) }
        assertTrue(sink.userProperties.all { it.first == "entitlement" })
        assertEquals(EntitlementParam.entries.size, sink.userProperties.size)
        assertTrue(golden().contains("\"user_properties\":[\"entitlement\"]"))
    }
}
