package com.postpole.dozelog.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryParamValidationTest {

    private val badParams: List<Map<AllowedParam, Any>> = listOf(
        mapOf(AllowedParam.FORMAT to "120"),
        mapOf(AllowedParam.FORMAT to 120),
        mapOf(AllowedParam.FORMAT to 120L),
        mapOf(AllowedParam.FORMAT to 1.5),
        mapOf(AllowedParam.FORMAT to listOf("csv")),
        mapOf(AllowedParam.FORMAT to true), // no Boolean-valued param exists today
        mapOf(AllowedParam.FORMAT to LimitParam.PDF), // enum of the wrong param
    )

    @Test fun debug_throwsOnBadValues() {
        badParams.forEach { params ->
            val sink = RecordingSink()
            assertThrows(IllegalArgumentException::class.java) {
                GuardedTelemetry(sink, debug = true).log(AllowedEvent.EXPORT_COMPLETED, params)
            }
            assertTrue(sink.events.isEmpty())
        }
    }

    @Test fun debug_throwsOnDisallowedParam() {
        assertThrows(IllegalArgumentException::class.java) {
            GuardedTelemetry(RecordingSink(), debug = true)
                .log(AllowedEvent.ENTRY_SAVED, mapOf(AllowedParam.FORMAT to ExportFormat.CSV))
        }
    }

    @Test fun debug_exceptionMessageNeverContainsTheValue() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            GuardedTelemetry(RecordingSink(), debug = true)
                .log(AllowedEvent.EXPORT_COMPLETED, mapOf(AllowedParam.FORMAT to "secret-note"))
        }
        assertTrue(!e.message!!.contains("secret-note"))
    }

    @Test fun release_logsEventWithoutBadParam() {
        badParams.forEach { params ->
            val sink = RecordingSink()
            GuardedTelemetry(sink, debug = false).log(AllowedEvent.EXPORT_COMPLETED, params)
            assertEquals(listOf("export_completed" to emptyMap<String, Any>()), sink.events.toList())
        }
    }

    @Test fun release_dropsDisallowedParamButKeepsEvent() {
        val sink = RecordingSink()
        GuardedTelemetry(sink, debug = false)
            .log(AllowedEvent.ENTRY_SAVED, mapOf(AllowedParam.FORMAT to ExportFormat.CSV))
        assertEquals(listOf("entry_saved" to emptyMap<String, Any>()), sink.events.toList())
    }

    @Test fun release_keepsValidParamsAndDropsOnlyBadOnes() {
        val sink = RecordingSink()
        GuardedTelemetry(sink, debug = false).log(
            AllowedEvent.PURCHASE,
            mapOf(AllowedParam.PRODUCT to ProductParam.PRO, AllowedParam.TRIGGER to "free text"),
        )
        assertEquals(listOf("purchase" to mapOf<String, Any>("product" to "pro")), sink.events.toList())
    }

    @Test fun validEnumParamsPassThroughUnchanged() {
        listOf(true, false).forEach { debug ->
            val sink = RecordingSink()
            GuardedTelemetry(sink, debug).log(
                AllowedEvent.PRO_PROMPT_DISMISSED,
                mapOf(
                    AllowedParam.TRIGGER to TriggerParam.AUTO_GROWTH_LOGGED,
                    AllowedParam.SURFACE to SurfaceParam.CARD,
                    AllowedParam.METHOD to MethodParam.SWIPE,
                ),
            )
            assertEquals(
                listOf(
                    "pro_prompt_dismissed" to mapOf<String, Any>(
                        "trigger" to "auto_growth_logged", "surface" to "card", "method" to "swipe",
                    ),
                ),
                sink.events.toList(),
            )
        }
    }

    @Test fun screenLogsScreenViewAndCrashKey() {
        val sink = RecordingSink()
        GuardedTelemetry(sink, debug = true).screen(ScreenName.TODAY)
        assertEquals(listOf("screen_view" to mapOf<String, Any>("screen" to "today")), sink.events.toList())
        assertEquals(listOf("screen" to "today" as Any), sink.crashKeys.toList())
    }

    @Test fun crashKeysRejectWrongTypes() {
        val sink = RecordingSink()
        assertThrows(IllegalArgumentException::class.java) {
            GuardedTelemetry(sink, debug = true).crashKey(CrashKey.DB_SCHEMA_VERSION, "1")
        }
        GuardedTelemetry(sink, debug = false).crashKey(CrashKey.TIMER_RUNNING, "yes")
        assertTrue(sink.crashKeys.isEmpty())
        GuardedTelemetry(sink, debug = true).crashKey(CrashKey.DB_SCHEMA_VERSION, 1)
        GuardedTelemetry(sink, debug = true).crashKey(CrashKey.TIMER_RUNNING, true)
        assertEquals(listOf<Pair<String, Any>>("db_schema_version" to 1, "timer_running" to true), sink.crashKeys.toList())
    }

    @Test fun breadcrumbsUseOnlyTheFixedLines() {
        val sink = RecordingSink()
        Breadcrumb.entries.forEach { GuardedTelemetry(sink, debug = true).breadcrumb(it) }
        assertEquals(Breadcrumb.entries.map { it.wire }, sink.breadcrumbs.toList())
    }
}
