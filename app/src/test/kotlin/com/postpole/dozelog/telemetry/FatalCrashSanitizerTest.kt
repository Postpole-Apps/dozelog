package com.postpole.dozelog.telemetry

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeParseException

class FatalCrashSanitizerTest {
    private val original = Thread.getDefaultUncaughtExceptionHandler()
    private val received = mutableListOf<Throwable>()

    @Before fun setUp() {
        // Stands in for Crashlytics' handler, which is the one installed before ours.
        Thread.setDefaultUncaughtExceptionHandler { _, t -> received += t }
        FatalCrashSanitizer.install()
    }

    @After fun tearDown() = Thread.setDefaultUncaughtExceptionHandler(original)

    private fun crash(t: Throwable) =
        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), t)

    @Test fun fatalDateTimeParseExceptionReachesCrashlyticsWithoutMessageText() {
        val raw = "2025-13-45-corrupt"
        val e = try { LocalDate.parse(raw); error("unreachable") } catch (e: DateTimeParseException) { e }
        assertTrue(e.message!!.contains(raw))

        crash(e)

        val sent = received.single()
        assertTrue(sent is SanitizedThrowable)
        assertEquals(DateTimeParseException::class.java.name, sent.message)
        assertFalse(sent.message!!.contains(raw))
        assertEquals(e.stackTrace.toList(), sent.stackTrace.toList())
    }

    @Test fun causeChainIsStrippedToo() {
        val inner = DateTimeParseException("Text '2025-99-99' could not be parsed", "2025-99-99", 0)
        crash(RuntimeException("outer 2025-99-99", inner))

        val sent = received.single()
        assertEquals("java.lang.RuntimeException", sent.message)
        val cause = sent.cause!!
        assertTrue(cause is SanitizedThrowable)
        assertEquals(DateTimeParseException::class.java.name, cause.message)
        assertNull(cause.cause)
    }

    @Test fun installingTwiceDoesNotWrapTwice() {
        val first = Thread.getDefaultUncaughtExceptionHandler()
        FatalCrashSanitizer.install()
        assertSame(first, Thread.getDefaultUncaughtExceptionHandler())
    }
}
