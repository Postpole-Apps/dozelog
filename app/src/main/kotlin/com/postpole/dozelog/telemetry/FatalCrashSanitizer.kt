package com.postpole.dozelog.telemetry

/**
 * Sanitises uncaught fatal crashes the same way non-fatal reports are: the previous default
 * handler (Crashlytics') receives a [SanitizedThrowable], so no original message text and no raw
 * cause chain ever reaches it. Firebase itself is never touched here.
 */
class FatalCrashSanitizer private constructor(
    private val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        val safe = try {
            SanitizedThrowable.of(throwable)
        } catch (_: Throwable) {
            // Never forward the raw throwable, even if sanitising itself fails.
            SanitizedThrowable.unknown()
        }
        val handler = previous
        if (handler != null) handler.uncaughtException(thread, safe) else throw safe
    }

    companion object {
        /** Wraps the current default handler. Calling it twice does not wrap twice. */
        fun install() {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is FatalCrashSanitizer) return
            Thread.setDefaultUncaughtExceptionHandler(FatalCrashSanitizer(current))
        }

        internal fun wrapping(previous: Thread.UncaughtExceptionHandler?) = FatalCrashSanitizer(previous)
    }
}
