package com.postpole.dozelog.telemetry

import com.postpole.dozelog.data.db.Converters
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.format.DateTimeParseException

class FatalCrashSanitizerTest {
    private val original = Thread.getDefaultUncaughtExceptionHandler()

    @After fun restore() = Thread.setDefaultUncaughtExceptionHandler(original)

    private fun fatal(t: Throwable): Throwable {
        var received: Throwable? = null
        FatalCrashSanitizer.wrapping { _, e -> received = e }.uncaughtException(Thread.currentThread(), t)
        return received!!
    }

    @Test fun fatalDateTimeParseExceptionReachesCrashlyticsWithoutMessage() {
        val secret = "2024-13-45-secret"
        val raw = DateTimeParseException("Text " + secret + " could not be parsed", secret, 0)
        val got = fatal(raw)
        assertTrue(got is SanitizedThrowable)
        assertEquals(DateTimeParseException::class.java.name, got.message)
        assertTrue(!got.toString().contains(secret))
        assertEquals(raw.stackTrace.size, got.stackTrace.size)
    }

    @Test fun causeChainIsStripped() {
        val secret = "secret-note"
        val raw = RuntimeException(
            "outer " + secret,
            IllegalStateException("middle " + secret, DateTimeParseException("inner " + secret, secret, 0)),
        )
        var t: Throwable? = fatal(raw)
        var depth = 0
        while (t != null) {
            assertTrue(t is SanitizedThrowable)
            assertTrue(!t.message.orEmpty().contains(secret))
            t = t.cause
            depth++
        }
        assertEquals(3, depth)
    }

    @Test fun converterThrowsFixedMessageWithoutInputOrCause() {
        val e = try {
            Converters().stringToLocalDate("corrupt-birth-date")
            null
        } catch (e: IllegalStateException) {
            e
        }!!
        assertTrue(!e.message.orEmpty().contains("corrupt"))
        assertNull(e.cause)
    }

    @Test fun installIsIdempotentAndWrapsPreviousHandler() {
        var received: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, e -> received = e }
        FatalCrashSanitizer.install()
        val first = Thread.getDefaultUncaughtExceptionHandler()
        FatalCrashSanitizer.install()
        assertSame(first, Thread.getDefaultUncaughtExceptionHandler())
        first!!.uncaughtException(Thread.currentThread(), IllegalArgumentException("secret"))
        assertTrue(received is SanitizedThrowable)
    }
}
