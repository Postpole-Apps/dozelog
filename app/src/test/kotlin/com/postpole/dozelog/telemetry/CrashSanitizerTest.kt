package com.postpole.dozelog.telemetry

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashSanitizerTest {

    @Test fun messageIsReplacedByClassNameAndStackIsKept() {
        val sink = RecordingSink()
        val original = IllegalStateException("Feed at 03:12, 120 ml")
        GuardedTelemetry(sink, debug = false).recordNonFatal(original)

        val sent = sink.nonFatals.single()
        assertTrue(sent is SanitizedThrowable)
        assertEquals("java.lang.IllegalStateException", sent.message)
        assertArrayEquals(original.stackTrace, sent.stackTrace)
        assertNull(sent.cause)
    }

    @Test fun causeChainIsSanitisedToo() {
        val sink = RecordingSink()
        val inner = IllegalArgumentException("Note: Mia, 4.2 kg")
        val original = RuntimeException("outer 120 ml", inner)
        GuardedTelemetry(sink, debug = false).recordNonFatal(original)

        val sent = sink.nonFatals.single()
        assertEquals("java.lang.RuntimeException", sent.message)
        val cause = sent.cause!!
        assertTrue(cause is SanitizedThrowable)
        assertEquals("java.lang.IllegalArgumentException", cause.message)
        assertArrayEquals(inner.stackTrace, cause.stackTrace)
    }

    @Test fun selfReferencingCauseDoesNotLoop() {
        val sink = RecordingSink()
        GuardedTelemetry(sink, debug = false).recordNonFatal(CyclicException())
        assertEquals(1, sink.nonFatals.size)
    }

    private class CyclicException : Exception("loop") {
        override val cause: Throwable get() = this
    }
}
